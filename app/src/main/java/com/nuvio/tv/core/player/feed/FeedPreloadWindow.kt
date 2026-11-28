package com.nuvio.tv.core.player.feed

import kotlin.math.abs

/** How far a source should be loaded before it plays: [durationMs] of media from [startPositionMs]. */
data class FeedPreloadTarget(
    val startPositionMs: Long,
    val durationMs: Long
)

/**
 * The preload sources wanted for one window. [ordinals] holds a stable rank for every wanted key
 * (queue order, so the distance to [currentOrdinal] is the queue distance); [adds] are wanted keys
 * not loaded yet, nearest first; [removes] are loaded keys outside the window.
 */
data class FeedPreloadPlan(
    val ordinals: Map<String, Int>,
    val currentOrdinal: Int,
    val adds: List<String>,
    val removes: List<String>
)

/** Pure planning of which feed trailers to keep preloaded around the playing one. */
object FeedPreloadWindow {
    /** The playing title keeps a target so a stopped player does not drop its preloaded source. */
    const val CURRENT_PRELOAD_MS = 5_000L
    const val NEAR_PRELOAD_MS = 5_000L
    const val FAR_PRELOAD_MS = 3_000L

    /**
     * [loaded] maps each key already in the preload manager to the ordinal it was added with; those
     * ordinals never change while the key stays loaded. New keys get ordinals by queue position
     * relative to the current one. [previous] is in queue order (nearest last), [next] nearest first.
     */
    fun plan(
        loaded: Map<String, Int>,
        current: String,
        previous: List<String>,
        next: List<String>,
        preloadAhead: Int,
        preloadBehind: Int
    ): FeedPreloadPlan {
        val positions = windowPositions(current, previous, next, preloadAhead, preloadBehind)
        val anchor = loaded[current]
            ?: positions.entries.firstNotNullOfOrNull { (key, position) -> loaded[key]?.minus(position) }
            ?: 0
        val ordinals = positions.mapValues { (key, position) -> loaded[key] ?: (anchor + position) }
        val adds = positions.entries
            .filter { it.key !in loaded }
            .sortedBy { abs(it.value) }
            .map { it.key }
        val removes = loaded.keys.filter { it !in positions }
        return FeedPreloadPlan(
            ordinals = ordinals,
            currentOrdinal = ordinals.getValue(current),
            adds = adds,
            removes = removes
        )
    }

    /** Preload target for a source [distance] queue steps from the playing one (0 = playing). */
    fun target(distance: Int, currentStartPositionMs: Long): FeedPreloadTarget = when (abs(distance)) {
        0 -> FeedPreloadTarget(currentStartPositionMs.coerceAtLeast(0L), CURRENT_PRELOAD_MS)
        1 -> FeedPreloadTarget(0L, NEAR_PRELOAD_MS)
        else -> FeedPreloadTarget(0L, FAR_PRELOAD_MS)
    }

    /** Queue position of each wanted key relative to [current] (previous negative, next positive). */
    private fun windowPositions(
        current: String,
        previous: List<String>,
        next: List<String>,
        preloadAhead: Int,
        preloadBehind: Int
    ): Map<String, Int> {
        val positions = linkedMapOf(current to 0)
        val behind = previous.takeLast(preloadBehind.coerceAtLeast(0))
        behind.asReversed().forEachIndexed { index, key -> positions.putIfAbsent(key, -(index + 1)) }
        next.take(preloadAhead.coerceAtLeast(0))
            .forEachIndexed { index, key -> positions.putIfAbsent(key, index + 1) }
        return positions
    }
}
