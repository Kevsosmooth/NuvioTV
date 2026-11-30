package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.session.FeedDeviceLimits
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedQueueState
import com.nuvio.tv.domain.feed.session.FeedSession
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * The feed session lifecycle. Each [open] starts a fresh [FeedSessionQueue] (own pool, learning and
 * lookups) in a child of the caller's scope; [close] cancels it. A closed session's late writes are
 * ignored, because every write checks the generation it was opened with. [prewarm] opens one in
 * the background so the next [open] within [WARM_MAX_AGE_MS] adopts it with titles already resolved.
 */
@Singleton
class DefaultFeedSession @Inject constructor(
    private val pools: Provider<FeedSessionPool>,
    private val learnings: Provider<FeedSessionLearning>,
    private val resolver: FeedItemResolver,
    private val watchSnapshots: FeedWatchSnapshots,
    private val limits: FeedDeviceLimits,
    private val clock: FeedSessionClock
) : FeedSession {
    private val mutableState = MutableStateFlow(FeedQueueState())
    override val state: StateFlow<FeedQueueState> = mutableState.asStateFlow()

    private val generation = AtomicInteger()
    private var job: Job? = null
    private var queue: FeedSessionQueue? = null
    private val warmScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private var warm = false
    private var warmedAtMs = 0L

    override fun open(scope: CoroutineScope) {
        if (warm && queue != null && clock.now() - warmedAtMs < WARM_MAX_AGE_MS) {
            warm = false
            return
        }
        start(scope)
    }

    override fun prewarm() {
        if (queue != null && !warm) return
        start(warmScope)
        warm = true
        warmedAtMs = clock.now()
    }

    private fun start(scope: CoroutineScope) {
        close()
        val sessionJob = SupervisorJob(scope.coroutineContext[Job])
        val sessionScope = CoroutineScope(scope.coroutineContext + sessionJob)
        val opened = FeedSessionQueue(
            pool = pools.get(),
            learning = learnings.get(),
            ahead = FeedResolveAhead(resolver, sessionScope, limits.maxVideoHeight),
            watchSnapshots = watchSnapshots.observe(),
            preloadAhead = limits.preloadAhead,
            now = clock.now,
            scope = sessionScope,
            cell = cellFor(generation.get())
        )
        job = sessionJob
        queue = opened
        opened.start()
    }

    override fun close() {
        warm = false
        generation.incrementAndGet()
        job?.cancel()
        queue?.cancel()
        job = null
        queue = null
        mutableState.value = FeedQueueState()
    }

    /** Closes the session for now; the place is not kept yet. */
    override fun hold(positionMs: Long) {
        close()
    }

    /** Nothing is saved yet. */
    override fun checkpoint(positionMs: Long) = Unit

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

    private companion object {
        const val WARM_MAX_AGE_MS = 2 * 60 * 60 * 1_000L
    }
}
