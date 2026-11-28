package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedTastePriorTest {
    private val prior = FeedTastePrior(now = { FEED_TEST_NOW })

    @Test
    fun `seed states weight genres and the top genre scales to 4`() {
        val built = prior.build(
            listOf(
                FeedPriorSeed(listOf("crime", "thriller"), strength = 1.0, lastActivityMs = FEED_TEST_NOW),
                FeedPriorSeed(listOf("comedy"), strength = 0.8, lastActivityMs = FEED_TEST_NOW)
            )
        )

        assertEquals(4.0, built.getValue("crime"), 1e-9)
        assertEquals(2.4, built.getValue("thriller"), 1e-9)
        assertEquals(3.2, built.getValue("comedy"), 1e-9)
    }

    @Test
    fun `older seeds count less, halving every 90 days`() {
        val built = prior.build(
            listOf(
                FeedPriorSeed(listOf("crime"), strength = 1.0, lastActivityMs = FEED_TEST_NOW - 90 * FEED_TEST_DAY_MS),
                FeedPriorSeed(listOf("drama"), strength = 1.0, lastActivityMs = FEED_TEST_NOW)
            )
        )

        assertEquals(4.0, built.getValue("drama"), 1e-9)
        assertEquals(2.0, built.getValue("crime"), 1e-9)
    }

    @Test
    fun `no seeds or no genres gives an empty prior`() {
        assertTrue(prior.build(emptyList()).isEmpty())
        assertTrue(prior.build(listOf(FeedPriorSeed(emptyList(), 1.0, FEED_TEST_NOW))).isEmpty())
    }

    @Test
    fun `alpha falls with events and floors at 0_3`() {
        assertEquals(1.0, prior.alpha(0), 1e-9)
        assertEquals(0.5, prior.alpha(20), 1e-9)
        assertEquals(0.3, prior.alpha(28), 1e-9)
        assertEquals(0.3, prior.alpha(400), 1e-9)
    }

    @Test
    fun `effective weight blends alpha x prior with learned and clamps at 10`() {
        val weights = prior.effectiveWeights(
            prior = mapOf("crime" to 4.0, "drama" to 4.0),
            profile = FeedProfile(
                eventCount = 20,
                learnedGenreWeights = mapOf("crime" to 2.0, "comedy" to 9.5, "horror" to -12.0)
            )
        )

        assertEquals(4.0, weights.getValue("crime"), 1e-9)
        assertEquals(2.0, weights.getValue("drama"), 1e-9)
        assertEquals(9.5, weights.getValue("comedy"), 1e-9)
        assertEquals(-10.0, weights.getValue("horror"), 1e-9)
    }
}
