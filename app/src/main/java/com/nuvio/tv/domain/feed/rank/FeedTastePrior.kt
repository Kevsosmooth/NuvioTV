package com.nuvio.tv.domain.feed.rank

/** A watch-history or My List title reduced to what the prior needs. [genres] are normalised. */
data class FeedPriorSeed(
    val genres: List<String>,
    val strength: Double,
    val lastActivityMs: Long
)

/**
 * Taste before (and blended with) feed learning.
 *
 * prior[g]: each seed adds strength x 0.5^(age / 90 d) to its first genres (main 1.0, side 0.6),
 * then the map is scaled so the top genre is +4. w[g] = alpha x prior[g] + learned[g], clamped
 * +-10, where alpha = max(0.3, 1 - events / 40) hands control to learning as events grow.
 */
class FeedTastePrior(
    feedWeights: FeedWeights = FeedWeights.DEFAULT,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val weights = feedWeights.scoring

    fun build(seeds: List<FeedPriorSeed>): Map<String, Double> {
        val nowMs = now()
        val raw = mutableMapOf<String, Double>()
        seeds.forEach { seed ->
            val age = FeedTime.daysBetween(seed.lastActivityMs, nowMs)
            val seedWeight = seed.strength * FeedTime.halfLifeFactor(age, weights.priorHalfLifeDays)
            seed.genres.take(weights.tasteGenreCount).forEachIndexed { index, genre ->
                raw[genre] = (raw[genre] ?: 0.0) + seedWeight * positionWeight(index)
            }
        }
        val top = raw.values.maxOrNull() ?: return emptyMap()
        if (top <= 0.0) return emptyMap()
        val scale = weights.priorTopGenre / top
        return raw.mapValues { (_, value) -> value * scale }
    }

    fun alpha(eventCount: Int): Double =
        maxOf(weights.alphaFloor, 1.0 - eventCount / weights.alphaEventSpan)

    fun effectiveWeights(prior: Map<String, Double>, profile: FeedProfile): Map<String, Double> {
        val alpha = alpha(profile.eventCount)
        val clamp = weights.genreWeightClamp
        return (prior.keys + profile.learnedGenreWeights.keys).associateWith { genre ->
            val blended = alpha * (prior[genre] ?: 0.0) + (profile.learnedGenreWeights[genre] ?: 0.0)
            blended.coerceIn(-clamp, clamp)
        }
    }

    private fun positionWeight(index: Int): Double =
        if (index == 0) weights.mainGenreWeight else weights.sideGenreWeight
}
