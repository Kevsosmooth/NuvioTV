package com.nuvio.tv.data.feed.remote

import android.util.Log
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbRecommendationResult
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.feed.source.FeedCandidateMapper
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSeed
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "TmdbRelatedFeedSource"
private const val MIN_RATING_VOTES = 20

/**
 * TMDB recommendations for the page's seeds. Calls the recommendations endpoints directly: the
 * detail-screen path (TmdbMetadataService.fetchMoreLikeThis) adds an images and details call per
 * item, which a 30-title feed page cannot afford. Honours the TMDB master switch only.
 */
@Singleton
class TmdbRelatedFeedSource @Inject constructor(
    private val tmdbApi: TmdbApi,
    private val tmdbService: TmdbService,
    private val tmdbSettingsDataStore: TmdbSettingsDataStore
) : FeedCandidateSource {
    override val kind: FeedSourceKind = FeedSourceKind.RELATED_TMDB

    override suspend fun isAvailable(): Boolean =
        tmdbSettingsDataStore.settings.first().enabled && tmdbService.apiKey().isNotBlank()

    override suspend fun load(request: FeedSourceRequest): List<FeedCandidate> {
        if (request.limit <= 0 || request.seeds.isEmpty() || !isAvailable()) return emptyList()
        val language = tmdbSettingsDataStore.settings.first().language
        return loadRelatedFeedCandidates(kind, request, TAG) { seed ->
            val media = TmdbFeedMedia.ofApiType(seed.meta.apiType)
            val tmdbId = tmdbService.ensureTmdbId(seed.meta.id, media.apiType, fallbackImdbId = seed.meta.imdbId)
                ?.toIntOrNull()
            if (tmdbId == null) emptyList() else recommendations(tmdbId, media, language)
        }
    }

    private suspend fun recommendations(tmdbId: Int, media: TmdbFeedMedia, language: String): List<MetaPreview> {
        val apiKey = tmdbService.apiKey()
        val response = when (media) {
            TmdbFeedMedia.TV -> tmdbApi.getTvRecommendations(tmdbId, apiKey, language)
            TmdbFeedMedia.MOVIE -> tmdbApi.getMovieRecommendations(tmdbId, apiKey, language)
        }
        if (!response.isSuccessful) return emptyList()
        return response.body()?.results.orEmpty().mapNotNull { it.toFeedPreview(media) }
    }
}

/*
 * Page helpers shared by the remote sources (TMDB, Trakt and Simkl related; TMDB discover). They
 * live here because the lane's file list allows no separate helper file.
 */

/** Related sources ask about at most this many seeds per page. */
internal const val FEED_RELATED_SEEDS_PER_PAGE = 3

/**
 * The seeds a related source uses on [pageIndex]: at most [FEED_RELATED_SEEDS_PER_PAGE], rotating
 * through the list (most recent first) so later pages ask about other titles.
 */
internal fun List<FeedSeed>.relatedSeedWindow(pageIndex: Int): List<FeedSeed> {
    if (isEmpty()) return emptyList()
    val start = (pageIndex.coerceAtLeast(0) * FEED_RELATED_SEEDS_PER_PAGE) % size
    return List(minOf(FEED_RELATED_SEEDS_PER_PAGE, size)) { offset -> this[(start + offset) % size] }
}

/**
 * Loads related items for the page's seed window and maps them to candidates of [kind]. Seeds are
 * fetched in parallel and interleaved round-robin so no seed takes the whole quota; a failing seed
 * contributes nothing. Items without genres inherit their seed's (FeedCandidateMapper marks them).
 */
internal suspend fun loadRelatedFeedCandidates(
    kind: FeedSourceKind,
    request: FeedSourceRequest,
    tag: String,
    fetch: suspend (FeedSeed) -> List<MetaPreview>
): List<FeedCandidate> {
    val seeds = request.seeds.relatedSeedWindow(request.pageIndex)
    val perSeed = coroutineScope {
        seeds.map { seed ->
            async {
                feedRemoteOrEmpty(tag, "related for ${seed.meta.id}") { fetch(seed) }.map { item ->
                    FeedCandidateMapper.fromMetaPreview(item, kind, sourceRank = 0, sourceSize = 0, seed = seed)
                }
            }
        }.awaitAll()
    }
    val seedIds = seeds.flatMapTo(mutableSetOf()) { feedAliasesOf(it.meta.id, it.meta.imdbId) }
    return interleaveFeedLists(perSeed).selectFeedPage(request.excludeIds + seedIds, request.limit)
}

/** Round-robin merge: first item of every list, then every second item, and so on. */
internal fun <T> interleaveFeedLists(lists: List<List<T>>): List<T> {
    val longest = lists.maxOfOrNull { it.size } ?: 0
    return (0 until longest).flatMap { index -> lists.mapNotNull { it.getOrNull(index) } }
}

/**
 * Drops titles sharing any alias with [excludeIds] or with an earlier entry, caps at [limit] and
 * numbers the survivors 0-based in a list of their final size.
 */
internal fun List<FeedCandidate>.selectFeedPage(excludeIds: Set<String>, limit: Int): List<FeedCandidate> {
    val taken = excludeIds.toMutableSet()
    val page = asSequence()
        .filter { candidate -> candidate.ids.none(taken::contains).also { fresh -> if (fresh) taken += candidate.ids } }
        .take(limit.coerceAtLeast(0))
        .toList()
    return page.mapIndexed { index, candidate -> candidate.copy(sourceRank = index, sourceSize = page.size) }
}

/** Runs one remote call; any failure but cancellation is logged and becomes an empty list. */
internal suspend fun <T> feedRemoteOrEmpty(tag: String, what: String, block: suspend () -> List<T>): List<T> =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        Log.w(tag, "Feed $what failed: ${e.message}")
        emptyList()
    }

/** A throwaway preview carrying only what FeedCandidateMapper reads. TMDB ids arrive as `tmdb:N`. */
private fun TmdbRecommendationResult.toFeedPreview(seedMedia: TmdbFeedMedia): MetaPreview? {
    if (id <= 0) return null
    val media = when (mediaType?.trim()?.lowercase()) {
        "tv" -> TmdbFeedMedia.TV
        "movie" -> TmdbFeedMedia.MOVIE
        else -> seedMedia
    }
    val names = if (media == TmdbFeedMedia.TV) listOf(name, originalName, title) else listOf(title, originalTitle, name)
    val displayName = names.firstOrNull { !it.isNullOrBlank() } ?: return null
    val date = (if (media == TmdbFeedMedia.TV) firstAirDate else releaseDate)?.trim()?.takeIf(String::isNotEmpty)
    return MetaPreview(
        id = "tmdb:$id",
        type = if (media == TmdbFeedMedia.TV) ContentType.SERIES else ContentType.MOVIE,
        name = displayName.trim(),
        poster = null,
        posterShape = PosterShape.LANDSCAPE,
        background = null,
        logo = null,
        description = null,
        releaseInfo = date?.take(4),
        imdbRating = voteAverage?.takeIf { (voteCount ?: 0) >= MIN_RATING_VOTES }?.toFloat(),
        genres = TmdbGenreNames.namesOf(genreIds, media),
        released = date,
        voteCount = voteCount
    )
}
