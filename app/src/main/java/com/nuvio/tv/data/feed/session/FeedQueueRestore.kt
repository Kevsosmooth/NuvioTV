package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedSnapshot
import com.nuvio.tv.domain.feed.session.FeedSnapshotStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The saved place of the feed ([FeedSnapshotStore]), shared by every queue of the session: [take]
 * finds a place saved under [FEED_HOLD_MAX_AGE_MS] ago and clears a stale one, [save] writes the
 * queue from its current title on, [replay] resolves a saved queue in saved order.
 *
 * A failing store only costs the saved place: a failed read restores nothing and a failed write
 * keeps the previous snapshot, so the feed itself never fails on it.
 */
internal class FeedQueueRestore(
    private val store: FeedSnapshotStore,
    private val now: () -> Long
) {
    private val writes = Mutex()

    suspend fun take(): FeedSnapshot? {
        val saved = guarded { store.read() } ?: return null
        if (saved.candidates.isNotEmpty() && feedHoldAlive(saved.savedAtMs, now())) return saved
        clear()
        return null
    }

    /**
     * Saves the titles [queued] returns (current first, at most [MAX_SAVED]) at [positionMs] into
     * the current trailer. Saves run in call order, so the last place asked for is the one kept.
     */
    suspend fun save(positionMs: Long, queued: suspend () -> List<FeedCandidate>) {
        writes.withLock {
            val candidates = queued().take(MAX_SAVED)
            if (candidates.isNotEmpty()) guarded { store.write(FeedSnapshot(candidates, positionMs, now())) }
        }
    }

    suspend fun clear() {
        guarded { store.clear() }
    }

    /**
     * Awaits [lookups] (one per candidate of [saved], in saved order) and hands each candidate and
     * its item (null when it did not resolve) to [accept], with the saved position for the saved
     * current title only.
     */
    suspend fun replay(
        saved: FeedSnapshot,
        lookups: List<Deferred<FeedItem?>>,
        accept: suspend (FeedCandidate, FeedItem?, Long?) -> Unit
    ) {
        saved.candidates.zip(lookups).forEachIndexed { position, (candidate, lookup) ->
            accept(candidate, awaitItem(lookup), saved.positionMs.takeIf { position == 0 })
        }
    }

    private suspend fun awaitItem(lookup: Deferred<FeedItem?>): FeedItem? = try {
        lookup.await()
    } catch (cancelled: CancellationException) {
        // The lookup itself was cancelled, not this restore: count the title as unresolved.
        currentCoroutineContext().ensureActive()
        null
    }

    private suspend fun <T> guarded(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        /** The current title plus up to seven ahead. */
        const val MAX_SAVED = 8
    }
}
