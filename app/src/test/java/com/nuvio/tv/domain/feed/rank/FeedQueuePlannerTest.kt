package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.scored
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedQueuePlannerTest {
    private val planner = FeedQueuePlanner()
    private val context = FeedAssemblyContext(genreWeights = mapOf("crime" to 5.0, "drama" to 2.0), eventCount = 20)

    private fun pool(genre: String, count: Int, topScore: Double) = (0 until count).map { index ->
        scored(feedCandidate("$genre-$index", genres = listOf(genre)), topScore - index)
    }

    private val ranked = pool("crime", 12, 100.0) + pool("drama", 10, 99.5) + pool("comedy", 10, 50.0)
    private val queue = FeedPageAssembler().assemble(ranked, context)

    @Test
    fun `pinned head stays exactly as it was, even when it has the blocked genre`() {
        assertEquals("crime", queue[0].candidate.mainGenre)
        val rebuilt = planner.rebuild(ranked, emptyList(), queue.take(3), context.copy(block = FeedGenreBlock("crime", 5)))

        assertEquals(queue.take(3), rebuilt.take(3))
        assertEquals(ranked.size, rebuilt.size)
        assertEquals(ranked.map { it.candidate }.toSet(), rebuilt.map { it.candidate }.toSet())
    }

    @Test
    fun `blocked main genre is kept out of the next 5 slots ahead`() {
        val rebuilt = planner.rebuild(ranked, emptyList(), queue.take(3), context.copy(block = FeedGenreBlock("crime", 5)))

        assertTrue(rebuilt.drop(3).take(5).none { it.candidate.mainGenre == "crime" })
        assertTrue(rebuilt.drop(8).any { it.candidate.mainGenre == "crime" })
    }

    @Test
    fun `block gives way when no other genre is left`() {
        val onlyCrime = pool("crime", 10, 100.0)
        val rebuilt = planner.rebuild(onlyCrime, emptyList(), onlyCrime.take(2), context.copy(block = FeedGenreBlock("crime", 5)))

        assertEquals(onlyCrime.take(2), rebuilt.take(2))
        assertEquals(10, rebuilt.size)
    }

    @Test
    fun `hidden titles leave the queue ahead but not the pinned head`() {
        val pinnedHidden = queue[1].candidate
        val aheadHidden = queue[6].candidate
        val rebuilt = planner.rebuild(ranked, emptyList(), queue.take(3), context.copy(hiddenIds = pinnedHidden.ids + aheadHidden.ids))

        assertEquals(queue.take(3), rebuilt.take(3))
        assertFalse(rebuilt.any { it.candidate == aheadHidden })
        assertEquals(ranked.size - 1, rebuilt.size)
    }

    @Test
    fun `queue ahead follows the new scores`() {
        val distinct = (1..6).map { scored(feedCandidate("t$it", genres = listOf("g$it")), 10.0 - it) }
        val rescored = distinct.mapIndexed { index, item -> item.copy(score = index.toDouble()) }
        val rebuilt = planner.rebuild(rescored, emptyList(), distinct.take(1), context)

        assertEquals(listOf("t1", "t6", "t5", "t4", "t3", "t2"), rebuilt.map { it.candidate.ids.first() })
        assertEquals(listOf(9.0, 5.0, 4.0, 3.0, 2.0, 1.0), rebuilt.map { it.score })
    }

    @Test
    fun `a played title does not come back within 60 slots`() {
        val big = pool("crime", 40, 100.0) + pool("drama", 40, 99.5)
        val played = big.take(40).map { it.candidate }
        val rebuilt = planner.rebuild(big, played, emptyList(), context)

        assertEquals(30, rebuilt.size)
        assertTrue(rebuilt.take(20).none { item -> played.any { it == item.candidate } })
    }

    @Test
    fun `a Not interested block starts at 5 and shrinks by one per played title`() {
        val pressed = planner.nextBlock(FeedGenreBlock("drama", 2), notInterestedGenre = "crime")

        assertEquals(FeedGenreBlock("crime", 5), pressed)
        assertEquals(FeedGenreBlock("crime", 4), planner.nextBlock(pressed, null))
        assertNull(planner.nextBlock(FeedGenreBlock("crime", 1), null))
        assertNull(planner.nextBlock(null, null))
    }
}
