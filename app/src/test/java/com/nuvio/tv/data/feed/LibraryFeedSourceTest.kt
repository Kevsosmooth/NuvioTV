package com.nuvio.tv.data.feed

import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFeedSourceTest {
    private fun source(
        library: List<LibraryEntry>,
        progress: List<WatchProgress> = emptyList(),
        finishedIds: Set<String> = emptySet()
    ): LibraryFeedSource {
        val libraryRepository = mockk<LibraryRepository> { every { libraryItems } returns flowOf(library) }
        val progressRepository = mockk<WatchProgressRepository> {
            every { allProgress } returns flowOf(progress)
            every { observeWatchedMovieIds() } returns flowOf(finishedIds)
            every { watchedItems } returns flowOf(emptyList())
        }
        return LibraryFeedSource(libraryRepository, progressRepository)
    }

    @Test
    fun `My List items come newest first with all their aliases`() = runTest {
        val feed = source(
            listOf(
                feedLibraryEntry("old", listedAt = 1L),
                feedLibraryEntry("new", listedAt = 9L, imdbId = "TT9", tmdbId = 42)
            )
        )

        val page = feed.load(FeedSourceRequest(limit = 4))

        assertEquals(listOf("new", "old"), page.map { it.name.removePrefix("Listed ") })
        assertEquals(setOf("new", "tt9", "tmdb:42"), page.first().ids)
        assertTrue(page.all { it.source == FeedSourceKind.MY_LIST })
    }

    @Test
    fun `started, finished and excluded titles are left out`() = runTest {
        val feed = source(
            library = listOf(
                feedLibraryEntry("started", listedAt = 5L),
                feedLibraryEntry("finished", listedAt = 4L, imdbId = "tt4"),
                feedLibraryEntry("queued", listedAt = 3L),
                feedLibraryEntry("fresh", listedAt = 2L)
            ),
            progress = listOf(feedProgress("started", lastWatched = 1L)),
            finishedIds = setOf("tt4")
        )

        val page = feed.load(FeedSourceRequest(limit = 4, excludeIds = setOf("queued")))

        assertEquals(listOf("fresh"), page.map { it.name.removePrefix("Listed ") })
    }

    @Test
    fun `the limit caps the list`() = runTest {
        val feed = source((0 until 10).map { feedLibraryEntry("e$it", listedAt = it.toLong()) })

        assertEquals(4, feed.load(FeedSourceRequest(limit = 4)).size)
        assertEquals(0, feed.load(FeedSourceRequest(limit = 0)).size)
    }
}
