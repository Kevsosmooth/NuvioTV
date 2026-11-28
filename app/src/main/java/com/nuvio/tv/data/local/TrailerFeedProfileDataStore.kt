package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.feed.rank.FeedProfile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-profile on-device taste profile for the trailer feed.
 *
 * Privacy: this feature is deliberately NOT listed in the profile settings sync, so the taste
 * profile never leaves the device. Do not add [FEATURE] to `syncedFeatures`.
 */
@Singleton
class TrailerFeedProfileDataStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    companion object {
        internal const val FEATURE = "trailer_feed_profile"
    }

    private val profileKey = stringPreferencesKey("feed_profile_json")

    private fun store(profileId: Int = profileManager.activeProfileId.value) =
        factory.get(profileId, FEATURE)

    /** The active profile's taste profile; re-emits when the active profile or its data changes. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val profile: Flow<FeedProfile> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data
            .map { prefs -> FeedProfileCodec.decode(prefs[profileKey]) }
            .distinctUntilChanged()
    }

    suspend fun read(): FeedProfile = profile.first()

    /** Applies [transform] to the active profile's stored taste profile atomically. */
    suspend fun update(transform: (FeedProfile) -> FeedProfile) {
        store().edit { prefs ->
            val updated = transform(FeedProfileCodec.decode(prefs[profileKey]))
            prefs[profileKey] = FeedProfileCodec.encode(updated)
        }
    }

    /**
     * Wipes the active profile's taste profile. Explicit clear, because
     * [ProfileDataStoreFactory.clearProfile] skips profile 1.
     */
    suspend fun reset() {
        store().edit { it.clear() }
    }
}
