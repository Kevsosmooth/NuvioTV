package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.local.TrailerFeedProfileDataStore
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedGenreNormalizer
import com.nuvio.tv.domain.feed.rank.FeedLearner
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.source.FeedSeed
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * The taste profile of a feed session: decayed and given the seed genres on open, then every feed
 * event is learned and written to the profile store. [profile] is the latest learned copy. When a
 * store write fails the change is still kept in memory for the rest of the session.
 */
class FeedSessionLearning @Inject constructor(
    private val store: TrailerFeedProfileDataStore,
    clock: FeedSessionClock
) {
    private val learner = FeedLearner(FeedWeights.DEFAULT, clock.now)

    @Volatile
    var profile: FeedProfile = FeedProfile()
        private set

    /** Decays the stored profile and caches the seeds' genres, so later opens need no Meta fetch. */
    suspend fun open(seeds: List<FeedSeed>): FeedProfile {
        profile = FeedProfile()
        return change { current -> learner.decay(current).withSeedGenres(seeds) }
    }

    suspend fun learn(event: FeedEvent): FeedProfile = change { current -> learner.apply(current, event) }

    private suspend fun change(transform: (FeedProfile) -> FeedProfile): FeedProfile {
        var updated: FeedProfile? = null
        try {
            store.update { current -> transform(current).also { updated = it } }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            updated = transform(profile)
        }
        return (updated ?: transform(profile)).also { profile = it }
    }

    private fun FeedProfile.withSeedGenres(seeds: List<FeedSeed>): FeedProfile {
        val fresh = seeds.mapNotNull { seed ->
            FeedGenreNormalizer.normalize(seed.meta.genres).takeIf { it.isNotEmpty() }?.let { seed.meta.id to it }
        }
        return if (fresh.isEmpty()) this else copy(seedGenres = seedGenres + fresh)
    }
}
