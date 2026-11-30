package com.nuvio.tv.ui.screens.trailerfeed

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import com.nuvio.tv.core.player.feed.FeedPlayback
import com.nuvio.tv.core.player.feed.FeedPlaybackState
import com.nuvio.tv.core.player.feed.FeedPlaybackWindow
import com.nuvio.tv.data.local.TrailerFeedSettings
import com.nuvio.tv.data.local.TrailerFeedSettingsDataStore
import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.session.FeedDeviceLimits
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedQueueState
import com.nuvio.tv.domain.feed.session.FeedSession
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A trip to the Detail screen for a feed title; [playOnLoad] is Watch now. */
data class FeedDetailTrip(val itemId: String, val itemType: String, val playOnLoad: Boolean)

private enum class FeedScreenPhase { CLOSED, ACTIVE, PARKED }

/**
 * The Trailer Feed screen. Opens its [FeedSession] on [enter] and holds it on [leave], and drives
 * the shared [FeedPlayback]: every queue change shows the current title with its neighbours to
 * preload. [park] keeps both for a quick return (Detail trip, app in background); [enter] then
 * resumes the same title at the parked position. After a leave, the first show of an adopted or
 * restored queue starts at its [FeedQueueState.resume] point.
 */
@HiltViewModel
class TrailerFeedViewModel @Inject constructor(
    private val session: FeedSession,
    private val playback: FeedPlayback,
    private val limits: FeedDeviceLimits,
    private val library: FeedLibraryActions,
    settingsStore: TrailerFeedSettingsDataStore
) : ViewModel() {
    private val _uiState = MutableStateFlow(TrailerFeedUiState())
    val uiState: StateFlow<TrailerFeedUiState> = _uiState.asStateFlow()
    val player: StateFlow<Player?> = playback.player

    private val trips = Channel<FeedDetailTrip>(Channel.BUFFERED)
    val detailTrips: Flow<FeedDetailTrip> = trips.receiveAsFlow()

    private val timers = FeedChromeTimers(viewModelScope, _uiState)
    private var settings: TrailerFeedSettings? = null
    private var phase = FeedScreenPhase.CLOSED
    private var tripPending = false
    private var parkedKey: String? = null
    private var parkedPositionMs = 0L
    private var resumeArmed = false
    private var shownWindow: FeedPlaybackWindow? = null
    private var wantPlaying = true
    private var pendingNext = false
    private var endHandled = false
    private var reportedErrorKey: String? = null
    private var myListPending = false

    init {
        viewModelScope.launch { settingsStore.settings.collect(::onSettings) }
        viewModelScope.launch { session.state.collect(::onQueue) }
        viewModelScope.launch { playback.state.collect(::onPlayback) }
        viewModelScope.launch { observeMyList() }
    }

    /** Screen shown (composition or ON_START): resume a parked feed, else open a fresh session. Idempotent. */
    fun enter() {
        tripPending = false
        when (phase) {
            FeedScreenPhase.ACTIVE -> return
            FeedScreenPhase.PARKED -> resume()
            FeedScreenPhase.CLOSED -> {
                phase = FeedScreenPhase.ACTIVE
                resumeArmed = true
                timers.reset()
                session.open(viewModelScope)
                // A fresh queue (warm one too old or missing) must not play preloads warmed for another.
                if (session.state.value.items.isEmpty()) playback.discardWarm()
                activatePlayback()
                // Queue updates are ignored while closed, so catch up on the adopted queue here.
                onQueue(session.state.value)
            }
        }
        timers.showInfo()
    }

    /** Stops playback and frees the decoder, keeping the session and preloads; saves the place. Idempotent. */
    fun park() {
        if (phase != FeedScreenPhase.ACTIVE) return
        phase = FeedScreenPhase.PARKED
        parkedKey = _uiState.value.item?.key
        parkedPositionMs = playback.park()
        session.checkpoint(parkedPositionMs)
    }

    /** The route left composition: a pending Detail trip keeps the feed parked, anything else leaves. */
    fun onScreenDisposed() {
        if (tripPending) park() else leave()
    }

    /**
     * Holds the session at the current position and releases the player; the next [enter] gets the
     * held place back while the session still keeps it. Idempotent. Also runs from [onCleared], so
     * nothing here may rely on [viewModelScope].
     */
    fun leave() {
        if (phase == FeedScreenPhase.CLOSED) return
        val positionMs = if (phase == FeedScreenPhase.PARKED) parkedPositionMs else playback.park()
        phase = FeedScreenPhase.CLOSED
        tripPending = false
        parkedKey = null
        parkedPositionMs = 0L
        resumeArmed = false
        shownWindow = null
        pendingNext = false
        reportedErrorKey = null
        session.hold(positionMs)
        playback.release()
        timers.reset()
        _uiState.value = TrailerFeedUiState()
    }

    fun onIntent(intent: TrailerFeedIntent) {
        when (intent) {
            TrailerFeedIntent.Next -> move(forward = true)
            TrailerFeedIntent.Previous -> move(forward = false)
            TrailerFeedIntent.TogglePlay -> togglePlay()
            is TrailerFeedIntent.Seek -> seek(intent.deltaMs)
            TrailerFeedIntent.OpenButtons -> setMode(FeedMode.BUTTONS)
            TrailerFeedIntent.CloseButtons -> setMode(FeedMode.WATCH)
            TrailerFeedIntent.OpenCast -> setMode(FeedMode.CAST)
            TrailerFeedIntent.CloseCast -> setMode(FeedMode.BUTTONS)
            TrailerFeedIntent.WatchNow -> startTrip(FeedActionKind.WATCH_NOW, playOnLoad = true)
            TrailerFeedIntent.Details -> startTrip(FeedActionKind.DETAILS, playOnLoad = false)
            TrailerFeedIntent.ToggleMyList -> toggleMyList()
            TrailerFeedIntent.NotInterested -> notInterested()
            TrailerFeedIntent.ToastShown -> _uiState.update { it.copy(toast = null) }
            TrailerFeedIntent.UserActivity -> timers.showInfo()
        }
    }

    override fun onCleared() {
        leave()
    }

    private fun resume() {
        phase = FeedScreenPhase.ACTIVE
        wantPlaying = true
        activatePlayback()
        val queue = session.state.value
        val window = feedWindowFor(queue) ?: return
        // Parked before the first show of a held queue: that queue's resume point still applies.
        val resumeStart = firstShowStart(queue, window)
        val start = if (window.current.key == parkedKey) parkedPositionMs else resumeStart
        shownWindow = window
        playback.show(window, start)
    }

    private fun activatePlayback() {
        if (phase != FeedScreenPhase.ACTIVE) return
        val current = settings ?: return
        playback.activate(soundOn = current.startWithSound, captionsOn = current.captions)
    }

    private fun onSettings(updated: TrailerFeedSettings) {
        settings = updated
        activatePlayback()
        _uiState.update { it.copy(upNextName = upNextFor(session.state.value)) }
    }

    /** A held queue keeps running after [leave]; the closed screen ignores it until the next [enter]. */
    private fun onQueue(queue: FeedQueueState) {
        if (phase == FeedScreenPhase.CLOSED) return
        val item = queue.items.getOrNull(queue.index)
        val previousKey = _uiState.value.item?.key
        _uiState.update { it.copy(phase = queue.phase, item = item, upNextName = upNextFor(queue)) }
        if (item == null) return
        if (item.key != previousKey) onNewCurrent()
        if (pendingNext && queue.index + 1 < queue.items.size) {
            move(forward = true)
            return
        }
        showWindowIfNew()
    }

    /** Shows the current window unless it is already up; a prewarmed queue reaches here from [enter]. */
    private fun showWindowIfNew() {
        if (phase != FeedScreenPhase.ACTIVE) return
        val queue = session.state.value
        val window = feedWindowFor(queue) ?: return
        if (window == shownWindow) return
        shownWindow = window
        playback.show(window, firstShowStart(queue, window))
    }

    /** The resume point applies to the first show after [enter] only, and only on its own title. */
    private fun firstShowStart(queue: FeedQueueState, window: FeedPlaybackWindow): Long {
        if (!resumeArmed) return 0L
        resumeArmed = false
        return queue.resume?.takeIf { it.key == window.current.key }?.positionMs ?: 0L
    }

    private fun onNewCurrent() {
        wantPlaying = true
        endHandled = false
        _uiState.update { it.copy(firstFrameShown = false, playIcon = null) }
        timers.holdInfo(false)
    }

    private fun onPlayback(state: FeedPlaybackState) {
        val item = _uiState.value.item
        val matches = item != null && state.key == item.key
        _uiState.update { ui ->
            ui.copy(
                progress = ui.progress.copy(
                    positionMs = if (matches) state.positionMs else 0L,
                    durationMs = if (matches) state.durationMs else 0L
                ),
                captionText = state.captionText.takeIf { matches },
                firstFrameShown = matches && state.firstFrameShown
            )
        }
        state.errorKey?.takeIf { it != reportedErrorKey }?.let { key ->
            reportedErrorKey = key
            session.onPlaybackError(key)
        }
        if (!matches) return
        if (!state.ended) {
            endHandled = false
        } else if (!endHandled) {
            endHandled = true
            onEnded()
        }
    }

    /** Auto-advance moves on; with it off the trailer stays paused on its last frame and OK replays. */
    private fun onEnded() {
        wantPlaying = false
        if (settings?.autoAdvance != false) move(forward = true) else timers.holdInfo(true)
    }

    private fun move(forward: Boolean) {
        if (_uiState.value.item == null) return
        pendingNext = false
        _uiState.update { it.copy(movedForward = forward) }
        val sample = watchSample()
        when (if (forward) session.next(sample) else session.previous(sample)) {
            FeedMoveResult.MOVED -> Unit
            FeedMoveResult.AT_FIRST -> showToast(FeedToast.FIRST)
            FeedMoveResult.AT_LAST -> showToast(FeedToast.LAST)
            FeedMoveResult.WAITING -> pendingNext = forward
        }
    }

    private fun togglePlay() {
        if (_uiState.value.item == null) return
        val ended = currentPlayback()?.ended == true
        wantPlaying = ended || !wantPlaying
        playback.setPlaying(wantPlaying)
        timers.holdInfo(!wantPlaying)
        timers.flashPlayIcon(if (wantPlaying) FeedPlayIcon.PLAY else FeedPlayIcon.PAUSE)
    }

    private fun seek(deltaMs: Long) {
        if (_uiState.value.item == null) return
        playback.seekBy(deltaMs)
        timers.showSeek(deltaMs)
    }

    private fun setMode(mode: FeedMode) {
        _uiState.update { it.copy(mode = mode) }
        timers.showInfo()
    }

    /** Details and Watch now: learn, park for the return, then hand the route a Detail trip. */
    private fun startTrip(kind: FeedActionKind, playOnLoad: Boolean) {
        val item = _uiState.value.item ?: return
        session.onAction(kind, watchSample())
        tripPending = true
        park()
        trips.trySend(FeedDetailTrip(item.meta.id, item.meta.apiType, playOnLoad))
    }

    /** Back to watching at once (the toast confirms when the write lands), like Not interested. */
    private fun toggleMyList() {
        val item = _uiState.value.item ?: return
        if (myListPending) return
        myListPending = true
        setMode(FeedMode.WATCH)
        val wasInMyList = _uiState.value.inMyList
        viewModelScope.launch {
            val toast = library.toggle(item, wasInMyList)
            myListPending = false
            if (toast == FeedToast.ADDED) session.onAction(FeedActionKind.MY_LIST, watchSample())
            toast?.let(::showToast)
        }
    }

    private fun notInterested() {
        if (_uiState.value.item == null) return
        session.onAction(FeedActionKind.NOT_INTERESTED, watchSample())
        _uiState.update { it.copy(mode = FeedMode.WATCH) }
        showToast(FeedToast.NOT_INTERESTED)
        timers.showInfo()
    }

    private fun showToast(toast: FeedToast) {
        _uiState.update { it.copy(toast = toast) }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun observeMyList() {
        _uiState
            .map { it.item }
            .distinctUntilChanged { old, new -> old?.key == new?.key }
            .flatMapLatest { item -> item?.let(library::isInMyList) ?: flowOf(false) }
            .collect { inMyList -> _uiState.update { it.copy(inMyList = inMyList) } }
    }

    private fun currentPlayback(): FeedPlaybackState? =
        playback.state.value.takeIf { it.key != null && it.key == _uiState.value.item?.key }

    private fun watchSample(): FeedWatchSample {
        val current = currentPlayback() ?: return FeedWatchSample(watchedMs = 0L, durationMs = 0L)
        return FeedWatchSample(watchedMs = current.positionMs, durationMs = current.durationMs)
    }

    private fun upNextFor(queue: FeedQueueState): String? =
        if (settings?.upNextChip == true) queue.items.getOrNull(queue.index + 1)?.meta?.name else null

    private fun feedWindowFor(queue: FeedQueueState): FeedPlaybackWindow? =
        feedWindowOf(queue, behind = limits.preloadBehind, ahead = limits.preloadAhead)
}
