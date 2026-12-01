package com.nuvio.tv.domain.feed.rank

/**
 * Every tunable number of the feed ranker, from docs/plans/2026-11-27-trailer-feed-recipe.md.
 * The simulation lane tunes these; code never hard-codes a weight.
 */
data class FeedWeights(
    val scoring: FeedScoringWeights = FeedScoringWeights(),
    val learning: FeedLearningWeights = FeedLearningWeights(),
    val assembly: FeedAssemblyWeights = FeedAssemblyWeights(),
    val seen: FeedSeenWeights = FeedSeenWeights(),
    val followUp: FeedFollowUpWeights = FeedFollowUpWeights(),
    val affinity: FeedAffinityWeights = FeedAffinityWeights()
) {
    companion object {
        val DEFAULT = FeedWeights()
    }
}

data class FeedScoringWeights(
    val mainGenreWeight: Double = 1.0,
    val sideGenreWeight: Double = 0.6,
    val tasteGenreCount: Int = 3,
    val tasteClamp: Double = 8.0,
    val typeAffinityClamp: Double = 1.0,
    val inheritedGenreScale: Double = 0.5,
    val genreWeightClamp: Double = 10.0,
    val alphaFloor: Double = 0.3,
    val alphaEventSpan: Double = 40.0,
    val priorTopGenre: Double = 4.0,
    val priorHalfLifeDays: Double = 90.0,
    val seedFinished: Double = 1.0,
    val seedInList: Double = 0.8,
    val seedInProgress: Double = 0.6,
    val sourceMyList: Double = 4.0,
    val sourceRelatedPerStrength: Double = 3.0,
    val sourceDiscoverGenre: Double = 1.5,
    val sourceDiscover: Double = 0.0,
    val sourceTrending: Double = 1.5,
    val sourceCatalog: Double = 0.0,
    val freshThisYear: Double = 1.5,
    val freshLastYear: Double = 0.75,
    val qualityPivot: Double = 6.5,
    /** Bayesian shrink: a rating counts votes / (votes + this) of its distance from the pivot. */
    val qualityPriorVotes: Double = 300.0,
    /** Votes assumed for a rating whose source gives no count (add-on catalogs). */
    val assumedVoteCount: Int = 500,
    val qualityPerPoint: Double = 0.5,
    val qualityMin: Double = -1.0,
    val qualityMax: Double = 1.25,
    val listRankMax: Double = 0.5,
    val seenPenalty: Double = 6.0,
    val seenHalfLifeDays: Double = 7.0,
    val finishedPenalty: Double = 4.0,
    val inProgressPenalty: Double = 1.0,
    val jitterMax: Double = 0.5
)

data class FeedLearningWeights(
    val mainGenreMultiplier: Double = 1.5,
    /** Share of a watch or action delta that side genres get (Not interested has its own side delta). */
    val sideGenreMultiplier: Double = 0.3,
    val learnedClamp: Double = 10.0,
    val likeFraction: Double = 0.5,
    val likeDelta: Double = 1.0,
    val loveFraction: Double = 0.9,
    val loveDelta: Double = 2.5,
    val skipMs: Long = 4_000L,
    val skipFraction: Double = 0.15,
    val skipDelta: Double = -1.0,
    /** Whether the cold-start rate also speeds up skips (false: one early skip can't bury a genre). */
    val speedUpSkips: Boolean = true,
    val neutralDelta: Double = 0.5,
    val actionDelta: Double = 3.0,
    val notInterestedMainDelta: Double = -5.0,
    val notInterestedSideDelta: Double = -1.0,
    val typeAffinityPerPoint: Double = 0.05,
    val fastStartEvents: Int = 10,
    val fastStartRate: Double = 2.0,
    val warmStartEvents: Int = 25,
    val warmStartRate: Double = 1.5,
    val decayHalfLifeDays: Double = 45.0,
    val homeFocusMinDwellMs: Long = 3_000L,
    val homeFocusDelta: Double = 0.3,
    val homeFocusDailyCap: Double = 2.0
)

/** Slot positions are 1-based page positions. */
data class FeedAssemblyWeights(
    val pageSize: Int = 30,
    val exploreSlots: List<Int> = listOf(4, 11, 18, 25),
    val probeSlots: List<Int> = listOf(4, 7, 11, 14, 18, 21, 25, 28),
    val probeUntilEvents: Int = 10,
    val probeUntilGenreWeight: Double = 1.0,
    val exploreMaxWeight: Double = 1.0,
    val neverExploreAtOrBelow: Double = -3.5,
    val maxSameGenreRun: Int = 2,
    val maxGenreShare: Double = 0.4,
    val maxSameSeedRun: Int = 2,
    val noRepeatSlots: Int = 60,
    val coverageWindow: Int = 10,
    val coverageMaxWeight: Double = 0.0,
    val notInterestedBlockSlots: Int = 5
)
