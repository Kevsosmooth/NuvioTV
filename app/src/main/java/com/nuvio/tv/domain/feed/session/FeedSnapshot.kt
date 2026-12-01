package com.nuvio.tv.domain.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate

/**
 * A saved feed place that survives process death: the queue from the current title on
 * ([candidates], current first), [positionMs] into the current trailer, saved at [savedAtMs]
 * (epoch ms). Candidates, not resolved items, because trailer URLs expire.
 */
data class FeedSnapshot(
    val candidates: List<FeedCandidate>,
    val positionMs: Long,
    val savedAtMs: Long
)

/** The active profile's saved feed place. */
interface FeedSnapshotStore {
    suspend fun read(): FeedSnapshot?

    suspend fun write(snapshot: FeedSnapshot)

    suspend fun clear()
}
