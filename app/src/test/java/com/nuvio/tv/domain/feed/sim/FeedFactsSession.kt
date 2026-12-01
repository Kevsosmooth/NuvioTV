package com.nuvio.tv.domain.feed.sim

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
import com.nuvio.tv.domain.feed.rank.FeedTastePrior
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import kotlin.random.Random

/**
 * A persona's feed session without watch history over [titles] (the fixture with [FeedFixtureFacts] laid on), the same
 * loop as [FeedSimulator] (which is frozen to the plain catalog): play the queue head, learn from
 * the viewer, rebuild the queue ahead with the head pinned. [finish] plays a chosen title to the
 * end out of order, standing in for the viewer finishing it from anywhere in the app.
 */
class FeedFactsSession(
    persona: FeedPersona,
    seed: Int,
    private val titles: List<FeedCandidate>,
    private val weights: FeedWeights = FeedWeights.DEFAULT
) {
    private var nowMs: Long = FEED_TEST_NOW
    private val clock: () -> Long = { nowMs }
    private val scorer = FeedScorer(weights, clock, Random(seed))
    private val tasteProbe = FeedScorer(weights, clock, Random(0))
    private val learner = FeedLearner(weights, clock)
    private val assembler = FeedPageAssembler(weights)
    private val planner = FeedQueuePlanner(weights, assembler)
    private val planStages = FeedPlanStages(weights, clock)
    private val tastePrior = FeedTastePrior(weights, clock)
    private val followUp = FeedFollowUpState(weights)
    private val viewer = FeedViewer(persona, Random(seed * VIEWER_SEED_SALT + 1))
    private val rejected = persona.notInterested
    private val queue = mutableListOf<FeedScoredCandidate>()
    private val playedTitles = mutableListOf<FeedCandidate>()
    private var block: FeedGenreBlock? = null

    var profile: FeedProfile = learner.decay(FeedProfile())
        private set

    /** Every trailer played so far, in order, finished titles included. */
    val played: List<FeedCandidate>
        get() = playedTitles

    /** The planned queue ahead, pinned head first. */
    val upcoming: List<FeedCandidate>
        get() = queue.map { it.candidate }

    fun play(count: Int) = repeat(count) {
        if (queue.isEmpty()) rebuild()
        val current = queue.removeAt(0).candidate
        val reaction = viewer.react(current, rejected)
        show(current, reaction.events, reaction.watchedMs)
        block = planner.nextBlock(block, current.mainGenre.takeIf { reaction.notInterested })
        rebuild()
    }

    /** The viewer watches [title] to the end, wherever it sat in the queue. */
    fun finish(title: FeedCandidate) {
        if (queue.isEmpty()) rebuild()
        queue.removeAll { it.candidate.sharesAliasWith(title.ids) }
        val watchedMs = (FINISH_FRACTION * TRAILER_MS).toLong()
        show(title, listOf(FeedEvent.TrailerLeft(title, FINISH_FRACTION, watchedMs)), watchedMs)
        rebuild()
    }

    /** The page a fresh feed open would show for the current profile. */
    fun openPage(): List<FeedCandidate> =
        assembler.assemble(scorer.rank(titles, rankContext()), assemblyContext()).map { it.candidate }

    /**
     * The scorer's genre taste term for [title] under the current profile, type taste left out.
     * Uses its own scorer so probing never shifts the session's jitter draws.
     */
    fun genreTaste(title: FeedCandidate): Double {
        val context = FeedRankContext(profile.copy(typeAffinity = emptyMap()), genreWeights())
        return tasteProbe.breakdown(title, context, nowMs).taste
    }

    private fun show(title: FeedCandidate, events: List<FeedEvent>, watchedMs: Long) {
        playedTitles += title
        profile = learner.apply(profile, FeedEvent.TrailerShown(title))
        followUp.onShown(title)
        events.forEach { event ->
            profile = learner.apply(profile, event)
            if (followUp.trigger(event) == FeedFollowUpTrigger.FOLLOW) followUp.arm(title, emptyList(), titles)
        }
        nowMs += watchedMs + BETWEEN_TRAILERS_MS
    }

    private fun rebuild() {
        val signals = followUp.signals(FEED_TEST_NOW)
        val staged = planStages.apply(scorer.rank(titles, rankContext()), profile, signals, weights.assembly.pageSize)
        val rebuilt = planner.rebuild(
            staged.ranked,
            playedTitles,
            queue.take(PINNED),
            assemblyContext().copy(block = block, followUp = signals.followUp)
        )
        queue.clear()
        queue += rebuilt
    }

    /** No watch history: the blended weights are the learned ones. */
    private fun genreWeights(): Map<String, Double> = tastePrior.effectiveWeights(emptyMap(), profile)

    private fun rankContext(): FeedRankContext = FeedRankContext(profile, genreWeights())

    private fun assemblyContext(): FeedAssemblyContext = FeedAssemblyContext(
        genreWeights = genreWeights(),
        eventCount = profile.eventCount,
        hiddenIds = profile.hiddenIds
    )

    companion object {
        /** Trailers already buffered when the queue ahead is re-ranked. */
        const val PINNED = 1
        private const val FINISH_FRACTION = 0.95
        private const val TRAILER_MS = 150_000L
        private const val BETWEEN_TRAILERS_MS = 1_000L
        private const val VIEWER_SEED_SALT = 7_919
    }
}
