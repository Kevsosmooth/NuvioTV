package com.nuvio.tv.data.feed.session

import kotlinx.coroutines.delay

/** How long a feed place lives after leaving the feed: a held queue in memory and a saved snapshot alike. */
internal const val FEED_HOLD_MAX_AGE_MS = 30 * 60 * 1_000L

/** How long a queue warmed in the background (and not restored from a snapshot) may still be adopted. */
internal const val FEED_WARM_MAX_AGE_MS = 2 * 60 * 60 * 1_000L

/** True while a place held or saved at [sinceMs] is still worth resuming at [nowMs]. */
internal fun feedHoldAlive(sinceMs: Long, nowMs: Long): Boolean = nowMs - sinceMs < FEED_HOLD_MAX_AGE_MS

/** Who has the session's live queue: the screen, the background warm-up, or nobody while it is held. */
internal enum class FeedQueueTenure { IN_USE, WARM, HELD }

/** The live queue's [tenure], since [sinceMs] (started, or held), for profile [profileId]. */
internal data class FeedQueueLease(
    val tenure: FeedQueueTenure,
    val sinceMs: Long,
    val profileId: Int
) {
    /**
     * The adopt rung of the open/prewarm ladder: a queue nobody uses may be kept for [profileId] at
     * [nowMs] when it belongs to that profile and is young enough. A held queue lives
     * [FEED_HOLD_MAX_AGE_MS] from its hold; a warm one restored from a snapshot saved at
     * [restoredSavedAtMs] lives as long as that snapshot, any other warm one [FEED_WARM_MAX_AGE_MS].
     * The restore and fresh rungs run inside a new queue ([FeedQueueRestore.take]).
     */
    fun adoptable(profileId: Int, nowMs: Long, restoredSavedAtMs: Long?): Boolean {
        if (profileId != this.profileId) return false
        return when (tenure) {
            FeedQueueTenure.IN_USE -> false
            FeedQueueTenure.HELD -> feedHoldAlive(sinceMs, nowMs)
            FeedQueueTenure.WARM ->
                restoredSavedAtMs?.let { feedHoldAlive(it, nowMs) } ?: (nowMs - sinceMs < FEED_WARM_MAX_AGE_MS)
        }
    }
}

/** Suspends until [heldAtMs] lies [FEED_HOLD_MAX_AGE_MS] in the past by [now]; waits again if the clock lags. */
internal suspend fun awaitFeedHoldExpiry(heldAtMs: Long, now: () -> Long) {
    while (true) {
        val left = heldAtMs + FEED_HOLD_MAX_AGE_MS - now()
        if (left <= 0L) return
        delay(left)
    }
}
