package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.feed.feedProgress
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.session.FeedWatchBadge
import com.nuvio.tv.domain.model.ContentType
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedWatchBadgeMapperTest {

    private val movie = feedCandidate("tt100")
    private val show = feedCandidate("tt200", type = "series")
    private val showMeta = feedTestMeta(
        "tt200",
        type = ContentType.SERIES,
        videos = listOf(feedTestEpisode(1, 5), feedTestEpisode(1, 6), feedTestEpisode(2, 1))
    )

    private fun episodeRow(season: Int, episode: Int, position: Long, lastWatched: Long = 10L) =
        feedProgress("tt200", lastWatched = lastWatched, contentType = "series", position = position)
            .copy(season = season, episode = episode)

    @Test
    fun `an untouched title has no badge`() {
        assertEquals(FeedWatchBadge.None, FeedWatchBadgeMapper.badgeFor(movie, feedTestMeta("tt100"), FeedWatchSnapshot()))
    }

    @Test
    fun `a started movie shows its fraction`() {
        val watch = FeedWatchSnapshot(progress = listOf(feedProgress("tt100", lastWatched = 1L, position = 40L)))

        assertEquals(FeedWatchBadge.MovieProgress(0.4f), FeedWatchBadgeMapper.badgeFor(movie, feedTestMeta("tt100"), watch))
    }

    @Test
    fun `a movie in the finished ids or past the threshold is finished`() {
        val byId = FeedWatchSnapshot(finishedIds = setOf("TT100"))
        val byProgress = FeedWatchSnapshot(progress = listOf(feedProgress("tt100", lastWatched = 1L, position = 95L)))

        assertEquals(FeedWatchBadge.Finished, FeedWatchBadgeMapper.badgeFor(movie, feedTestMeta("tt100"), byId))
        assertEquals(FeedWatchBadge.Finished, FeedWatchBadgeMapper.badgeFor(movie, feedTestMeta("tt100"), byProgress))
    }

    @Test
    fun `a finished episode points at the next one`() {
        val watch = FeedWatchSnapshot(
            progress = listOf(episodeRow(1, 4, position = 95L, lastWatched = 5L), episodeRow(1, 5, position = 95L))
        )

        assertEquals(FeedWatchBadge.SeriesEpisode(1, 6, isNext = true), FeedWatchBadgeMapper.badgeFor(show, showMeta, watch))
    }

    @Test
    fun `an unfinished episode is shown as started`() {
        val watch = FeedWatchSnapshot(progress = listOf(episodeRow(1, 5, position = 30L)))

        assertEquals(FeedWatchBadge.SeriesEpisode(1, 5, isNext = false), FeedWatchBadgeMapper.badgeFor(show, showMeta, watch))
    }

    @Test
    fun `the last episode finished makes the show finished`() {
        val watch = FeedWatchSnapshot(progress = listOf(episodeRow(2, 1, position = 95L)))

        assertEquals(FeedWatchBadge.Finished, FeedWatchBadgeMapper.badgeFor(show, showMeta, watch))
    }

    @Test
    fun `progress under the meta id counts for the title`() {
        val meta = feedTestMeta("addon:100", imdbId = "tt100")
        val candidate = feedCandidate("addon:100")
        val watch = FeedWatchSnapshot(progress = listOf(feedProgress("tt100", lastWatched = 1L, position = 40L)))

        assertEquals(FeedWatchBadge.MovieProgress(0.4f), FeedWatchBadgeMapper.badgeFor(candidate, meta, watch))
    }
}
