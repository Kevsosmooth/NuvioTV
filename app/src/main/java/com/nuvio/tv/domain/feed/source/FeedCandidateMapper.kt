package com.nuvio.tv.domain.feed.source

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedFranchise
import com.nuvio.tv.domain.feed.rank.FeedGenreNormalizer
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.model.MetaPreview

/** Maps catalog, library and TMDB/Trakt/Simkl previews into feed candidates. */
object FeedCandidateMapper {
    private val YEAR_REGEX = Regex("""\b(19|20)\d{2}\b""")

    /**
     * [sourceRank] is the 0-based position in a source list of [sourceSize]. For related items pass
     * the [seed]: it names the reason line, sets the seed strength and, when the item carries no
     * genres of its own, lends its genres (marked inherited, counted at half strength). Known facts
     * ride along: vote count, directors and the franchise key of the name; the cast is not on a
     * preview, so it stays empty until the resolver loads the full Meta.
     */
    fun fromMetaPreview(
        item: MetaPreview,
        source: FeedSourceKind,
        sourceRank: Int,
        sourceSize: Int,
        seed: FeedSeed? = null,
        cachedSeedGenres: Map<String, List<String>> = emptyMap()
    ): FeedCandidate {
        val ownGenres = FeedGenreNormalizer.normalize(item.genres)
        val seedGenres = if (ownGenres.isEmpty()) seed?.normalizedGenres(cachedSeedGenres).orEmpty() else emptyList()
        return FeedCandidate(
            ids = feedAliasesOf(item.id, item.imdbId),
            type = item.apiType.trim().lowercase(),
            name = item.name,
            genres = ownGenres.ifEmpty { seedGenres },
            year = yearOf(item),
            rating = item.imdbRating,
            source = source,
            sourceRank = sourceRank,
            sourceSize = sourceSize,
            seedName = seed?.meta?.name,
            seedStrength = seed?.strength ?: 0.0,
            hasTrailerIds = hasTrailerIds(item),
            genresInherited = ownGenres.isEmpty() && seedGenres.isNotEmpty(),
            voteCount = item.voteCount,
            directors = item.director.map(String::trim).filter(String::isNotEmpty),
            franchise = FeedFranchise.keyOf(item.name)
        )
    }

    private fun yearOf(item: MetaPreview): Int? = listOfNotNull(item.releaseInfo, item.released)
        .firstNotNullOfOrNull { text -> YEAR_REGEX.find(text)?.value?.toIntOrNull() }

    private fun hasTrailerIds(item: MetaPreview): Boolean =
        item.trailerYtIds.any(String::isNotBlank) || item.trailers.any { !it.ytId.isNullOrBlank() }
}
