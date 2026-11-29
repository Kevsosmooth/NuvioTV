package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.feed.rank.FeedProfile
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailerFeedProfileDataStoreTest {

    private val stores = HashMap<Int, TestPreferencesStore>()
    private val activeProfile = MutableStateFlow(1)
    private val factory = mockk<ProfileDataStoreFactory>().also { mock ->
        every { mock.get(any(), any()) } answers { stores.getOrPut(firstArg()) { TestPreferencesStore() } }
    }
    private val profileManager = mockk<ProfileManager>().also {
        every { it.activeProfileId } returns activeProfile
    }
    private val dataStore = TrailerFeedProfileDataStore(factory, profileManager)

    @Test
    fun `fresh store reads an empty profile`() = runBlocking {
        assertEquals(FeedProfile(), dataStore.read())
        assertEquals(FeedProfile(), dataStore.profile.first())
    }

    @Test
    fun `update persists and observe returns the new profile`() = runBlocking {
        dataStore.update { it.copy(eventCount = 3, hiddenIds = it.hiddenIds + "tt1") }
        dataStore.update { it.copy(eventCount = it.eventCount + 1) }

        val expected = FeedProfile(eventCount = 4, hiddenIds = setOf("tt1"))
        assertEquals(expected, dataStore.read())
        assertEquals(expected, dataStore.profile.first())
    }

    @Test
    fun `uses the trailer_feed_profile store`() = runBlocking {
        dataStore.update { it.copy(eventCount = 1) }
        verify { factory.get(1, "trailer_feed_profile") }
    }

    @Test
    fun `update applies the caps`() = runBlocking {
        val seen = (0 until FeedProfileCodec.MAX_SEEN + 10).associate { "id$it" to it.toLong() }
        dataStore.update { it.copy(seenAtMs = seen) }
        assertEquals(FeedProfileCodec.MAX_SEEN, dataStore.read().seenAtMs.size)
    }

    @Test
    fun `corrupt stored value reads as empty and update recovers`() = runBlocking {
        val store = TestPreferencesStore()
        stores[1] = store
        store.edit { it[stringPreferencesKey("feed_profile_json")] = "{broken" }

        assertEquals(FeedProfile(), dataStore.read())
        dataStore.update { it.copy(eventCount = 9) }
        assertEquals(FeedProfile(eventCount = 9), dataStore.read())
    }

    @Test
    fun `reset clears profile 1`() = runBlocking {
        dataStore.update { it.copy(eventCount = 5) }
        dataStore.reset()

        assertEquals(FeedProfile(), dataStore.read())
        assertTrue(stores.getValue(1).value.asMap().isEmpty())
    }

    @Test
    fun `reset clears a non default profile`() = runBlocking {
        activeProfile.value = 3
        dataStore.update { it.copy(eventCount = 5) }
        dataStore.reset()

        assertEquals(FeedProfile(), dataStore.read())
        assertTrue(stores.getValue(3).value.asMap().isEmpty())
    }

    @Test
    fun `profiles are isolated and reset only touches the active one`() = runBlocking {
        dataStore.update { it.copy(eventCount = 1, hiddenIds = setOf("a")) }
        activeProfile.value = 2
        assertEquals(FeedProfile(), dataStore.read())
        dataStore.update { it.copy(eventCount = 2, hiddenIds = setOf("b")) }

        assertEquals(FeedProfile(eventCount = 2, hiddenIds = setOf("b")), dataStore.read())
        dataStore.reset()
        assertEquals(FeedProfile(), dataStore.read())

        activeProfile.value = 1
        assertEquals(FeedProfile(eventCount = 1, hiddenIds = setOf("a")), dataStore.read())
    }

    @Test
    fun `observe follows the active profile`() = runBlocking {
        dataStore.update { it.copy(eventCount = 1) }
        activeProfile.value = 2
        dataStore.update { it.copy(eventCount = 2) }

        assertEquals(2, dataStore.profile.first().eventCount)
        activeProfile.value = 1
        assertEquals(1, dataStore.profile.first().eventCount)
    }
}
