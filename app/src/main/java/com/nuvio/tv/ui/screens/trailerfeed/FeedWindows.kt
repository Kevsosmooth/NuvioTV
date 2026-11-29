package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.core.player.feed.FeedPlaybackWindow
import com.nuvio.tv.domain.feed.session.FeedQueueState

/** The current title with up to [behind] earlier and [ahead] later queue items, or null when there is none. */
internal fun feedWindowOf(queue: FeedQueueState, behind: Int, ahead: Int): FeedPlaybackWindow? {
    val current = queue.items.getOrNull(queue.index) ?: return null
    val behindStart = (queue.index - behind).coerceAtLeast(0)
    val aheadEnd = (queue.index + 1 + ahead).coerceAtMost(queue.items.size)
    return FeedPlaybackWindow(
        current = current,
        previous = queue.items.subList(behindStart, queue.index),
        next = queue.items.subList(queue.index + 1, aheadEnd)
    )
}
