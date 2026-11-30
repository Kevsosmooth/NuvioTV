package com.nuvio.tv.domain.feed.rank

/**
 * Person and franchise affinity tuning. Score terms: [franchiseWeight], [directorWeight] and
 * [castWeight] times the learned value, summed and clamped to +-[scoreClamp]; all 0.0 for now, so
 * affinity does not move the score. Learning deltas per event, cast at [castScale] for its first
 * [castNames] names, each key clamped to +-[keyClamp], pruned below [pruneBelow] and capped at
 * [maxKeys] keys.
 */
data class FeedAffinityWeights(
    val franchiseWeight: Double = 0.0,
    val directorWeight: Double = 0.0,
    val castWeight: Double = 0.0,
    val scoreClamp: Double = 3.0,
    val finishDelta: Double = 1.0,
    val myListDelta: Double = 1.5,
    val detailsDelta: Double = 1.0,
    val watchNowDelta: Double = 2.0,
    val watchedFraction: Double = 0.5,
    val watchedDelta: Double = 0.4,
    val skipDelta: Double = -0.5,
    val notInterestedDelta: Double = -2.0,
    val castScale: Double = 0.5,
    val castNames: Int = 4,
    val keyClamp: Double = 6.0,
    val pruneBelow: Double = 0.05,
    val maxKeys: Int = 300
)

/**
 * Learns [FeedProfile.affinity] from feed events. Returns the profile unchanged for now; every
 * event already passes through it from [FeedLearner.apply].
 */
class FeedAffinityLearner {
    fun learn(profile: FeedProfile, event: FeedEvent): FeedProfile = profile
}
