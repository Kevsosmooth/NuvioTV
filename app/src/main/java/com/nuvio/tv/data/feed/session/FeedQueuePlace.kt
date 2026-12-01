package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.session.FeedQueueState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * The place of one [FeedSessionQueue]: whether the screen uses it, which trailer it last reported
 * shown, and saving it through [restore]. Only a queue in use ([activate] until [release]) reports
 * shown trailers ([onShown]) and saves on its own, so a warm or held queue never renews the saved
 * place's age. [queued] lists the queue from its current title on, read when the write runs.
 */
internal class FeedQueuePlace(
    private val restore: FeedQueueRestore,
    private val scope: CoroutineScope,
    private val onShown: (FeedCandidate) -> Unit,
    private val queued: suspend () -> List<FeedCandidate>
) {
    private val shownKey = AtomicReference<String?>(null)

    @Volatile
    private var inUse = false

    /** The screen uses the queue from now on; its current title in [state] counts as shown. */
    fun activate(state: FeedQueueState) {
        inUse = true
        onCurrent(state)
    }

    /** The screen left the queue. */
    fun release() {
        inUse = false
    }

    /**
     * The current title of [state] may have changed. In use, a newly current title is reported
     * shown and the place is saved, at the resume position when it is the resume point.
     */
    fun onCurrent(state: FeedQueueState) {
        val current = state.items.getOrNull(state.index) ?: return
        if (!inUse || shownKey.getAndSet(current.key) == current.key) return
        onShown(current.candidate)
        save(state.resume?.takeIf { it.key == current.key }?.positionMs ?: 0L)
    }

    /** Saves the place at [positionMs] into the current trailer, in call order. */
    fun save(positionMs: Long) {
        scope.launch { restore.save(positionMs, queued) }
    }
}
