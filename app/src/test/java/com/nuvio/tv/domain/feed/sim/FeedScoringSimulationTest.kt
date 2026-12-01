package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.rank.FeedAffinityWeights
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedRankContext
import com.nuvio.tv.domain.feed.rank.FeedScorer
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import java.util.Locale
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Scoring bars of feed v2 over the frozen fixture with [FeedFixtureFacts] laid on (directors,
 * franchises), driven by [FeedFactsSession]. Prints `SIM ...` lines like [FeedSimulationTest]; a
 * failing bar means tuning the scoring weights, never a lower bar.
 */
class FeedScoringSimulationTest {
    private val weights = FeedWeights.DEFAULT
    private val titles = FeedFixtureFacts.withFacts()

    @Test
    fun `no franchise or director plays twice in a row over 3 pages`() {
        val failures = FeedPersona.ALL.flatMap { persona ->
            val sessions = (1..SEEDS).map { seed ->
                val session = FeedFactsSession(persona, seed, titles, weights)
                val pages = listOf(0, PAGE / 2, PAGE / 2).map { plays ->
                    session.play(plays)
                    session.openPage()
                }
                session.play(3 * PAGE - session.played.size)
                pages to session.played
            }
            val pagePairs = seedValues("pages: adjacent same franchise/director", persona, sessions.map { (pages, _) ->
                pages.sumOf(::creatorPairs).toDouble()
            })
            val playedPairs = seedValues("played 90: adjacent same franchise/director", persona, sessions.map { (_, played) ->
                creatorPairs(played).toDouble()
            })
            listOfNotNull(
                pagePairs.describe().takeUnless { pagePairs.max == 0.0 },
                playedPairs.describe().takeUnless { playedPairs.max == 0.0 }
            )
        }
        assertNoFailures(failures)
    }

    @Test
    fun `finishing one director's titles shows that director outside skipped genres at twice the base rate in the next 20 averaged over personas`() {
        val noAffinity = weights.copy(affinity = FeedAffinityWeights(franchiseWeight = 0.0, directorWeight = 0.0, castWeight = 0.0))
        val perPersona = FeedPersona.ALL.map { persona ->
            val runs = (1..SEEDS).mapNotNull { seed -> directorRun(persona, seed, weights) }
            val control = (1..SEEDS).mapNotNull { seed -> directorRun(persona, seed, noAffinity) }
            assertTrue("no seed with eligible director titles for ${persona.name}", runs.isNotEmpty() && control.isNotEmpty())
            val base = seedValues("director titles (taste >= 0) expected in next $NEXT at base rate", persona, runs.map { it.expected })
            val seen = seedValues("director titles (taste >= 0) in next $NEXT after $FINISHES finishes", persona, runs.map { it.count })
            seedValues("director titles (taste >= 0) in next $NEXT, affinity off (control)", persona, control.map { it.count })
            seen.mean to base.mean
        }
        val seenMean = perPersona.map { it.first }.average()
        val baseMean = perPersona.map { it.second }.average()
        val summary = String.format(
            Locale.US,
            "SIM director lift, mean over personas: seen=%.3f base=%.3f needed=%.3f",
            seenMean,
            baseMean,
            DIRECTOR_LIFT * baseMean
        ).also(::println)
        assertNoFailures(listOfNotNull(summary.takeUnless { seenMean >= DIRECTOR_LIFT * baseMean }))
    }

    @Test
    fun `a 9_0 from 12 votes ranks below a 7_8 from 5000 in every draw`() {
        val thin = ratedTitle("thin", 9.0f, 12)
        val proven = ratedTitle("proven", 7.8f, 5_000)
        val share = seedValues("9.0/12 votes above 7.8/5000 votes", FeedPersona.NEW_USER, (1..SEEDS).map { seed ->
            winShare(thin, proven, seed)
        })
        assertNoFailures(listOfNotNull(share.describe().takeUnless { share.max == 0.0 }))
    }

    @Test
    fun `an 8_0 outranks a 5_0 of the same genre and source in 95 percent of draws`() {
        val failures = listOf(null, 1_000).mapNotNull { votes ->
            val label = "8.0 above 5.0, votes=${votes ?: "unknown"}"
            val share = seedValues(label, FeedPersona.NEW_USER, (1..SEEDS).map { seed ->
                winShare(ratedTitle("good", 8.0f, votes), ratedTitle("poor", 5.0f, votes), seed)
            })
            share.describe().takeUnless { share.min >= MIN_WIN_SHARE }
        }
        assertNoFailures(failures)
    }

    private class DirectorRun(val count: Double, val expected: Double)

    /**
     * Plays [WARM_UP] trailers, then the viewer finishes [FINISHES] titles of one director none of
     * whose titles were shown yet (picked by [seed]). Counts that director's titles in the [NEXT]
     * planned slots after the pinned head, against the count a random draw from the unseen titles
     * would give. Both sides count only the director's titles outside genres the viewer skips
     * (learned genre taste >= 0): a disliked genre outweighing a liked director is intended, and
     * the bar is judged on the mean over personas, since a fresh viewer's few loved genres
     * outscore a liked director in neutral genres (Kevin 2026-12-01). Null when the director has
     * no such unseen title for this seed.
     */
    private fun directorRun(persona: FeedPersona, seed: Int, runWeights: FeedWeights): DirectorRun? {
        val session = FeedFactsSession(persona, seed, titles, runWeights).apply { play(WARM_UP) }
        val shownIds = (session.played + session.upcoming.take(FeedFactsSession.PINNED)).flatMapTo(HashSet()) { it.ids }
        val directors = titles.groupBy { it.directors.first() }
            .filterValues { group -> group.size == FeedFixtureFacts.PER_DIRECTOR && group.none { it.sharesAliasWith(shownIds) } }
            .keys.sorted()
        val director = directors[seed % directors.size]
        titles.filter { it.directors.first() == director }.take(FINISHES).forEach(session::finish)
        val recent = session.played + session.upcoming.take(FeedFactsSession.PINNED)
        val recentIds = recent.flatMapTo(HashSet()) { it.ids }
        val unseen = titles.filterNot { it.sharesAliasWith(recentIds) || it.sharesAliasWith(session.profile.hiddenIds) }
        val eligible = { title: FeedCandidate -> title.directors.first() == director && session.genreTaste(title) >= 0.0 }
        val eligibleUnseen = unseen.count(eligible)
        if (eligibleUnseen == 0) return null
        val next = session.upcoming.drop(FeedFactsSession.PINNED).take(NEXT)
        return DirectorRun(
            count = next.count(eligible).toDouble(),
            expected = NEXT * eligibleUnseen.toDouble() / unseen.size
        )
    }

    /** Share of [DRAWS] jittered rankings in which [first] scores above [second]. */
    private fun winShare(first: FeedCandidate, second: FeedCandidate, seed: Int): Double {
        val scorer = FeedScorer(weights, { FEED_TEST_NOW }, Random(seed))
        val context = FeedRankContext(FeedProfile(), emptyMap())
        val wins = (1..DRAWS).count { scorer.rank(listOf(first, second), context).first().candidate == first }
        return wins.toDouble() / DRAWS
    }

    private fun ratedTitle(id: String, rating: Float, votes: Int?): FeedCandidate =
        titles.first().copy(ids = setOf("rated:$id"), name = id, rating = rating, voteCount = votes)

    /** Positions where a title shares a franchise or a director with the one before it. */
    private fun creatorPairs(items: List<FeedCandidate>): Int = (1 until items.size).count { index ->
        val (before, after) = items[index - 1] to items[index]
        (before.franchise != null && before.franchise == after.franchise) ||
            before.directors.any { it in after.directors }
    }

    private fun seedValues(metric: String, persona: FeedPersona, values: List<Double>): FeedSeedValues =
        FeedSeedValues(metric, persona.name, values).report()

    private fun assertNoFailures(failures: List<String>) =
        assertTrue("scoring simulation bar missed:\n" + failures.joinToString("\n"), failures.isEmpty())

    private companion object {
        const val SEEDS = 20
        const val PAGE = 30
        const val WARM_UP = 15
        const val FINISHES = 3
        const val NEXT = 20
        const val DIRECTOR_LIFT = 2.0
        const val DRAWS = 200
        const val MIN_WIN_SHARE = 0.95
    }
}
