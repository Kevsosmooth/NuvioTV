package com.nuvio.tv.domain.feed.sim

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import kotlin.random.Random

/**
 * Known facts for the frozen fixture catalog, laid over copies of its titles so the frozen bars
 * keep seeing the catalog without them. A fixed shuffle gives every title one director
 * ([PER_DIRECTOR] titles each, so a director spans genres) and puts [FRANCHISES] franchises of
 * [PER_FRANCHISE] titles on another shuffle; the other titles have no franchise. No cast: feed
 * previews carry none.
 */
object FeedFixtureFacts {
    const val FACTS_SEED = 20_261_130
    const val PER_DIRECTOR = 6
    const val FRANCHISES = 20
    const val PER_FRANCHISE = 3

    fun withFacts(catalog: FeedFixtureCatalog = FeedFixtureCatalog.DEFAULT): List<FeedCandidate> {
        val random = Random(FACTS_SEED)
        val titles = catalog.titles
        val directorOf = groupOf(titles.indices.shuffled(random), PER_DIRECTOR)
        val franchiseOf = groupOf(titles.indices.shuffled(random).take(FRANCHISES * PER_FRANCHISE), PER_FRANCHISE)
        return titles.mapIndexed { index, title ->
            title.copy(
                directors = listOf(directorName(directorOf.getValue(index))),
                franchise = franchiseOf[index]?.let { "sim franchise $it" }
            )
        }
    }

    fun directorName(group: Int): String = "Sim Director $group"

    /** Title index -> group number, [size] consecutive entries of [order] per group. */
    private fun groupOf(order: List<Int>, size: Int): Map<Int, Int> =
        order.withIndex().associate { (slot, index) -> index to slot / size }
}
