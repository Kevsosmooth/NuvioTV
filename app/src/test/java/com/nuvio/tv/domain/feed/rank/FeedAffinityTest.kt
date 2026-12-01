package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.feedCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class FeedAffinityTest {
    private val learner = FeedAffinityLearner()
    private val term = FeedAffinityTerm()
    private val directed = feedCandidate("tt1").copy(directors = listOf(" Jane   Roe "), franchise = "saga")

    private fun learnedFrom(event: FeedEvent, profile: FeedProfile = FeedProfile()) =
        learner.learn(profile, event).affinity

    private fun left(fraction: Double, watchedMs: Long) = FeedEvent.TrailerLeft(directed, fraction, watchedMs)

    private fun action(kind: FeedActionKind) = FeedEvent.Action(directed, kind)

    @Test
    fun `each event moves director and franchise by its delta`() {
        val expected = mapOf(
            left(0.95, 140_000) to 1.0,
            left(0.6, 90_000) to 0.4,
            left(0.02, 2_000) to -0.5,
            action(FeedActionKind.MY_LIST) to 1.5,
            action(FeedActionKind.DETAILS) to 1.0,
            action(FeedActionKind.WATCH_NOW) to 2.0,
            action(FeedActionKind.NOT_INTERESTED) to -2.0
        )

        expected.forEach { (event, delta) ->
            assertEquals(event.toString(), mapOf("d:jane roe" to delta, "f:saga" to delta), learnedFrom(event))
        }
    }

    @Test
    fun `a middling watch, a trailer shown and home focus learn nothing`() {
        val profile = FeedProfile(affinity = mapOf("d:jane roe" to 1.0))

        listOf(
            left(0.3, 45_000),
            FeedEvent.TrailerShown(directed),
            FeedEvent.HomeFocus(listOf("Drama"), dwellMs = 10_000)
        ).forEach { event -> assertSame(profile, learner.learn(profile, event)) }
    }

    @Test
    fun `cast learns at half weight for its first 4 names only`() {
        val cast = feedCandidate("tt2").copy(cast = listOf("A", "B", "C", "D", "E"))

        val learned = learnedFrom(FeedEvent.Action(cast, FeedActionKind.WATCH_NOW))

        assertEquals(mapOf("p:a" to 1.0, "p:b" to 1.0, "p:c" to 1.0, "p:d" to 1.0), learned)
    }

    @Test
    fun `a title without facts leaves the profile as it was`() {
        val profile = FeedProfile()

        assertSame(profile, learner.learn(profile, FeedEvent.Action(feedCandidate("tt3"), FeedActionKind.MY_LIST)))
    }

    @Test
    fun `each key stays within plus or minus 6`() {
        val loved = (1..10).fold(FeedProfile()) { profile, _ -> learner.learn(profile, action(FeedActionKind.WATCH_NOW)) }
        val hated = (1..10).fold(FeedProfile()) { profile, _ -> learner.learn(profile, action(FeedActionKind.NOT_INTERESTED)) }

        assertEquals(6.0, loved.affinity.getValue("d:jane roe"), 1e-9)
        assertEquals(-6.0, hated.affinity.getValue("f:saga"), 1e-9)
    }

    @Test
    fun `past 300 keys the smallest magnitudes go`() {
        val full = (1..300).associate { "p:old$it" to 0.1 + it / 1_000.0 }

        val learned = learnedFrom(action(FeedActionKind.WATCH_NOW), FeedProfile(affinity = full))

        assertEquals(300, learned.size)
        assertEquals(2.0, learned.getValue("d:jane roe"), 1e-9)
        assertEquals(null, learned["p:old1"])
        assertEquals(null, learned["p:old2"])
    }

    @Test
    fun `score term weighs franchise 1, director 0_8 and cast 0_4`() {
        val candidate = directed.copy(cast = listOf("Ann Lee"))
        val affinity = mapOf("f:saga" to 1.0, "d:jane roe" to 1.0, "p:ann lee" to 1.0, "p:other" to 5.0)

        assertEquals(1.0 + 0.8 + 0.4, term.of(candidate, affinity), 1e-9)
    }

    @Test
    fun `score term clamps at plus or minus 3`() {
        assertEquals(3.0, term.of(directed, mapOf("f:saga" to 6.0, "d:jane roe" to 6.0)), 1e-9)
        assertEquals(-3.0, term.of(directed, mapOf("f:saga" to -6.0)), 1e-9)
        assertEquals(0.0, term.of(feedCandidate("tt4"), mapOf("f:saga" to 6.0)), 1e-9)
    }

    @Test
    fun `keys lowercase and collapse whitespace`() {
        assertEquals("d:denis villeneuve", FeedAffinityKeys.director("  Denis \t Villeneuve "))
        assertEquals("p:ann lee", FeedAffinityKeys.person("ANN LEE"))
        assertEquals("f:alien", FeedAffinityKeys.franchise("alien"))
    }
}
