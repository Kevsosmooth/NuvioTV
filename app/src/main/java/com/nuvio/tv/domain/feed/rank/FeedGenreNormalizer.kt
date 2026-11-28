package com.nuvio.tv.domain.feed.rank

/**
 * The one genre normaliser of the feed, so TMDB, Trakt, Simkl and add-on genres learn into the same
 * keys. Same first step as ui/util/GenreLabelFormatter.kt (lowercase, trim, hyphen to space), then
 * TMDB combined genres split on "&" ("Sci-Fi & Fantasy" -> "sci fi", "fantasy") and the long sci-fi
 * spelling folds into the short one so TMDB movie and TV genres meet. Order is kept (main genre
 * first); duplicates and blanks are dropped. Idempotent.
 */
object FeedGenreNormalizer {
    private val WHITESPACE = Regex("\\s+")
    private val SYNONYMS = mapOf("science fiction" to "sci fi")

    fun normalize(genres: List<String>): List<String> = genres
        .flatMap(::normalizeOne)
        .distinct()

    private fun normalizeOne(genre: String): List<String> = genre
        .lowercase()
        .replace("-", " ")
        .split("&")
        .map { part -> part.trim().replace(WHITESPACE, " ") }
        .filter { it.isNotEmpty() }
        .map { SYNONYMS[it] ?: it }
}
