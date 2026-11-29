package com.nuvio.tv.core.player.feed

import com.nuvio.tv.core.player.TrailerPlayerPool
import javax.inject.Inject

/** Frees the home trailer pool's decoder while the feed plays and lets it rebuild afterwards. */
class PoolFeedDecoderGate @Inject constructor(
    private val pool: TrailerPlayerPool
) : FeedDecoderGate {
    override fun yieldPool() = pool.yield()

    override fun reclaimPool() = pool.reclaim()
}
