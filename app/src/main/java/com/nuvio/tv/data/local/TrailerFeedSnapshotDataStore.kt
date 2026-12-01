package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.feed.session.FeedSnapshot
import com.nuvio.tv.domain.feed.session.FeedSnapshotStore
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-profile saved feed place for the trailer feed, so the feed can resume after process death.
 * Every call works on the active profile's store; an unreadable value reads as no snapshot.
 *
 * Privacy: like the taste profile, this feature is deliberately NOT listed in the profile settings
 * sync. Do not add [FEATURE] to `syncedFeatures`.
 */
@Singleton
class TrailerFeedSnapshotDataStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) : FeedSnapshotStore {
    companion object {
        internal const val FEATURE = "trailer_feed_snapshot"
    }

    private val snapshotKey = stringPreferencesKey("feed_snapshot_json")

    private fun store() = factory.get(profileManager.activeProfileId.value, FEATURE)

    override suspend fun read(): FeedSnapshot? =
        FeedSnapshotCodec.decode(store().data.first()[snapshotKey])

    override suspend fun write(snapshot: FeedSnapshot) {
        store().edit { it[snapshotKey] = FeedSnapshotCodec.encode(snapshot) }
    }

    override suspend fun clear() {
        store().edit { it.remove(snapshotKey) }
    }
}
