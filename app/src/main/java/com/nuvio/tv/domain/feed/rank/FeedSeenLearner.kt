package com.nuvio.tv.domain.feed.rank

/**
 * The seen side of learning, called from [FeedLearner.apply]. Both events stamp every alias in
 * [FeedProfile.seenAtMs] (the scorer's decaying seen term) and in the seen ledger
 * ([FeedProfile.seenLog]): [shown] writes SHOWN the moment a trailer becomes current, so the
 * trailer left on screen counts too; [left] then records how it ended, with the learner's own
 * thresholds: FINISHED from [FeedLearningWeights.loveFraction], SKIPPED under
 * [FeedLearningWeights.skipMs] and [FeedLearningWeights.skipFraction], else WATCHED. A FINISHED
 * title stays FINISHED. Every write prunes ledger entries older than [FeedSeenWeights.finishedDays],
 * past which no window applies.
 */
class FeedSeenLearner(
    feedWeights: FeedWeights = FeedWeights.DEFAULT,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val learning = feedWeights.learning
    private val seen = feedWeights.seen

    fun shown(profile: FeedProfile, event: FeedEvent.TrailerShown): FeedProfile =
        stamped(profile, event.candidate.ids, FeedSeenOutcome.SHOWN)

    fun left(profile: FeedProfile, event: FeedEvent.TrailerLeft): FeedProfile =
        stamped(profile, event.candidate.ids, outcomeOf(event))

    fun outcomeOf(event: FeedEvent.TrailerLeft): FeedSeenOutcome = when {
        event.watchedFraction >= learning.loveFraction -> FeedSeenOutcome.FINISHED
        event.watchedMs < learning.skipMs && event.watchedFraction < learning.skipFraction -> FeedSeenOutcome.SKIPPED
        else -> FeedSeenOutcome.WATCHED
    }

    private fun stamped(profile: FeedProfile, ids: Set<String>, outcome: FeedSeenOutcome): FeedProfile {
        val nowMs = now()
        val finishedBefore = ids.any { profile.seenLog[it]?.outcome == FeedSeenOutcome.FINISHED }
        val entry = FeedSeenEntry(nowMs, if (finishedBefore) FeedSeenOutcome.FINISHED else outcome)
        val kept = profile.seenLog.filterValues { FeedTime.daysBetween(it.atMs, nowMs) <= seen.finishedDays }
        return profile.copy(
            seenAtMs = profile.seenAtMs + ids.associateWith { nowMs },
            seenLog = kept + ids.associateWith { entry }
        )
    }
}
