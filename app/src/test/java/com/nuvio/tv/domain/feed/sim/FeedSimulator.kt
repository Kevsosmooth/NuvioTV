package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.rank.FeedAssemblyContext
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedFollowUpState
import com.nuvio.tv.domain.feed.rank.FeedFollowUpTrigger
import com.nuvio.tv.domain.feed.rank.FeedGenreBlock
import com.nuvio.tv.domain.feed.rank.FeedLearner
import com.nuvio.tv.domain.feed.rank.FeedPageAssembler
import com.nuvio.tv.domain.feed.rank.FeedPlanStages
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedQueuePlanner
import com.nuvio.tv.domain.feed.rank.FeedRankContext
import com.nuvio.tv.domain.feed.rank.FeedScoredCandidate
import com.nuvio.tv.domain.feed.rank.FeedScorer
import com.nuvio.tv.domain.feed.rank.FeedSessionSignals
import com.nuvio.tv.domain.feed.rank.FeedTastePrior
import com.nuvio.tv.domain.feed.rank.FeedWeights
import kotlin.random.Random

/**
 * One persona's feed session over the fixture catalog, with an injected clock and seeded Randoms.
 *
 * The loop the feed screen is expected to run: open a queue (rank -> assemble); play the queue
 * head; feed the viewer's events to the learner; then rebuild the queue ahead from the whole
 * re-ranked pool with the head pinned (the buffered next trailer), blocking a "Not interested" main
 * genre for the next 5 slots. The plan stages (seen ledger, follow-up bias) run between rank and
 * assembly; [related] stands in for the follow-up fetch. [newVisit] leaves and reopens the feed.
 * [openPage] shows what a fresh feed open would look like right now without touching the session.
 */
class FeedSimulator(
    private val persona: FeedPersona,
    seed: Int,
    withHistory: Boolean = false,
    private val catalog: FeedFixtureCatalog = FeedFixtureCatalog.DEFAULT,
    startMs: Long = FEED_TEST_NOW,
    private val weights: FeedWeights = FeedWeights.DEFAULT,
    private val related: (FeedCandidate) -> List<FeedCandidate> = { emptyList() }
) {
    var nowMs: Long = startMs
        private set

    private val clock: () -> Long = { nowMs }
    private val scorer = FeedScorer(weights, clock, Random(seed))
    private val learner = FeedLearner(weights, clock)
    private val tastePrior = FeedTastePrior(weights, clock)
    private val assembler = FeedPageAssembler(weights)
    private val planner = FeedQueuePlanner(weights, assembler)
    private val planStages = FeedPlanStages(weights, clock)
    private var followUp = FeedFollowUpState(weights)
    private var visitStartMs: Long = startMs
    private val viewer = FeedViewer(persona, Random(seed * VIEWER_SEED_SALT + 1))
    private val prior: Map<String, Double> =
        if (withHistory) tastePrior.build(persona.historySeeds(startMs)) else emptyMap()
    private val rejected = persona.notInterested.toMutableSet()
    private val queue = mutableListOf<FeedScoredCandidate>()
    private val playedTitles = mutableListOf<FeedCandidate>()
    private val visitPlayed = mutableListOf<FeedCandidate>()
    private val presses = mutableListOf<Int>()
    private var block: FeedGenreBlock? = null

    var profile: FeedProfile = learner.decay(FeedProfile())
        private set

    /** The blended w[g] (prior + learned) the assembler sees right now. */
    val genreWeights: Map<String, Double>
        get() = tastePrior.effectiveWeights(prior, profile)

    /** Every trailer played so far, in order. */
    val played: List<FeedCandidate>
        get() = playedTitles

    /** The planned queue ahead, pinned head first (read-only, for bar tests). */
    val upcoming: List<FeedCandidate>
        get() = queue.map { it.candidate }

    /** The follow-up signals the next rebuild would see (boost in force, demotions). */
    val followUpSignals: FeedSessionSignals
        get() = followUp.signals(visitStartMs)

    /** Indexes into [played] of the trailers that got "Not interested". */
    val notInterestedAt: List<Int>
        get() = presses

    var reranks: Int = 0
        private set

    /** Re-ranks whose pinned head differed from the head before the re-rank. */
    var pinnedHeadChanges: Int = 0
        private set

    /** From now on the viewer presses "Not interested" on [genre] titles. */
    fun turnAgainst(genre: String) {
        rejected += genre
    }

    fun play(count: Int) = repeat(count) { step() }

    fun playUntilEvents(events: Int, maxPlays: Int) {
        while (profile.eventCount < events && playedTitles.size < maxPlays) step()
    }

    fun step(): FeedCandidate {
        if (queue.isEmpty()) rebuild()
        val current = queue.removeAt(0).candidate
        playedTitles += current
        visitPlayed += current
        profile = learner.apply(profile, FeedEvent.TrailerShown(current))
        followUp.onShown(current)
        val reaction = viewer.react(current, rejected)
        nowMs += reaction.watchedMs
        reaction.events.forEach { event ->
            profile = learner.apply(profile, event)
            if (followUp.trigger(event) == FeedFollowUpTrigger.FOLLOW) {
                followUp.arm(current, related(current), catalog.titles)
            }
        }
        nowMs += BETWEEN_TRAILERS_MS
        if (reaction.notInterested) presses += playedTitles.lastIndex
        block = planner.nextBlock(block, current.mainGenre.takeIf { reaction.notInterested })
        val pinnedBefore = queue.take(PINNED)
        rebuild()
        reranks++
        if (queue.take(PINNED) != pinnedBefore) pinnedHeadChanges++
        return current
    }

    /**
     * Leaves the feed for [gapMs] and opens it again: a new visit with an empty queue, no in-visit
     * history, no follow-up and no genre block, after the open-time decay.
     */
    fun newVisit(gapMs: Long) {
        nowMs += gapMs
        visitStartMs = nowMs
        queue.clear()
        visitPlayed.clear()
        block = null
        followUp = FeedFollowUpState(weights)
        profile = learner.decay(profile)
        rebuild()
    }

    /** The page a fresh feed open would show for the current profile. */
    fun openPage(): List<FeedScoredCandidate> =
        assembler.assemble(scorer.rank(catalog.titles, rankContext()), assemblyContext(emptyList()))

    /** Seen penalty [candidate] would carry [days] from now. */
    fun seenPenaltyAfter(candidate: FeedCandidate, days: Int): Double =
        scorer.breakdown(candidate, rankContext(), nowMs + days * FEED_TEST_DAY_MS).seen

    private fun rebuild() {
        val signals = followUp.signals(visitStartMs)
        val staged = planStages.apply(
            scorer.rank(catalog.titles, rankContext()),
            profile,
            signals,
            weights.assembly.pageSize
        )
        val rebuilt = planner.rebuild(
            staged.ranked,
            visitPlayed,
            queue.take(PINNED),
            assemblyContext(emptyList()).copy(block = block, followUp = signals.followUp)
        )
        queue.clear()
        queue += rebuilt
    }

    private fun rankContext(): FeedRankContext =
        FeedRankContext(profile, tastePrior.effectiveWeights(prior, profile))

    private fun assemblyContext(previous: List<FeedCandidate>): FeedAssemblyContext = FeedAssemblyContext(
        genreWeights = tastePrior.effectiveWeights(prior, profile),
        eventCount = profile.eventCount,
        hiddenIds = profile.hiddenIds,
        previous = previous
    )

    companion object {
        /** Trailers already buffered when the queue ahead is re-ranked. */
        const val PINNED = 1
        private const val BETWEEN_TRAILERS_MS = 1_000L
        private const val VIEWER_SEED_SALT = 7_919
    }
}
