package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.feedCandidate
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedReasonTest {
    private val heat = FeedReasonTitle(setOf("tt1"), "Heat", listOf("crime", "thriller"))

    @Test
    fun `related titles name their seed`() {
        val candidate = feedCandidate("a", genres = listOf("comedy"), seedName = "Up")

        assertEquals(FeedReason.BecauseYouWatched("Up"), FeedReason.forCandidate(candidate, FEED_TEST_NOW, listOf(heat)))
    }

    @Test
    fun `a watched title sharing the main genre explains the pick`() {
        val candidate = feedCandidate("a", genres = listOf("crime"))
        val reason = FeedReason.forCandidate(candidate, FEED_TEST_NOW, listOf(heat))

        assertEquals("Because you watched Heat", reason.englishText)
    }

    @Test
    fun `a title never explains itself`() {
        val candidate = feedCandidate("tt1", genres = listOf("crime"), year = 2026)

        assertEquals(FeedReason.NewThisYear, FeedReason.forCandidate(candidate, FEED_TEST_NOW, listOf(heat)))
    }

    @Test
    fun `new this year, else popular right now`() {
        val fresh = feedCandidate("a", genres = listOf("comedy"), year = 2026)
        val older = feedCandidate("b", genres = listOf("comedy"), year = 2025)

        assertEquals("New this year", FeedReason.forCandidate(fresh, FEED_TEST_NOW, listOf(heat)).englishText)
        assertEquals("Popular right now", FeedReason.forCandidate(older, FEED_TEST_NOW, listOf(heat)).englishText)
    }
}
