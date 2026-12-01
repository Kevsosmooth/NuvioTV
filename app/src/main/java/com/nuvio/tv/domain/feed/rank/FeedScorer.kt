package com.nuvio.tv.domain.feed.rank

import kotlin.random.Random

/**
 * What a ranking pass knows about the viewer. [genreWeights] are the blended w[g] from
 * [FeedTastePrior.effectiveWeights]; [watchStates] maps lowercase aliases to watch state.
 */
data class FeedRankContext(
    val profile: FeedProfile,
    val genreWeights: Map<String, Double>,
    val watchStates: Map<String, FeedWatchState> = emptyMap()
)

/**
 * The score split into its recipe terms; [total] = taste + affinity + source + fresh + quality -
 * seen + jitter. [affinity] is the learned franchise, director and cast term ([FeedAffinityTerm]).
 */
data class FeedScoreBreakdown(
    val taste: Double,
    val affinity: Double,
    val source: Double,
    val fresh: Double,
    val quality: Double,
    val seen: Double,
    val jitter: Double
) {
    val total: Double
        get() = taste + affinity + source + fresh + quality - seen + jitter
}

class FeedScorer(
    feedWeights: FeedWeights = FeedWeights.DEFAULT,
    private val now: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default
) {
    private val weights = feedWeights.scoring
    private val affinityTerm = FeedAffinityTerm(feedWeights)

    /** Hidden titles dropped, the rest scored and sorted best first (ties keep input order). */
    fun rank(candidates: List<FeedCandidate>, context: FeedRankContext): List<FeedScoredCandidate> {
        val nowMs = now()
        return candidates
            .withoutAliases(context.profile.hiddenIds)
            .map { FeedScoredCandidate(it, breakdown(it, context, nowMs).total) }
            .sortedByDescending { it.score }
    }

    fun score(candidate: FeedCandidate, context: FeedRankContext): Double =
        breakdown(candidate, context, now()).total

    fun breakdown(candidate: FeedCandidate, context: FeedRankContext, nowMs: Long = now()): FeedScoreBreakdown =
        FeedScoreBreakdown(
            taste = taste(candidate, context),
            affinity = affinityTerm.of(candidate, context.profile.affinity),
            source = source(candidate),
            fresh = fresh(candidate, FeedTime.yearOf(nowMs)),
            quality = quality(candidate),
            seen = seen(candidate, context, nowMs),
            jitter = random.nextDouble() * weights.jitterMax
        )

    private fun taste(candidate: FeedCandidate, context: FeedRankContext): Double {
        val scale = if (candidate.genresInherited) weights.inheritedGenreScale else 1.0
        val genreTaste = candidate.genres.take(weights.tasteGenreCount)
            .mapIndexed { index, genre ->
                val position = if (index == 0) weights.mainGenreWeight else weights.sideGenreWeight
                position * (context.genreWeights[genre] ?: 0.0)
            }
            .sum() * scale
        val typeTaste = (context.profile.typeAffinity[candidate.type] ?: 0.0)
            .coerceIn(-weights.typeAffinityClamp, weights.typeAffinityClamp)
        return genreTaste.coerceIn(-weights.tasteClamp, weights.tasteClamp) + typeTaste
    }

    private fun source(candidate: FeedCandidate): Double = when (candidate.source) {
        FeedSourceKind.MY_LIST -> weights.sourceMyList
        FeedSourceKind.RELATED_TMDB,
        FeedSourceKind.RELATED_TRAKT,
        FeedSourceKind.RELATED_SIMKL -> weights.sourceRelatedPerStrength * candidate.seedStrength
        FeedSourceKind.TMDB_TRENDING -> weights.sourceTrending
        FeedSourceKind.TMDB_DISCOVER_GENRE -> weights.sourceDiscoverGenre
        FeedSourceKind.TMDB_DISCOVER -> weights.sourceDiscover
        FeedSourceKind.ADDON_CATALOG -> weights.sourceCatalog
    }

    private fun fresh(candidate: FeedCandidate, currentYear: Int): Double = when (candidate.year) {
        currentYear -> weights.freshThisYear
        currentYear - 1 -> weights.freshLastYear
        else -> 0.0
    }

    private fun quality(candidate: FeedCandidate): Double {
        val rating = candidate.rating?.toDouble()?.takeIf { it.isFinite() && it > 0.0 }
        val ratingTerm = rating
            ?.let { (shrunkRating(it, candidate.voteCount) - weights.qualityPivot) * weights.qualityPerPoint }
            ?.coerceIn(weights.qualityMin, weights.qualityMax)
            ?: 0.0
        return ratingTerm + listRankTerm(candidate)
    }

    /**
     * Bayesian average: [rating] pulled toward the pivot as if [FeedScoringWeights.qualityPriorVotes]
     * votes sat at the pivot, so a 9.0 from a dozen votes counts barely above it. An unknown count
     * uses [FeedScoringWeights.assumedVoteCount].
     */
    private fun shrunkRating(rating: Double, voteCount: Int?): Double {
        val votes = (voteCount ?: weights.assumedVoteCount).coerceAtLeast(0).toDouble()
        val prior = weights.qualityPriorVotes
        if (votes + prior <= 0.0) return rating
        return (votes * rating + prior * weights.qualityPivot) / (votes + prior)
    }

    /** Up to [FeedScoringWeights.listRankMax] for the top of its source list, 0 at the bottom. */
    private fun listRankTerm(candidate: FeedCandidate): Double {
        if (candidate.sourceSize <= 0) return 0.0
        val rank = candidate.sourceRank.coerceIn(0, candidate.sourceSize - 1)
        return weights.listRankMax * (1.0 - rank.toDouble() / candidate.sourceSize)
    }

    private fun seen(candidate: FeedCandidate, context: FeedRankContext, nowMs: Long): Double {
        val seenPenalty = candidate.lastSeenMs(context.profile.seenAtMs)
            ?.let { seenMs ->
                val days = FeedTime.daysBetween(seenMs, nowMs)
                weights.seenPenalty * FeedTime.halfLifeFactor(days, weights.seenHalfLifeDays)
            }
            ?: 0.0
        val watchedPenalty = when (candidate.watchStateIn(context.watchStates)) {
            FeedWatchState.FINISHED -> weights.finishedPenalty
            FeedWatchState.IN_PROGRESS -> weights.inProgressPenalty
            FeedWatchState.NONE -> 0.0
        }
        return seenPenalty + watchedPenalty
    }
}
