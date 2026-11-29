package com.nuvio.tv.data.feed

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.feed.source.FeedSeed
import com.nuvio.tv.domain.feed.source.FeedSeedProvider
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.isSeriesLikeType
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** A seed before its Meta is fetched. [aliases] are lowercase ids used to spot the same title. */
internal data class FeedSeedPick(
    val id: String,
    val type: String,
    val name: String,
    val poster: String?,
    val genres: List<String>,
    val imdbId: String?,
    val aliases: Set<String>,
    val strength: Double,
    val lastActivityMs: Long
)

/**
 * Seeds from the viewer's own history: the 6 most recent distinct titles of
 * WatchProgressRepository.allProgress plus the 4 newest My List items. Strength follows the
 * recipe prior (finished 1.0, in list 0.8, in progress 0.6). Each seed's Meta comes from the meta
 * cache first, else the add-ons (4 s timeout, 2 in flight); when that fails the seed keeps a
 * minimal Meta so the profile store's cached genres still apply.
 */
@Singleton
class HistoryFeedSeedProvider @Inject constructor(
    private val watchProgressRepository: WatchProgressRepository,
    private val libraryRepository: LibraryRepository,
    private val metaRepository: MetaRepository
) : FeedSeedProvider {

    override suspend fun seeds(): List<FeedSeed> {
        val picks = pickSeeds(
            progress = watchProgressRepository.allProgress.first(),
            finishedIds = watchProgressRepository.observeWatchedMovieIds().first(),
            library = libraryRepository.libraryItems.first()
        )
        val permits = Semaphore(MAX_META_IN_FLIGHT)
        return coroutineScope {
            picks.map { pick ->
                async {
                    val meta = permits.withPermit { fetchMeta(pick) } ?: pick.minimalMeta()
                    FeedSeed(meta = meta, strength = pick.strength, lastWatchedMs = pick.lastActivityMs)
                }
            }.awaitAll()
        }
    }

    private suspend fun fetchMeta(pick: FeedSeedPick): Meta? {
        metaRepository.getCachedMeta(pick.type, pick.id)?.let { return it }
        return try {
            withTimeoutOrNull(META_TIMEOUT_MS) {
                val result = metaRepository.getMetaFromAllAddons(type = pick.type, id = pick.id)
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
        const val MAX_PROGRESS_SEEDS = 6
        const val MAX_LIBRARY_SEEDS = 4
        const val MAX_META_IN_FLIGHT = 2
        const val META_TIMEOUT_MS = 4_000L

        private val weights = FeedWeights.DEFAULT.scoring

        /**
         * Pure seed choice, most recent first. A watched title that is also on My List keeps the
         * stronger of the two strengths and does not take a library slot.
         */
        fun pickSeeds(
            progress: List<WatchProgress>,
            finishedIds: Set<String>,
            library: List<LibraryEntry>
        ): List<FeedSeedPick> {
            val finished = feedAliasesOf(*finishedIds.toTypedArray())
            val listed = library.sortedByDescending { it.listedAt }
            val listedAliases = listed.flatMapTo(mutableSetOf()) { it.aliases() }
            val watched = progress.sortedByDescending { it.lastWatched }
                .distinctBy { it.contentId.trim().lowercase() }
                .take(MAX_PROGRESS_SEEDS)
                .map { it.toPick(finished, listedAliases) }
            val watchedAliases = watched.flatMapTo(mutableSetOf()) { it.aliases }
            val fromList = listed
                .filterNot { entry -> entry.aliases().any(watchedAliases::contains) }
                .take(MAX_LIBRARY_SEEDS)
                .map { it.toPick() }
            return (watched + fromList).sortedByDescending { it.lastActivityMs }
        }

        private fun WatchProgress.toPick(finished: Set<String>, listed: Set<String>): FeedSeedPick {
            val aliases = feedAliasesOf(contentId)
            val isFinished = aliases.any(finished::contains) ||
                (!isSeriesLikeType(contentType) && isCompleted())
            val stateStrength = if (isFinished) weights.seedFinished else weights.seedInProgress
            val strength = if (aliases.any(listed::contains)) maxOf(stateStrength, weights.seedInList) else stateStrength
            return FeedSeedPick(
                id = contentId,
                type = contentType,
                name = name,
                poster = poster,
                genres = emptyList(),
                imdbId = null,
                aliases = aliases,
                strength = strength,
                lastActivityMs = lastWatched
            )
        }

        private fun LibraryEntry.toPick(): FeedSeedPick = FeedSeedPick(
            id = id,
            type = type,
            name = name,
            poster = poster,
            genres = genres,
            imdbId = imdbId,
            aliases = aliases(),
            strength = weights.seedInList,
            lastActivityMs = listedAt
        )

        private fun LibraryEntry.aliases(): Set<String> =
            feedAliasesOf(id, imdbId, tmdbId?.let { "tmdb:$it" })

        private fun FeedSeedPick.minimalMeta(): Meta = Meta(
            id = id,
            type = ContentType.fromString(type),
            rawType = type,
            name = name,
            poster = poster,
            posterShape = PosterShape.POSTER,
            background = null,
            logo = null,
            description = null,
            releaseInfo = null,
            imdbRating = null,
            genres = genres,
            runtime = null,
            director = emptyList(),
            cast = emptyList(),
            videos = emptyList(),
            country = null,
            awards = null,
            language = null,
            links = emptyList(),
            imdbId = imdbId
        )
    }
}
