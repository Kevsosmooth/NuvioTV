package com.nuvio.tv.domain.feed.rank

/** What a feed event asks of the follow-up state: nothing, fetch titles related to it, or demote. */
enum class FeedFollowUpTrigger { NONE, FOLLOW, DEMOTE }

/** A follow-up in force: the next [slotsLeft] slots go to [ids] (aliases), found for [anchorName]. */
data class FeedFollowUpBoost(
    val anchorName: String,
    val ids: Set<String>,
    val slotsLeft: Int
)

/**
 * One session's follow-up state, shared by the session pool and the simulator. The caller passes
 * every feed event to [trigger]; on [FeedFollowUpTrigger.FOLLOW] it finds titles related to the
 * event's trailer and calls [arm] with them and the current pool; [onShown] counts each trailer
 * that becomes current. [signals] is what the next plan sees. For now nothing triggers and the
 * signals carry no boost and no demotions.
 */
class FeedFollowUpState(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    fun trigger(event: FeedEvent): FeedFollowUpTrigger = FeedFollowUpTrigger.NONE

    fun arm(anchor: FeedCandidate, related: List<FeedCandidate>, pool: List<FeedCandidate>) = Unit

    fun onShown(candidate: FeedCandidate) = Unit

    fun signals(visitStartMs: Long): FeedSessionSignals =
        FeedSessionSignals(visitStartMs = visitStartMs, followUp = null, demotions = emptyMap())
}
