package com.nuvio.tv.data.local

import com.nuvio.tv.domain.feed.session.FeedSnapshot
import com.nuvio.tv.domain.feed.session.FeedSnapshotStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-profile saved feed place for the trailer feed. Keeps nothing for now: [read] finds no
 * snapshot and [write] / [clear] do nothing.
 *
 * Privacy: like the taste profile, this store stays out of the profile settings sync.
 */
@Singleton
class TrailerFeedSnapshotDataStore @Inject constructor() : FeedSnapshotStore {
    override suspend fun read(): FeedSnapshot? = null

    override suspend fun write(snapshot: FeedSnapshot) = Unit

    override suspend fun clear() = Unit
}
