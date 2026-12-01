package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.feedCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The franchise key and the franchise / director run rule that uses it. */
class FeedFranchiseTest {
    @Test
    fun `sequels and subtitled entries share the stem`() {
        val families = listOf(
            listOf("Toy Story", "Toy Story 2", "Toy Story 4") to "toy story",
            listOf("Rocky", "Rocky II", "Rocky IV", "Rocky V") to "rocky",
            listOf("The Godfather", "The Godfather Part II", "The Godfather: Part III") to "the godfather",
            listOf("Mission: Impossible", "Mission: Impossible - Fallout") to "mission",
            listOf("Spider-Man", "Spider-Man 3", "Spider-Man: No Way Home") to "spider man",
            listOf("Dune", "Dune: Part Two", "Dune Part Two") to "dune",
            listOf("Airplane!", "Airplane II: The Sequel") to "airplane",
            listOf("Ocean's Eleven", "Oceans Eleven") to "oceans eleven"
        )

        families.forEach { (names, key) ->
            names.forEach { name -> assertEquals(name, key, FeedFranchise.keyOf(name)) }
        }
    }

    @Test
    fun `short single-word stems and empty names have no key`() {
        listOf("Up", "Saw", "Saw II", "It", "", "   ", ": Subtitle only", "3").forEach { name ->
            assertNull(name, FeedFranchise.keyOf(name))
        }
    }

    @Test
    fun `short words inside a longer name still key`() {
        assertEquals("the man", FeedFranchise.keyOf("The Man 2"))
        assertEquals("thor", FeedFranchise.keyOf("Thor: Ragnarok"))
    }

    @Test
    fun `run rule keeps a franchise or a director from playing twice in a row`() {
        val rule = FeedCreatorRunRule()
        val last = feedCandidate("a").copy(franchise = "saga", directors = listOf("Jane Roe"))
        val follow = rule.ruleFor(listOf(feedCandidate("z"), last))

        assertFalse(follow(feedCandidate("b").copy(franchise = "saga")))
        assertFalse(follow(feedCandidate("c").copy(directors = listOf("Ann Lee", "jane  roe"))))
        assertTrue(follow(feedCandidate("d").copy(franchise = "other", directors = listOf("Ann Lee"))))
        assertTrue(follow(feedCandidate("e")))
    }

    @Test
    fun `run rule passes everyone after a title without facts or at the start`() {
        val rule = FeedCreatorRunRule()
        val candidate = feedCandidate("b").copy(franchise = "saga", directors = listOf("Jane Roe"))

        assertTrue(rule.ruleFor(emptyList())(candidate))
        assertTrue(rule.ruleFor(listOf(feedCandidate("a")))(candidate))
        assertTrue(rule.ruleFor(listOf(feedCandidate("a").copy(franchise = "saga"), feedCandidate("x")))(candidate))
    }
}
