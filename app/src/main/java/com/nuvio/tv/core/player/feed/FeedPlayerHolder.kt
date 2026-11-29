package com.nuvio.tv.core.player.feed

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import com.nuvio.tv.domain.feed.session.FeedDeviceLimits
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The trailer feed's single player, on a Media3 DefaultPreloadManager that keeps the previous title
 * and the next ones preloaded a few seconds. Main thread only.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Singleton
class FeedPlayerHolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val deviceLimits: FeedDeviceLimits,
    private val captionLoader: FeedCaptionLoader,
    gate: FeedDecoderGate
) : FeedPlayback {
    private val lifecycle = FeedPlaybackLifecycle(gate)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(FeedPlaybackState())
    private val _player = MutableStateFlow<Player?>(null)
    override val state: StateFlow<FeedPlaybackState> = _state.asStateFlow()
    override val player: StateFlow<Player?> = _player.asStateFlow()

    private var parts: FeedPlayerParts? = null
    private var sources: FeedPreloadSources? = null
    private var lastWindow: FeedPlaybackWindow? = null
    private var savedPositionMs = 0L
    private var shownKey: String? = null
    private var soundOn = true
    private var captionsOn = false
    private var tickerJob: Job? = null
    private var showStartedAtMs = 0L
    private var shownPreloaded = false

    override fun activate(soundOn: Boolean, captionsOn: Boolean) {
        this.soundOn = soundOn
        this.captionsOn = captionsOn
        val activation = lifecycle.activate()
        Log.d(TAG, "activate $activation")
        when (activation) {
            FeedActivation.BUILD -> {
                build()
                applySettings()
                lastWindow?.let { play(it, savedPositionMs, reload = true) }
            }
            FeedActivation.RESUME -> {
                applySettings()
                lastWindow?.let { play(it, savedPositionMs, reload = true) }
            }
            FeedActivation.REFRESH -> applySettings()
        }
    }

    /**
     * Builds the player and preloads [window] (current title plus [WARM_AHEAD] next) without a decoder
     * or the pool, so the feed screen opens on a loaded trailer. Ignored while the screen owns the
     * player, and on the low-RAM tier, where the extra buffers are not worth it.
     */
    override fun warm(window: FeedPlaybackWindow, captionsOn: Boolean) {
        if (MemoryBudget.isLowRamTier) return
        val warmed = lifecycle.warm {
            this.captionsOn = captionsOn
            build()
        }
        if (!warmed) return
        val preloads = sources ?: return
        val show = preloads.prepare(
            window = window,
            startPositionMs = 0L,
            preloadAhead = WARM_AHEAD,
            preloadBehind = 0,
            mediaItemFor = ::mediaItemFor
        )
        preloads.drop(show.staleKeys)
    }

    override fun discardWarm() {
        if (lifecycle.phase == FeedLifecyclePhase.WARM) release()
    }

    /** While not active the window is kept for [activate]; a re-show of the parked title keeps its saved position. */
    override fun show(window: FeedPlaybackWindow, startPositionMs: Long) {
        val sameTitle = window.current.key == lastWindow?.current?.key
        lastWindow = window
        if (lifecycle.phase != FeedLifecyclePhase.ACTIVE) {
            if (!sameTitle || startPositionMs > 0L) savedPositionMs = startPositionMs
            return
        }
        play(window, startPositionMs, reload = false)
    }

    override fun setPlaying(playing: Boolean) {
        if (lifecycle.phase != FeedLifecyclePhase.ACTIVE) return
        val player = parts?.player ?: return
        if (playing && player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0L)
            _state.update { it.copy(ended = false, positionMs = 0L) }
        }
        player.playWhenReady = playing
    }

    override fun seekBy(deltaMs: Long) {
        if (lifecycle.phase != FeedLifecyclePhase.ACTIVE) return
        val player = parts?.player ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, duration)
        player.seekTo(target)
        _state.update { it.copy(positionMs = target, ended = false) }
    }

    override fun park(): Long {
        lifecycle.park {
            val player = parts?.player ?: return@park
            savedPositionMs = player.currentPosition.coerceAtLeast(0L)
            stopTicker()
            player.playWhenReady = false
            // stop() frees the codec; the playlist and the manager's preloaded sources stay.
            player.stop()
            _state.update { it.copy(isPlaying = false, positionMs = savedPositionMs) }
        }
        return savedPositionMs
    }

    override fun release() {
        lifecycle.release {
            stopTicker()
            parts?.player?.release()
            sources?.release()
            parts = null
            sources = null
            _player.value = null
        }
        lastWindow = null
        savedPositionMs = 0L
        shownKey = null
        _state.value = FeedPlaybackState()
    }

    private fun build() {
        val built = FeedPlayerFactory.build(context, deviceLimits.maxVideoHeight, captionsOn)
        built.player.addListener(PlayerEvents())
        parts = built
        sources = FeedPreloadSources(built)
        shownKey = null
        _player.value = built.player
    }

    private fun applySettings() {
        val player = parts?.player ?: return
        player.volume = if (soundOn) 1f else 0f
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captionsOn)
            .build()
        if (!captionsOn) _state.update { it.copy(captionText = null) }
    }

    /** Syncs the preload window and, for a new current title (or [reload]), switches the player to it. */
    private fun play(window: FeedPlaybackWindow, startPositionMs: Long, reload: Boolean) {
        val player = parts?.player ?: return
        val preloads = sources ?: return
        val key = window.current.key
        val switching = reload || key != shownKey || player.currentMediaItem == null || player.playerError != null
        val show = preloads.prepare(
            window = window,
            startPositionMs = startPositionMs,
            preloadAhead = deviceLimits.preloadAhead,
            preloadBehind = deviceLimits.preloadBehind,
            mediaItemFor = ::mediaItemFor
        )
        if (switching) {
            shownKey = key
            showStartedAtMs = SystemClock.elapsedRealtime()
            shownPreloaded = show.preloaded
            _state.value = FeedPlaybackState(key = key, positionMs = startPositionMs)
            player.setMediaSource(show.source, startPositionMs)
            player.prepare()
            player.playWhenReady = true
        }
        preloads.drop(show.staleKeys)
    }

    private fun mediaItemFor(item: FeedItem) = feedMediaItem(item, captionLoader.subtitleFor(item.trailer.videoUrl))

    private fun publishProgress() {
        val player = parts?.player ?: return
        _state.update {
            it.copy(
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.takeIf { d -> d != C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L
            )
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = mainScope.launch {
            while (isActive) {
                publishProgress()
                delay(PROGRESS_INTERVAL_MS)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private inner class PlayerEvents : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (isPlaying) {
                startTicker()
            } else {
                stopTicker()
                publishProgress()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            publishProgress()
            if (playbackState == Player.STATE_ENDED) _state.update { it.copy(ended = true) }
        }

        override fun onRenderedFirstFrame() {
            if (_state.value.firstFrameShown) return
            val elapsed = SystemClock.elapsedRealtime() - showStartedAtMs
            Log.d(TAG, "show->first frame ${elapsed} ms preloaded=${if (shownPreloaded) "yes" else "no"} key=$shownKey")
            _state.update { it.copy(firstFrameShown = true) }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Playback failed for $shownKey: ${error.errorCodeName}", error)
            _state.update { it.copy(errorKey = shownKey, isPlaying = false) }
        }

        override fun onCues(cueGroup: CueGroup) {
            if (!captionsOn) return
            val text = cueGroup.cues
                .mapNotNull { cue -> cue.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } }
                .joinToString("\n")
                .ifEmpty { null }
            _state.update { it.copy(captionText = text) }
        }
    }

    internal companion object {
        const val TAG = "FeedPlayer"
        const val PROGRESS_INTERVAL_MS = 250L
        const val WARM_AHEAD = 1
    }
}
