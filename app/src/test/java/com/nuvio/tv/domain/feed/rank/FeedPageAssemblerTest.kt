package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.scored
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedPageAssemblerTest {
    private val assembler = FeedPageAssembler()

    private fun pool(genre: String, count: Int, topScore: Double, seedName: String? = null) =
        (0 until count).map { index ->
            scored(feedCandidate("$genre-$index", genres = listOf(genre, "side"), seedName = seedName), topScore - index)
        }

    private fun context(
        eventCount: Int = 20,
        genreWeights: Map<String, Double> = emptyMap(),
        hiddenIds: Set<String> = emptySet(),
        previous: List<FeedCandidate> = emptyList(),
        block: FeedGenreBlock? = null
    ) = FeedAssemblyContext(genreWeights, eventCount, hiddenIds, previous, block)

    private fun List<FeedScoredCandidate>.mainGenres() = map { it.candidate.mainGenre }

    private fun assertNoTripleGenreRun(page: List<FeedScoredCandidate>) {
        page.mainGenres().windowed(3).forEach { run -> assertFalse("triple run $run", run.distinct().size == 1) }
    }

    @Test
    fun `explore slots 4, 11, 18, 25 take near-neutral genres once the profile has 10 events`() {
        val ranked = pool("crime", 15, 100.0) + pool("drama", 15, 99.5) +
            pool("comedy", 6, 10.0) + pool("horror", 6, 20.0)
        val page = assembler.assemble(
            ranked,
            context(genreWeights = mapOf("crime" to 5.0, "drama" to 5.0, "comedy" to 0.5, "horror" to -4.0))
        )

        assertEquals(30, page.size)
        val exploreIndices = page.indices.filter { page[it].slot == FeedSlotKind.EXPLORE }
        assertEquals(listOf(3, 10, 17, 24), exploreIndices)
        assertTrue(exploreIndices.all { page[it].candidate.mainGenre == "comedy" })
        assertTrue(page.none { it.slot == FeedSlotKind.PROBE })
    }

    @Test
    fun `explore slot falls back to rank when no genre is near neutral`() {
        val ranked = pool("crime", 20, 100.0) + pool("drama", 20, 99.5) + pool("comedy", 20, 99.0)
        val page = assembler.assemble(
            ranked,
            context(genreWeights = mapOf("crime" to 5.0, "drama" to 4.0, "comedy" to -3.5))
        )

        assertEquals(30, page.size)
        assertTrue(page.all { it.slot == FeedSlotKind.RANKED })
    }

    @Test
    fun `new profiles get 8 round-robin genre probes and never probe a genre at or below the explore floor`() {
        val genres = listOf("g0", "g1", "g2", "g3", "g4", "g5", "g6", "g7", "g8", "horror")
        val ranked = genres.flatMapIndexed { index, genre -> pool(genre, 5, 100.0 - index * 10) }
        val page = assembler.assemble(ranked, context(eventCount = 0, genreWeights = mapOf("horror" to -5.0)))

        val probes = page.filter { it.slot == FeedSlotKind.PROBE }
        assertEquals(listOf(3, 6, 10, 13, 17, 20, 24, 27), page.indices.filter { page[it].slot == FeedSlotKind.PROBE })
        assertTrue(probes.mainGenres().distinct().size >= 7)
        assertTrue(probes.none { it.candidate.mainGenre == "horror" })
        assertEquals(genres.dropLast(1).toSet(), page.mainGenres().toSet())
        assertTrue(page.none { it.slot == FeedSlotKind.EXPLORE })
    }

    @Test
    fun `no three same main genres in a row and no genre over 40 percent`() {
        val ranked = pool("crime", 25, 100.0) + pool("drama", 8, 50.0) +
            pool("comedy", 8, 40.0) + pool("horror", 8, 30.0)
        val page = assembler.assemble(ranked, context(genreWeights = mapOf("crime" to 6.0)))

        assertEquals(30, page.size)
        assertNoTripleGenreRun(page)
        assertEquals(12, page.count { it.candidate.mainGenre == "crime" })
    }

    @Test
    fun `rules relax rather than leave the page short`() {
        val page = assembler.assemble(pool("crime", 30, 100.0), context())

        assertEquals(30, page.size)
    }

    @Test
    fun `at most two in a row from one seed`() {
        val seeded = (0 until 10).map { index ->
            val genre = if (index % 2 == 0) "crime" else "drama"
            scored(feedCandidate("heat-$index", genres = listOf(genre), seedName = "Heat"), 200.0 - index)
        }
        val ranked = seeded + pool("comedy", 10, 50.0) + pool("action", 10, 45.0)
        val page = assembler.assemble(ranked, context(genreWeights = mapOf("crime" to 5.0, "drama" to 5.0)))

        assertEquals("Heat", page[0].candidate.seedName)
        assertEquals("Heat", page[1].candidate.seedName)
        page.map { it.candidate.seedName }.windowed(3).forEach { run ->
            assertFalse("seed run $run", run[0] != null && run.distinct().size == 1)
        }
    }

    @Test
    fun `hidden titles and alias duplicates never reach the page`() {
        val ranked = listOf(
            scored(feedCandidate("a", genres = listOf("crime"), extraIds = setOf("tt1")), 10.0),
            scored(feedCandidate("b", genres = listOf("drama"), extraIds = setOf("tt1")), 9.0),
            scored(feedCandidate("c", genres = listOf("comedy"), extraIds = setOf("tt9")), 8.0),
            scored(feedCandidate("d", genres = listOf("horror")), 7.0)
        )
        val page = assembler.assemble(ranked, context(hiddenIds = setOf("tt9")))

        assertEquals(listOf("a", "d"), page.map { it.candidate.ids.sorted().first() })
    }

    @Test
    fun `run rules continue from the queue before the page`() {
        val previous = listOf(feedCandidate("p1", genres = listOf("crime")), feedCandidate("p2", genres = listOf("crime")))
        val page = assembler.assemble(pool("crime", 5, 100.0) + pool("drama", 5, 10.0), context(previous = previous))

        assertEquals("drama", page.first().candidate.mainGenre)
    }

    @Test
    fun `a genre block keeps that main genre out of the first slots`() {
        val ranked = pool("crime", 10, 100.0) + pool("drama", 10, 10.0) + pool("comedy", 10, 9.5)
        val page = assembler.assemble(ranked, context(block = FeedGenreBlock("crime", 5)))

        assertTrue(page.take(5).none { it.candidate.mainGenre == "crime" })
        assertEquals("crime", page[5].candidate.mainGenre)
    }

    @Test
    fun `a last-resort title waits while any other title passes no-repeat, even one breaking variety rules`() {
        val previous = listOf(feedCandidate("p1", genres = listOf("crime")), feedCandidate("p2", genres = listOf("crime")))
        val crime = pool("crime", 2, 10.0)
        val finished = pool("drama", 2, 100.0).map { it.copy(lastResort = true) }
        val page = assembler.assemble(crime + finished, context(previous = previous))

        assertEquals(listOf(false, false, true, true), page.map { it.lastResort })
    }

    @Test
    fun `last-resort titles still fill the page when nothing else is left`() {
        val finished = pool("drama", 3, 100.0).map { it.copy(lastResort = true) }
        val page = assembler.assemble(finished, context())

        assertEquals(3, page.size)
        assertTrue(page.all { it.lastResort })
    }
}
