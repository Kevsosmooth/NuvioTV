package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.session.FeedSnapshot
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailerFeedSnapshotDataStoreTest {

    private val stores = HashMap<Int, TestPreferencesStore>()
    private val activeProfile = MutableStateFlow(1)
    private val factory = mockk<ProfileDataStoreFactory>().also { mock ->
        every { mock.get(any(), any()) } answers { stores.getOrPut(firstArg()) { TestPreferencesStore() } }
    }
    private val profileManager = mockk<ProfileManager>().also {
        every { it.activeProfileId } returns activeProfile
    }
    private val dataStore = TrailerFeedSnapshotDataStore(factory, profileManager)

    private fun snapshot(vararg ids: String, positionMs: Long = 12_000L) = FeedSnapshot(
        candidates = ids.map { feedCandidate(it) },
        positionMs = positionMs,
        savedAtMs = 1_700_000_000_000L
    )

    @Test
    fun `fresh store reads no snapshot`() = runBlocking {
        assertNull(dataStore.read())
    }

    @Test
    fun `write then read returns the snapshot and a later write replaces it`() = runBlocking {
        dataStore.write(snapshot("tt1", "tt2"))
        assertEquals(snapshot("tt1", "tt2"), dataStore.read())

        dataStore.write(snapshot("tt3", positionMs = 0L))
        assertEquals(snapshot("tt3", positionMs = 0L), dataStore.read())
    }

    @Test
    fun `uses the trailer_feed_snapshot store and feed_snapshot_json key`() = runBlocking {
        dataStore.write(snapshot("tt1"))

        verify { factory.get(1, "trailer_feed_snapshot") }
        val raw = stores.getValue(1).value[stringPreferencesKey("feed_snapshot_json")]
        assertEquals(FeedSnapshotCodec.encode(snapshot("tt1")), raw)
    }

    @Test
    fun `clear removes the snapshot`() = runBlocking {
        dataStore.write(snapshot("tt1"))
        dataStore.clear()

        assertNull(dataStore.read())
        assertTrue(stores.getValue(1).value.asMap().isEmpty())
    }

    @Test
    fun `corrupt stored value reads as no snapshot and a write recovers`() = runBlocking {
        val store = TestPreferencesStore()
        stores[1] = store
        store.edit { it[stringPreferencesKey("feed_snapshot_json")] = "{broken" }

        assertNull(dataStore.read())
        dataStore.write(snapshot("tt1"))
        assertEquals(snapshot("tt1"), dataStore.read())
    }

    @Test
    fun `profiles are isolated and clear only touches the active one`() = runBlocking {
        dataStore.write(snapshot("tt1"))
        activeProfile.value = 2
        assertNull(dataStore.read())
        dataStore.write(snapshot("tt2"))
        dataStore.clear()
        assertNull(dataStore.read())

        activeProfile.value = 1
        assertEquals(snapshot("tt1"), dataStore.read())
    }
}
