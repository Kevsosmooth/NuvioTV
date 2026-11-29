package com.nuvio.tv.domain.feed.rank

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedGenreNormalizerTest {
    @Test
    fun `tmdb combined genre splits into its parts`() {
        assertEquals(listOf("sci fi", "fantasy"), FeedGenreNormalizer.normalize(listOf("Sci-Fi & Fantasy")))
        assertEquals(listOf("action", "adventure"), FeedGenreNormalizer.normalize(listOf("Action & Adventure")))
    }

    @Test
    fun `slugs, case and spacing collapse to one key`() {
        assertEquals(
            listOf("sci fi", "thriller", "tv movie"),
            FeedGenreNormalizer.normalize(listOf("science-fiction", "  THRILLER ", "TV  Movie"))
        )
    }

    @Test
    fun `science fiction and sci-fi meet in one key, main genre first, duplicates dropped`() {
        assertEquals(
            listOf("sci fi", "drama", "fantasy"),
            FeedGenreNormalizer.normalize(listOf("Science Fiction", "Drama", "Sci-Fi & Fantasy", "drama"))
        )
    }

    @Test
    fun `blanks are dropped and normalising twice changes nothing`() {
        val once = FeedGenreNormalizer.normalize(listOf("", " & ", "War & Politics", "Crime"))
        assertEquals(listOf("war", "politics", "crime"), once)
        assertEquals(once, FeedGenreNormalizer.normalize(once))
    }
}
