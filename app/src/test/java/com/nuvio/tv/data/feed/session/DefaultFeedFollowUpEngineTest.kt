package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedReason
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

class DefaultFeedFollowUpEngineTest {
    private val anchor = feedCandidate("anchor", genres = listOf("crime", "thriller"))
    private val item = feedTestItem(anchor)
    private val finish = FeedEvent.TrailerLeft(anchor, watchedFraction = 0.95, watchedMs = 90_000L)
    private val related = (1..3).map { feedCandidate("rel$it", genres = listOf("crime"), seedName = "Anchor seed") }

    private fun engineOf(vararg sources: FeedCandidateSource) =
        DefaultFeedFollowUpEngine(sources.toSet(), FeedSessionClock({ FEED_TEST_NOW }, Random(1)))

    @Test
    fun `a finish fetches related titles for the item and tags them`() = runTest {
        val source = StubRelatedSource(FeedSourceKind.RELATED_TMDB) { related }
        val engine = engineOf(source)

        val result = engine.onEvent(finish, item, emptyList())

        assertEquals(related.map { it.copy(followUpOf = item.meta.name) }, result.extra)
        assertTrue(result.replan)
        val request = source.requests.single()
        assertEquals(12, request.limit)
        assertEquals(emptySet<String>(), request.excludeIds)
        val seed = request.seeds.single()
        assertEquals(item.meta, seed.meta)
        assertEquals(1.0, seed.strength, 0.0)
        assertEquals(FEED_TEST_NOW, seed.lastWatchedMs)
        assertEquals(setOf("rel1", "rel2", "rel3"), engine.signals(FEED_TEST_NOW).followUp?.ids)
    }

    @Test
    fun `My List and Details fetch too`() = runTest {
        listOf(FeedActionKind.MY_LIST, FeedActionKind.DETAILS).forEach { kind ->
            val source = StubRelatedSource(FeedSourceKind.RELATED_TMDB) { related }

            val result = engineOf(source).onEvent(FeedEvent.Action(anchor, kind), item, emptyList())

            assertEquals(3, result.extra.size)
            assertEquals(1, source.requests.size)
        }
    }

    @Test
    fun `watch now does not fetch`() = runTest {
        val source = StubRelatedSource(FeedSourceKind.RELATED_TMDB) { related }

        val result = engineOf(source).onEvent(FeedEvent.Action(anchor, FeedActionKind.WATCH_NOW), item, emptyList())

        assertEquals(FeedFollowUpResult.NONE, result)
        assertTrue(source.requests.isEmpty())
    }

    @Test
    fun `the first available related source by kind order serves the fetch`() = runTest {
        val unavailableTmdb = StubRelatedSource(FeedSourceKind.RELATED_TMDB, available = false) { related }
        val trakt = StubRelatedSource(FeedSourceKind.RELATED_TRAKT) { related }
        val simkl = StubRelatedSource(FeedSourceKind.RELATED_SIMKL) { related }
        val catalog = StubRelatedSource(FeedSourceKind.ADDON_CATALOG) { related }

        engineOf(simkl, catalog, trakt, unavailableTmdb).onEvent(finish, item, emptyList())

        assertEquals(1, trakt.requests.size)
        assertTrue(unavailableTmdb.requests.isEmpty())
        assertTrue(simkl.requests.isEmpty())
        assertTrue(catalog.requests.isEmpty())
    }

    @Test
    fun `no available related source gives no extra titles and no crash`() = runTest {
        val unavailable = StubRelatedSource(FeedSourceKind.RELATED_TMDB, available = false) { related }
        val discover = StubRelatedSource(FeedSourceKind.TMDB_DISCOVER) { related }

        val none = engineOf(unavailable, discover).onEvent(finish, item, emptyList())
        val noSources = engineOf().onEvent(finish, item, emptyList())

        assertEquals(emptyList<FeedCandidate>(), none.extra)
        assertEquals(emptyList<FeedCandidate>(), noSources.extra)
        assertTrue(unavailable.requests.isEmpty())
        assertTrue(discover.requests.isEmpty())
    }

    @Test
    fun `a source slower than four seconds gives no extra titles`() = runTest {
        val slow = StubRelatedSource(FeedSourceKind.RELATED_TMDB) {
            delay(DefaultFeedFollowUpEngine.FETCH_TIMEOUT_MS + 1)
            related
        }

        val result = engineOf(slow).onEvent(finish, item, emptyList())

        assertEquals(emptyList<FeedCandidate>(), result.extra)
    }

    @Test
    fun `a failing source gives no extra titles`() = runTest {
        val failing = StubRelatedSource(FeedSourceKind.RELATED_TMDB) { error("network down") }

        val result = engineOf(failing).onEvent(finish, item, emptyList())

        assertEquals(emptyList<FeedCandidate>(), result.extra)
    }

    @Test
    fun `cancellation propagates out of the fetch`() = runTest {
        val cancelled = StubRelatedSource(FeedSourceKind.RELATED_TMDB) { throw CancellationException("scope gone") }

        try {
            engineOf(cancelled).onEvent(finish, item, emptyList())
            fail("expected the cancellation to propagate")
        } catch (expected: CancellationException) {
            assertEquals("scope gone", expected.message)
        }
    }

    @Test
    fun `a fast skip of a follow-up replans and demotes its siblings without fetching`() = runTest {
        val source = StubRelatedSource(FeedSourceKind.RELATED_TMDB) { related }
        val engine = engineOf(source)
        val tagged = engine.onEvent(finish, item, emptyList()).extra
        engine.onShown(tagged.first())

        val result = engine.onEvent(
            FeedEvent.TrailerLeft(tagged.first(), watchedFraction = 0.05, watchedMs = 1_000L),
            feedTestItem(tagged.first()),
            emptyList()
        )

        assertTrue(result.replan)
        assertEquals(emptyList<FeedCandidate>(), result.extra)
        assertEquals(1, source.requests.size)
        assertEquals(setOf("rel2", "rel3"), engine.signals(FEED_TEST_NOW).demotions.keys)
    }

    @Test
    fun `a short watch of an ordinary title changes nothing`() = runTest {
        val source = StubRelatedSource(FeedSourceKind.RELATED_TMDB) { related }
        val engine = engineOf(source)

        val result = engine.onEvent(FeedEvent.TrailerLeft(anchor, watchedFraction = 0.05, watchedMs = 1_000L), item, emptyList())

        assertEquals(FeedFollowUpResult.NONE, result)
        assertTrue(source.requests.isEmpty())
        assertNull(engine.signals(FEED_TEST_NOW).followUp)
    }

    @Test
    fun `more like wins over the seed name`() {
        val candidate = feedCandidate("a", seedName = "Heat").copy(followUpOf = "Up")

        val reason = FeedReason.forCandidate(candidate, FEED_TEST_NOW)

        assertEquals(FeedReason.MoreLike("Up"), reason)
        assertEquals("More like Up", reason.englishText)
        assertEquals(
            FeedReason.BecauseYouWatched("Heat"),
            FeedReason.forCandidate(candidate.copy(followUpOf = null), FEED_TEST_NOW)
        )
    }
}

/** A related source answering with [answer] and recording every request it gets. */
private class StubRelatedSource(
    override val kind: FeedSourceKind,
    private val available: Boolean = true,
    private val answer: suspend (FeedSourceRequest) -> List<FeedCandidate>
) : FeedCandidateSource {
    val requests = mutableListOf<FeedSourceRequest>()

    override suspend fun isAvailable(): Boolean = available

    override suspend fun load(request: FeedSourceRequest): List<FeedCandidate> {
        requests += request
        return answer(request)
    }
}
