package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import java.util.Locale

/** Measurements over a played sequence or an assembled page, all keyed on main genre. */
object FeedSimulationMetrics {
    fun likedShare(items: List<FeedCandidate>, persona: FeedPersona): Double =
        if (items.isEmpty()) 0.0 else items.count(persona::likes).toDouble() / items.size

    /**
     * 1-based number of trailers played until the last [window] played reach a liked share of at
     * least [target] (window full), or null when it never happens.
     */
    fun trailersUntilRollingShare(
        played: List<FeedCandidate>,
        persona: FeedPersona,
        window: Int,
        target: Double
    ): Int? = (window..played.size).firstOrNull { end ->
        likedShare(played.subList(end - window, end), persona) >= target
    }

    /** Positions where a main genre appears a third time in a row. */
    fun tripleRuns(items: List<FeedCandidate>): Int = (2 until items.size).count { index ->
        val genre = items[index].mainGenre
        genre != null && items[index - 1].mainGenre == genre && items[index - 2].mainGenre == genre
    }

    fun distinctMainGenres(items: List<FeedCandidate>): Int = items.mapNotNull { it.mainGenre }.toSet().size

    fun topGenreShare(items: List<FeedCandidate>): Double {
        if (items.isEmpty()) return 0.0
        val top = items.groupingBy { it.mainGenre }.eachCount().values.max()
        return top.toDouble() / items.size
    }

    /** Smallest slot distance between two plays of the same title, or null when nothing repeats. */
    fun closestRepeat(items: List<FeedCandidate>): Int? {
        val lastIndexById = mutableMapOf<String, Int>()
        var closest: Int? = null
        items.forEachIndexed { index, item ->
            val previous = item.ids.mapNotNull(lastIndexById::get).maxOrNull()
            if (previous != null) closest = minOf(closest ?: Int.MAX_VALUE, index - previous)
            item.ids.forEach { lastIndexById[it] = index }
        }
        return closest
    }

    fun countMainGenre(items: List<FeedCandidate>, genre: String): Int = items.count { it.mainGenre == genre }
}

/** Per-seed values of one metric for one persona, printed so every run reports what it measured. */
data class FeedSeedValues(val metric: String, val persona: String, val values: List<Double>) {
    val mean: Double = values.average()
    val min: Double = values.min()
    val max: Double = values.max()

    fun report(): FeedSeedValues = apply { println(describe()) }

    fun describe(): String = String.format(
        Locale.US,
        "SIM %s [%s] mean=%.3f min=%.3f max=%.3f n=%d",
        metric,
        persona,
        mean,
        min,
        max,
        values.size
    )
}
