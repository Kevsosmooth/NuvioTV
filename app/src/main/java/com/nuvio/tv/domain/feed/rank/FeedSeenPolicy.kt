package com.nuvio.tv.domain.feed.rank

/**
 * Applies the seen ledger ([FeedProfile.seenLog]) to a ranked pool at plan time, counting only
 * entries from before [apply]'s visitStartMs so a visit never reacts to its own plays (in-visit
 * repeats are the assembler's no-repeat rule). Each title falls in one tier by its entries over
 * all aliases: finished (a FINISHED entry inside [FeedSeenWeights.finishedDays]), cooling (any
 * other entry inside its outcome's window) or fresh. Hidden titles are dropped, so they never
 * count as fresh.
 *
 * - At least `wanted` fresh titles: only the fresh ones, in ranked order.
 * - Fewer: fresh, then cooling [FeedSeenWeights.coolingPenalty] lower; finished ones join
 *   [FeedSeenWeights.finishedPenalty] lower, marked [FeedScoredCandidate.lastResort], only while
 *   fresh plus cooling are still short.
 *
 * freshShort is fewer than [FeedSeenWeights.minFresh] fresh titles.
 */
class FeedSeenPolicy(
    feedWeights: FeedWeights = FeedWeights.DEFAULT,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val weights = feedWeights.seen

    fun apply(
        ranked: List<FeedScoredCandidate>,
        profile: FeedProfile,
        visitStartMs: Long,
        wanted: Int
    ): FeedStagedRanking {
        val nowMs = now()
        val tiers = ranked
            .filterNot { it.candidate.sharesAliasWith(profile.hiddenIds) }
            .groupBy { tierOf(it.candidate, profile.seenLog, visitStartMs, nowMs) }
        val fresh = tiers[SeenTier.FRESH].orEmpty()
        val freshShort = fresh.size < weights.minFresh
        if (fresh.size >= wanted) return FeedStagedRanking(fresh, freshShort)
        val withCooling = fresh + tiers[SeenTier.COOLING].orEmpty().lowered(weights.coolingPenalty)
        if (withCooling.size >= wanted) return FeedStagedRanking(withCooling, freshShort)
        val finished = tiers[SeenTier.FINISHED].orEmpty()
            .lowered(weights.finishedPenalty)
            .map { it.copy(lastResort = true) }
        return FeedStagedRanking(withCooling + finished, freshShort)
    }

    private fun tierOf(
        candidate: FeedCandidate,
        log: Map<String, FeedSeenEntry>,
        visitStartMs: Long,
        nowMs: Long
    ): SeenTier {
        val active = candidate.ids
            .mapNotNull(log::get)
            .filter { it.atMs < visitStartMs && FeedTime.daysBetween(it.atMs, nowMs) < windowDays(it.outcome) }
        return when {
            active.any { it.outcome == FeedSeenOutcome.FINISHED } -> SeenTier.FINISHED
            active.isNotEmpty() -> SeenTier.COOLING
            else -> SeenTier.FRESH
        }
    }

    private fun windowDays(outcome: FeedSeenOutcome): Double = when (outcome) {
        FeedSeenOutcome.SHOWN -> weights.shownDays
        FeedSeenOutcome.WATCHED -> weights.watchedDays
        FeedSeenOutcome.SKIPPED -> weights.skippedDays
        FeedSeenOutcome.FINISHED -> weights.finishedDays
    }

    private fun List<FeedScoredCandidate>.lowered(penalty: Double): List<FeedScoredCandidate> =
        map { it.copy(score = it.score - penalty) }

    private enum class SeenTier { FRESH, COOLING, FINISHED }
}
