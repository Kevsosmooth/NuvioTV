package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedScoredCandidate
import com.nuvio.tv.domain.feed.rank.FeedSlotKind
import com.nuvio.tv.domain.feed.sim.FeedSimulationMetrics.closestRepeat
import com.nuvio.tv.domain.feed.sim.FeedSimulationMetrics.countMainGenre
import com.nuvio.tv.domain.feed.sim.FeedSimulationMetrics.distinctMainGenres
import com.nuvio.tv.domain.feed.sim.FeedSimulationMetrics.likedShare
import com.nuvio.tv.domain.feed.sim.FeedSimulationMetrics.topGenreShare
import com.nuvio.tv.domain.feed.sim.FeedSimulationMetrics.trailersUntilRollingShare
import com.nuvio.tv.domain.feed.sim.FeedSimulationMetrics.tripleRuns
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Persona simulation of the trailer feed ranker. One test per metric of the "Simulation" table in
 * docs/plans/2026-11-27-trailer-feed-recipe.md; fixture and thresholds are frozen there. A failing
 * metric means the ranker needs tuning, never a lower bar. Each test prints its per-persona values
 * (`SIM ...` lines) so a run reports what it measured.
 */
class FeedSimulationTest {
    private val catalog = FeedFixtureCatalog.DEFAULT

    @Test
    fun `liked share in next 10 after 15 interactions is at least 0_6 and twice random`() {
        val failures = FeedPersona.ALL.mapNotNull { persona ->
            val random = catalog.shareWithMainGenre(persona.liked)
            val values = perSeed("liked share next 10 after 15 (random=%.3f)".format(Locale.US, random), persona) { seed ->
                val sim = FeedSimulator(persona, seed).apply { play(15) }
                likedShare(sim.openPage().titles().take(10), persona)
            }
            values.describe().takeUnless { values.mean >= 0.6 && values.mean >= 2 * random }
        }
        assertNoFailures(failures)
    }

    @Test
    fun `rolling liked share reaches 0_5 within 12 trailers on average and 20 at worst`() {
        val failures = FeedPersona.ALL.mapNotNull { persona ->
            val values = perSeed("trailers until rolling-$ROLLING_WINDOW liked share >= 0.5", persona) { seed ->
                val sim = FeedSimulator(persona, seed).apply { play(ROLLING_MAX_PLAYS) }
                (trailersUntilRollingShare(sim.played, persona, ROLLING_WINDOW, 0.5) ?: ROLLING_MAX_PLAYS + 1).toDouble()
            }
            values.describe().takeUnless { values.mean <= 12.0 && values.max <= 20.0 }
        }
        assertNoFailures(failures)
    }

    @Test
    fun `history prior alone fills half the first page with liked titles`() {
        val failures = FeedPersona.WITH_HISTORY.mapNotNull { persona ->
            val values = perSeed("history prior, 0 events: first page liked share", persona) { seed ->
                likedShare(FeedSimulator(persona, seed, withHistory = true).openPage().titles(), persona)
            }
            values.describe().takeUnless { values.min >= 0.5 }
        }
        assertNoFailures(failures)
    }

    @Test
    fun `30 comedy feed events outweigh a crime history in the next 10`() {
        val persona = FeedPersona.COMEDY_CONVERT
        val pages = (1..SEEDS).map { seed ->
            val sim = FeedSimulator(persona, seed, withHistory = true).apply { playUntilEvents(30, COMEDY_MAX_PLAYS) }
            assertTrue("seed $seed reached only ${sim.profile.eventCount} events", sim.profile.eventCount >= 30)
            sim.openPage().titles().take(10)
        }
        val comedy = seedValues("comedy in next 10", persona, pages.map { countMainGenre(it, "comedy").toDouble() })
        val crime = seedValues("crime in next 10", persona, pages.map { countMainGenre(it, "crime").toDouble() })
        val losing = comedy.values.indices.filterNot { comedy.values[it] > crime.values[it] }.map { it + 1 }
        assertNoFailures(if (losing.isEmpty()) emptyList() else listOf("comedy <= crime for seeds $losing"))
    }

    @Test
    fun `not interested keeps the genre out of the next 5 and nearly out of the next 20`() {
        val scenarios = listOf(
            NotInterestedScenario(FeedPersona.HORROR_HATER, "horror", turnAgainstAfter = null, requiredPresses = 0),
            NotInterestedScenario(FeedPersona.CRIME_THRILLER, "crime", NOT_INTERESTED_WARM_UP, requiredPresses = 2)
        )
        val failures = scenarios.flatMap { scenario ->
            val runs = (1..SEEDS).map { seed -> notInterestedRun(scenario, seed) }
            val label = "${scenario.genre} after Not interested"
            val presses = seedValues("$label: presses", scenario.persona, runs.map { it.presses.toDouble() })
            val next5 = seedValues("$label: in next 5 (worst press)", scenario.persona, runs.map { it.inNext5.toDouble() })
            val next20 = seedValues("$label: in next 20 after 2nd press", scenario.persona, runs.map { it.inNext20.toDouble() })
            listOfNotNull(
                presses.describe().takeUnless { presses.min >= scenario.requiredPresses },
                next5.describe().takeUnless { next5.max == 0.0 },
                next20.describe().takeUnless { next20.max <= 1.0 }
            )
        }
        assertNoFailures(failures)
    }

    @Test
    fun `pages and the played sequence stay diverse`() {
        val failures = FeedPersona.ALL.flatMap { persona ->
            val runs = (1..SEEDS).map { seed -> diversityRun(persona, seed) }
            val pageTriples = seedValues("pages: triple runs", persona, runs.map { it.pageTriples.toDouble() })
            val pageGenres = seedValues("pages: min main genres", persona, runs.map { it.pageMinGenres.toDouble() })
            val pageShare = seedValues("pages: max one-genre share", persona, runs.map { it.pageMaxShare })
            val playedTriples = seedValues("played 90: triple runs", persona, runs.map { it.playedTriples.toDouble() })
            val playedGenres = seedValues("played 90: min main genres per 30", persona, runs.map { it.playedMinGenres.toDouble() })
            val playedShare = seedValues("played 90: max one-genre share per 30", persona, runs.map { it.playedMaxShare })
            listOfNotNull(
                pageTriples.describe().takeUnless { pageTriples.max == 0.0 },
                pageGenres.describe().takeUnless { pageGenres.min >= 5.0 },
                pageShare.describe().takeUnless { pageShare.max <= 0.4 },
                playedTriples.describe().takeUnless { playedTriples.max == 0.0 },
                playedGenres.describe().takeUnless { playedGenres.min >= 5.0 },
                playedShare.describe().takeUnless { playedShare.max <= 0.4 }
            )
        }
        assertNoFailures(failures)
    }

    @Test
    fun `explore takes 3 to 5 of 30 once there are 10 events`() {
        val failures = FeedPersona.ALL.mapNotNull { persona ->
            val counts = (1..SEEDS).flatMap { seed ->
                val sim = FeedSimulator(persona, seed)
                listOf(15, 15).map { plays ->
                    sim.play(plays)
                    assertTrue("${persona.name} seed $seed has ${sim.profile.eventCount} events", sim.profile.eventCount >= 10)
                    sim.openPage().count { it.slot == FeedSlotKind.EXPLORE }.toDouble()
                }
            }
            val values = seedValues("explore slots per 30 (after 15 and 30 plays)", persona, counts)
            values.describe().takeUnless { values.min >= 3.0 && values.max <= 5.0 }
        }
        assertNoFailures(failures)
    }

    @Test
    fun `new user first page is varied and better rated than the catalog`() {
        val persona = FeedPersona.NEW_USER
        val pages = (1..SEEDS).map { seed -> FeedSimulator(persona, seed).openPage().titles() }
        val genres = seedValues("page 1 main genres", persona, pages.map { distinctMainGenres(it).toDouble() })
        val bar = catalog.meanRating + 0.3
        val ratings = seedValues(
            "page 1 mean rating (bar=%.3f)".format(Locale.US, bar),
            persona,
            pages.map { page -> page.mapNotNull { it.rating?.toDouble() }.average() }
        )
        assertNoFailures(
            listOfNotNull(
                genres.describe().takeUnless { genres.min >= 8.0 },
                ratings.describe().takeUnless { ratings.min >= bar }
            )
        )
    }

    @Test
    fun `seen trailers do not repeat within 60 slots and their penalty fades within 30 days`() {
        val failures = FeedPersona.ALL.flatMap { persona ->
            val sims = (1..SEEDS).map { seed -> FeedSimulator(persona, seed).apply { play(SESSION_PLAYS) } }
            val repeats = seedValues(
                "closest repeat distance in $SESSION_PLAYS plays (none=$SESSION_PLAYS)",
                persona,
                sims.map { (closestRepeat(it.played) ?: SESSION_PLAYS).toDouble() }
            )
            val penalties = seedValues(
                "max seen penalty 30 days later",
                persona,
                sims.map { sim -> sim.played.maxOf { sim.seenPenaltyAfter(it, 30) } }
            )
            listOfNotNull(
                repeats.describe().takeUnless { repeats.min > 60.0 },
                penalties.describe().takeUnless { penalties.max < 0.5 }
            )
        }
        assertNoFailures(failures)
    }

    @Test
    fun `re-ranking never changes the pinned head`() {
        val sessions = FeedPersona.ALL.flatMap { persona ->
            (1..SEEDS).map { seed -> FeedSimulator(persona, seed).apply { play(SESSION_PLAYS) } }
        }
        val notInterested = (1..SEEDS).map { seed ->
            FeedSimulator(FeedPersona.CRIME_THRILLER, seed, withHistory = true).apply {
                play(NOT_INTERESTED_WARM_UP)
                turnAgainst("crime")
                play(SESSION_PLAYS)
            }
        }
        val all = sessions + notInterested
        val reranks = all.sumOf { it.reranks }
        val changes = all.sumOf { it.pinnedHeadChanges }
        val presses = notInterested.sumOf { it.notInterestedAt.size }
        println("SIM pinned head: reranks=$reranks changes=$changes notInterestedPresses=$presses")
        assertTrue("no Not interested press happened", presses > 0)
        assertTrue("pinned head changed $changes times in $reranks re-ranks", reranks > 0 && changes == 0)
    }

    /**
     * [requiredPresses] is a setup check, not a metric: the strong-prior crime fan must press twice
     * so the 20-window follows a second press; the horror hater may never see horror at all.
     */
    private data class NotInterestedScenario(
        val persona: FeedPersona,
        val genre: String,
        val turnAgainstAfter: Int?,
        val requiredPresses: Int
    )

    private data class NotInterestedRun(val presses: Int, val inNext5: Int, val inNext20: Int)

    /**
     * Plays until the second "Not interested" on [NotInterestedScenario.genre] has 20 trailers after
     * it (or the play cap). Counts skip the pinned trailer that was already buffered at the press.
     * With only one press the 20-window follows the first press instead.
     */
    private fun notInterestedRun(scenario: NotInterestedScenario, seed: Int): NotInterestedRun {
        val sim = FeedSimulator(scenario.persona, seed, withHistory = true)
        scenario.turnAgainstAfter?.let { warmUp ->
            sim.play(warmUp)
            sim.turnAgainst(scenario.genre)
        }
        val cap = sim.played.size + NOT_INTERESTED_MAX_PLAYS
        while (sim.played.size < cap) {
            sim.step()
            val second = sim.notInterestedAt.getOrNull(1)
            if (second != null && sim.played.size >= second + 1 + FeedSimulator.PINNED + 20) break
        }
        val presses = sim.notInterestedAt
        fun after(press: Int, count: Int) = sim.played.drop(press + 1 + FeedSimulator.PINNED).take(count)
        val inNext5 = presses.maxOfOrNull { countMainGenre(after(it, 5), scenario.genre) } ?: 0
        val measured = presses.getOrNull(1) ?: presses.firstOrNull()
        val inNext20 = measured?.let { countMainGenre(after(it, 20), scenario.genre) } ?: 0
        return NotInterestedRun(presses.size, inNext5, inNext20)
    }

    private data class DiversityRun(
        val pageTriples: Int,
        val pageMinGenres: Int,
        val pageMaxShare: Double,
        val playedTriples: Int,
        val playedMinGenres: Int,
        val playedMaxShare: Double
    )

    /** Fresh pages at 0, 15 and 30 plays, plus the whole 90-trailer played sequence in pages of 30. */
    private fun diversityRun(persona: FeedPersona, seed: Int): DiversityRun {
        val sim = FeedSimulator(persona, seed)
        val pages = listOf(0, 15, 15).map { plays ->
            sim.play(plays)
            sim.openPage().titles()
        }
        sim.play(SESSION_PLAYS - sim.played.size)
        val playedPages = sim.played.chunked(30)
        return DiversityRun(
            pageTriples = pages.sumOf(::tripleRuns),
            pageMinGenres = pages.minOf(::distinctMainGenres),
            pageMaxShare = pages.maxOf(::topGenreShare),
            playedTriples = tripleRuns(sim.played),
            playedMinGenres = playedPages.minOf(::distinctMainGenres),
            playedMaxShare = playedPages.maxOf(::topGenreShare)
        )
    }

    private fun perSeed(metric: String, persona: FeedPersona, measure: (Int) -> Double): FeedSeedValues =
        seedValues(metric, persona, (1..SEEDS).map(measure))

    private fun seedValues(metric: String, persona: FeedPersona, values: List<Double>): FeedSeedValues =
        FeedSeedValues(metric, persona.name, values).report()

    private fun List<FeedScoredCandidate>.titles(): List<FeedCandidate> = map { it.candidate }

    private fun assertNoFailures(failures: List<String>) =
        assertTrue("frozen simulation bar missed:\n" + failures.joinToString("\n"), failures.isEmpty())

    private companion object {
        const val SEEDS = 20
        const val ROLLING_WINDOW = 10
        const val ROLLING_MAX_PLAYS = 40
        const val COMEDY_MAX_PLAYS = 200
        const val SESSION_PLAYS = 90
        const val NOT_INTERESTED_WARM_UP = 12
        const val NOT_INTERESTED_MAX_PLAYS = 100
    }
}
