package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedReason
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Titles a follow-up finds say "More like" their trailer once queued, whether they are new to the
 * pool, already in it, or already looked up untagged.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FeedFollowUpLabelTest {

    private val sample = FeedWatchSample(watchedMs = 9_500L, durationMs = 10_000L)
    private val catalog = feedTestCatalog("c", 30, listOf("action", "comedy", "drama"))

    @Test
    fun `follow-up titles keep the More like label in the queue`() = runTest {
        var related: Map<String, FeedCandidate> = emptyMap()
        lateinit var harness: FeedSessionHarness
        harness = FeedSessionHarness(backgroundScope, catalogSource(catalog), followUp = { event ->
            if (event !is FeedEvent.TrailerLeft || related.isNotEmpty()) return@FeedSessionHarness FeedFollowUpResult.NONE
            val queued = harness.session.state.value.items.map { it.candidate }
            val notQueued = catalog.filterNot { title -> queued.any { it.sharesAliasWith(title.ids) } }
            val lookedUp = harness.resolver.resolvedKeys.toSet()
            related = mapOf(
                "new" to feedCandidate("f0"),
                "pooled" to notQueued.first { feedLookupId(it) !in lookedUp },
                "cached" to notQueued.first { feedLookupId(it) in lookedUp }
            ).mapValues { (_, title) -> title.copy(followUpOf = ANCHOR) }
            FeedFollowUpResult(related.values.toList(), replan = true)
        })
        harness.session.open(backgroundScope)
        settle()

        val seen = HashMap<String, FeedItem>()
        repeat(MAX_MOVES) {
            harness.session.state.value.items.forEach { seen[it.key] = it }
            harness.session.next(sample)
            settle()
        }
        harness.session.state.value.items.forEach { seen[it.key] = it }

        assertEquals(setOf("new", "pooled", "cached"), related.keys)
        val reasons = related.mapValues { (_, title) ->
            seen.values.firstOrNull { it.candidate.sharesAliasWith(title.ids) }?.reason
        }
        val expected = FeedReason.MoreLike(ANCHOR)
        assertEquals(related.mapValues { expected }, reasons)
    }

    private companion object {
        const val ANCHOR = "Anchor Title"
        const val MAX_MOVES = 40
    }
}
