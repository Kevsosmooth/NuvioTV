package com.nuvio.tv.core.player.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedPlaybackLifecycleTest {

    private class FakeGate : FeedDecoderGate {
        val calls = mutableListOf<String>()

        override fun yieldPool() {
            calls += "yield"
        }

        override fun reclaimPool() {
            calls += "reclaim"
        }
    }

    private val gate = FakeGate()
    private val lifecycle = FeedPlaybackLifecycle(gate)

    @Test
    fun `first activation yields the pool and builds`() {
        assertEquals(FeedActivation.BUILD, lifecycle.activate())
        assertEquals(FeedLifecyclePhase.ACTIVE, lifecycle.phase)
        assertEquals(listOf("yield"), gate.calls)
    }

    @Test
    fun `activating again yields again and only refreshes`() {
        lifecycle.activate()

        assertEquals(FeedActivation.REFRESH, lifecycle.activate())
        assertEquals(listOf("yield", "yield"), gate.calls)
    }

    @Test
    fun `park stops the player before reclaiming the pool`() {
        lifecycle.activate()

        assertTrue(lifecycle.park { gate.calls += "stop" })
        assertEquals(FeedLifecyclePhase.PARKED, lifecycle.phase)
        assertEquals(listOf("yield", "stop", "reclaim"), gate.calls)
    }

    @Test
    fun `parking twice is a no-op the second time`() {
        lifecycle.activate()
        lifecycle.park {}

        assertFalse(lifecycle.park { gate.calls += "stop" })
        assertEquals(listOf("yield", "reclaim"), gate.calls)
    }

    @Test
    fun `activating after park yields and resumes`() {
        lifecycle.activate()
        lifecycle.park {}

        assertEquals(FeedActivation.RESUME, lifecycle.activate())
        assertEquals(listOf("yield", "reclaim", "yield"), gate.calls)
    }

    @Test
    fun `release while active frees the player then reclaims`() {
        lifecycle.activate()

        assertTrue(lifecycle.release { gate.calls += "free" })
        assertEquals(FeedLifecyclePhase.RELEASED, lifecycle.phase)
        assertEquals(listOf("yield", "free", "reclaim"), gate.calls)
    }

    @Test
    fun `release while parked frees the player without a second reclaim`() {
        lifecycle.activate()
        lifecycle.park {}

        assertTrue(lifecycle.release { gate.calls += "free" })
        assertEquals(listOf("yield", "reclaim", "free"), gate.calls)
    }

    @Test
    fun `release and park before any activation touch nothing`() {
        assertFalse(lifecycle.release { gate.calls += "free" })
        assertFalse(lifecycle.park { gate.calls += "stop" })
        assertEquals(FeedLifecyclePhase.IDLE, lifecycle.phase)
        assertTrue(gate.calls.isEmpty())
    }

    @Test
    fun `releasing twice is a no-op the second time`() {
        lifecycle.activate()
        lifecycle.release {}

        assertFalse(lifecycle.release { gate.calls += "free" })
        assertEquals(listOf("yield", "reclaim"), gate.calls)
    }

    @Test
    fun `activating after release builds again`() {
        lifecycle.activate()
        lifecycle.release {}

        assertEquals(FeedActivation.BUILD, lifecycle.activate())
        assertEquals(listOf("yield", "reclaim", "yield"), gate.calls)
    }

    @Test
    fun `warming builds once and never touches the pool`() {
        assertTrue(lifecycle.warm { gate.calls += "build" })
        assertTrue(lifecycle.warm { gate.calls += "build" })
        assertEquals(FeedLifecyclePhase.WARM, lifecycle.phase)
        assertEquals(listOf("build"), gate.calls)
    }

    @Test
    fun `activating a warm player yields the pool and resumes without a rebuild`() {
        lifecycle.warm {}

        assertEquals(FeedActivation.RESUME, lifecycle.activate())
        assertEquals(listOf("yield"), gate.calls)
    }

    @Test
    fun `warming is refused while the screen owns the player`() {
        lifecycle.activate()
        assertFalse(lifecycle.warm { gate.calls += "build" })
        lifecycle.park {}
        assertFalse(lifecycle.warm { gate.calls += "build" })
        assertEquals(FeedLifecyclePhase.PARKED, lifecycle.phase)
        assertEquals(listOf("yield", "reclaim"), gate.calls)
    }

    @Test
    fun `releasing a warm player frees it without reclaiming and park is a no-op`() {
        lifecycle.warm {}

        assertFalse(lifecycle.park { gate.calls += "stop" })
        assertTrue(lifecycle.release { gate.calls += "free" })
        assertEquals(listOf("free"), gate.calls)
    }

    @Test
    fun `warming after release builds again`() {
        lifecycle.activate()
        lifecycle.release {}

        assertTrue(lifecycle.warm { gate.calls += "build" })
        assertEquals(listOf("yield", "reclaim", "build"), gate.calls)
    }
}
