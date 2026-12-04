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
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedPlanStages
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedReason
import com.nuvio.tv.domain.feed.rank.FeedSessionSignals
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.source.FeedAliasResolver
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSeed
import com.nuvio.tv.domain.feed.source.FeedSeedProvider
import com.nuvio.tv.domain.feed.session.FeedDeviceLimits
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedSnapshot
import com.nuvio.tv.domain.feed.session.FeedSnapshotStore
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
import kotlinx.coroutines.CoroutineScope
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

/** The snapshot store of each profile ([profileId] picks the active one), recording writes and clears. */
class FakeFeedSnapshotStore(private val profileId: () -> Int) : FeedSnapshotStore {
    val saved = HashMap<Int, FeedSnapshot>()
    val writes = mutableListOf<FeedSnapshot>()
    var clears = 0
        private set

    override suspend fun read(): FeedSnapshot? = saved[profileId()]

    override suspend fun write(snapshot: FeedSnapshot) {
        writes += snapshot
        saved[profileId()] = snapshot
    }

    override suspend fun clear() {
        clears++
        saved.remove(profileId())
    }
}

/** A follow-up engine that records what it is told and answers each event with [result]. */
class RecordingFeedFollowUpEngine(
    private val result: (FeedEvent) -> FeedFollowUpResult = { FeedFollowUpResult.NONE }
) : FeedFollowUpEngine {
    val events = mutableListOf<Pair<FeedEvent, FeedItem>>()
    val pools = mutableListOf<List<FeedCandidate>>()
    val shown = mutableListOf<FeedCandidate>()

    override suspend fun onEvent(event: FeedEvent, item: FeedItem, pool: List<FeedCandidate>): FeedFollowUpResult {
        events += event to item
        pools += pool
        return result(event)
    }

    override fun onShown(candidate: FeedCandidate) {
        shown += candidate
    }

    override fun signals(visitStartMs: Long): FeedSessionSignals =
        FeedSessionSignals(visitStartMs, followUp = null, demotions = emptyMap())
}

/** A pool over [sources] with [seeds], a plain tier plan and no alias widening; [stages] replace the real ones. */
fun feedTestPool(
    sources: Set<FeedCandidateSource>,
    clock: FeedSessionClock,
    seeds: List<FeedSeed> = emptyList(),
    stages: FeedPlanStages? = null
): FeedSessionPool {
    val tierResolver = mockk<FeedTierResolver> {
        coEvery { resolve(any()) } answers {
            FeedTierResolver.planFor(firstArg(), false, false, MoreLikeThisSourcePreference.TRAKT)
        }
    }
    val seedProvider = object : FeedSeedProvider {
        override suspend fun seeds(): List<FeedSeed> = seeds
    }
    val aliasResolver = object : FeedAliasResolver {
        override suspend fun resolve(candidates: List<FeedCandidate>): List<FeedCandidate> = candidates
    }
    val mixer = FeedCandidateMixer(sources)
    return if (stages == null) {
        FeedSessionPool(seedProvider, tierResolver, mixer, aliasResolver, clock)
    } else {
        FeedSessionPool(seedProvider, tierResolver, mixer, aliasResolver, clock, stages)
    }
}

/**
 * A session over [sources] in [scope] (tests pass `backgroundScope`) with fake stores, a settable
 * clock ([nowMs]) and active profile ([profileId]), and seeded randomness. Each queue gets its own
 * [RecordingFeedFollowUpEngine] answering with [followUp]; [engines] lists them in creation order.
 */
class FeedSessionHarness(
    scope: CoroutineScope,
    sources: Set<FeedCandidateSource>,
    seeds: List<FeedSeed> = emptyList(),
    val resolver: FakeFeedItemResolver = FakeFeedItemResolver(),
    preload: Int = 1,
    stages: FeedPlanStages? = null,
    followUp: (FeedEvent) -> FeedFollowUpResult = { FeedFollowUpResult.NONE }
) {
    val progress = MutableStateFlow<List<WatchProgress>>(emptyList())
    val finishedIds = MutableStateFlow<Set<String>>(emptySet())
    val settings = MutableStateFlow(TrailerSettings())
    var stored = FeedProfile()
        private set
    var nowMs = FEED_TEST_NOW
    var profileId = 1
    val snapshots = FakeFeedSnapshotStore { profileId }
    val engines = mutableListOf<RecordingFeedFollowUpEngine>()

    private val clock = FeedSessionClock({ nowMs }, Random(SEED))
    private val store = mockk<TrailerFeedProfileDataStore> {
        coEvery { update(any()) } coAnswers {
            stored = firstArg<(FeedProfile) -> FeedProfile>()(stored)
        }
    }
    private val repository = mockk<WatchProgressRepository> {
        every { allProgress } returns progress
        every { observeWatchedMovieIds() } returns finishedIds
        every { watchedItems } returns MutableStateFlow(emptyList())
        coEvery { getShowIdSiblings() } returns emptyMap()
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
        pools = Provider { feedTestPool(sources, clock, seeds, stages) },
        learnings = Provider { FeedSessionLearning(store, clock) },
        resolver = resolver,
        watchSnapshots = FeedWatchSnapshots(repository, settingsStore),
        limits = limits,
        clock = clock,
        followUps = Provider { RecordingFeedFollowUpEngine(followUp).also { engines += it } },
        snapshots = snapshots,
        activeProfileId = { profileId },
        ownScope = scope
    )

    private companion object {
        const val SEED = 7
    }
}

fun catalogSource(items: List<FeedCandidate>): Set<FeedCandidateSource> =
    setOf(fakeFeedSourceOf(FeedSourceKind.ADDON_CATALOG, items))
