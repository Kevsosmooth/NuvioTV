package com.nuvio.tv.ui.screens.trailerfeed

import androidx.media3.common.Player
import com.nuvio.tv.core.player.feed.FeedPlayback
import com.nuvio.tv.core.player.feed.FeedPlaybackState
import com.nuvio.tv.core.player.feed.FeedPlaybackWindow
import com.nuvio.tv.data.feed.session.feedTestItem
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.session.FeedDeviceLimits
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedPhase
import com.nuvio.tv.domain.feed.session.FeedQueueState
import com.nuvio.tv.domain.feed.session.FeedResumePoint
import com.nuvio.tv.domain.feed.session.FeedSession
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Feed items `tt0`..`tt<count-1>`. */
fun feedItems(count: Int): List<FeedItem> = (0 until count).map { feedTestItem(feedCandidate("tt$it")) }

/** A queue the test drives by hand; moves follow the queue unless [forcedNext] is set. */
class FakeFeedSession : FeedSession {
    val queue = MutableStateFlow(FeedQueueState())
    override val state: StateFlow<FeedQueueState> = queue

    var opens = 0
        private set
    var closes = 0
        private set
    var prewarms = 0
        private set
    var forcedNext: FeedMoveResult? = null
    val samples = mutableListOf<FeedWatchSample>()
    val actions = mutableListOf<FeedActionKind>()
    val errors = mutableListOf<String>()
    val holds = mutableListOf<Long>()
    val checkpoints = mutableListOf<Long>()

    fun load(items: List<FeedItem>, index: Int = 0, resume: FeedResumePoint? = null) {
        queue.value = FeedQueueState(phase = FeedPhase.READY, items = items, index = index, resume = resume)
    }

    override fun open(scope: CoroutineScope) {
        opens++
    }

    override fun close() {
        closes++
        queue.value = FeedQueueState()
    }

    override fun hold(positionMs: Long) {
        holds += positionMs
    }

    override fun checkpoint(positionMs: Long) {
        checkpoints += positionMs
    }

    override fun prewarm() {
        prewarms++
    }

    override fun next(sample: FeedWatchSample): FeedMoveResult {
        samples += sample
        forcedNext?.let { return it }
        val current = queue.value
        if (current.index + 1 >= current.items.size) return FeedMoveResult.AT_LAST
        queue.value = current.copy(index = current.index + 1)
        return FeedMoveResult.MOVED
    }

    override fun previous(sample: FeedWatchSample): FeedMoveResult {
        samples += sample
        val current = queue.value
        if (current.index == 0) return FeedMoveResult.AT_FIRST
        queue.value = current.copy(index = current.index - 1)
        return FeedMoveResult.MOVED
    }

    override fun onAction(kind: FeedActionKind, sample: FeedWatchSample) {
        actions += kind
        samples += sample
    }

    override fun onPlaybackError(key: String) {
        errors += key
    }
}

/** Records every call; [show] of a new title resets the state to that title like the real holder. */
class FakeFeedPlayback : FeedPlayback {
    val playback = MutableStateFlow(FeedPlaybackState())
    override val state: StateFlow<FeedPlaybackState> = playback
    override val player: StateFlow<Player?> = MutableStateFlow(null)

    val activations = mutableListOf<Pair<Boolean, Boolean>>()
    val shows = mutableListOf<Pair<FeedPlaybackWindow, Long>>()
    val playing = mutableListOf<Boolean>()
    val seeks = mutableListOf<Long>()
    val calls = mutableListOf<String>()
    var parks = 0
        private set
    var releases = 0
        private set

    override fun activate(soundOn: Boolean, captionsOn: Boolean) {
        activations += soundOn to captionsOn
        calls += "activate"
    }

    override fun warm(window: FeedPlaybackWindow, captionsOn: Boolean) {
        calls += "warm:${window.current.key}"
    }

    override fun discardWarm() {
        calls += "discardWarm"
    }

    override fun show(window: FeedPlaybackWindow, startPositionMs: Long) {
        shows += window to startPositionMs
        calls += "show:${window.current.key}"
        if (playback.value.key != window.current.key) {
            playback.value = FeedPlaybackState(key = window.current.key, positionMs = startPositionMs)
        }
    }

    override fun setPlaying(playing: Boolean) {
        this.playing += playing
        if (playing) playback.value = playback.value.copy(ended = false)
    }

    override fun seekBy(deltaMs: Long) {
        seeks += deltaMs
    }

    override fun park(): Long {
        parks++
        calls += "park"
        return playback.value.positionMs
    }

    override fun release() {
        releases++
        calls += "release"
        playback.value = FeedPlaybackState()
    }

    /** The player reports progress on the current title. */
    fun progress(positionMs: Long, durationMs: Long) {
        playback.value = playback.value.copy(positionMs = positionMs, durationMs = durationMs)
    }
}

class FakeFeedDeviceLimits(
    override val preloadAhead: Int = 2,
    override val preloadBehind: Int = 1
) : FeedDeviceLimits {
    override val maxVideoHeight: Int = 1080
}
