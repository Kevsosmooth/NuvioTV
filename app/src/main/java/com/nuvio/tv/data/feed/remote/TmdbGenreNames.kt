package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.domain.feed.rank.FeedGenreNormalizer

/** TMDB media family: discover, recommendations and genre ids differ between the two. */
enum class TmdbFeedMedia(val apiType: String) {
    MOVIE("movie"),
    TV("series");

    companion object {
        fun ofApiType(apiType: String): TmdbFeedMedia = when (apiType.trim().lowercase()) {
            "series", "tv", "show" -> TV
            else -> MOVIE
        }
    }
}

/**
 * TMDB genre ids to feed genre names. TMDB returns only `genre_ids` on list results, and the ids are
 * fixed across languages, so a static English table (the language add-on catalogs use) keeps the
 * feed's genre keys stable without a genre-list call. Names go through [FeedGenreNormalizer], so
 * "Sci-Fi & Fantasy" splits into "sci fi" and "fantasy" exactly as add-on genres would.
 */
object TmdbGenreNames {
    private val MOVIE_GENRES = mapOf(
        28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
        99 to "Documentary", 18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History",
        27 to "Horror", 10402 to "Music", 9648 to "Mystery", 10749 to "Romance",
        878 to "Science Fiction", 10770 to "TV Movie", 53 to "Thriller", 10752 to "War", 37 to "Western"
    )

    private val TV_GENRES = mapOf(
        10759 to "Action & Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
        99 to "Documentary", 18 to "Drama", 10751 to "Family", 10762 to "Kids", 9648 to "Mystery",
        10763 to "News", 10764 to "Reality", 10765 to "Sci-Fi & Fantasy", 10766 to "Soap",
        10767 to "Talk", 10768 to "War & Politics", 37 to "Western"
    )

    private val MOVIE_IDS_BY_GENRE = idsByNormalizedGenre(MOVIE_GENRES)
    private val TV_IDS_BY_GENRE = idsByNormalizedGenre(TV_GENRES)

    /** Normalised genre names of [genreIds] in TMDB order (main genre first); unknown ids dropped. */
    fun namesOf(genreIds: List<Int>?, media: TmdbFeedMedia): List<String> {
        val table = if (media == TmdbFeedMedia.TV) TV_GENRES else MOVIE_GENRES
        return FeedGenreNormalizer.normalize(genreIds.orEmpty().mapNotNull(table::get))
    }

    /** TMDB genre ids matching any of the normalised [genres], for a discover `with_genres` filter. */
    fun idsOf(genres: List<String>, media: TmdbFeedMedia): List<Int> {
        val table = if (media == TmdbFeedMedia.TV) TV_IDS_BY_GENRE else MOVIE_IDS_BY_GENRE
        return FeedGenreNormalizer.normalize(genres).flatMap { table[it].orEmpty() }.distinct()
    }

    private fun idsByNormalizedGenre(table: Map<Int, String>): Map<String, List<Int>> = table.entries
        .flatMap { (id, name) -> FeedGenreNormalizer.normalize(listOf(name)).map { it to id } }
        .groupBy(keySelector = { it.first }, valueTransform = { it.second })
}
