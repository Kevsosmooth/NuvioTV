package com.nuvio.tv.domain.feed.rank

import com.nuvio.tv.domain.feed.FEED_TEST_DAY_MS
import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.feedCandidate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedScorerTest {
    private val noJitter = FeedWeights(scoring = FeedScoringWeights(jitterMax = 0.0))
    private val scorer = FeedScorer(noJitter, now = { FEED_TEST_NOW }, random = Random(7))

    private fun context(
        genreWeights: Map<String, Double> = emptyMap(),
        profile: FeedProfile = FeedProfile(),
        watchStates: Map<String, FeedWatchState> = emptyMap()
    ) = FeedRankContext(profile, genreWeights, watchStates)

    @Test
    fun `taste sums the first three genres with main and side weights plus type affinity`() {
        val candidate = feedCandidate("a", genres = listOf("crime", "thriller", "drama", "horror"))
        val ctx = context(
            genreWeights = mapOf("crime" to 2.0, "thriller" to 1.0, "drama" to -1.0, "horror" to 5.0),
            profile = FeedProfile(typeAffinity = mapOf("movie" to 0.5))
        )

        assertEquals(2.0 + 0.6 - 0.6 + 0.5, scorer.breakdown(candidate, ctx).taste, 1e-9)
    }

    @Test
    fun `taste clamps genres at 8 and type affinity at 1`() {
        val candidate = feedCandidate("a", genres = listOf("crime", "thriller", "drama"))
        val ctx = context(
            genreWeights = mapOf("crime" to 10.0, "thriller" to 10.0, "drama" to 10.0),
            profile = FeedProfile(typeAffinity = mapOf("movie" to 3.0))
        )

        assertEquals(9.0, scorer.breakdown(candidate, ctx).taste, 1e-9)
    }

    @Test
    fun `inherited seed genres count at half strength`() {
        val ctx = context(genreWeights = mapOf("crime" to 4.0))
        val own = feedCandidate("a", genres = listOf("crime"))
        val inherited = feedCandidate("b", genres = listOf("crime"), genresInherited = true)

        assertEquals(4.0, scorer.breakdown(own, ctx).taste, 1e-9)
        assertEquals(2.0, scorer.breakdown(inherited, ctx).taste, 1e-9)
    }

    @Test
    fun `source term follows the source kind`() {
        val ctx = context()
        fun sourceOf(kind: FeedSourceKind, strength: Double = 0.0) =
            scorer.breakdown(feedCandidate("a", source = kind, seedStrength = strength), ctx).source

        assertEquals(4.0, sourceOf(FeedSourceKind.MY_LIST), 1e-9)
        assertEquals(1.5, sourceOf(FeedSourceKind.RELATED_TRAKT, strength = 0.5), 1e-9)
        assertEquals(3.0, sourceOf(FeedSourceKind.RELATED_TMDB, strength = 1.0), 1e-9)
        assertEquals(1.5, sourceOf(FeedSourceKind.TMDB_TRENDING), 1e-9)
        assertEquals(1.5, sourceOf(FeedSourceKind.TMDB_DISCOVER_GENRE), 1e-9)
        assertEquals(0.0, sourceOf(FeedSourceKind.TMDB_DISCOVER), 1e-9)
        assertEquals(0.0, sourceOf(FeedSourceKind.ADDON_CATALOG), 1e-9)
    }

    @Test
    fun `fresh rewards this year and last year`() {
        val ctx = context()
        assertEquals(1.5, scorer.breakdown(feedCandidate("a", year = 2026), ctx).fresh, 1e-9)
        assertEquals(0.75, scorer.breakdown(feedCandidate("a", year = 2025), ctx).fresh, 1e-9)
        assertEquals(0.0, scorer.breakdown(feedCandidate("a", year = 2024), ctx).fresh, 1e-9)
        assertEquals(0.0, scorer.breakdown(feedCandidate("a", year = null), ctx).fresh, 1e-9)
    }

    @Test
    fun `quality shrinks the rating toward 6_5 by its vote count, then clamps and adds list rank`() {
        val ctx = context()
        fun qualityOf(rating: Float?, votes: Int? = null, rank: Int = 0, size: Int = 0) = scorer.breakdown(
            feedCandidate("a", rating = rating, sourceRank = rank, sourceSize = size).copy(voteCount = votes),
            ctx
        ).quality

        assertEquals(0.375, qualityOf(8.0f, votes = 300), 1e-6)
        assertEquals(0.0, qualityOf(8.0f, votes = 0), 1e-6)
        assertEquals(1.5 * 0.5 * 500 / 800, qualityOf(8.0f), 1e-6)
        assertEquals(1.25, qualityOf(9.8f, votes = 100_000), 1e-6)
        assertEquals(-1.0, qualityOf(2.0f, votes = 100_000), 1e-6)
        assertEquals(0.0, qualityOf(null), 1e-6)
        assertEquals(0.5, qualityOf(null, rank = 0, size = 10), 1e-6)
        assertEquals(0.25, qualityOf(null, rank = 5, size = 10), 1e-6)
    }

    @Test
    fun `a 9_0 from 12 votes scores below a 7_8 from 5000`() {
        val ctx = context()
        fun qualityOf(rating: Float, votes: Int) =
            scorer.breakdown(feedCandidate("a", rating = rating).copy(voteCount = votes), ctx).quality

        assertTrue(qualityOf(9.0f, 12) < qualityOf(7.8f, 5_000))
    }

    @Test
    fun `affinity term joins the breakdown and the total`() {
        val ctx = context(profile = FeedProfile(affinity = mapOf("d:jane roe" to 2.0, "f:saga" to 1.0)))
        val candidate = feedCandidate("a", year = null).copy(directors = listOf("Jane  Roe"), franchise = "saga")

        val breakdown = scorer.breakdown(candidate, ctx)

        assertEquals(0.8 * 2.0 + 1.0, breakdown.affinity, 1e-9)
        assertEquals(breakdown.affinity, breakdown.total, 1e-9)
    }

    @Test
    fun `seen penalty halves every 7 days and matches any alias`() {
        val candidate = feedCandidate("tmdb:5", extraIds = setOf("tt5"))
        fun seenAfter(days: Long) = scorer.breakdown(
            candidate,
            context(profile = FeedProfile(seenAtMs = mapOf("tt5" to FEED_TEST_NOW - days * FEED_TEST_DAY_MS)))
        ).seen

        assertEquals(6.0, seenAfter(0), 1e-9)
        assertEquals(3.0, seenAfter(7), 1e-9)
        assertTrue(seenAfter(30) < 0.5)
        assertEquals(0.0, scorer.breakdown(candidate, context()).seen, 1e-9)
    }

    @Test
    fun `watched titles shown anyway sink by watch state`() {
        val candidate = feedCandidate("a", extraIds = setOf("tt1"))
        fun seenWith(state: FeedWatchState) =
            scorer.breakdown(candidate, context(watchStates = mapOf("tt1" to state))).seen

        assertEquals(4.0, seenWith(FeedWatchState.FINISHED), 1e-9)
        assertEquals(1.0, seenWith(FeedWatchState.IN_PROGRESS), 1e-9)
    }

    @Test
    fun `jitter stays in 0 to 0_5 and repeats for the same seed`() {
        val candidates = (1..50).map { feedCandidate("t$it") }
        val first = FeedScorer(now = { FEED_TEST_NOW }, random = Random(42)).rank(candidates, context())
        val second = FeedScorer(now = { FEED_TEST_NOW }, random = Random(42)).rank(candidates, context())

        assertEquals(first, second)
        assertTrue(first.all { it.score >= 0.0 && it.score < 0.5 })
        assertTrue(first.map { it.score }.distinct().size > 1)
    }

    @Test
    fun `rank drops hidden titles by any alias and sorts best first`() {
        val ctx = context(
            genreWeights = mapOf("crime" to 3.0, "comedy" to 1.0),
            profile = FeedProfile(hiddenIds = setOf("tt9"))
        )
        val ranked = scorer.rank(
            listOf(
                feedCandidate("low", genres = listOf("comedy")),
                feedCandidate("hidden", genres = listOf("crime"), extraIds = setOf("tt9")),
                feedCandidate("high", genres = listOf("crime"))
            ),
            ctx
        )

        assertEquals(listOf("high", "low"), ranked.map { it.candidate.ids.first() })
        assertEquals(listOf(3.0, 1.0), ranked.map { it.score })
    }

    @Test
    fun `total is taste plus affinity plus source plus fresh plus quality minus seen plus jitter`() {
        val breakdown = FeedScoreBreakdown(
            taste = 2.0,
            affinity = 0.5,
            source = 4.0,
            fresh = 1.5,
            quality = 0.5,
            seen = 3.0,
            jitter = 1.0
        )
        assertEquals(6.5, breakdown.total, 1e-9)
    }
}
