package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.feed.FeedCandidateMixer
import com.nuvio.tv.data.feed.FeedTierResolver
import com.nuvio.tv.data.feed.fakeFeedSourceOf
import com.nuvio.tv.data.local.MoreLikeThisSourcePreference
import com.nuvio.tv.data.local.TrailerFeedProfileDataStore
import com.nuvio.tv.data.local.TrailerSettings
import com.nuvio.tv.data.local.TrailerSettingsDataStore
import com.nuvio.tv.domain.feed.FEED_TEST_NOW
import com.nuvio.tv.domain.feed.feedCandidate
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedReason
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedAliasResolver
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSeed
import com.nuvio.tv.domain.feed.source.FeedSeedProvider
import com.nuvio.tv.domain.feed.session.FeedDeviceLimits
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedTrailer
import com.nuvio.tv.domain.feed.session.FeedWatchBadge
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.repository.WatchProgressRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import javax.inject.Provider
import kotlin.random.Random

const val FEED_TEST_MAX_HEIGHT = 1080

/** Virtual time [settle] skips: far past every fake resolver delay. */
private const val FEED_TEST_SETTLE_MS = 60 * 60 * 1000L

/**
 * Runs the session's work to rest. The session is opened in `backgroundScope`, whose tasks
 * `advanceUntilIdle` never runs on its own (it stops once no foreground task is left).
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
fun TestScope.settle() {
    advanceTimeBy(FEED_TEST_SETTLE_MS)
    runCurrent()
}

fun feedTestMeta(
    id: String,
    type: ContentType = ContentType.MOVIE,
    videos: List<Video> = emptyList(),
    imdbId: String? = null
): Meta = Meta(
    id = id,
    type = type,
    name = "Title $id",
    poster = null,
    posterShape = PosterShape.POSTER,
    background = null,
    logo = null,
    description = null,
    releaseInfo = "2000",
    imdbRating = null,
    genres = emptyList(),
    runtime = null,
    director = emptyList(),
    cast = emptyList(),
    videos = videos,
    country = null,
    awards = null,
    language = null,
    links = emptyList(),
    imdbId = imdbId
)

fun feedTestEpisode(season: Int, episode: Int): Video = Video(
    id = "ep-$season-$episode",
    title = "Episode $episode",
    released = null,
    thumbnail = null,
    season = season,
    episode = episode,
    overview = null
)

fun feedTestItem(candidate: FeedCandidate): FeedItem {
    val key = feedLookupId(candidate)
    return FeedItem(
        key = key,
        candidate = candidate,
        meta = feedTestMeta(key),
        trailer = FeedTrailer(videoUrl = "https://video.test/$key", audioUrl = null, youtubeKey = "yt-$key"),
        reason = FeedReason.PopularRightNow,
        badge = FeedWatchBadge.None
    )
}

/** [count] catalog titles `<prefix>N` whose main genre cycles through [genres]. */
fun feedTestCatalog(prefix: String, count: Int, genres: List<String> = listOf("drama")): List<FeedCandidate> =
    (0 until count).map { index ->
        feedCandidate("$prefix$index", genres = listOf(genres[index % genres.size]), sourceRank = index)
    }

/**
 * A resolver that succeeds for every title except [unresolvable], after [delayMs] of virtual time,
 * and waits for [gate] when one is set. Counts calls and the peak of concurrent lookups.
 */
class FakeFeedItemResolver(
    private val unresolvable: Set<String> = emptySet(),
    private val delayMs: Long = 0L
) : FeedItemResolver {
    var gate: CompletableDeferred<Unit>? = null
    val heights = mutableListOf<Int>()
    var inFlight = 0
        private set
    var maxInFlight = 0
        private set

    override suspend fun resolve(candidate: FeedCandidate, maxHeight: Int): FeedItem? {
        heights += maxHeight
        inFlight++
        maxInFlight = maxOf(maxInFlight, inFlight)
        try {
            if (delayMs > 0L) delay(delayMs)
            gate?.await()
        } finally {
            inFlight--
        }
        return if (candidate.ids.any(unresolvable::contains)) null else feedTestItem(candidate)
    }
}

/** A session over [sources] with fake stores, a pinned clock and seeded randomness. */
class FeedSessionHarness(
    sources: Set<FeedCandidateSource>,
    seeds: List<FeedSeed> = emptyList(),
    val resolver: FakeFeedItemResolver = FakeFeedItemResolver(),
    preload: Int = 1
) {
    val progress = MutableStateFlow<List<WatchProgress>>(emptyList())
    val finishedIds = MutableStateFlow<Set<String>>(emptySet())
    val settings = MutableStateFlow(TrailerSettings())
    var stored = FeedProfile()
        private set

    private val clock = FeedSessionClock({ FEED_TEST_NOW }, Random(SEED))
    private val store = mockk<TrailerFeedProfileDataStore> {
        coEvery { update(any()) } coAnswers {
            stored = firstArg<(FeedProfile) -> FeedProfile>()(stored)
        }
    }
    private val tierResolver = mockk<FeedTierResolver> {
        coEvery { resolve(any()) } answers {
            FeedTierResolver.planFor(firstArg(), false, false, MoreLikeThisSourcePreference.TRAKT)
        }
    }
    private val seedProvider = object : FeedSeedProvider {
        override suspend fun seeds(): List<FeedSeed> = seeds
    }
    private val aliasResolver = object : FeedAliasResolver {
        override suspend fun resolve(candidates: List<FeedCandidate>): List<FeedCandidate> = candidates
    }
    private val repository = mockk<WatchProgressRepository> {
        every { allProgress } returns progress
        every { observeWatchedMovieIds() } returns finishedIds
    }
    private val settingsStore = mockk<TrailerSettingsDataStore> {
        every { settings } returns this@FeedSessionHarness.settings
    }
    private val limits = object : FeedDeviceLimits {
        override val maxVideoHeight: Int = FEED_TEST_MAX_HEIGHT
        override val preloadAhead: Int = preload
        override val preloadBehind: Int = 1
    }

    val session = DefaultFeedSession(
        pools = Provider { FeedSessionPool(seedProvider, tierResolver, FeedCandidateMixer(sources), aliasResolver, clock) },
        learnings = Provider { FeedSessionLearning(store, clock) },
        resolver = resolver,
        watchSnapshots = FeedWatchSnapshots(repository, settingsStore),
        limits = limits,
        clock = clock
    )

    private companion object {
        const val SEED = 7
    }
}

fun catalogSource(items: List<FeedCandidate>): Set<FeedCandidateSource> =
    setOf(fakeFeedSourceOf(FeedSourceKind.ADDON_CATALOG, items))
