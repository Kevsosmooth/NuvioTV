package com.nuvio.tv.domain.feed.source

import com.nuvio.tv.domain.feed.rank.FeedGenreNormalizer
import com.nuvio.tv.domain.feed.rank.FeedPriorSeed
import com.nuvio.tv.domain.model.Meta

/**
 * A title the viewer watched or listed, used for related lookups and the taste prior.
 * [strength] is the seed state weight from FeedScoringWeights (finished 1.0, in list 0.8,
 * in progress 0.6); the prior applies the age decay from [lastWatchedMs] itself.
 */
data class FeedSeed(
    val meta: Meta,
    val strength: Double,
    val lastWatchedMs: Long
)

/** Supplies the seeds of a feed session, most recent first. */
interface FeedSeedProvider {
    suspend fun seeds(): List<FeedSeed>
}

/**
 * The seed's normalised genres: its own Meta genres, else the copy cached in the profile store
 * (keyed by Meta id), because watch history carries no genres.
 */
fun FeedSeed.normalizedGenres(cachedSeedGenres: Map<String, List<String>> = emptyMap()): List<String> =
    FeedGenreNormalizer.normalize(meta.genres).ifEmpty { cachedSeedGenres[meta.id].orEmpty() }

fun FeedSeed.toPriorSeed(cachedSeedGenres: Map<String, List<String>> = emptyMap()): FeedPriorSeed =
    FeedPriorSeed(
        genres = normalizedGenres(cachedSeedGenres),
        strength = strength,
        lastActivityMs = lastWatchedMs
    )
