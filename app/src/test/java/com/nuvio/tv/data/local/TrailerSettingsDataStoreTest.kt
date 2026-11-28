package com.nuvio.tv.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.TestPreferencesStore
import com.nuvio.tv.core.player.TrailerVideoPolicy
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.feed.source.FeedWatchedMode
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class TrailerSettingsDataStoreTest {

    private val store = TestPreferencesStore()
    private val factory = mockk<ProfileDataStoreFactory>().also { mock ->
        every { mock.get(any(), any()) } returns store
    }
    private val profileManager = mockk<ProfileManager>().also {
        every { it.activeProfileId } returns MutableStateFlow(1)
    }
    private lateinit var dataStore: TrailerSettingsDataStore

    @Before
    fun setUp() {
        mockkObject(TrailerVideoPolicy)
        every { TrailerVideoPolicy.default4kTrailers(any()) } returns true
        dataStore = TrailerSettingsDataStore(mockk<Context>(relaxed = true), factory, profileManager)
    }

    @After
    fun tearDown() {
        unmockkObject(TrailerVideoPolicy)
    }

    private suspend fun watchedMode() = dataStore.settings.first().feedWatchedMode

    @Test
    fun `feed watched mode defaults to hide started or finished`() = runBlocking {
        assertEquals(FeedWatchedMode.DEFAULT, watchedMode())
        assertEquals(FeedWatchedMode.HIDE_STARTED_OR_FINISHED, watchedMode())
    }

    @Test
    fun `feed watched mode round trips every value`() = runBlocking {
        FeedWatchedMode.entries.forEach { mode ->
            dataStore.setFeedWatchedMode(mode)
            assertEquals(mode, watchedMode())
        }
    }

    @Test
    fun `unknown stored feed watched mode reads as the default`() = runBlocking {
        store.edit { it[stringPreferencesKey("trailer_feed_watched_mode")] = "NO_SUCH_MODE" }
        assertEquals(FeedWatchedMode.DEFAULT, watchedMode())
    }

    @Test
    fun `setting the feed watched mode leaves other trailer settings alone`() = runBlocking {
        dataStore.setDelaySeconds(12)
        dataStore.setFeedWatchedMode(FeedWatchedMode.SHOW_ALL)

        val settings = dataStore.settings.first()
        assertEquals(12, settings.delaySeconds)
        assertEquals(FeedWatchedMode.SHOW_ALL, settings.feedWatchedMode)
    }
}
