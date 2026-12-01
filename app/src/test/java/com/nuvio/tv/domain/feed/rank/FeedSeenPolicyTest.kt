package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.scored
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [FeedSeenPolicy]: earlier-visit titles cool behind fresh ones; finished ones come last. */
class FeedSeenPolicyTest {
    private val policy = FeedSeenPolicy(now = { FEED_TEST_NOW })
    private val seen = FeedWeights.DEFAULT.seen
    private val visitStart = FEED_TEST_NOW - 60_000L

    private fun pool(vararg ids: String): List<FeedScoredCandidate> =
        ids.mapIndexed { index, id -> scored(feedCandidate(id), 100.0 - index) }

    private fun entry(daysAgo: Double, outcome: FeedSeenOutcome) =
        FeedSeenEntry(FEED_TEST_NOW - (daysAgo * FEED_TEST_DAY_MS).toLong(), outcome)

    private fun ids(staged: FeedStagedRanking): List<String> = staged.ranked.map { it.candidate.ids.first() }

    @Test
    fun emptyLedgerPassesThePoolThrough() {
        val ranked = pool("a", "b", "c")

        val staged = policy.apply(ranked, FeedProfile(), visitStart, wanted = 2)

        assertEquals(ranked, staged.ranked)
        assertTrue(staged.freshShort)
    }

    @Test
    fun enoughFreshDropsEveryEarlierVisitTitle() {
        val profile = FeedProfile(seenLog = mapOf("b" to entry(1.0, FeedSeenOutcome.WATCHED), "d" to entry(1.0, FeedSeenOutcome.FINISHED)))

        val staged = policy.apply(pool("a", "b", "c", "d", "e"), profile, visitStart, wanted = 3)

        assertEquals(listOf("a", "c", "e"), ids(staged))
    }

    @Test
    fun entriesFromThisVisitAreIgnored() {
        val profile = FeedProfile(seenLog = mapOf("b" to FeedSeenEntry(visitStart, FeedSeenOutcome.FINISHED)))
        val ranked = pool("a", "b", "c")

        assertEquals(ranked, policy.apply(ranked, profile, visitStart, wanted = 3).ranked)
    }

    @Test
    fun shortFreshAppendsCoolingBelowAndKeepsFinishedOutWhileTheyFill() {
        val profile = FeedProfile(
            seenLog = mapOf("a" to entry(1.0, FeedSeenOutcome.SKIPPED), "b" to entry(1.0, FeedSeenOutcome.FINISHED))
        )

        val staged = policy.apply(pool("a", "b", "c", "d"), profile, visitStart, wanted = 3)

        assertEquals(listOf("c", "d", "a"), ids(staged))
        assertEquals(100.0 - seen.coolingPenalty, staged.ranked.last().score, 1e-9)
    }

    @Test
    fun finishedComeLastOnlyWhenFreshAndCoolingCannotFill() {
        val profile = FeedProfile(
            seenLog = mapOf("a" to entry(1.0, FeedSeenOutcome.FINISHED), "b" to entry(1.0, FeedSeenOutcome.SHOWN))
        )

        val staged = policy.apply(pool("a", "b", "c"), profile, visitStart, wanted = 4)

        assertEquals(listOf("c", "b", "a"), ids(staged))
        assertEquals(100.0 - seen.finishedPenalty, staged.ranked.last().score, 1e-9)
        assertEquals(listOf(false, false, true), staged.ranked.map { it.lastResort })
        assertEquals(staged.ranked, staged.ranked.sortedByDescending { it.score })
    }

    @Test
    fun eachOutcomeCoolsForItsOwnWindow() {
        val cases = listOf(
            entry(2.9, FeedSeenOutcome.SHOWN) to false,
            entry(3.1, FeedSeenOutcome.SHOWN) to true,
            entry(13.9, FeedSeenOutcome.WATCHED) to false,
            entry(14.1, FeedSeenOutcome.WATCHED) to true,
            entry(29.9, FeedSeenOutcome.SKIPPED) to false,
            entry(30.1, FeedSeenOutcome.SKIPPED) to true,
            entry(179.9, FeedSeenOutcome.FINISHED) to false,
            entry(180.1, FeedSeenOutcome.FINISHED) to true
        )
        cases.forEach { (seenEntry, fresh) ->
            val profile = FeedProfile(seenLog = mapOf("a" to seenEntry))
            val staged = policy.apply(pool("a", "b"), profile, visitStart, wanted = 1)
            assertEquals("$seenEntry fresh", fresh, "a" in ids(staged))
        }
    }

    @Test
    fun anEntryOnAnyAliasCounts() {
        val ranked = listOf(scored(feedCandidate("a", extraIds = setOf("tmdb:1")), 2.0), scored(feedCandidate("b"), 1.0))
        val profile = FeedProfile(seenLog = mapOf("tmdb:1" to entry(1.0, FeedSeenOutcome.WATCHED)))

        assertEquals(listOf("b"), ids(policy.apply(ranked, profile, visitStart, wanted = 1)))
    }

    @Test
    fun hiddenTitlesAreDroppedAndNeverCountAsFresh() {
        val profile = FeedProfile(
            hiddenIds = setOf("a"),
            seenLog = mapOf("c" to entry(1.0, FeedSeenOutcome.WATCHED))
        )

        val staged = policy.apply(pool("a", "b", "c"), profile, visitStart, wanted = 2)

        assertEquals(listOf("b", "c"), ids(staged))
    }

    @Test
    fun freshShortIsFewerThanMinFreshUnseenTitles() {
        val enough = pool(*Array(seen.minFresh) { "t$it" })
        val short = enough.drop(1)

        assertFalse(policy.apply(enough, FeedProfile(), visitStart, wanted = 30).freshShort)
        assertTrue(policy.apply(short, FeedProfile(), visitStart, wanted = 30).freshShort)
    }
}
