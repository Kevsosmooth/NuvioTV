package com.nuvio.tv.data.feed.session

import javax.inject.Inject
import kotlin.random.Random

/** Time and randomness of a feed session, injected so tests can pin both. */
class FeedSessionClock(
    val now: () -> Long,
    val random: Random
) {
    @Inject
    constructor() : this(System::currentTimeMillis, Random.Default)
}
