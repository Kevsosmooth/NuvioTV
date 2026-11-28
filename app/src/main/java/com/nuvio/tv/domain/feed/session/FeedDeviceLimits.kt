package com.nuvio.tv.domain.feed.session

/** Device-dependent limits for feed playback. */
interface FeedDeviceLimits {
    val maxVideoHeight: Int
    val preloadAhead: Int
    val preloadBehind: Int
}
