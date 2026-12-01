package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.scored
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The follow-up state, plus the rule and bias that read its signals. */
class FeedFollowUpStateTest {
    private val weights = FeedWeights.DEFAULT.followUp
    private val anchor = feedCandidate("anchor", genres = listOf("crime", "thriller"))
    private val related = listOf(feedCandidate("r1"), feedCandidate("r2"), feedCandidate("r3"))

    private fun left(candidate: FeedCandidate, fraction: Double, ms: Long) = FeedEvent.TrailerLeft(candidate, fraction, ms)

    private fun armed(): FeedFollowUpState = FeedFollowUpState().apply {
        onShown(anchor)
        arm(anchor, related, emptyList())
    }

    private fun boostOf(state: FeedFollowUpState): FeedFollowUpBoost? = state.signals(visitStartMs = 0L).followUp

    @Test
    fun finishMyListAndDetailsFollowButWatchNowAndPartialPlaysDoNot() {
        val state = FeedFollowUpState()

        assertEquals(FeedFollowUpTrigger.FOLLOW, state.trigger(left(anchor, weights.finishFraction, 120_000L)))
        assertEquals(FeedFollowUpTrigger.NONE, state.trigger(left(anchor, 0.89, 120_000L)))
        assertEquals(FeedFollowUpTrigger.FOLLOW, state.trigger(FeedEvent.Action(anchor, FeedActionKind.MY_LIST)))
        assertEquals(FeedFollowUpTrigger.FOLLOW, state.trigger(FeedEvent.Action(anchor, FeedActionKind.DETAILS)))
        assertEquals(FeedFollowUpTrigger.NONE, state.trigger(FeedEvent.Action(anchor, FeedActionKind.WATCH_NOW)))
        assertEquals(FeedFollowUpTrigger.NONE, state.trigger(FeedEvent.Action(anchor, FeedActionKind.NOT_INTERESTED)))
        assertEquals(FeedFollowUpTrigger.NONE, state.trigger(FeedEvent.TrailerShown(anchor)))
    }

    @Test
    fun fastSkipOfATitleThatIsNoFollowUpDemotesNothing() {
        val state = armed()

        assertEquals(FeedFollowUpTrigger.NONE, state.trigger(left(feedCandidate("other"), 0.01, 1_000L)))
        assertTrue(state.signals(0L).demotions.isEmpty())
        assertEquals(3, boostOf(state)?.ids?.size)
    }

    @Test
    fun armBoostsRelatedTitlesMinusAnchorAndShownTitles() {
        val state = FeedFollowUpState()
        state.onShown(feedCandidate("r2"))
        state.onShown(anchor)

        state.arm(anchor, related + feedCandidate("anchor"), emptyList())

        val boost = boostOf(state)
        assertEquals(setOf("r1", "r3"), boost?.ids)
        assertEquals(weights.slots, boost?.slotsLeft)
        assertEquals(anchor.name, boost?.anchorName)
    }

    @Test
    fun emptyRelatedFallsBackToInPoolNeighbours() {
        val state = FeedFollowUpState()
        val pool = listOf(
            feedCandidate("n1", genres = listOf("crime", "drama", "thriller")),
            feedCandidate("main-only", genres = listOf("crime", "drama")),
            feedCandidate("side-only", genres = listOf("thriller", "crime")),
            feedCandidate("franchise", genres = listOf("comedy")).copy(franchise = "saga"),
            anchor
        )

        state.arm(anchor.copy(franchise = "saga"), emptyList(), pool)

        assertEquals(setOf("n1", "franchise"), boostOf(state)?.ids)
    }

    @Test
    fun showingBoostedTitlesCountsDownAndDropsThem() {
        val state = armed()

        state.onShown(feedCandidate("r1"))
        state.onShown(feedCandidate("unrelated"))

        val boost = boostOf(state)
        assertEquals(setOf("r2", "r3"), boost?.ids)
        assertEquals(weights.slots - 1, boost?.slotsLeft)
    }

    @Test
    fun boostLapsesAfterSlotsPlusExtraShown() {
        val state = armed()

        repeat(weights.slots + weights.extraShown - 1) { state.onShown(feedCandidate("other$it")) }
        assertEquals(3, boostOf(state)?.ids?.size)

        state.onShown(feedCandidate("last"))
        assertNull(boostOf(state))
    }

    @Test
    fun boostEndsOnceEveryBoostedTitleWasShown() {
        val state = armed()

        related.forEach(state::onShown)

        assertNull(boostOf(state))
    }

    @Test
    fun armWithNothingLeftKeepsTheBoostInForce() {
        val state = armed()
        val second = feedCandidate("second")
        state.onShown(second)

        state.arm(second, listOf(anchor, second), emptyList())

        assertEquals(anchor.name, boostOf(state)?.anchorName)
        assertEquals(3, boostOf(state)?.ids?.size)
    }

    @Test
    fun fastSkipOfAShownFollowUpEndsTheBoostAndDemotesItsSiblings() {
        val state = armed()
        val skipped = feedCandidate("r1", extraIds = setOf("tt1"))
        state.onShown(skipped)

        assertEquals(FeedFollowUpTrigger.DEMOTE, state.trigger(left(skipped, 0.01, weights.skipDemoteMs - 1)))

        val signals = state.signals(0L)
        assertNull(signals.followUp)
        assertEquals(mapOf("r2" to weights.demotion, "r3" to weights.demotion), signals.demotions)
    }

    @Test
    fun onlyTheLatestArmsMembersAreFollowUps() {
        val state = armed()
        val next = feedCandidate("next")
        state.onShown(next)
        state.arm(next, listOf(feedCandidate("fresh")), emptyList())

        assertEquals(FeedFollowUpTrigger.NONE, state.trigger(left(feedCandidate("r1"), 0.01, 1_000L)))
        assertTrue(state.signals(0L).demotions.isEmpty())
        assertEquals(setOf("fresh"), boostOf(state)?.ids)
    }

    @Test
    fun skipAtTheDemoteThresholdIsNotFast() {
        val state = armed()

        assertEquals(FeedFollowUpTrigger.NONE, state.trigger(left(feedCandidate("r1"), 0.02, weights.skipDemoteMs)))
        assertTrue(state.signals(0L).demotions.isEmpty())
    }

    @Test
    fun siblingsIncludePoolTitlesSharingAnchorSeedOrFranchise() {
        val state = FeedFollowUpState()
        val pool = listOf(
            feedCandidate("same-anchor").copy(followUpOf = "Title x"),
            feedCandidate("same-seed", seedName = "Seed"),
            feedCandidate("same-franchise").copy(franchise = "saga"),
            feedCandidate("stranger", seedName = "Other")
        )
        state.arm(anchor, listOf(feedCandidate("r1")), pool)
        val skipped = feedCandidate("lone", seedName = "Seed").copy(followUpOf = "Title x", franchise = "saga")

        assertEquals(FeedFollowUpTrigger.DEMOTE, state.trigger(left(skipped, 0.01, 1_000L)))

        assertEquals(setOf("same-anchor", "same-seed", "same-franchise"), state.signals(0L).demotions.keys)
        assertEquals(setOf("r1"), boostOf(state)?.ids)
    }

    @Test
    fun demotedTitlesAreNotBoostedByALaterArm() {
        val state = armed()
        state.onShown(feedCandidate("r1"))
        state.trigger(left(feedCandidate("r1"), 0.01, 1_000L))
        val next = feedCandidate("next")
        state.onShown(next)

        state.arm(next, listOf(feedCandidate("r2"), feedCandidate("fresh")), emptyList())

        assertEquals(setOf("fresh"), boostOf(state)?.ids)
    }

    @Test
    fun signalsHoldACopyOfTheDemotions() {
        val state = armed()
        val before = state.signals(0L)

        state.trigger(left(feedCandidate("r1"), 0.01, 1_000L))

        assertTrue(before.demotions.isEmpty())
        assertFalse(state.signals(0L).demotions.isEmpty())
        assertEquals(42L, state.signals(visitStartMs = 42L).visitStartMs)
    }

    @Test
    fun ruleKeepsTheWindowForBoostedTitlesMinusPinnedOnes() {
        val boost = FeedFollowUpBoost("Anchor", setOf("r1", "r2"), slotsLeft = 3)
        val remaining = listOf(scored(feedCandidate("r1"), 1.0), scored(feedCandidate("x"), 5.0))
        val pinned = FeedAssemblyContext(emptyMap(), 0, previous = listOf(feedCandidate("r2")), followUp = boost)
        val rule = FeedFollowUpRule()

        assertTrue(rule.ruleFor(1, remaining, pinned)(feedCandidate("r1")))
        assertFalse(rule.ruleFor(1, remaining, pinned)(feedCandidate("x")))
        assertTrue(rule.ruleFor(2, remaining, pinned)(feedCandidate("x")))
        assertTrue(rule.ruleFor(0, remaining.drop(1), pinned)(feedCandidate("x")))
        assertTrue(rule.ruleFor(0, remaining, pinned.copy(followUp = null))(feedCandidate("x")))
    }

    @Test
    fun biasSubtractsTheLargestDemotionAndResorts() {
        val first = scored(feedCandidate("a", extraIds = setOf("tt-a")), 5.0).copy(lastResort = true)
        val second = scored(feedCandidate("b"), 3.0)
        val signals = FeedSessionSignals(0L, followUp = null, demotions = mapOf("a" to 1.0, "tt-a" to 4.0))

        val out = FeedFollowUpBias().apply(listOf(first, second), signals)

        assertEquals(listOf("b", "a"), out.map { it.candidate.ids.first() })
        assertEquals(1.0, out[1].score, 1e-9)
        assertTrue(out[1].lastResort)
    }

    @Test
    fun biasWithoutDemotionsReturnsTheSameList() {
        val ranked = listOf(scored(feedCandidate("a"), 1.0))

        assertSame(ranked, FeedFollowUpBias().apply(ranked, FeedSessionSignals(0L, null, emptyMap())))
    }
}
