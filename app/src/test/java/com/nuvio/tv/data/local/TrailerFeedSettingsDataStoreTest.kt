package com.nuvio.tv.data.local

import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.core.profile.ProfileManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class TrailerFeedSettingsDataStoreTest {

    private val stores = HashMap<Int, TestPreferencesStore>()
    private val activeProfile = MutableStateFlow(1)
    private val factory = mockk<ProfileDataStoreFactory>().also { mock ->
        every { mock.get(any(), any()) } answers { stores.getOrPut(firstArg()) { TestPreferencesStore() } }
    }
    private val profileManager = mockk<ProfileManager>().also {
        every { it.activeProfileId } returns activeProfile
    }
    private val dataStore = TrailerFeedSettingsDataStore(factory, profileManager)

    private suspend fun current() = dataStore.settings.first()

    @Test
    fun `fresh store reads the defaults`() = runBlocking {
        assertEquals(
            TrailerFeedSettings(autoAdvance = true, startWithSound = true, captions = false, upNextChip = false),
            current()
        )
        assertEquals(TrailerFeedSettings(), current())
    }

    @Test
    fun `auto advance round trips`() = runBlocking {
        dataStore.setAutoAdvance(false)
        assertEquals(TrailerFeedSettings(autoAdvance = false), current())
        dataStore.setAutoAdvance(true)
        assertEquals(TrailerFeedSettings(), current())
    }

    @Test
    fun `start with sound round trips`() = runBlocking {
        dataStore.setStartWithSound(false)
        assertEquals(TrailerFeedSettings(startWithSound = false), current())
        dataStore.setStartWithSound(true)
        assertEquals(TrailerFeedSettings(), current())
    }

    @Test
    fun `captions round trips`() = runBlocking {
        dataStore.setCaptions(true)
        assertEquals(TrailerFeedSettings(captions = true), current())
        dataStore.setCaptions(false)
        assertEquals(TrailerFeedSettings(), current())
    }

    @Test
    fun `up next chip round trips`() = runBlocking {
        dataStore.setUpNextChip(true)
        assertEquals(TrailerFeedSettings(upNextChip = true), current())
        dataStore.setUpNextChip(false)
        assertEquals(TrailerFeedSettings(), current())
    }

    @Test
    fun `setters do not disturb each other`() = runBlocking {
        dataStore.setAutoAdvance(false)
        dataStore.setStartWithSound(false)
        dataStore.setCaptions(true)
        dataStore.setUpNextChip(true)

        assertEquals(
            TrailerFeedSettings(autoAdvance = false, startWithSound = false, captions = true, upNextChip = true),
            current()
        )
    }

    @Test
    fun `uses the trailer_feed_settings store`() = runBlocking {
        dataStore.setCaptions(true)
        verify { factory.get(1, "trailer_feed_settings") }
    }

    @Test
    fun `profiles are isolated`() = runBlocking {
        dataStore.setCaptions(true)
        activeProfile.value = 2
        assertEquals(TrailerFeedSettings(), current())

        dataStore.setAutoAdvance(false)
        activeProfile.value = 1
        assertEquals(TrailerFeedSettings(captions = true), current())
    }
}
