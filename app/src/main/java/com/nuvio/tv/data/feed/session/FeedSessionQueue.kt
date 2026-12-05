package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.feed.FeedMixRequest
import com.nuvio.tv.domain.feed.rank.FeedActionKind
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedEvent
import com.nuvio.tv.domain.feed.rank.FeedGenreBlock
import com.nuvio.tv.domain.feed.rank.FeedReason
import com.nuvio.tv.domain.feed.rank.FeedScoredCandidate
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedPhase
import com.nuvio.tv.domain.feed.session.FeedQueueState
import com.nuvio.tv.domain.feed.session.FeedResumePoint
import com.nuvio.tv.domain.feed.session.FeedSnapshot
import com.nuvio.tv.domain.feed.session.FeedWatchSample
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
 *
 * A saved place ([FeedQueueRestore]) is restored first: its titles enter the queue in saved order,
 * the saved current one with its resume point, while the pool starts in parallel. [place] saves it.
 */
internal class FeedSessionQueue(
    private val pool: FeedSessionPool,
    private val learning: FeedSessionLearning,
    private val ahead: FeedResolveAhead,
    private val watchSnapshots: Flow<FeedWatchSnapshot>,
    private val preloadAhead: Int,
    private val now: () -> Long,
    private val scope: CoroutineScope,
    private val cell: FeedStateCell,
    engine: FeedFollowUpEngine,
    private val restore: FeedQueueRestore
) {
    private val mutex = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val seenKeys: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val followUps = FeedQueueFollowUps(
        engine, pool, mutex, { offerRequestLocked(cell.value.items) }, { replanLocked(keepAll = false) }, ::wakeUp
    )
    private val place = FeedQueuePlace(restore, scope, ::onShown, ::savedCandidates)

    /** When this queue was built: the visit the seen policy and follow-ups measure from. */
    private val visitStartMs = now()

    @Volatile
    private var exhausted = false

    /** When the place this queue restored was saved; null when it restored none (or not yet). */
    @Volatile
    var restoredSavedAtMs: Long? = null
        private set

    // Guarded by mutex.
    private var ready = false
    private var planned: List<FeedScoredCandidate> = emptyList()
    private var block: FeedGenreBlock? = null
    private var watch = FeedWatchSnapshot()
    private val droppedIds = HashSet<String>()
    private val removedIds = HashSet<String>()
    private val restoredIds = HashSet<String>()
    private var restoring = false
    private var catchUpPages = 0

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

    /** The screen uses this queue from now on. */
    fun activate() = place.activate(cell.value)

    /** The screen left at [positionMs] into the current trailer: keep that place and save it. */
    fun hold(positionMs: Long) {
        place.release()
        val state = cell.value
        val current = state.items.getOrNull(state.index) ?: return
        cell.update { it.copy(resume = FeedResumePoint(current.key, positionMs)) }
        place.save(positionMs)
    }

    fun checkpoint(positionMs: Long) = place.save(positionMs)

    fun next(sample: FeedWatchSample): FeedMoveResult = move(sample, forward = true)

    fun previous(sample: FeedWatchSample): FeedMoveResult = move(sample, forward = false)

    fun onAction(kind: FeedActionKind) {
        val current = cell.value.let { it.items.getOrNull(it.index) } ?: return
        scope.launch {
            val event = FeedEvent.Action(current.candidate, kind)
            learning.learn(event)
            if (kind == FeedActionKind.NOT_INTERESTED) {
                mutex.withLock {
                    removeLocked(current.key)
                    block = pool.nextBlock(block, current.candidate.mainGenre)
                    replanLocked(keepAll = false)
                }
                wake.trySend(Unit)
            }
            followUps.onEvent(event, current)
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
        val saved = restore.take()
        restoredSavedAtMs = saved?.savedAtMs
        val lookups = mutex.withLock {
            watch = snapshot
            saved?.let(::beginRestoreLocked)
        }
        if (saved != null && lookups != null) scope.launch { replay(saved, lookups) }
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
            result = state.moveResult(forward, exhausted)
            if (result == FeedMoveResult.MOVED) state.moved(forward) else state
        }
        if (result != FeedMoveResult.MOVED) return result
        markCurrentSeen()
        val leftItem = left
        scope.launch {
            val event = leftItem?.let { FeedEvent.TrailerLeft(it.candidate, sample.watchedFraction(), sample.watchedMs) }
            if (event != null) learning.learn(event)
            mutex.withLock {
                if (forward) block = pool.nextBlock(block, null)
                replanLocked(keepAll = false)
            }
            wake.trySend(Unit)
            if (event != null && leftItem != null) followUps.onEvent(event, leftItem)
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

    /**
     * Rules 3 and 6: page at [PAGE_AT] from the end (or to catch up while the plan is short of fresh
     * titles), a re-ranked round when dry, else resolve. Idle while restoring, so the restore's
     * lookups are never cancelled by a prefetch.
     */
    private fun nextStepLocked(): FillStep {
        if (!ready || restoring) return FillStep.Idle
        val state = cell.value
        if (state.items.size >= state.index + 1 + AHEAD) return FillStep.Idle
        val catchUp = pool.freshShort && catchUpPages < pool.maxCatchUpPages
        if (!pool.dry && (planned.size <= PAGE_AT || catchUp)) {
            if (planned.size > PAGE_AT) catchUpPages++
            return FillStep.Page(pageRequestLocked(state.items))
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

    private fun acceptLocked(head: FeedScoredCandidate, item: FeedItem?) {
        if (planned.firstOrNull() != head) return
        planned = planned.drop(1)
        appendLocked(head.candidate, item, resumeAtMs = null)
    }

    /**
     * Rule 2: only a resolved, not yet queued title enters the queue; [resumeAtMs] makes it the
     * resume point. Returns false when [candidate] was dropped.
     */
    private fun appendLocked(candidate: FeedCandidate, item: FeedItem?, resumeAtMs: Long?): Boolean {
        val queued = cell.value.items
        if (item == null || queued.any { it.key == item.key || it.candidate.sharesAliasWith(candidate.ids) }) {
            droppedIds += candidate.ids
            return false
        }
        // A lookup cached before a follow-up tagged this title still holds the untagged candidate.
        val labelled = item.candidate.copy(followUpOf = candidate.followUpOf ?: item.candidate.followUpOf)
        val decorated = item.copy(
            candidate = labelled,
            reason = FeedReason.forCandidate(labelled, now(), pool.reasonTitles),
            badge = FeedWatchBadgeMapper.badgeFor(labelled, item.meta, watch)
        )
        val resume = resumeAtMs?.let { FeedResumePoint(item.key, it) }
        cell.update { state ->
            state.copy(phase = FeedPhase.READY, items = state.items + decorated, resume = resume ?: state.resume)
        }
        markCurrentSeen()
        return true
    }

    /** Starts restoring [saved]: its titles are queued ahead of any plan, so pages never bring them again. */
    private fun beginRestoreLocked(saved: FeedSnapshot): List<Deferred<FeedItem?>> {
        restoring = true
        saved.candidates.flatMapTo(restoredIds) { it.ids }
        return saved.candidates.map(ahead::lookupFor)
    }

    /** Appends the saved titles in saved order; a restored title is kept on re-plans like a shown one. */
    private suspend fun replay(saved: FeedSnapshot, lookups: List<Deferred<FeedItem?>>) {
        restore.replay(saved, lookups) { candidate, item, resumeAtMs ->
            mutex.withLock {
                if (item != null && appendLocked(candidate, item, resumeAtMs)) seenKeys += item.key
            }
        }
        mutex.withLock {
            restoring = false
            if (ready) replanLocked(keepAll = true)
        }
        wake.trySend(Unit)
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
            excludedIds = blockedIds(state.items),
            signals = followUps.signals(visitStartMs)
        )
        if (planned.isNotEmpty()) exhausted = false
    }

    private suspend fun onWatch(snapshot: FeedWatchSnapshot) {
        mutex.withLock {
            watch = snapshot
            cell.update { it.watchedAway(snapshot, seenKeys) }
            if (ready) replanLocked(keepAll = true)
        }
        wake.trySend(Unit)
    }

    private fun removeLocked(key: String) {
        val removed = cell.value.items.firstOrNull { it.key == key } ?: return
        removedIds += removed.candidate.ids
        cell.update { it.without(key, exhausted) }
        markCurrentSeen()
    }

    private fun exhaustLocked() {
        exhausted = true
        cell.update { it.ended() }
        markCurrentSeen()
    }

    /** Keeps the current title on re-plans and tells [place] it may have changed. */
    private fun markCurrentSeen() {
        val state = cell.value
        state.items.getOrNull(state.index)?.let { seenKeys += it.key }
        place.onCurrent(state)
    }

    private fun onShown(candidate: FeedCandidate) {
        followUps.onShown(candidate)
        scope.launch { learning.learn(FeedEvent.TrailerShown(candidate)) }
    }

    /** The saved place: the current title, then the queue and the plan after it. */
    private suspend fun savedCandidates(): List<FeedCandidate> = mutex.withLock {
        val state = cell.value
        state.items.drop(state.index).map { it.candidate } + planned.map { it.candidate }
    }

    private fun wakeUp() {
        wake.trySend(Unit)
    }

    private fun pageRequestLocked(items: List<FeedItem>): FeedMixRequest =
        pool.nextPageRequest(learning.profile, watch, blockedIds(items))

    private fun offerRequestLocked(items: List<FeedItem>): FeedMixRequest =
        pool.offerRequest(learning.profile, watch, blockedIds(items))

    private fun blockedIds(items: List<FeedItem>): Set<String> =
        items.flatMapTo(HashSet()) { it.candidate.ids } + droppedIds + removedIds + restoredIds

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
