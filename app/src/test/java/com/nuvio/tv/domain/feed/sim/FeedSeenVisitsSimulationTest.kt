package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import com.nuvio.tv.domain.feed.rank.FeedAssemblyContext
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedLearner
import com.nuvio.tv.domain.feed.rank.FeedPageAssembler
import com.nuvio.tv.domain.feed.rank.FeedPlanStages
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedRankContext
import com.nuvio.tv.domain.feed.rank.FeedScorer
import com.nuvio.tv.domain.feed.rank.FeedSeenOutcome
import com.nuvio.tv.domain.feed.rank.FeedSessionSignals
import com.nuvio.tv.domain.feed.rank.FeedTastePrior
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The seen ledger across feed visits: [VISITS] visits of [VISIT_PLAYS] plays, one day apart, over
 * the frozen fixture. Prints `SIM ...` lines like [FeedSimulationTest]; a failing bar means the
 * ledger needs tuning in FeedSeenWeights, never a lower bar.
 */
class FeedSeenVisitsSimulationTest {
    private val weights = FeedWeights.DEFAULT
    private val catalog = FeedFixtureCatalog.DEFAULT

    @Test
    fun `earlier-visit titles do not come back while at least 60 unseen remain`() {
        val failures = FeedPersona.ALL.mapNotNull { persona ->
            val values = perSeed("earlier-visit titles replayed while >= $MIN_UNSEEN unseen", persona) { seed ->
                earlierVisitRepeats(playVisits(FeedSimulator(persona, seed)), catalog.titles).toDouble()
            }
            values.describe().takeUnless { values.max == 0.0 }
        }
        assertNoFailures(failures)
    }

    @Test
    fun `trailer left on screen is not on the next visit's first page`() {
        val failures = FeedPersona.ALL.flatMap { persona ->
            val runs = (1..SEEDS).map { seed -> leftOnScreenRun(persona, seed) }
            seedValues("left-on trailer on next page 1 without its SHOWN entry", persona, runs.map { it.onPageWithout })
            val shown = seedValues("left-on trailer on next page 1 (SHOWN only)", persona, runs.map { it.onPageWith })
            val replay = seedValues("lockstep replay matched", persona, runs.map { it.replayMatched })
            listOfNotNull(
                shown.describe().takeUnless { shown.max == 0.0 },
                replay.describe().takeUnless { replay.min == 1.0 }
            )
        }
        assertNoFailures(failures)
    }

    @Test
    fun `catalogue cut to 40 still fills a page and finished titles come last`() {
        val small = FeedFixtureCatalog.generate(FeedFixtureCatalog.FIXTURE_SEED, SMALL_CATALOG)
        val failures = FeedPersona.ALL.flatMap { persona ->
            val later = (1..SEEDS).map { seed -> playVisits(FeedSimulator(persona, seed, catalog = small)).drop(1) }
            val fill = seedValues(
                "40 titles: fewest distinct titles in a later visit's first $VISIT_PLAYS",
                persona,
                later.map { visits -> visits.minOf { visit -> visit.plays.distinct().size }.toDouble() }
            )
            val early = seedValues(
                "40 titles: finished titles played before a non-finished one",
                persona,
                later.map { visits -> visits.sumOf { visit -> finishedTooEarly(visit) }.toDouble() }
            )
            seedValues(
                "40 titles: finished titles played in later visits",
                persona,
                later.map { visits -> visits.sumOf { visit -> visit.plays.count(visit::finishedBefore) }.toDouble() }
            )
            listOfNotNull(
                fill.describe().takeUnless { fill.min >= VISIT_PLAYS },
                early.describe().takeUnless { early.max == 0.0 }
            )
        }
        assertNoFailures(failures)
    }

    /** One visit: the profile and clock it opened with, and what it played. */
    private class Visit(val startProfile: FeedProfile, val startMs: Long, val plays: List<FeedCandidate>) {
        /** Finished on an earlier visit, by the ledger the visit opened with. */
        fun finishedBefore(title: FeedCandidate): Boolean = title.ids.any { id ->
            startProfile.seenLog[id]?.let { it.outcome == FeedSeenOutcome.FINISHED && it.atMs < startMs } == true
        }
    }

    private fun playVisits(sim: FeedSimulator): List<Visit> = (0 until VISITS).map { index ->
        if (index > 0) sim.newVisit(FEED_TEST_DAY_MS)
        val profile = sim.profile
        val startMs = sim.nowMs
        val before = sim.played.size
        sim.play(VISIT_PLAYS)
        Visit(profile, startMs, sim.played.drop(before))
    }

    /** Plays after the first visit of a title from an earlier visit, while >= [MIN_UNSEEN] titles were unseen. */
    private fun earlierVisitRepeats(visits: List<Visit>, titles: List<FeedCandidate>): Int {
        val playedIds = HashSet<String>()
        var repeats = 0
        visits.forEachIndexed { index, visit ->
            val earlier = HashSet(playedIds)
            visit.plays.forEach { title ->
                val unseen = titles.count { !it.sharesAliasWith(playedIds) }
                if (index > 0 && unseen >= MIN_UNSEEN && title.sharesAliasWith(earlier)) repeats++
                playedIds += title.ids
            }
        }
        return repeats
    }

    /** Finished titles a visit played while a non-finished title was still to come. */
    private fun finishedTooEarly(visit: Visit): Int {
        val lastOther = visit.plays.indexOfLast { !visit.finishedBefore(it) }
        return visit.plays.take(lastOther.coerceAtLeast(0)).count(visit::finishedBefore)
    }

    private class LeftOnScreenRun(val onPageWith: Double, val onPageWithout: Double, val replayMatched: Double)

    /**
     * Plays one visit, then makes the next trailer current and leaves on it (process death: only
     * TrailerShown is learned). The trailer is found by replaying the same seed one step further.
     */
    private fun leftOnScreenRun(persona: FeedPersona, seed: Int): LeftOnScreenRun {
        val sim = FeedSimulator(persona, seed).apply { play(VISIT_PLAYS) }
        val replay = FeedSimulator(persona, seed).apply { play(VISIT_PLAYS + 1) }
        val leftOn = replay.played.last()
        val leftAtMs = sim.nowMs
        val shown = FeedLearner(weights) { leftAtMs }.apply(sim.profile, FeedEvent.TrailerShown(leftOn))
        val openMs = leftAtMs + FEED_TEST_DAY_MS
        fun onPage(profile: FeedProfile) = if (nextVisitPage(profile, openMs, seed).any { it.sharesAliasWith(leftOn.ids) }) 1.0 else 0.0
        return LeftOnScreenRun(
            onPageWith = onPage(shown),
            onPageWithout = onPage(sim.profile),
            replayMatched = if (replay.played.take(VISIT_PLAYS) == sim.played) 1.0 else 0.0
        )
    }

    /** The first page a feed open at [openMs] assembles, the way [FeedSimulator] opens a visit. */
    private fun nextVisitPage(profile: FeedProfile, openMs: Long, seed: Int): List<FeedCandidate> {
        val clock = { openMs }
        val opened = FeedLearner(weights, clock).decay(profile)
        val genreWeights = FeedTastePrior(weights, clock).effectiveWeights(emptyMap(), opened)
        val ranked = FeedScorer(weights, clock, Random(seed)).rank(catalog.titles, FeedRankContext(opened, genreWeights))
        val signals = FeedSessionSignals(visitStartMs = openMs, followUp = null, demotions = emptyMap())
        val staged = FeedPlanStages(weights, clock).apply(ranked, opened, signals, weights.assembly.pageSize)
        val context = FeedAssemblyContext(genreWeights, opened.eventCount, opened.hiddenIds)
        return FeedPageAssembler(weights).assemble(staged.ranked, context).map { it.candidate }
    }

    private fun perSeed(metric: String, persona: FeedPersona, measure: (Int) -> Double): FeedSeedValues =
        seedValues(metric, persona, (1..SEEDS).map(measure))

    private fun seedValues(metric: String, persona: FeedPersona, values: List<Double>): FeedSeedValues =
        FeedSeedValues(metric, persona.name, values).report()

    private fun assertNoFailures(failures: List<String>) =
        assertTrue("seen-ledger simulation bar missed:\n" + failures.joinToString("\n"), failures.isEmpty())

    private companion object {
        const val SEEDS = 20
        const val VISITS = 3
        const val VISIT_PLAYS = 30
        const val MIN_UNSEEN = 60
        const val SMALL_CATALOG = 40
    }
}
