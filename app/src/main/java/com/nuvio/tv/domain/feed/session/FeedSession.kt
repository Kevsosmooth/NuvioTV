package com.nuvio.tv.domain.feed.session

import com.nuvio.tv.domain.feed.rank.FeedActionKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

enum class FeedPhase { LOADING, READY, EMPTY }

enum class FeedMoveResult { MOVED, AT_FIRST, AT_LAST, WAITING }

/** How much of the current trailer the viewer watched when they left it. */
data class FeedWatchSample(
    val watchedMs: Long,
    val durationMs: Long
)

data class FeedQueueState(
    val phase: FeedPhase = FeedPhase.LOADING,
    val items: List<FeedItem> = emptyList(),
    val index: Int = 0
)

/** The ranked, resolved queue behind the trailer feed screen. */
interface FeedSession {
    val state: StateFlow<FeedQueueState>

    fun open(scope: CoroutineScope)

    fun close()

    /** Opens a session in the background for the next [open] to adopt; no-op while one is in use. */
    fun prewarm()

    fun next(sample: FeedWatchSample): FeedMoveResult

    fun previous(sample: FeedWatchSample): FeedMoveResult

    fun onAction(kind: FeedActionKind, sample: FeedWatchSample)

    fun onPlaybackError(key: String)
}
