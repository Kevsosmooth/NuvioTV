package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.nuvio.tv.core.profile.ProfileManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-profile trailer feed playback options. Deliberately NOT listed in the profile settings sync.
 * Do not add [FEATURE] to `syncedFeatures`.
 */
@Singleton
class TrailerFeedSettingsDataStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    companion object {
        internal const val FEATURE = "trailer_feed_settings"
    }

    private val autoAdvanceKey = booleanPreferencesKey("feed_auto_advance")
    private val startWithSoundKey = booleanPreferencesKey("feed_start_with_sound")
    private val captionsKey = booleanPreferencesKey("feed_captions")
    private val upNextChipKey = booleanPreferencesKey("feed_up_next_chip")

    private fun store(profileId: Int = profileManager.activeProfileId.value) =
        factory.get(profileId, FEATURE)

    @OptIn(ExperimentalCoroutinesApi::class)
    val settings: Flow<TrailerFeedSettings> = profileManager.activeProfileId.flatMapLatest { pid ->
        factory.get(pid, FEATURE).data.map { prefs ->
            TrailerFeedSettings(
                autoAdvance = prefs[autoAdvanceKey] ?: true,
                startWithSound = prefs[startWithSoundKey] ?: true,
                captions = prefs[captionsKey] ?: false,
                upNextChip = prefs[upNextChipKey] ?: false
            )
        }
    }

    suspend fun setAutoAdvance(enabled: Boolean) {
        store().edit { it[autoAdvanceKey] = enabled }
    }

    suspend fun setStartWithSound(enabled: Boolean) {
        store().edit { it[startWithSoundKey] = enabled }
    }

    suspend fun setCaptions(enabled: Boolean) {
        store().edit { it[captionsKey] = enabled }
    }

    suspend fun setUpNextChip(enabled: Boolean) {
        store().edit { it[upNextChipKey] = enabled }
    }
}

data class TrailerFeedSettings(
    val autoAdvance: Boolean = true,
    val startWithSound: Boolean = true,
    val captions: Boolean = false,
    val upNextChip: Boolean = false
)
