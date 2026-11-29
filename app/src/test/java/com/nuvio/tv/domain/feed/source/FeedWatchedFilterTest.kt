package com.nuvio.tv.domain.feed.source

import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.rank.FeedWatchState
import com.nuvio.tv.domain.model.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedWatchedFilterTest {
    private fun progress(contentId: String, contentType: String, position: Long, duration: Long = 100L) = WatchProgress(
        contentId = contentId,
        contentType = contentType,
        name = contentId,
        poster = null,
        backdrop = null,
        logo = null,
        videoId = contentId,
        season = null,
        episode = null,
        episodeTitle = null,
        position = position,
        duration = duration,
        lastWatched = 1L
    )

    private val states = FeedWatchedFilter.watchStates(
        allProgress = listOf(
            progress("tt1", "movie", position = 95),
            progress("TT2", "movie", position = 40),
            progress("tt3", "series", position = 100),
            progress("tt4", "movie", position = 0)
        ),
        finishedIds = setOf("TMDB:5")
    )

    @Test
    fun `progress rows and finished ids become watch states`() {
        assertEquals(
            mapOf(
                "tt1" to FeedWatchState.FINISHED,
                "tt2" to FeedWatchState.IN_PROGRESS,
                "tt3" to FeedWatchState.IN_PROGRESS,
                "tmdb:5" to FeedWatchState.FINISHED
            ),
            states
        )
    }

    @Test
    fun `finished ids win over a started row`() {
        val merged = FeedWatchedFilter.watchStates(listOf(progress("tt2", "movie", position = 40)), setOf("tt2"))

        assertEquals(mapOf("tt2" to FeedWatchState.FINISHED), merged)
    }

    private val candidates = listOf(
        feedCandidate("a", extraIds = setOf("tt1")),
        feedCandidate("b", extraIds = setOf("tt2")),
        feedCandidate("c", extraIds = setOf("tt3")),
        feedCandidate("tmdb:5"),
        feedCandidate("d", extraIds = setOf("tt4"))
    )

    private fun shown(mode: FeedWatchedMode) =
        FeedWatchedFilter.apply(candidates, states, mode).map { it.ids.sorted().first() }

    @Test
    fun `default hides started and finished titles by any alias`() {
        assertEquals(FeedWatchedMode.HIDE_STARTED_OR_FINISHED, FeedWatchedMode.DEFAULT)
        assertEquals(listOf("d"), shown(FeedWatchedMode.DEFAULT))
    }

    @Test
    fun `hide finished keeps started titles`() {
        assertEquals(listOf("b", "c", "d"), shown(FeedWatchedMode.HIDE_FINISHED))
    }

    @Test
    fun `show all keeps everything`() {
        assertEquals(listOf("a", "b", "c", "tmdb:5", "d"), shown(FeedWatchedMode.SHOW_ALL))
    }
}
