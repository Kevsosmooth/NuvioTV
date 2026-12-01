package com.nuvio.tv.domain.feed.rank

/**
 * Seen-ledger windows and catch-up limits. A title from an earlier visit cools for the window of
 * its last outcome ([shownDays] left on screen, [watchedDays], [skippedDays]); a finished one is
 * held back for [finishedDays]. Cooling titles only fill in behind fresh ones, [coolingPenalty]
 * below them, and finished ones only when fresh plus cooling still cannot fill a plan,
 * [finishedPenalty] below everything. A plan with fewer than [minFresh] fresh titles asks for
 * another page, at most [maxCatchUpPages] per feed open.
 */
data class FeedSeenWeights(
    val shownDays: Double = 3.0,
    val watchedDays: Double = 14.0,
    val skippedDays: Double = 30.0,
    val finishedDays: Double = 180.0,
    val minFresh: Int = 10,
    val maxCatchUpPages: Int = 3,
    val coolingPenalty: Double = 1_000.0,
    val finishedPenalty: Double = 2_000.0
)
