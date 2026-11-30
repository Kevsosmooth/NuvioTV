package com.nuvio.tv.domain.feed.source

import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.MetaTrailer
import com.nuvio.tv.domain.model.PosterShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedCandidateMapperTest {
    private fun preview(
        id: String = "tt0111161",
        genres: List<String> = listOf("Drama", "Crime"),
        releaseInfo: String? = "1994",
        released: String? = null,
        imdbId: String? = null,
        trailerYtIds: List<String> = emptyList(),
        trailers: List<MetaTrailer> = emptyList(),
        type: ContentType = ContentType.MOVIE
    ) = MetaPreview(
        id = id,
        type = type,
        name = "The Shawshank Redemption",
        poster = null,
        posterShape = PosterShape.POSTER,
        background = null,
        logo = null,
        description = null,
        releaseInfo = releaseInfo,
        imdbRating = 9.3f,
        genres = genres,
        released = released,
        imdbId = imdbId,
        trailers = trailers,
        trailerYtIds = trailerYtIds
    )

    @Test
    fun `facts ride along - vote count, trimmed directors and no cast from a preview`() {
        val candidate = FeedCandidateMapper.fromMetaPreview(
            preview().copy(voteCount = 4200, director = listOf(" Frank Darabont ", " ")),
            FeedSourceKind.ADDON_CATALOG,
            sourceRank = 0,
            sourceSize = 1
        )

        assertEquals(4200, candidate.voteCount)
        assertEquals(listOf("Frank Darabont"), candidate.directors)
        assertTrue(candidate.cast.isEmpty())
        assertNull("no franchise key until the scorer lane ships one", candidate.franchise)
        assertNull(candidate.followUpOf)
    }

    @Test
    fun `a preview without facts leaves them unknown`() {
        val candidate = FeedCandidateMapper.fromMetaPreview(preview(), FeedSourceKind.ADDON_CATALOG, 0, 1)

        assertNull(candidate.voteCount)
        assertTrue(candidate.directors.isEmpty())
    }

    private fun seed(genres: List<String>) = FeedSeed(
        meta = Meta(
            id = "tt0113277",
            type = ContentType.MOVIE,
            name = "Heat",
            poster = null,
            posterShape = PosterShape.POSTER,
            background = null,
            logo = null,
            description = null,
            releaseInfo = "1995",
            imdbRating = 8.3f,
            genres = genres,
            runtime = null,
            director = emptyList(),
            cast = emptyList(),
            videos = emptyList(),
            country = null,
            awards = null,
            language = null,
            links = emptyList()
        ),
        strength = 0.8,
        lastWatchedMs = 1L
    )

    @Test
    fun `catalog preview maps ids, type, normalised genres, year and rating`() {
        val candidate = FeedCandidateMapper.fromMetaPreview(
            preview(id = "tmdb:278", imdbId = "TT0111161", genres = listOf("Drama", "Sci-Fi & Fantasy")),
            FeedSourceKind.ADDON_CATALOG,
            sourceRank = 3,
            sourceSize = 20
        )

        assertEquals(setOf("tmdb:278", "tt0111161"), candidate.ids)
        assertEquals("movie", candidate.type)
        assertEquals(listOf("drama", "sci fi", "fantasy"), candidate.genres)
        assertEquals(1994, candidate.year)
        assertEquals(9.3f, candidate.rating)
        assertEquals(FeedSourceKind.ADDON_CATALOG, candidate.source)
        assertEquals(3, candidate.sourceRank)
        assertEquals(20, candidate.sourceSize)
        assertNull(candidate.seedName)
        assertEquals(0.0, candidate.seedStrength, 0.0)
        assertFalse(candidate.genresInherited)
    }

    @Test
    fun `year comes from a range or the released date`() {
        val series = preview(releaseInfo = "2019-2022", type = ContentType.SERIES)
        val dated = preview(releaseInfo = null, released = "2008-07-18T00:00:00.000Z")

        assertEquals(2019, FeedCandidateMapper.fromMetaPreview(series, FeedSourceKind.ADDON_CATALOG, 0, 1).year)
        assertEquals("series", FeedCandidateMapper.fromMetaPreview(series, FeedSourceKind.ADDON_CATALOG, 0, 1).type)
        assertEquals(2008, FeedCandidateMapper.fromMetaPreview(dated, FeedSourceKind.ADDON_CATALOG, 0, 1).year)
        assertNull(FeedCandidateMapper.fromMetaPreview(preview(releaseInfo = null), FeedSourceKind.ADDON_CATALOG, 0, 1).year)
    }

    @Test
    fun `trailer ids come from yt ids or trailer entries`() {
        fun hasTrailer(item: MetaPreview) =
            FeedCandidateMapper.fromMetaPreview(item, FeedSourceKind.ADDON_CATALOG, 0, 1).hasTrailerIds

        assertTrue(hasTrailer(preview(trailerYtIds = listOf("abc"))))
        assertTrue(hasTrailer(preview(trailers = listOf(MetaTrailer(ytId = "abc")))))
        assertFalse(hasTrailer(preview(trailers = listOf(MetaTrailer(ytId = " ")))))
        assertFalse(hasTrailer(preview()))
    }

    @Test
    fun `related item without genres inherits the seed's genres and names the seed`() {
        val candidate = FeedCandidateMapper.fromMetaPreview(
            preview(id = "tmdb:1", genres = emptyList()),
            FeedSourceKind.RELATED_TMDB,
            sourceRank = 0,
            sourceSize = 10,
            seed = seed(listOf("Crime", "Thriller"))
        )

        assertEquals(listOf("crime", "thriller"), candidate.genres)
        assertTrue(candidate.genresInherited)
        assertEquals("Heat", candidate.seedName)
        assertEquals(0.8, candidate.seedStrength, 0.0)
    }

    @Test
    fun `seed without meta genres falls back to the cached seed genres`() {
        val candidate = FeedCandidateMapper.fromMetaPreview(
            preview(id = "tmdb:1", genres = emptyList()),
            FeedSourceKind.RELATED_SIMKL,
            sourceRank = 0,
            sourceSize = 10,
            seed = seed(emptyList()),
            cachedSeedGenres = mapOf("tt0113277" to listOf("crime"))
        )

        assertEquals(listOf("crime"), candidate.genres)
        assertTrue(candidate.genresInherited)
    }

    @Test
    fun `related item with its own genres keeps them`() {
        val candidate = FeedCandidateMapper.fromMetaPreview(
            preview(genres = listOf("Comedy")),
            FeedSourceKind.RELATED_TRAKT,
            sourceRank = 0,
            sourceSize = 10,
            seed = seed(listOf("Crime"))
        )

        assertEquals(listOf("comedy"), candidate.genres)
        assertFalse(candidate.genresInherited)
    }

    @Test
    fun `seed converts to a prior seed with normalised genres`() {
        val prior = seed(listOf("Science Fiction")).toPriorSeed()

        assertEquals(listOf("sci fi"), prior.genres)
        assertEquals(0.8, prior.strength, 0.0)
        assertEquals(1L, prior.lastActivityMs)
    }
}
