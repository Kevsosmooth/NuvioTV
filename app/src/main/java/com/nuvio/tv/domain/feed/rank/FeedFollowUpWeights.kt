package com.nuvio.tv.domain.feed.rank

/**
 * Follow-up tuning. A trailer left at [finishFraction] or more (or a My List / Details action)
 * gives the next [slots] slots after the pinned head to titles related to it. A follow-up skipped
 * in under [skipDemoteMs] ends the boost and lowers its siblings' scores by [demotion] for the rest
 * of the session.
 */
data class FeedFollowUpWeights(
    val slots: Int = 5,
    val skipDemoteMs: Long = 4_000L,
    val finishFraction: Double = 0.9,
    val demotion: Double = 3.0
)
