package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.feedCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedLearnerTest {
    private var nowMs = FEED_TEST_NOW
    private val learner = FeedLearner(now = { nowMs })
    private val crimeThriller = feedCandidate("tt1", genres = listOf("crime", "thriller"), extraIds = setOf("tmdb:1"))

    /** Past the cold-start window, so the learning rate is 1. */
    private val warm = FeedProfile(eventCount = 30)

    private fun leave(profile: FeedProfile, fraction: Double, watchedMs: Long) =
        learner.apply(profile, FeedEvent.TrailerLeft(crimeThriller, fraction, watchedMs))

    private fun FeedProfile.weight(genre: String) = learnedGenreWeights[genre] ?: 0.0

    @Test
    fun `trailer watch signals nudge main genre x1_5 and side genres x0_3`() {
        val loved = leave(warm, 0.95, 60_000)
        val liked = leave(warm, 0.6, 40_000)
        val skipped = leave(warm, 0.05, 2_000)
        val neutral = leave(warm, 0.3, 10_000)

        assertEquals(3.75, loved.weight("crime"), 1e-9)
        assertEquals(0.75, loved.weight("thriller"), 1e-9)
        assertEquals(1.5, liked.weight("crime"), 1e-9)
        assertEquals(0.3, liked.weight("thriller"), 1e-9)
        assertEquals(-1.5, skipped.weight("crime"), 1e-9)
        assertEquals(-0.3, skipped.weight("thriller"), 1e-9)
        assertEquals(0.75, neutral.weight("crime"), 1e-9)
        assertEquals(0.15, neutral.weight("thriller"), 1e-9)
    }

    @Test
    fun `leaving a trailer marks every alias seen and counts one event`() {
        val after = leave(warm, 0.3, 10_000)

        assertEquals(mapOf("tt1" to FEED_TEST_NOW, "tmdb:1" to FEED_TEST_NOW), after.seenAtMs)
        assertEquals(31, after.eventCount)
    }

    @Test
    fun `cold start learns x2 for events 1-10 and x1_5 for events 11-25`() {
        assertEquals(3.0, leave(FeedProfile(eventCount = 0), 0.6, 40_000).weight("crime"), 1e-9)
        assertEquals(3.0, leave(FeedProfile(eventCount = 9), 0.6, 40_000).weight("crime"), 1e-9)
        assertEquals(2.25, leave(FeedProfile(eventCount = 10), 0.6, 40_000).weight("crime"), 1e-9)
        assertEquals(2.25, leave(FeedProfile(eventCount = 24), 0.6, 40_000).weight("crime"), 1e-9)
        assertEquals(1.5, leave(FeedProfile(eventCount = 25), 0.6, 40_000).weight("crime"), 1e-9)
        assertEquals(listOf(2.0, 2.0, 1.5, 1.5, 1.0), listOf(1, 10, 11, 25, 26).map(learner::learningRate))
    }

    @Test
    fun `watch now, my list and details add 3 x1_5 to the main genre and x0_3 to side genres`() {
        listOf(FeedActionKind.WATCH_NOW, FeedActionKind.MY_LIST, FeedActionKind.DETAILS).forEach { kind ->
            val after = learner.apply(warm, FeedEvent.Action(crimeThriller, kind))
            assertEquals(4.5, after.weight("crime"), 1e-9)
            assertEquals(0.9, after.weight("thriller"), 1e-9)
            assertTrue(after.typeAffinity.getValue("movie") > 0.0)
            assertEquals(31, after.eventCount)
        }
    }

    @Test
    fun `not interested hides every alias, main genre -5, side genres -1`() {
        val after = learner.apply(warm, FeedEvent.Action(crimeThriller, FeedActionKind.NOT_INTERESTED))

        assertEquals(setOf("tt1", "tmdb:1"), after.hiddenIds)
        assertEquals(-5.0, after.weight("crime"), 1e-9)
        assertEquals(-1.0, after.weight("thriller"), 1e-9)
        assertTrue(after.typeAffinity.getValue("movie") < 0.0)
        assertEquals(31, after.eventCount)
    }

    @Test
    fun `inherited genres learn at half strength`() {
        val inherited = crimeThriller.copy(genresInherited = true)
        val after = learner.apply(warm, FeedEvent.Action(inherited, FeedActionKind.DETAILS))

        assertEquals(2.25, after.weight("crime"), 1e-9)
        assertEquals(0.45, after.weight("thriller"), 1e-9)
    }

    @Test
    fun `learned weights and type affinity stay inside their clamps`() {
        val after = (1..20).fold(warm) { profile, _ ->
            learner.apply(profile, FeedEvent.Action(crimeThriller, FeedActionKind.WATCH_NOW))
        }

        assertEquals(10.0, after.weight("crime"), 1e-9)
        assertEquals(1.0, after.typeAffinity.getValue("movie"), 1e-9)
    }

    @Test
    fun `apply returns a new profile and leaves the input unchanged`() {
        val before = warm.copy(learnedGenreWeights = mapOf("crime" to 1.0))
        val after = leave(before, 0.6, 40_000)

        assertEquals(mapOf("crime" to 1.0), before.learnedGenreWeights)
        assertEquals(30, before.eventCount)
        assertEquals(2.5, after.weight("crime"), 1e-9)
    }

    @Test
    fun `decay halves learned taste every 45 days`() {
        val profile = FeedProfile(
            learnedGenreWeights = mapOf("crime" to 8.0, "comedy" to -2.0, "tiny" to 0.001),
            typeAffinity = mapOf("movie" to 0.8),
            lastDecayMs = FEED_TEST_NOW - 45 * FEED_TEST_DAY_MS
        )
        val decayed = learner.decay(profile)

        assertEquals(mapOf("crime" to 4.0, "comedy" to -1.0), decayed.learnedGenreWeights)
        assertEquals(0.4, decayed.typeAffinity.getValue("movie"), 1e-9)
        assertEquals(FEED_TEST_NOW, decayed.lastDecayMs)
    }

    @Test
    fun `decay halves affinity every 45 days and drops keys below 0_05`() {
        val profile = FeedProfile(
            affinity = mapOf("d:jane roe" to 3.0, "p:extra" to 0.08),
            lastDecayMs = FEED_TEST_NOW - 45 * FEED_TEST_DAY_MS
        )

        assertEquals(mapOf("d:jane roe" to 1.5), learner.decay(profile).affinity)
    }

    @Test
    fun `a finish also teaches the affinity of the title's director and franchise`() {
        val directed = crimeThriller.copy(directors = listOf("Jane Roe"), franchise = "saga")

        val after = learner.apply(warm, FeedEvent.TrailerLeft(directed, 0.95, 140_000))

        assertEquals(mapOf("d:jane roe" to 1.0, "f:saga" to 1.0), after.affinity)
    }

    @Test
    fun `first decay only stamps the time`() {
        val profile = FeedProfile(learnedGenreWeights = mapOf("crime" to 8.0))
        val decayed = learner.decay(profile)

        assertEquals(profile.learnedGenreWeights, decayed.learnedGenreWeights)
        assertEquals(FEED_TEST_NOW, decayed.lastDecayMs)
    }

    @Test
    fun `home focus needs 3 s of dwell and adds 0_3 to normalised genres without counting an event`() {
        val short = learner.apply(warm, FeedEvent.HomeFocus(listOf("Crime"), dwellMs = 2_999))
        val long = learner.apply(warm, FeedEvent.HomeFocus(listOf("Sci-Fi & Fantasy"), dwellMs = 3_000))

        assertSame(warm, short)
        assertEquals(0.3, long.weight("sci fi"), 1e-9)
        assertEquals(0.3, long.weight("fantasy"), 1e-9)
        assertEquals(30, long.eventCount)
    }

    @Test
    fun `home focus is capped at 2 per genre per day and resets the next day`() {
        val focus = FeedEvent.HomeFocus(listOf("Crime"), dwellMs = 5_000)
        val sameDay = (1..10).fold(warm) { profile, _ -> learner.apply(profile, focus) }

        assertEquals(2.0, sameDay.weight("crime"), 1e-9)

        nowMs = FEED_TEST_NOW + FEED_TEST_DAY_MS
        val nextDay = learner.apply(sameDay, focus)

        assertEquals(2.3, nextDay.weight("crime"), 1e-9)
        assertEquals(mapOf("crime" to 0.3), nextDay.homeFocusGains)
    }
}
