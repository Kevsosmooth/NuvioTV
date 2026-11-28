package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.feed.FeedMixRequest
import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedGenreBlock
import com.nuvio.tv.domain.feed.rank.FeedReason
import com.nuvio.tv.domain.feed.rank.FeedScoredCandidate
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedPhase
import com.nuvio.tv.domain.feed.session.FeedQueueState
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import com.nuvio.tv.domain.feed.source.FeedWatchedFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** The session's queue state; [update] is a no-op once the session that owns it was closed. */
internal interface FeedStateCell {
    val value: FeedQueueState
    fun update(transform: (FeedQueueState) -> FeedQueueState): FeedQueueState
}

/**
 * One open feed session: the resolved queue, the plan ahead and the pump that keeps
 * [AHEAD] titles resolved past the current one.
 *
 * A title enters the queue only once it resolved; unresolvable ones are dropped and the next planned
 * title is pulled. Moves never wrap. Every move, action and watch change re-plans the titles after
 * the pinned head (current plus device preload) from the whole re-ranked pool. One [mutex] guards
 * every queue mutation except the index move itself, which is a compare-and-set on the state.
 */
internal class FeedSessionQueue(
    private val pool: FeedSessionPool,
    private val learning: FeedSessionLearning,
    private val ahead: FeedResolveAhead,
    private val watchSnapshots: Flow<FeedWatchSnapshot>,
    private val preloadAhead: Int,
    private val now: () -> Long,
    private val scope: CoroutineScope,
    private val cell: FeedStateCell
) {
    private val mutex = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val seenKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var exhausted = false

    // Guarded by mutex.
    private var ready = false
    private var planned: List<FeedScoredCandidate> = emptyList()
    private var block: FeedGenreBlock? = null
    private var watch = FeedWatchSnapshot()
    private val droppedIds = HashSet<String>()
    private val removedIds = HashSet<String>()

    fun start() {
        scope.launch {
            while (true) {
                wake.receive()
                fill()
            }
        }
        scope.launch {
            var opened = false
            watchSnapshots.collect { snapshot ->
                if (opened) onWatch(snapshot) else openWith(snapshot)
                opened = true
            }
        }
    }

    fun cancel() = ahead.cancelAll()

    fun next(sample: FeedWatchSample): FeedMoveResult = move(sample, forward = true)

    fun previous(sample: FeedWatchSample): FeedMoveResult = move(sample, forward = false)

    fun onAction(kind: FeedActionKind) {
        val current = cell.value.let { it.items.getOrNull(it.index) } ?: return
        scope.launch {
            learning.learn(FeedEvent.Action(current.candidate, kind))
            if (kind != FeedActionKind.NOT_INTERESTED) return@launch
            mutex.withLock {
                removeLocked(current.key)
                block = pool.nextBlock(block, current.candidate.mainGenre)
                replanLocked(keepAll = false)
            }
            wake.trySend(Unit)
        }
    }

    fun onPlaybackError(key: String) {
        scope.launch {
            mutex.withLock { removeLocked(key) }
            wake.trySend(Unit)
        }
    }

    /** Rule 1: seeds, decayed profile, tier plan and prior; the pump then mixes page 0. */
    private suspend fun openWith(snapshot: FeedWatchSnapshot) {
        mutex.withLock { watch = snapshot }
        val started = try {
            val seeds = pool.loadSeeds()
            pool.start(seeds, learning.open(seeds))
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        mutex.withLock { if (started) ready = true else exhaustLocked() }
        wake.trySend(Unit)
    }

    private fun move(sample: FeedWatchSample, forward: Boolean): FeedMoveResult {
        var result = FeedMoveResult.WAITING
        var left: FeedItem? = null
        cell.update { state ->
            left = state.items.getOrNull(state.index)
            val target = if (forward) state.index + 1 else state.index - 1
            result = when {
                forward && state.index < state.items.size && target < state.items.size -> FeedMoveResult.MOVED
                forward -> if (exhausted) FeedMoveResult.AT_LAST else FeedMoveResult.WAITING
                target >= 0 && state.items.isNotEmpty() -> FeedMoveResult.MOVED
                else -> FeedMoveResult.AT_FIRST
            }
            if (result != FeedMoveResult.MOVED) return@update state
            state.copy(phase = FeedPhase.READY, index = target.coerceAtMost(state.items.lastIndex))
        }
        if (result != FeedMoveResult.MOVED) return result
        markCurrentSeen()
        val leftItem = left
        scope.launch {
            if (leftItem != null) {
                learning.learn(FeedEvent.TrailerLeft(leftItem.candidate, fractionOf(sample), sample.watchedMs))
            }
            mutex.withLock {
                if (forward) block = pool.nextBlock(block, null)
                replanLocked(keepAll = false)
            }
            wake.trySend(Unit)
        }
        return result
    }

    private suspend fun fill() {
        while (true) {
            when (val step = mutex.withLock { nextStepLocked() }) {
                FillStep.Idle -> return
                is FillStep.Page -> loadPage(step)
                is FillStep.Resolve -> resolve(step)
            }
        }
    }

    /** Rules 3 and 6: page at [PAGE_AT] from the end, a re-ranked round when dry, else resolve. */
    private fun nextStepLocked(): FillStep {
        if (!ready) return FillStep.Idle
        val state = cell.value
        if (state.items.size >= state.index + 1 + AHEAD) return FillStep.Idle
        if (planned.size <= PAGE_AT && !pool.dry) {
            return FillStep.Page(pool.nextPageRequest(learning.profile, watch, blockedIds(state.items)))
        }
        if (planned.isEmpty()) replanLocked(keepAll = true)
        if (planned.isEmpty()) {
            exhaustLocked()
            return FillStep.Idle
        }
        ahead.prefetch(planned.map { it.candidate })
        val head = planned.first()
        return FillStep.Resolve(head, ahead.lookupFor(head.candidate))
    }

    private suspend fun loadPage(step: FillStep.Page) {
        val page = pool.fetchPage(step.request, learning.profile)
        mutex.withLock {
            pool.merge(page)
            replanLocked(keepAll = true)
        }
    }

    private suspend fun resolve(step: FillStep.Resolve) {
        val item = try {
            step.lookup.await()
        } catch (cancelled: CancellationException) {
            // A lookup the plan no longer wants was cancelled; the next step picks the new head.
            currentCoroutineContext().ensureActive()
            return
        }
        mutex.withLock { acceptLocked(step.head, item) }
    }

    /** Rule 2: only a resolved, not yet queued title enters the queue. */
    private fun acceptLocked(head: FeedScoredCandidate, item: FeedItem?) {
        if (planned.firstOrNull() != head) return
        planned = planned.drop(1)
        val queued = cell.value.items
        if (item == null || queued.any { it.key == item.key || it.candidate.sharesAliasWith(head.candidate.ids) }) {
            droppedIds += head.candidate.ids
            return
        }
        val decorated = item.copy(
            reason = FeedReason.forCandidate(item.candidate, now(), pool.reasonTitles),
            badge = FeedWatchBadgeMapper.badgeFor(item.candidate, item.meta, watch)
        )
        cell.update { state -> state.copy(phase = FeedPhase.READY, items = state.items + decorated) }
        markCurrentSeen()
    }

    /**
     * Re-plans after the pinned head. [keepAll] keeps every queued title (paging, watch changes);
     * otherwise titles after the device preload that were never shown go back to the pool.
     */
    private fun replanLocked(keepAll: Boolean) {
        val state = cell.update { current ->
            if (keepAll) return@update current
            val lastSeen = current.items.indexOfLast { it.key in seenKeys }
            val keep = maxOf(current.index + preloadAhead, lastSeen) + 1
            if (current.items.size <= keep) current else current.copy(items = current.items.take(keep))
        }
        val index = state.index.coerceAtMost(state.items.size)
        planned = pool.plan(
            profile = learning.profile,
            watch = watch,
            played = state.items.take(index).map { it.candidate },
            pinned = state.items.drop(index).map { it.candidate },
            block = block,
            excludedIds = blockedIds(state.items)
        )
        if (planned.isNotEmpty()) exhausted = false
    }

    /** Rule 8: watched titles leave the unseen queue ahead; badges follow the same data. */
    private suspend fun onWatch(snapshot: FeedWatchSnapshot) {
        mutex.withLock {
            watch = snapshot
            cell.update { state ->
                val kept = state.items.filterIndexed { position, item ->
                    position <= state.index || item.key in seenKeys || allowedBy(snapshot, item)
                }
                state.copy(items = kept.map { it.copy(badge = FeedWatchBadgeMapper.badgeFor(it.candidate, it.meta, snapshot)) })
            }
            if (ready) replanLocked(keepAll = true)
        }
        wake.trySend(Unit)
    }

    /** Rules 7 and 9: removes [key]; a removed current is replaced by the next title in place. */
    private fun removeLocked(key: String) {
        val removed = cell.value.items.firstOrNull { it.key == key } ?: return
        removedIds += removed.candidate.ids
        cell.update { state ->
            val position = state.items.indexOfFirst { it.key == key }
            if (position < 0) return@update state
            val items = state.items.filterIndexed { index, _ -> index != position }
            val index = if (position < state.index) state.index - 1 else state.index
            val phase = when {
                index < items.size -> FeedPhase.READY
                items.isEmpty() && exhausted -> FeedPhase.EMPTY
                else -> FeedPhase.LOADING
            }
            state.copy(phase = phase, items = items, index = index)
        }
        markCurrentSeen()
    }

    /** Nothing left to plan: the last queued title is the end (or the feed is empty). */
    private fun exhaustLocked() {
        exhausted = true
        cell.update { state ->
            when {
                state.items.isEmpty() -> state.copy(phase = FeedPhase.EMPTY, index = 0)
                state.index >= state.items.size -> state.copy(phase = FeedPhase.READY, index = state.items.lastIndex)
                else -> state
            }
        }
        markCurrentSeen()
    }

    private fun markCurrentSeen() {
        val state = cell.value
        state.items.getOrNull(state.index)?.let { seenKeys += it.key }
    }

    private fun blockedIds(items: List<FeedItem>): Set<String> =
        items.flatMapTo(HashSet()) { it.candidate.ids } + droppedIds + removedIds

    private fun allowedBy(snapshot: FeedWatchSnapshot, item: FeedItem): Boolean {
        val aliases = item.candidate.ids + feedAliasesOf(item.meta.id, item.meta.imdbId)
        val widened: FeedCandidate = item.candidate.copy(ids = aliases)
        return FeedWatchedFilter.apply(listOf(widened), snapshot.states, snapshot.mode).isNotEmpty()
    }

    private fun fractionOf(sample: FeedWatchSample): Double =
        if (sample.durationMs <= 0L) 0.0 else (sample.watchedMs.toDouble() / sample.durationMs).coerceIn(0.0, 1.0)

    private sealed interface FillStep {
        data object Idle : FillStep
        data class Page(val request: FeedMixRequest) : FillStep
        data class Resolve(val head: FeedScoredCandidate, val lookup: Deferred<FeedItem?>) : FillStep
    }

    companion object {
        /** Titles kept resolved past the current one. */
        const val AHEAD = 3

        /** Planned titles left when the next page is mixed. */
        const val PAGE_AT = 5
    }
}
