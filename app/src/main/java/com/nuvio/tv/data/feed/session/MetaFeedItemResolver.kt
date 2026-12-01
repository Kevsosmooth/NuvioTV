package com.nuvio.tv.data.feed.session

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.trailer.TrailerPlaybackSource
import com.nuvio.tv.data.trailer.TrailerService
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedReason
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedTrailer
import com.nuvio.tv.domain.feed.session.FeedWatchBadge
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.repository.MetaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Resolves a planned title through its Meta (cache first) and TrailerService: the Meta's YouTube
 * trailer ids first, then the TMDB lookup. The reason and badge are placeholders; the queue
 * decorates both when the item enters it.
 */
class MetaFeedItemResolver @Inject constructor(
    private val metaRepository: MetaRepository,
    private val trailerService: TrailerService
) : FeedItemResolver {

    override suspend fun resolve(candidate: FeedCandidate, maxHeight: Int): FeedItem? {
        val meta = fetchMeta(candidate.type, feedLookupId(candidate)) ?: return null
        val source = youtubeSource(meta, candidate, maxHeight)
            ?: tmdbSource(candidate, maxHeight)
            ?: return null
        if (source.videoUrl.isBlank()) return null
        return FeedItem(
            key = meta.id,
            candidate = withMetaFacts(candidate, meta),
            meta = meta,
            trailer = FeedTrailer(
                videoUrl = source.videoUrl,
                audioUrl = source.audioUrl,
                youtubeKey = source.youtubeKey
            ),
            reason = FeedReason.PopularRightNow,
            badge = FeedWatchBadge.None
        )
    }

    /** The full Meta knows the cast and directors a preview lacks; the current item feeds the learner. */
    private fun withMetaFacts(candidate: FeedCandidate, meta: Meta): FeedCandidate = candidate.copy(
        cast = meta.cast.cleanNames().take(MAX_CAST_NAMES).ifEmpty { candidate.cast },
        directors = meta.director.cleanNames().ifEmpty { candidate.directors }
    )

    private fun List<String>.cleanNames(): List<String> = map(String::trim).filter(String::isNotEmpty)

    private suspend fun youtubeSource(meta: Meta, candidate: FeedCandidate, maxHeight: Int): TrailerPlaybackSource? {
        for (id in youtubeIdsOf(meta)) {
            if (trailerService.isRateLimited()) return null
            trailerService.getTrailerPlaybackSourceFromYouTubeUrl(
                youtubeUrl = "https://www.youtube.com/watch?v=$id",
                title = candidate.name,
                year = candidate.year?.toString(),
                maxHeightOverride = maxHeight
            )?.let { return it }
        }
        return null
    }

    private suspend fun tmdbSource(candidate: FeedCandidate, maxHeight: Int): TrailerPlaybackSource? =
        trailerService.getTrailerPlaybackSource(
            title = candidate.name,
            year = candidate.year?.toString(),
            tmdbId = candidate.ids.firstOrNull { it.startsWith(TMDB_PREFIX) }?.removePrefix(TMDB_PREFIX),
            type = candidate.type,
            ignoreUseTrailersGate = true,
            maxHeightOverride = maxHeight
        )

    private suspend fun fetchMeta(type: String, id: String): Meta? {
        metaRepository.getCachedMeta(type, id)?.let { return it }
        return try {
            withTimeoutOrNull(META_TIMEOUT_MS) {
                val result = metaRepository.getMetaFromAllAddons(type = type, id = id)
                    .first { it !is NetworkResult.Loading }
                (result as? NetworkResult.Success)?.data
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    internal companion object {
        const val META_TIMEOUT_MS = 4_000L
        const val MAX_YOUTUBE_IDS = 3
        const val MAX_CAST_NAMES = 5
        private const val TMDB_PREFIX = "tmdb:"

        /** Meta's YouTube trailer ids, `trailerYtIds` before `trailers`, blanks and repeats dropped. */
        fun youtubeIdsOf(meta: Meta): List<String> =
            (meta.trailerYtIds + meta.trailers.mapNotNull { it.ytId })
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
                .take(MAX_YOUTUBE_IDS)
    }
}
