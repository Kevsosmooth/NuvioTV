package com.nuvio.tv.domain.feed.rank

/**
 * The seen side of learning, called from [FeedLearner.apply]: [left] stamps every alias of the
 * left trailer in [FeedProfile.seenAtMs] (the scorer's decaying seen term); [shown] runs the moment
 * a trailer becomes current and leaves the profile unchanged for now.
 */
class FeedSeenLearner(
    feedWeights: FeedWeights = FeedWeights.DEFAULT,
    private val now: () -> Long = System::currentTimeMillis
) {
    fun shown(profile: FeedProfile, event: FeedEvent.TrailerShown): FeedProfile = profile

    fun left(profile: FeedProfile, event: FeedEvent.TrailerLeft): FeedProfile {
        val nowMs = now()
        return profile.copy(seenAtMs = profile.seenAtMs + event.candidate.ids.associateWith { nowMs })
    }
}
