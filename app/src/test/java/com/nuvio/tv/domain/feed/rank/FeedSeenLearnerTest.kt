package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.feedCandidate
import org.junit.Assert.assertEquals
import org.junit.Test

/** [FeedSeenLearner]: what the seen ledger records when a trailer is shown and left. */
class FeedSeenLearnerTest {
    private var nowMs = FEED_TEST_NOW
    private val learner = FeedSeenLearner(now = { nowMs })
    private val title = feedCandidate("tt1", extraIds = setOf("tmdb:9"))

    private fun left(fraction: Double, watchedMs: Long) = FeedEvent.TrailerLeft(title, fraction, watchedMs)

    @Test
    fun shownWritesShownAndSeenAtForEveryAlias() {
        val after = learner.shown(FeedProfile(), FeedEvent.TrailerShown(title))

        val entry = FeedSeenEntry(FEED_TEST_NOW, FeedSeenOutcome.SHOWN)
        assertEquals(mapOf("tt1" to entry, "tmdb:9" to entry), after.seenLog)
        assertEquals(mapOf("tt1" to FEED_TEST_NOW, "tmdb:9" to FEED_TEST_NOW), after.seenAtMs)
    }

    @Test
    fun leftRecordsFinishedSkippedOrWatched() {
        assertEquals(FeedSeenOutcome.FINISHED, learner.outcomeOf(left(0.9, 135_000L)))
        assertEquals(FeedSeenOutcome.SKIPPED, learner.outcomeOf(left(0.02, 3_000L)))
        assertEquals(FeedSeenOutcome.WATCHED, learner.outcomeOf(left(0.2, 3_000L)))
        assertEquals(FeedSeenOutcome.WATCHED, learner.outcomeOf(left(0.05, 10_000L)))
        assertEquals(FeedSeenOutcome.WATCHED, learner.outcomeOf(left(0.6, 90_000L)))
    }

    @Test
    fun leftReplacesTheShownEntryAndStampsSeenAt() {
        val shown = learner.shown(FeedProfile(), FeedEvent.TrailerShown(title))
        nowMs += 3_000L

        val after = learner.left(shown, left(0.02, 3_000L))

        assertEquals(FeedSeenEntry(nowMs, FeedSeenOutcome.SKIPPED), after.seenLog["tt1"])
        assertEquals(nowMs, after.seenAtMs["tmdb:9"])
    }

    @Test
    fun finishedIsNeverDowngraded() {
        val finished = learner.left(FeedProfile(), left(0.95, 140_000L))
        nowMs += FEED_TEST_DAY_MS

        val shownAgain = learner.shown(finished, FeedEvent.TrailerShown(title))
        val skippedAgain = learner.left(shownAgain, left(0.01, 1_000L))

        val entry = FeedSeenEntry(nowMs, FeedSeenOutcome.FINISHED)
        assertEquals(entry, shownAgain.seenLog["tt1"])
        assertEquals(mapOf("tt1" to entry, "tmdb:9" to entry), skippedAgain.seenLog)
    }

    @Test
    fun finishedOnAnyAliasCarriesOverToTheWholeTitle() {
        val profile = FeedProfile(seenLog = mapOf("tmdb:9" to FeedSeenEntry(FEED_TEST_NOW - FEED_TEST_DAY_MS, FeedSeenOutcome.FINISHED)))

        val after = learner.shown(profile, FeedEvent.TrailerShown(title))

        assertEquals(FeedSeenOutcome.FINISHED, after.seenLog["tt1"]?.outcome)
    }

    @Test
    fun entriesOlderThan180DaysArePrunedOnTheNextWrite() {
        val old = FeedSeenEntry(FEED_TEST_NOW - 181 * FEED_TEST_DAY_MS, FeedSeenOutcome.FINISHED)
        val recent = FeedSeenEntry(FEED_TEST_NOW - 179 * FEED_TEST_DAY_MS, FeedSeenOutcome.WATCHED)
        val profile = FeedProfile(seenLog = mapOf("old" to old, "recent" to recent))

        val after = learner.shown(profile, FeedEvent.TrailerShown(feedCandidate("new")))

        assertEquals(setOf("recent", "new"), after.seenLog.keys)
    }

    @Test
    fun feedLearnerRoutesShownAndLeftIntoTheLedger() {
        val feedLearner = FeedLearner(now = { nowMs })

        val shown = feedLearner.apply(FeedProfile(), FeedEvent.TrailerShown(title))
        val left = feedLearner.apply(shown, left(0.95, 140_000L))

        assertEquals(0, shown.eventCount)
        assertEquals(FeedSeenOutcome.SHOWN, shown.seenLog["tt1"]?.outcome)
        assertEquals(FeedSeenOutcome.FINISHED, left.seenLog["tmdb:9"]?.outcome)
    }
}
