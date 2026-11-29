package com.nuvio.tv.core.player.feed

/** Device-tier limits for the trailer feed player. */
object FeedVideoPolicy {
    private const val MIN_HEIGHT = 720
    private const val MAX_HEIGHT = 2160

    val preloadBehind: Int = 1

    fun maxHeight(displayHeightPx: Int, lowRam: Boolean): Int =
        if (lowRam) MIN_HEIGHT else displayHeightPx.coerceIn(MIN_HEIGHT, MAX_HEIGHT)

    fun preloadAhead(lowRam: Boolean): Int = if (lowRam) 1 else 2
}
