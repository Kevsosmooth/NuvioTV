package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.scored
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedRerankAheadTest {
    private val assembler = FeedPageAssembler()
    private val context = FeedAssemblyContext(genreWeights = mapOf("crime" to 5.0, "drama" to 2.0), eventCount = 20)

    private fun pool(genre: String, count: Int, topScore: Double) = (0 until count).map { index ->
        scored(feedCandidate("$genre-$index", genres = listOf(genre)), topScore - index)
    }

    private val queue = assembler.assemble(
        pool("crime", 12, 100.0) + pool("drama", 10, 99.5) + pool("comedy", 10, 50.0),
        context
    )
    private val originalScores = queue.associate { it.candidate.ids.first() to it.score }
    private val sameScores: (FeedCandidate) -> Double = { originalScores.getValue(it.ids.first()) }

    @Test
    fun `nothing changed means nothing moves`() {
        val reranked = assembler.rerankAhead(queue, pinnedCount = 2, blockedMainGenre = null, context, sameScores)

        assertEquals(queue, reranked)
    }

    @Test
    fun `pinned head stays exactly as it was, even when it has the blocked genre`() {
        assertEquals("crime", queue[0].candidate.mainGenre)
        val reranked = assembler.rerankAhead(queue, pinnedCount = 3, blockedMainGenre = "crime", context, sameScores)

        assertEquals(queue.take(3), reranked.take(3))
        assertEquals(queue.size, reranked.size)
        assertEquals(queue.map { it.candidate }.toSet(), reranked.map { it.candidate }.toSet())
    }

    @Test
    fun `blocked main genre is kept out of the next 5 slots ahead`() {
        val reranked = assembler.rerankAhead(queue, pinnedCount = 3, blockedMainGenre = "crime", context, sameScores)

        assertTrue(reranked.drop(3).take(5).none { it.candidate.mainGenre == "crime" })
        assertTrue(reranked.drop(8).any { it.candidate.mainGenre == "crime" })
    }

    @Test
    fun `block gives way when no other genre is left`() {
        val onlyCrime = assembler.assemble(pool("crime", 10, 100.0), context)
        val scores = onlyCrime.associate { it.candidate.ids.first() to it.score }
        val reranked = assembler.rerankAhead(onlyCrime, pinnedCount = 2, blockedMainGenre = "crime", context) {
            scores.getValue(it.ids.first())
        }

        assertEquals(onlyCrime.take(2), reranked.take(2))
        assertEquals(10, reranked.size)
    }

    @Test
    fun `hidden titles leave the queue ahead but not the pinned head`() {
        val pinnedHidden = queue[1].candidate
        val aheadHidden = queue[6].candidate
        val reranked = assembler.rerankAhead(
            queue,
            pinnedCount = 3,
            blockedMainGenre = null,
            context.copy(hiddenIds = pinnedHidden.ids + aheadHidden.ids),
            sameScores
        )

        assertEquals(queue.take(3), reranked.take(3))
        assertFalse(reranked.any { it.candidate == aheadHidden })
        assertEquals(queue.size - 1, reranked.size)
    }

    @Test
    fun `queue ahead is re-scored with the updated taste`() {
        val distinct = (1..6).map { scored(feedCandidate("t$it", genres = listOf("g$it")), 10.0 - it) }
        val reversed: (FeedCandidate) -> Double = { candidate -> distinct.indexOfFirst { it.candidate == candidate }.toDouble() }
        val reranked = assembler.rerankAhead(distinct, pinnedCount = 1, blockedMainGenre = null, context, reversed)

        assertEquals(listOf("t1", "t6", "t5", "t4", "t3", "t2"), reranked.map { it.candidate.ids.first() })
        assertEquals(listOf(9.0, 5.0, 4.0, 3.0, 2.0, 1.0), reranked.map { it.score })
    }

    @Test
    fun `pinned count beyond the queue keeps the whole queue`() {
        val reranked = assembler.rerankAhead(queue, pinnedCount = 99, blockedMainGenre = "crime", context, sameScores)

        assertEquals(queue, reranked)
    }
}
