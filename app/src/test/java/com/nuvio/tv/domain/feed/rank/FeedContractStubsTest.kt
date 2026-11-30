package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.scored
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The feed v2 contracts before the lanes fill them in: every stage and rule is a pass-through. */
class FeedContractStubsTest {
    private val clock = { FEED_TEST_NOW }
    private val pool = listOf(scored(feedCandidate("a"), 3.0), scored(feedCandidate("b"), 2.0))
    private val signals = FeedSessionSignals(visitStartMs = FEED_TEST_NOW, followUp = null, demotions = emptyMap())
    private val context = FeedAssemblyContext(genreWeights = emptyMap(), eventCount = 0)

    @Test
    fun planStagesKeepTheRankingAndAreNotFreshShort() {
        val staged = FeedPlanStages(now = clock).apply(pool, FeedProfile(), signals, wanted = 30)

        assertEquals(pool, staged.ranked)
        assertFalse(staged.freshShort)
    }

    @Test
    fun followUpStateNeverTriggersAndSignalsCarryNothing() {
        val state = FeedFollowUpState()
        val candidate = feedCandidate("a")
        state.arm(candidate, listOf(feedCandidate("b")), listOf(candidate))
        state.onShown(candidate)

        assertEquals(FeedFollowUpTrigger.NONE, state.trigger(FeedEvent.Action(candidate, FeedActionKind.DETAILS)))
        assertEquals(FeedFollowUpTrigger.NONE, state.trigger(FeedEvent.TrailerLeft(candidate, 1.0, 30_000L)))
        val out = state.signals(visitStartMs = 42L)
        assertEquals(42L, out.visitStartMs)
        assertNull(out.followUp)
        assertTrue(out.demotions.isEmpty())
    }

    @Test
    fun placementRulesPassEveryTitleWithNoBoostOrHistory() {
        val title = feedCandidate("c")

        assertTrue(FeedFollowUpRule().ruleFor(0, pool, context)(title))
        assertTrue(FeedCreatorRunRule().ruleFor(emptyList())(title))
        assertTrue(FeedCreatorRunRule().ruleFor(listOf(feedCandidate("d")))(title))
    }

    @Test
    fun trailerShownLeavesCountAndTasteAlone() {
        val learner = FeedLearner(now = clock)
        val before = FeedProfile(learnedGenreWeights = mapOf("drama" to 1.5), eventCount = 3)

        val after = learner.apply(before, FeedEvent.TrailerShown(feedCandidate("a")))

        assertEquals(before.eventCount, after.eventCount)
        assertEquals(before.learnedGenreWeights, after.learnedGenreWeights)
    }

    @Test
    fun trailerLeftStampsSeenAtForEveryAlias() {
        val learner = FeedSeenLearner(now = clock)
        val candidate = feedCandidate("tt1", extraIds = setOf("tmdb:9"))

        val after = learner.left(FeedProfile(), FeedEvent.TrailerLeft(candidate, 0.5, 10_000L))

        assertEquals(mapOf("tt1" to FEED_TEST_NOW, "tmdb:9" to FEED_TEST_NOW), after.seenAtMs)
    }

    @Test
    fun franchiseKeyIsNullForNow() {
        assertNull(FeedFranchise.keyOf("The Matrix Reloaded"))
    }
}
