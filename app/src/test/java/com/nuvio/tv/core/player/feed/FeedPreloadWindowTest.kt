package com.nuvio.tv.core.player.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedPreloadWindowTest {

    @Test
    fun `first title preloads only the next ones, nearest first`() {
        val plan = FeedPreloadWindow.plan(
            loaded = emptyMap(),
            current = "a",
            previous = emptyList(),
            next = listOf("b", "c"),
            preloadAhead = 2,
            preloadBehind = 1
        )

        assertEquals(listOf("a", "b", "c"), plan.adds)
        assertEquals(mapOf("a" to 0, "b" to 1, "c" to 2), plan.ordinals)
        assertEquals(0, plan.currentOrdinal)
        assertTrue(plan.removes.isEmpty())
    }

    @Test
    fun `last title keeps only the previous one`() {
        val plan = FeedPreloadWindow.plan(
            loaded = mapOf("y" to 8, "z" to 9),
            current = "z",
            previous = listOf("x", "y"),
            next = emptyList(),
            preloadAhead = 2,
            preloadBehind = 1
        )

        assertEquals(mapOf("z" to 9, "y" to 8), plan.ordinals)
        assertTrue(plan.adds.isEmpty())
        assertTrue(plan.removes.isEmpty())
    }

    @Test
    fun `low ram preloads one ahead`() {
        val plan = FeedPreloadWindow.plan(
            loaded = emptyMap(),
            current = "a",
            previous = listOf("p"),
            next = listOf("b", "c"),
            preloadAhead = 1,
            preloadBehind = 1
        )

        assertEquals(setOf("p", "a", "b"), plan.ordinals.keys)
        assertEquals(listOf("a", "p", "b").toSet(), plan.adds.toSet())
        assertEquals("a", plan.adds.first())
    }

    @Test
    fun `moving next keeps loaded ordinals, adds the new tail and removes what left`() {
        val plan = FeedPreloadWindow.plan(
            loaded = mapOf("a" to 0, "b" to 1, "c" to 2),
            current = "b",
            previous = listOf("a"),
            next = listOf("c", "d"),
            preloadAhead = 2,
            preloadBehind = 1
        )
        assertEquals(mapOf("b" to 1, "a" to 0, "c" to 2, "d" to 3), plan.ordinals)
        assertEquals(1, plan.currentOrdinal)
        assertEquals(listOf("d"), plan.adds)

        val after = FeedPreloadWindow.plan(
            loaded = plan.ordinals,
            current = "c",
            previous = listOf("b"),
            next = listOf("d", "e"),
            preloadAhead = 2,
            preloadBehind = 1
        )
        assertEquals(listOf("a"), after.removes)
        assertEquals(listOf("e"), after.adds)
        assertEquals(4, after.ordinals["e"])
        assertEquals(2, after.currentOrdinal)
    }

    @Test
    fun `moving back ranks the new previous before the current`() {
        val plan = FeedPreloadWindow.plan(
            loaded = mapOf("b" to 1, "c" to 2, "d" to 3),
            current = "b",
            previous = listOf("a"),
            next = listOf("c"),
            preloadAhead = 1,
            preloadBehind = 1
        )

        assertEquals(0, plan.ordinals["a"])
        assertEquals(listOf("a"), plan.adds)
        assertEquals(listOf("d"), plan.removes)
    }

    @Test
    fun `an unloaded current is ranked from a loaded neighbour`() {
        val plan = FeedPreloadWindow.plan(
            loaded = mapOf("old" to 5, "n1" to 7),
            current = "fresh",
            previous = emptyList(),
            next = listOf("n1", "n2"),
            preloadAhead = 2,
            preloadBehind = 1
        )

        assertEquals(6, plan.currentOrdinal)
        assertEquals(8, plan.ordinals["n2"])
        assertEquals(listOf("fresh", "n2"), plan.adds)
        assertEquals(listOf("old"), plan.removes)
    }

    @Test
    fun `a title repeated in the window is planned once`() {
        val plan = FeedPreloadWindow.plan(
            loaded = emptyMap(),
            current = "a",
            previous = listOf("b"),
            next = listOf("b", "a"),
            preloadAhead = 2,
            preloadBehind = 1
        )

        assertEquals(mapOf("a" to 0, "b" to -1), plan.ordinals)
        assertEquals(listOf("a", "b"), plan.adds)
    }

    @Test
    fun `negative limits preload nothing beyond the current`() {
        val plan = FeedPreloadWindow.plan(
            loaded = mapOf("b" to 1),
            current = "a",
            previous = listOf("p"),
            next = listOf("b"),
            preloadAhead = -1,
            preloadBehind = -1
        )

        assertEquals(setOf("a"), plan.ordinals.keys)
        assertEquals(listOf("b"), plan.removes)
    }

    @Test
    fun `targets give the current its start position and neighbours a few seconds`() {
        assertEquals(
            FeedPreloadTarget(42_000L, FeedPreloadWindow.CURRENT_PRELOAD_MS),
            FeedPreloadWindow.target(distance = 0, currentStartPositionMs = 42_000L)
        )
        assertEquals(
            FeedPreloadTarget(0L, FeedPreloadWindow.NEAR_PRELOAD_MS),
            FeedPreloadWindow.target(distance = -1, currentStartPositionMs = 42_000L)
        )
        assertEquals(
            FeedPreloadTarget(0L, FeedPreloadWindow.FAR_PRELOAD_MS),
            FeedPreloadWindow.target(distance = 2, currentStartPositionMs = 42_000L)
        )
        assertEquals(0L, FeedPreloadWindow.target(distance = 0, currentStartPositionMs = -5L).startPositionMs)
    }
}
