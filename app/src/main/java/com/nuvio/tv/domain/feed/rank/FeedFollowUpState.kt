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
 * that becomes current and must run before that trailer's events. [signals] is what the next plan
 * sees. [FeedFollowUpTrigger.DEMOTE] is applied here; the caller has nothing to do for it.
 *
 * The latest arm keeps its members (every related title, or in-pool neighbour, it drew from) apart
 * from the boosted titles not yet shown, because a member is shown before its skip arrives.
 */
class FeedFollowUpState(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    private val weights = feedWeights.followUp
    private val shownIds = HashSet<String>()
    private val demotions = HashMap<String, Double>()
    private var armPool: List<FeedCandidate> = emptyList()
    private var anchorName = ""
    private var members: List<FeedCandidate> = emptyList()
    private val pending = mutableListOf<FeedCandidate>()
    private var slotsLeft = 0
    private var shownSinceArm = 0

    /** FOLLOW on a finish, My List or Details; DEMOTE (applied at once) on a fast skip of a follow-up. */
    fun trigger(event: FeedEvent): FeedFollowUpTrigger = when (event) {
        is FeedEvent.TrailerLeft -> when {
            event.watchedFraction >= weights.finishFraction -> FeedFollowUpTrigger.FOLLOW
            event.watchedMs < weights.skipDemoteMs && isFollowUp(event.candidate) -> {
                demote(event.candidate)
                FeedFollowUpTrigger.DEMOTE
            }
            else -> FeedFollowUpTrigger.NONE
        }
        is FeedEvent.Action -> when (event.kind) {
            FeedActionKind.MY_LIST, FeedActionKind.DETAILS -> FeedFollowUpTrigger.FOLLOW
            FeedActionKind.WATCH_NOW, FeedActionKind.NOT_INTERESTED -> FeedFollowUpTrigger.NONE
        }
        is FeedEvent.TrailerShown, is FeedEvent.HomeFocus -> FeedFollowUpTrigger.NONE
    }

    /**
     * Boosts [related] titles, or [pool] neighbours of [anchor] when [related] is empty, minus the
     * anchor, every title shown this session and every demoted title. With nothing left the boost
     * already in force stays.
     */
    fun arm(anchor: FeedCandidate, related: List<FeedCandidate>, pool: List<FeedCandidate>) {
        armPool = related + pool
        val drawnFrom = related.ifEmpty { pool.filter { isNeighbour(anchor, it) } }
            .filterNot { it.sharesAliasWith(anchor.ids) }
        val boosted = drawnFrom.filterNot { it.sharesAliasWith(shownIds) || it.sharesAliasWith(demotions.keys) }
        if (boosted.isEmpty()) return
        anchorName = anchor.name
        members = drawnFrom
        pending.clear()
        pending += boosted
        slotsLeft = weights.slots
        shownSinceArm = 0
    }

    fun onShown(candidate: FeedCandidate) {
        shownIds += candidate.ids
        shownSinceArm++
        if (pending.removeAll { it.sharesAliasWith(candidate.ids) }) slotsLeft--
    }

    fun signals(visitStartMs: Long): FeedSessionSignals =
        FeedSessionSignals(visitStartMs = visitStartMs, followUp = activeBoost(), demotions = demotions.toMap())

    private fun activeBoost(): FeedFollowUpBoost? {
        val active = slotsLeft > 0 && shownSinceArm < weights.slots + weights.extraShown && pending.isNotEmpty()
        if (!active) return null
        return FeedFollowUpBoost(anchorName, pending.flatMapTo(HashSet()) { it.ids }, slotsLeft)
    }

    private fun isFollowUp(title: FeedCandidate): Boolean =
        title.followUpOf != null || isMember(title)

    private fun isMember(title: FeedCandidate): Boolean = members.any { it.sharesAliasWith(title.ids) }

    /**
     * Ends the boost when [skipped] is one of its members and demotes its siblings: those members,
     * plus remembered pool titles sharing its follow-up anchor, seed or franchise.
     */
    private fun demote(skipped: FeedCandidate) {
        val armedWith = if (isMember(skipped)) members else emptyList()
        if (armedWith.isNotEmpty()) pending.clear()
        val keyed = armPool.filter { other ->
            sameKey(other.followUpOf, skipped.followUpOf) || sameKey(other.seedName, skipped.seedName) ||
                sameKey(other.franchise, skipped.franchise)
        }
        val siblings = (armedWith + keyed).filterNot { it.sharesAliasWith(skipped.ids) }
        siblings.forEach { sibling -> sibling.ids.forEach { demotions[it] = weights.demotion } }
        pending.removeAll { it.sharesAliasWith(demotions.keys) }
    }

    private fun sameKey(a: String?, b: String?): Boolean = a != null && a == b

    /** Same main genre plus one more shared genre, or the same known franchise. */
    private fun isNeighbour(anchor: FeedCandidate, other: FeedCandidate): Boolean {
        if (sameKey(anchor.franchise, other.franchise)) return true
        val main = anchor.mainGenre ?: return false
        return other.mainGenre == main && anchor.genres.drop(1).any { it != main && it in other.genres }
    }
}
