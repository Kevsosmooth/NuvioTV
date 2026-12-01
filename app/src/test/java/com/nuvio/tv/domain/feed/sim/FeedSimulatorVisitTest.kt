package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [FeedSimulator.newVisit]: leaving and reopening the feed keeps the history and moves the clock. */
class FeedSimulatorVisitTest {
    @Test
    fun newVisitAdvancesTheClockAndKeepsPlayingFromAFreshQueue() {
        val sim = FeedSimulator(FeedPersona.CRIME_THRILLER, seed = 1)
        sim.play(10)
        val events = sim.profile.eventCount
        val before = sim.nowMs

        sim.newVisit(FEED_TEST_DAY_MS)

        assertEquals(before + FEED_TEST_DAY_MS, sim.nowMs)
        assertEquals(events, sim.profile.eventCount)
        assertEquals(10, sim.played.size)
        sim.play(10)
        assertEquals(20, sim.played.size)
        assertTrue(sim.profile.eventCount >= events)
    }
}
