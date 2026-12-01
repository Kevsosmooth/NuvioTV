package com.nuvio.tv.data.feed.remote

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedCandidateMapper
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "TmdbTrendingFeedSource"

/**
 * TMDB's weekly trending list, one call per media type (movies and series). What everyone is
 * watching this week, independent of the viewer's taste, so the feed keeps a pulse of the moment.
 * Feed page N reads TMDB page N + 1. Honours the TMDB master switch only.
 */
@Singleton
class TmdbTrendingFeedSource @Inject constructor(
    private val tmdbApi: TmdbApi,
    private val tmdbService: TmdbService,
    private val tmdbSettingsDataStore: TmdbSettingsDataStore
) : FeedCandidateSource {
    override val kind: FeedSourceKind = FeedSourceKind.TMDB_TRENDING

    override suspend fun isAvailable(): Boolean =
        tmdbSettingsDataStore.settings.first().enabled && tmdbService.apiKey().isNotBlank()

    override suspend fun load(request: FeedSourceRequest): List<FeedCandidate> {
        if (request.limit <= 0 || !isAvailable()) return emptyList()
        val language = tmdbSettingsDataStore.settings.first().language
        val page = request.pageIndex.coerceAtLeast(0) + 1
        val perMedia = coroutineScope {
            TmdbFeedMedia.entries.map { media ->
                async {
                    feedRemoteOrEmpty(TAG, "trending $media") { trending(media, page, language) }.map { item ->
                        FeedCandidateMapper.fromMetaPreview(item, kind, sourceRank = 0, sourceSize = 0)
                    }
                }
            }.awaitAll()
        }
        return interleaveFeedLists(perMedia).selectFeedPage(request.excludeIds, request.limit)
    }

    private suspend fun trending(media: TmdbFeedMedia, page: Int, language: String) =
        tmdbApi.getTrendingWeek(media.trendingPath, tmdbService.apiKey(), language, page)
            .takeIf { it.isSuccessful }
            ?.body()?.results.orEmpty()
            .mapNotNull { it.toFeedPreview(media) }

    /** TMDB names the series family `tv` in its URLs; the feed's own media enum says `series`. */
    private val TmdbFeedMedia.trendingPath: String
        get() = when (this) {
            TmdbFeedMedia.MOVIE -> "movie"
            TmdbFeedMedia.TV -> "tv"
        }
}
