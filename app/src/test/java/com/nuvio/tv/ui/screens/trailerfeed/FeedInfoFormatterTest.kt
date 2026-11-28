package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.Video
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedInfoFormatterTest {

    @Test
    fun `year comes from release info, then the release date`() {
        assertEquals(2024, FeedInfoFormatter.year("2024", null))
        assertEquals(2019, FeedInfoFormatter.year("2019–2023", null))
        assertEquals(2021, FeedInfoFormatter.year(null, "2021-03-05T00:00:00.000Z"))
        assertNull(FeedInfoFormatter.year("TBA", ""))
    }

    @Test
    fun `runtime parses minutes, hour forms and clock forms`() {
        assertEquals(142, FeedInfoFormatter.runtimeMinutes("142"))
        assertEquals(142, FeedInfoFormatter.runtimeMinutes("142 min"))
        assertEquals(142, FeedInfoFormatter.runtimeMinutes("2h 22m"))
        assertEquals(120, FeedInfoFormatter.runtimeMinutes("2h"))
        assertEquals(95, FeedInfoFormatter.runtimeMinutes("1:35"))
    }

    @Test
    fun `unknown or zero runtime is left out`() {
        assertNull(FeedInfoFormatter.runtimeMinutes(null))
        assertNull(FeedInfoFormatter.runtimeMinutes(" "))
        assertNull(FeedInfoFormatter.runtimeMinutes("0"))
        assertNull(FeedInfoFormatter.runtimeMinutes("n/a"))
    }

    @Test
    fun `runtime label matches the detail hero form`() {
        assertEquals("48m", FeedInfoFormatter.runtimeLabel(48))
        assertEquals("2h", FeedInfoFormatter.runtimeLabel(120))
        assertEquals("2h 22m", FeedInfoFormatter.runtimeLabel(142))
    }

    @Test
    fun `season count skips specials and repeats`() {
        val videos = listOf(video(0, 1), video(1, 1), video(1, 2), video(2, 1), video(null, null))
        assertEquals(2, FeedInfoFormatter.seasonCount(videos))
    }

    @Test
    fun `movie facts show runtime and no seasons`() {
        val facts = FeedInfoFormatter.facts(
            meta(ContentType.MOVIE, releaseInfo = "2023", runtime = "101 min", rating = 7.84f),
            fallbackYear = 1999,
            locale = Locale.US
        )
        assertEquals(FeedInfoFacts(FeedTypeLabel.MOVIE, 2023, "1h 41m", null, "7.8"), facts)
    }

    @Test
    fun `series facts show seasons and no runtime, year falls back to the candidate`() {
        val facts = FeedInfoFormatter.facts(
            meta(ContentType.SERIES, runtime = "45", videos = listOf(video(1, 1), video(2, 1), video(3, 1))),
            fallbackYear = 2022,
            locale = Locale.US
        )
        assertEquals(FeedInfoFacts(FeedTypeLabel.SERIES, 2022, null, 3, null), facts)
    }

    @Test
    fun `an add-on anime type counts as a series`() {
        val facts = FeedInfoFormatter.facts(meta(ContentType.UNKNOWN, rawType = "anime"), null, Locale.US)
        assertEquals(FeedTypeLabel.SERIES, facts.type)
        assertNull(facts.seasons)
    }

    @Test
    fun `rating is one decimal and hidden when missing or zero`() {
        assertEquals("8.0", FeedInfoFormatter.ratingLabel(8f, Locale.US))
        assertEquals("6,5", FeedInfoFormatter.ratingLabel(6.5f, Locale.GERMANY))
        assertNull(FeedInfoFormatter.ratingLabel(0f, Locale.US))
        assertNull(FeedInfoFormatter.ratingLabel(null, Locale.US))
    }

    @Test
    fun `percent watched stays between 1 and 99`() {
        assertEquals(45, FeedInfoFormatter.percentWatched(0.45f))
        assertEquals(1, FeedInfoFormatter.percentWatched(0.001f))
        assertEquals(99, FeedInfoFormatter.percentWatched(0.999f))
    }

    @Test
    fun `progress fraction is clamped and safe with no duration`() {
        assertEquals(0.25f, FeedInfoFormatter.progressFraction(30_000, 120_000), 0.0001f)
        assertEquals(0f, FeedInfoFormatter.progressFraction(5_000, 0), 0f)
        assertEquals(1f, FeedInfoFormatter.progressFraction(130_000, 120_000), 0f)
    }

    @Test
    fun `skip label carries direction and a positive amount`() {
        assertEquals(FeedSkipLabel(forward = true, seconds = 10), FeedInfoFormatter.skipLabel(10))
        assertEquals(FeedSkipLabel(forward = false, seconds = 20), FeedInfoFormatter.skipLabel(-20))
        assertNull(FeedInfoFormatter.skipLabel(0))
        assertNull(FeedInfoFormatter.skipLabel(null))
    }

    @Test
    fun `genres are trimmed, deduped and capped`() {
        assertEquals(
            listOf("Drama", "Crime", "Thriller"),
            FeedInfoFormatter.genres(listOf(" Drama", "Crime", "", "Drama", "Thriller", "Mystery"))
        )
    }

    private fun meta(
        type: ContentType,
        rawType: String = type.toApiString(),
        releaseInfo: String? = null,
        runtime: String? = null,
        rating: Float? = null,
        videos: List<Video> = emptyList()
    ) = Meta(
        id = "tt0000001",
        type = type,
        rawType = rawType,
        name = "Sample",
        poster = null,
        posterShape = PosterShape.LANDSCAPE,
        background = null,
        logo = null,
        description = null,
        releaseInfo = releaseInfo,
        imdbRating = rating,
        genres = emptyList(),
        runtime = runtime,
        director = emptyList(),
        cast = emptyList(),
        videos = videos,
        country = null,
        awards = null,
        language = null,
        links = emptyList()
    )

    private fun video(season: Int?, episode: Int?) = Video(
        id = "tt0000001:$season:$episode",
        title = "Episode",
        released = null,
        thumbnail = null,
        season = season,
        episode = episode,
        overview = null
    )
}
