package com.nuvio.tv.data.feed.session

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.session.FeedDeviceLimits
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedQueueState
import com.nuvio.tv.domain.feed.session.FeedSession
import com.nuvio.tv.domain.feed.session.FeedSnapshotStore
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * The feed session lifecycle. Every queue ([FeedSessionQueue]: own pool, learning, follow-ups and
 * lookups) runs in the session's own scope, so it outlives the screen; [close] cancels it. A closed
 * queue's late writes are ignored, because every write checks the generation it was opened with.
 *
 * One ladder serves [open] and [prewarm]: a queue nobody uses is adopted while its [FeedQueueLease]
 * allows it (same profile; held under [FEED_HOLD_MAX_AGE_MS], warm under [FEED_WARM_MAX_AGE_MS]),
 * else a new queue starts, which restores the saved place when there is a young one
 * ([FeedQueueRestore]). [hold] keeps the queue and its place for [FEED_HOLD_MAX_AGE_MS], then
 * closes it and clears the saved place.
 */
@Singleton
class DefaultFeedSession internal constructor(
    private val pools: Provider<FeedSessionPool>,
    private val learnings: Provider<FeedSessionLearning>,
    private val resolver: FeedItemResolver,
    private val watchSnapshots: FeedWatchSnapshots,
    private val limits: FeedDeviceLimits,
    private val clock: FeedSessionClock,
    private val followUps: Provider<FeedFollowUpEngine>,
    snapshots: FeedSnapshotStore,
    private val activeProfileId: () -> Int,
    private val ownScope: CoroutineScope
) : FeedSession {
    @Inject
    constructor(
        pools: Provider<FeedSessionPool>,
        learnings: Provider<FeedSessionLearning>,
        resolver: FeedItemResolver,
        watchSnapshots: FeedWatchSnapshots,
        limits: FeedDeviceLimits,
        clock: FeedSessionClock,
        followUps: Provider<FeedFollowUpEngine>,
        snapshots: FeedSnapshotStore,
        profiles: ProfileManager
    ) : this(
        pools, learnings, resolver, watchSnapshots, limits, clock, followUps, snapshots,
        activeProfileId = { profiles.activeProfileId.value },
        ownScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    )

    private val mutableState = MutableStateFlow(FeedQueueState())
    override val state: StateFlow<FeedQueueState> = mutableState.asStateFlow()

    private val generation = AtomicInteger()
    private val restore = FeedQueueRestore(snapshots, clock.now)
    private var job: Job? = null
    private var queue: FeedSessionQueue? = null
    private var lease: FeedQueueLease? = null
    private var expiry: Job? = null

    /** Adopts the live queue when its lease allows it, else starts a new one; the screen's scope is not needed. */
    override fun open(scope: CoroutineScope) {
        val live = queue
        if (live == null || !adoptable(live)) {
            start(FeedQueueTenure.IN_USE)
            return
        }
        expiry?.cancel()
        expiry = null
        lease = FeedQueueLease(FeedQueueTenure.IN_USE, clock.now(), activeProfileId())
        live.activate()
    }

    override fun prewarm() {
        val live = queue
        if (live != null && (lease?.tenure == FeedQueueTenure.IN_USE || adoptable(live))) return
        start(FeedQueueTenure.WARM)
    }

    private fun adoptable(live: FeedSessionQueue): Boolean =
        job?.isActive == true &&
            lease?.adoptable(activeProfileId(), clock.now(), live.restoredSavedAtMs) == true

    private fun start(tenure: FeedQueueTenure) {
        close()
        val sessionJob = SupervisorJob(ownScope.coroutineContext[Job])
        val sessionScope = CoroutineScope(ownScope.coroutineContext + sessionJob)
        val opened = FeedSessionQueue(
            pool = pools.get(),
            learning = learnings.get(),
            ahead = FeedResolveAhead(resolver, sessionScope, limits.maxVideoHeight),
            watchSnapshots = watchSnapshots.observe(),
            preloadAhead = limits.preloadAhead,
            now = clock.now,
            scope = sessionScope,
            cell = cellFor(generation.get()),
            engine = followUps.get(),
            restore = restore
        )
        job = sessionJob
        queue = opened
        lease = FeedQueueLease(tenure, clock.now(), activeProfileId())
        if (tenure == FeedQueueTenure.IN_USE) opened.activate()
        opened.start()
    }

    override fun close() {
        expiry?.cancel()
        expiry = null
        lease = null
        generation.incrementAndGet()
        job?.cancel()
        queue?.cancel()
        job = null
        queue = null
        mutableState.value = FeedQueueState()
    }

    /** Keeps the queue in use and its place ([positionMs] in); closes it once the hold expires. */
    override fun hold(positionMs: Long) {
        val live = queue ?: return
        val held = lease?.takeIf { it.tenure == FeedQueueTenure.IN_USE } ?: return
        live.hold(positionMs)
        val heldAtMs = clock.now()
        lease = held.copy(tenure = FeedQueueTenure.HELD, sinceMs = heldAtMs)
        expiry?.cancel()
        expiry = ownScope.launch {
            awaitFeedHoldExpiry(heldAtMs, clock.now)
            if (lease?.tenure != FeedQueueTenure.HELD) return@launch
            expiry = null
            close()
            if (activeProfileId() == held.profileId) restore.clear()
        }
    }

    override fun checkpoint(positionMs: Long) {
        if (lease?.tenure == FeedQueueTenure.IN_USE) queue?.checkpoint(positionMs)
    }

    override fun next(sample: FeedWatchSample): FeedMoveResult =
        queue?.next(sample) ?: FeedMoveResult.WAITING

    override fun previous(sample: FeedWatchSample): FeedMoveResult =
        queue?.previous(sample) ?: FeedMoveResult.AT_FIRST

    override fun onAction(kind: FeedActionKind, sample: FeedWatchSample) {
        queue?.onAction(kind)
    }

    override fun onPlaybackError(key: String) {
        queue?.onPlaybackError(key)
    }

    private fun cellFor(openedGeneration: Int): FeedStateCell = object : FeedStateCell {
        override val value: FeedQueueState
            get() = mutableState.value

        override fun update(transform: (FeedQueueState) -> FeedQueueState): FeedQueueState =
            mutableState.updateAndGet { current ->
                if (generation.get() == openedGeneration) transform(current) else current
            }
    }
}
