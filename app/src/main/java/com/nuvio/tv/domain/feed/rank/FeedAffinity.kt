package com.nuvio.tv.domain.feed.rank

import kotlin.math.abs

/**
 * Person and franchise affinity tuning. Score terms: [franchiseWeight], [directorWeight] and
 * [castWeight] times the learned value, summed and clamped to +-[scoreClamp]. Learning deltas per
 * event (a finish is a trailer left at [FeedLearningWeights.loveFraction], a watch at
 * [watchedFraction], a skip by the learner's skip rule), cast at [castScale] for its first
 * [castNames] names, each key clamped to +-[keyClamp], pruned below [pruneBelow] at decay and
 * capped at [maxKeys] keys (largest magnitude wins).
 */
data class FeedAffinityWeights(
    val franchiseWeight: Double = 1.0,
    val directorWeight: Double = 0.8,
    val castWeight: Double = 0.4,
    val scoreClamp: Double = 3.0,
    val finishDelta: Double = 1.0,
    val myListDelta: Double = 1.5,
    val detailsDelta: Double = 1.0,
    val watchNowDelta: Double = 2.0,
    val watchedFraction: Double = 0.5,
    val watchedDelta: Double = 0.4,
    val skipDelta: Double = -0.5,
    val notInterestedDelta: Double = -2.0,
    val castScale: Double = 0.5,
    val castNames: Int = 4,
    val keyClamp: Double = 6.0,
    val pruneBelow: Double = 0.05,
    val maxKeys: Int = 300
)

/**
 * [FeedProfile.affinity] keys: `f:<franchise key>`, `d:<director>`, `p:<cast name>`, names
 * lowercased and whitespace-collapsed so "Denis  Villeneuve" and "denis villeneuve" are one key.
 */
object FeedAffinityKeys {
    private val SPACES = Regex("""\s+""")

    fun normalName(name: String): String = name.trim().lowercase().replace(SPACES, " ")

    fun franchise(key: String): String = "f:$key"

    fun director(name: String): String = "d:${normalName(name)}"

    fun person(name: String): String = "p:${normalName(name)}"

    /** Every affinity key of [candidate] with its weight, cast limited to the first [castNames]. */
    fun weightedKeysOf(
        candidate: FeedCandidate,
        franchiseWeight: Double,
        directorWeight: Double,
        castWeight: Double,
        castNames: Int
    ): Map<String, Double> {
        val keys = LinkedHashMap<String, Double>()
        candidate.franchise?.let { keys[franchise(it)] = franchiseWeight }
        candidate.directors.filter(String::isNotBlank).forEach { keys[director(it)] = directorWeight }
        candidate.cast.filter(String::isNotBlank).take(castNames).forEach { keys.putIfAbsent(person(it), castWeight) }
        return keys
    }
}

/** The affinity score term of [FeedScorer]: learned key values x their weights, clamped. */
class FeedAffinityTerm(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    private val weights = feedWeights.affinity

    fun of(candidate: FeedCandidate, affinity: Map<String, Double>): Double {
        if (affinity.isEmpty()) return 0.0
        val keys = FeedAffinityKeys.weightedKeysOf(
            candidate,
            weights.franchiseWeight,
            weights.directorWeight,
            weights.castWeight,
            weights.castNames
        )
        val sum = keys.entries.sumOf { (key, weight) -> weight * (affinity[key] ?: 0.0) }
        return sum.coerceIn(-weights.scoreClamp, weights.scoreClamp)
    }
}

/**
 * Learns [FeedProfile.affinity] from feed events about the current item, which carries the full
 * facts (franchise, directors, cast). Called last from [FeedLearner.apply]; decay lives there too.
 */
class FeedAffinityLearner(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    private val weights = feedWeights.affinity
    private val learning = feedWeights.learning

    fun learn(profile: FeedProfile, event: FeedEvent): FeedProfile {
        val (candidate, delta) = when (event) {
            is FeedEvent.TrailerLeft -> event.candidate to trailerDelta(event)
            is FeedEvent.Action -> event.candidate to actionDelta(event.kind)
            is FeedEvent.TrailerShown, is FeedEvent.HomeFocus -> return profile
        }
        if (delta == 0.0) return profile
        val keys = FeedAffinityKeys.weightedKeysOf(candidate, 1.0, 1.0, weights.castScale, weights.castNames)
        if (keys.isEmpty()) return profile
        val learned = profile.affinity.toMutableMap()
        keys.forEach { (key, scale) ->
            learned[key] = ((learned[key] ?: 0.0) + delta * scale).coerceIn(-weights.keyClamp, weights.keyClamp)
        }
        return profile.copy(affinity = capped(learned))
    }

    private fun trailerDelta(event: FeedEvent.TrailerLeft): Double = when {
        event.watchedFraction >= learning.loveFraction -> weights.finishDelta
        event.watchedFraction >= weights.watchedFraction -> weights.watchedDelta
        event.watchedMs < learning.skipMs && event.watchedFraction < learning.skipFraction -> weights.skipDelta
        else -> 0.0
    }

    private fun actionDelta(kind: FeedActionKind): Double = when (kind) {
        FeedActionKind.WATCH_NOW -> weights.watchNowDelta
        FeedActionKind.MY_LIST -> weights.myListDelta
        FeedActionKind.DETAILS -> weights.detailsDelta
        FeedActionKind.NOT_INTERESTED -> weights.notInterestedDelta
    }

    private fun capped(learned: Map<String, Double>): Map<String, Double> =
        if (learned.size <= weights.maxKeys) {
            learned
        } else {
            learned.entries.sortedByDescending { abs(it.value) }.take(weights.maxKeys).associate { it.toPair() }
        }
}
