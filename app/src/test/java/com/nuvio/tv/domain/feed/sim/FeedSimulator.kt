package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.rank.FeedAssemblyContext
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedGenreBlock
import com.nuvio.tv.domain.feed.rank.FeedLearner
import com.nuvio.tv.domain.feed.rank.FeedPageAssembler
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedRankContext
import com.nuvio.tv.domain.feed.rank.FeedScoredCandidate
import com.nuvio.tv.domain.feed.rank.FeedScorer
import com.nuvio.tv.domain.feed.rank.FeedTastePrior
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import kotlin.random.Random

/**
 * One persona's feed session over the fixture catalog, with an injected clock and seeded Randoms.
 *
 * The loop the feed screen is expected to run: open a page of 30 (rank -> assemble); play the queue
 * head; feed the viewer's events to the learner; re-rank the queue ahead with the head pinned (the
 * buffered next trailer), blocking a "Not interested" main genre for the next 5 slots; append a
 * freshly assembled page when 10 or fewer remain. [openPage] shows what a fresh feed open would
 * look like right now without touching the session.
 */
class FeedSimulator(
    private val persona: FeedPersona,
    seed: Int,
    withHistory: Boolean = false,
    private val catalog: FeedFixtureCatalog = FeedFixtureCatalog.DEFAULT,
    startMs: Long = FEED_TEST_NOW,
    private val weights: FeedWeights = FeedWeights.DEFAULT
) {
    var nowMs: Long = startMs
        private set

    private val clock: () -> Long = { nowMs }
    private val scorer = FeedScorer(weights, clock, Random(seed))
    private val learner = FeedLearner(weights, clock)
    private val tastePrior = FeedTastePrior(weights, clock)
    private val assembler = FeedPageAssembler(weights)
    private val viewer = FeedViewer(persona, Random(seed * VIEWER_SEED_SALT + 1))
    private val prior: Map<String, Double> =
        if (withHistory) tastePrior.build(persona.historySeeds(startMs)) else emptyMap()
    private val rejected = persona.notInterested.toMutableSet()
    private val queue = mutableListOf<FeedScoredCandidate>()
    private val playedTitles = mutableListOf<FeedCandidate>()
    private val presses = mutableListOf<Int>()
    private var block: FeedGenreBlock? = null

    var profile: FeedProfile = learner.decay(FeedProfile())
        private set

    /** Every trailer played so far, in order. */
    val played: List<FeedCandidate>
        get() = playedTitles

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
        if (queue.size <= REFILL_AT_OR_BELOW) refill()
        val current = queue.removeAt(0).candidate
        playedTitles += current
        val reaction = viewer.react(current, rejected)
        nowMs += reaction.watchedMs
        reaction.events.forEach { profile = learner.apply(profile, it) }
        nowMs += BETWEEN_TRAILERS_MS
        if (reaction.notInterested) presses += playedTitles.lastIndex
        rerank(if (reaction.notInterested) current.mainGenre else null)
        return current
    }

    /** The page a fresh feed open would show for the current profile. */
    fun openPage(): List<FeedScoredCandidate> =
        assembler.assemble(scorer.rank(catalog.titles, rankContext()), assemblyContext(emptyList()))

    /** Seen penalty [candidate] would carry [days] from now. */
    fun seenPenaltyAfter(candidate: FeedCandidate, days: Int): Double =
        scorer.breakdown(candidate, rankContext(), nowMs + days * FEED_TEST_DAY_MS).seen

    private fun refill() {
        val pool = catalog.titles.filterNot { title -> queue.any { title.sharesAliasWith(it.candidate.ids) } }
        val previous = playedTitles + queue.map { it.candidate }
        queue += assembler.assemble(scorer.rank(pool, rankContext()), assemblyContext(previous))
    }

    private fun rerank(blockedGenre: String?) {
        val pinnedBefore = queue.take(PINNED)
        val carriedBlock = if (blockedGenre == null) block?.let { it.copy(slots = it.slots - 1) } else null
        val context = assemblyContext(playedTitles).copy(block = carriedBlock?.takeIf { it.slots > 0 })
        val scoreContext = rankContext()
        val reranked = assembler.rerankAhead(queue.toList(), PINNED, blockedGenre, context) {
            scorer.score(it, scoreContext)
        }
        block = blockedGenre?.let { FeedGenreBlock(it, weights.assembly.notInterestedBlockSlots) } ?: context.block
        reranks++
        if (reranked.take(PINNED) != pinnedBefore) pinnedHeadChanges++
        queue.clear()
        queue += reranked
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
        private const val REFILL_AT_OR_BELOW = 10
        private const val BETWEEN_TRAILERS_MS = 1_000L
        private const val VIEWER_SEED_SALT = 7_919
    }
}
