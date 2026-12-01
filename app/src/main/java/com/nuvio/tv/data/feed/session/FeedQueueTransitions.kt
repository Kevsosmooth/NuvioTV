package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedMoveResult
import com.nuvio.tv.domain.feed.session.FeedPhase
import com.nuvio.tv.domain.feed.session.FeedQueueState
import com.nuvio.tv.domain.feed.session.FeedWatchSample
import com.nuvio.tv.domain.feed.source.FeedWatchedFilter

/*
 * The pure queue-state transitions of [FeedSessionQueue]: moves, removal, the end of the feed and
 * the watched filter. The queue applies them through its state cell.
 */

/** What a move [forward] (or back) from here gives; moves never wrap. */
internal fun FeedQueueState.moveResult(forward: Boolean, exhausted: Boolean): FeedMoveResult {
    val target = if (forward) index + 1 else index - 1
    return when {
        forward && index < items.size && target < items.size -> FeedMoveResult.MOVED
        forward -> if (exhausted) FeedMoveResult.AT_LAST else FeedMoveResult.WAITING
        target >= 0 && items.isNotEmpty() -> FeedMoveResult.MOVED
        else -> FeedMoveResult.AT_FIRST
    }
}

/** The state after a [moveResult] of MOVED; a move leaves the resume point behind. */
internal fun FeedQueueState.moved(forward: Boolean): FeedQueueState {
    val target = if (forward) index + 1 else index - 1
    return copy(phase = FeedPhase.READY, index = target.coerceAtMost(items.lastIndex), resume = null)
}

/** Rules 7 and 9: without the item [key]; a removed current is replaced by the next title in place. */
internal fun FeedQueueState.without(key: String, exhausted: Boolean): FeedQueueState {
    val position = items.indexOfFirst { it.key == key }
    if (position < 0) return this
    val kept = items.filterIndexed { index, _ -> index != position }
    val newIndex = if (position < index) index - 1 else index
    val newPhase = when {
        newIndex < kept.size -> FeedPhase.READY
        kept.isEmpty() && exhausted -> FeedPhase.EMPTY
        else -> FeedPhase.LOADING
    }
    return copy(phase = newPhase, items = kept, index = newIndex)
}

/** Nothing left to plan: the last queued title is the end (or the feed is empty). */
internal fun FeedQueueState.ended(): FeedQueueState = when {
    items.isEmpty() -> copy(phase = FeedPhase.EMPTY, index = 0)
    index >= items.size -> copy(phase = FeedPhase.READY, index = items.lastIndex)
    else -> this
}

/**
 * Rule 8: watched titles leave the queue ahead, except the current one and [keptKeys]; badges
 * follow the same [snapshot].
 */
internal fun FeedQueueState.watchedAway(snapshot: FeedWatchSnapshot, keptKeys: Set<String>): FeedQueueState {
    val kept = items.filterIndexed { position, item ->
        position <= index || item.key in keptKeys || allowedBy(snapshot, item)
    }
    return copy(items = kept.map { it.copy(badge = FeedWatchBadgeMapper.badgeFor(it.candidate, it.meta, snapshot)) })
}

internal fun FeedWatchSample.watchedFraction(): Double =
    if (durationMs <= 0L) 0.0 else (watchedMs.toDouble() / durationMs).coerceIn(0.0, 1.0)

private fun allowedBy(snapshot: FeedWatchSnapshot, item: FeedItem): Boolean {
    val aliases = item.candidate.ids + feedAliasesOf(item.meta.id, item.meta.imdbId)
    val widened: FeedCandidate = item.candidate.copy(ids = aliases)
    return FeedWatchedFilter.apply(listOf(widened), snapshot.states, snapshot.mode).isNotEmpty()
}
