package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbDiscoverResponse
import com.nuvio.tv.data.remote.api.TmdbDiscoverResult
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedCandidateMapper
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import retrofit2.Response
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "TmdbDiscoverFeedSource"
private const val MIN_RATING_VOTES = 20
private const val PREFERRED_GENRE_COUNT = 3
private const val NEW_RELEASE_DAYS = 90L
private const val NEW_MIN_VOTES = 10
private const val POPULAR_MIN_VOTES = 200
private const val GENRE_MIN_VOTES = 100
private const val SORT_POPULAR = "popularity.desc"

/**
 * TMDB discover: new releases (last [NEW_RELEASE_DAYS] days) and popular titles, movies and series.
 * Once the viewer's top genres are known ([FeedSourceRequest.preferredGenres]), popular-in-those-
 * genres replaces plain popular and its items are tagged [FeedSourceKind.TMDB_DISCOVER_GENRE]; new
 * releases stay unfiltered so fresh titles outside the top genres still reach the feed. Feed page N
 * reads TMDB page N + 1. Honours the TMDB master switch only.
 */
@Singleton
class TmdbDiscoverFeedSource internal constructor(
    private val tmdbApi: TmdbApi,
    private val tmdbService: TmdbService,
    private val tmdbSettingsDataStore: TmdbSettingsDataStore,
    private val today: () -> LocalDate
) : FeedCandidateSource {
    @Inject
    constructor(
        tmdbApi: TmdbApi,
        tmdbService: TmdbService,
        tmdbSettingsDataStore: TmdbSettingsDataStore
    ) : this(tmdbApi, tmdbService, tmdbSettingsDataStore, LocalDate::now)

    private enum class Feed { NEW, POPULAR, GENRE }

    private data class Stream(val media: TmdbFeedMedia, val feed: Feed, val genreIds: List<Int> = emptyList()) {
        val kind: FeedSourceKind
            get() = if (feed == Feed.GENRE) FeedSourceKind.TMDB_DISCOVER_GENRE else FeedSourceKind.TMDB_DISCOVER
    }

    override val kind: FeedSourceKind = FeedSourceKind.TMDB_DISCOVER

    override suspend fun isAvailable(): Boolean =
        tmdbSettingsDataStore.settings.first().enabled && tmdbService.apiKey().isNotBlank()

    override suspend fun load(request: FeedSourceRequest): List<FeedCandidate> {
        if (request.limit <= 0 || !isAvailable()) return emptyList()
        val language = tmdbSettingsDataStore.settings.first().language
        val page = request.pageIndex.coerceAtLeast(0) + 1
        val perStream = coroutineScope {
            streamsFor(request.preferredGenres).map { stream ->
                async {
                    feedRemoteOrEmpty(TAG, "discover ${stream.feed} ${stream.media}") {
                        discover(stream, page, language)
                    }.map { item ->
                        FeedCandidateMapper.fromMetaPreview(item, stream.kind, sourceRank = 0, sourceSize = 0)
                    }
                }
            }.awaitAll()
        }
        return interleaveFeedLists(perStream).selectFeedPage(request.excludeIds, request.limit)
    }

    /** Genre streams first so a capped page leans to the viewer's genres. */
    private fun streamsFor(preferredGenres: List<String>): List<Stream> {
        val topGenres = preferredGenres.take(PREFERRED_GENRE_COUNT)
        val genreStreams = TmdbFeedMedia.entries.mapNotNull { media ->
            TmdbGenreNames.idsOf(topGenres, media).takeIf { it.isNotEmpty() }?.let { Stream(media, Feed.GENRE, it) }
        }
        val newStreams = TmdbFeedMedia.entries.map { Stream(it, Feed.NEW) }
        if (genreStreams.isNotEmpty()) return genreStreams + newStreams
        return TmdbFeedMedia.entries.flatMap { media -> listOf(Stream(media, Feed.NEW), Stream(media, Feed.POPULAR)) }
    }

    private suspend fun discover(stream: Stream, page: Int, language: String): List<MetaPreview> {
        val response = when (stream.media) {
            TmdbFeedMedia.MOVIE -> discoverMovies(stream, page, language)
            TmdbFeedMedia.TV -> discoverTv(stream, page, language)
        }
        if (!response.isSuccessful) return emptyList()
        return response.body()?.results.orEmpty().mapNotNull { it.toFeedPreview(stream.media) }
    }

    private suspend fun discoverMovies(stream: Stream, page: Int, language: String): Response<TmdbDiscoverResponse> {
        val date = today()
        val isNew = stream.feed == Feed.NEW
        return tmdbApi.discoverMovies(
            apiKey = tmdbService.apiKey(),
            language = language,
            page = page,
            sortBy = SORT_POPULAR,
            releaseDateLte = date.toString().takeIf { isNew },
            voteCountGte = minVotes(stream.feed),
            withGenres = genreFilter(stream),
            releaseDateGte = date.minusDays(NEW_RELEASE_DAYS).toString().takeIf { isNew }
        )
    }

    private suspend fun discoverTv(stream: Stream, page: Int, language: String): Response<TmdbDiscoverResponse> {
        val date = today()
        val isNew = stream.feed == Feed.NEW
        return tmdbApi.discoverTv(
            apiKey = tmdbService.apiKey(),
            language = language,
            page = page,
            sortBy = SORT_POPULAR,
            firstAirDateLte = date.toString().takeIf { isNew },
            voteCountGte = minVotes(stream.feed),
            withGenres = genreFilter(stream),
            firstAirDateGte = date.minusDays(NEW_RELEASE_DAYS).toString().takeIf { isNew }
        )
    }

    private fun minVotes(feed: Feed): Int = when (feed) {
        Feed.NEW -> NEW_MIN_VOTES
        Feed.POPULAR -> POPULAR_MIN_VOTES
        Feed.GENRE -> GENRE_MIN_VOTES
    }

    /** TMDB reads `|` as OR, so any of the top genres qualifies. */
    private fun genreFilter(stream: Stream): String? =
        stream.genreIds.takeIf { it.isNotEmpty() }?.joinToString("|")
}

/**
 * A throwaway preview carrying only what FeedCandidateMapper reads. TMDB ids arrive as `tmdb:N`.
 * The trending list has the same result shape, so TmdbTrendingFeedSource reuses it.
 */
internal fun TmdbDiscoverResult.toFeedPreview(media: TmdbFeedMedia): MetaPreview? {
    if (id <= 0) return null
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
