package com.nuvio.tv.domain.feed.rank

import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.pow

/** Time math shared by the prior, scorer, learner and reason line. All dates are UTC. */
object FeedTime {
    const val DAY_MS: Long = 86_400_000L

    fun yearOf(epochMs: Long): Int = Instant.ofEpochMilli(epochMs).atOffset(ZoneOffset.UTC).year

    fun epochDayOf(epochMs: Long): Long = Math.floorDiv(epochMs, DAY_MS)

    /** Days from [fromMs] to [toMs], never negative (a clock step backwards counts as no time). */
    fun daysBetween(fromMs: Long, toMs: Long): Double =
        (toMs - fromMs).coerceAtLeast(0L).toDouble() / DAY_MS

    /** 0.5^(days / halfLifeDays): 1.0 now, 0.5 after one half-life. */
    fun halfLifeFactor(days: Double, halfLifeDays: Double): Double = 0.5.pow(days / halfLifeDays)
}
