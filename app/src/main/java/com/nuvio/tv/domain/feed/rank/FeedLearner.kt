package com.nuvio.tv.domain.feed.rank

import kotlin.math.abs

/**
 * On-device learning, ported from docs/mockups/feed-rank.js: every feed event nudges the learned
 * genre weights (main genre x1.5, side genres x0.3; Not interested uses its own -5 / -1) and the
 * type affinity, at a faster rate for a new profile (x2 for events 1-10, x1.5 for 11-25). Home focus is a weak signal: it does not count as a feed
 * event, skips the cold-start rate and is capped per genre per UTC day. The seen ledger lives in
 * [FeedSeenLearner] (a trailer shown or left) and person affinity in [FeedAffinityLearner], which
 * sees every event last. Returns a new profile.
 */
class FeedLearner(
    feedWeights: FeedWeights = FeedWeights.DEFAULT,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val weights = feedWeights.learning
    private val inheritedGenreScale = feedWeights.scoring.inheritedGenreScale
    private val typeAffinityClamp = feedWeights.scoring.typeAffinityClamp
    private val seenLearner = FeedSeenLearner(feedWeights, now)
    private val affinityWeights = feedWeights.affinity
    private val affinityLearner = FeedAffinityLearner(feedWeights)

    fun apply(profile: FeedProfile, event: FeedEvent): FeedProfile {
        val learned = when (event) {
            is FeedEvent.TrailerShown -> seenLearner.shown(profile, event)
            is FeedEvent.TrailerLeft -> learnTrailer(profile, event)
            is FeedEvent.Action -> learnAction(profile, event)
            is FeedEvent.HomeFocus -> learnHomeFocus(profile, event)
        }
        return affinityLearner.learn(learned, event)
    }

    /**
     * Learned weights and affinity x 0.5^(days since last decay / 45); call on feed open. Affinity
     * keys that fall below [FeedAffinityWeights.pruneBelow] are dropped.
     */
    fun decay(profile: FeedProfile): FeedProfile {
        val nowMs = now()
        if (profile.lastDecayMs <= 0L) return profile.copy(lastDecayMs = nowMs)
        val days = FeedTime.daysBetween(profile.lastDecayMs, nowMs)
        val factor = FeedTime.halfLifeFactor(days, weights.decayHalfLifeDays)
        return profile.copy(
            learnedGenreWeights = scaleAndPrune(profile.learnedGenreWeights, factor),
            typeAffinity = scaleAndPrune(profile.typeAffinity, factor),
            affinity = scaleAndPrune(profile.affinity, factor, affinityWeights.pruneBelow),
            lastDecayMs = maxOf(profile.lastDecayMs, nowMs)
        )
    }

    /** Rate for the [eventNumber]-th feed event (1-based). */
    fun learningRate(eventNumber: Int): Double = when {
        eventNumber <= weights.fastStartEvents -> weights.fastStartRate
        eventNumber <= weights.warmStartEvents -> weights.warmStartRate
        else -> 1.0
    }

    private fun learnTrailer(profile: FeedProfile, event: FeedEvent.TrailerLeft): FeedProfile {
        val raw = trailerDelta(event.watchedFraction, event.watchedMs)
        val sped = raw >= 0.0 || weights.speedUpSkips
        val delta = if (sped) raw * learningRate(profile.eventCount + 1) else raw
        val learned = nudged(profile, event.candidate, delta * weights.mainGenreMultiplier, delta * weights.sideGenreMultiplier, delta)
        return seenLearner.left(learned, event).copy(eventCount = profile.eventCount + 1)
    }

    private fun trailerDelta(fraction: Double, watchedMs: Long): Double = when {
        fraction >= weights.loveFraction -> weights.loveDelta
        fraction >= weights.likeFraction -> weights.likeDelta
        watchedMs < weights.skipMs && fraction < weights.skipFraction -> weights.skipDelta
        else -> weights.neutralDelta
    }

    private fun learnAction(profile: FeedProfile, event: FeedEvent.Action): FeedProfile {
        val rate = learningRate(profile.eventCount + 1)
        val learned = if (event.kind == FeedActionKind.NOT_INTERESTED) {
            nudged(
                profile.copy(
                    hiddenIds = profile.hiddenIds + event.candidate.ids,
                    learnedGenreWeights = withoutPositiveWeight(profile.learnedGenreWeights, event.candidate.mainGenre)
                ),
                event.candidate,
                weights.notInterestedMainDelta * rate,
                weights.notInterestedSideDelta * rate,
                weights.notInterestedMainDelta * rate
            )
        } else {
            val delta = weights.actionDelta * rate
            nudged(profile, event.candidate, delta * weights.mainGenreMultiplier, delta * weights.sideGenreMultiplier, delta)
        }
        return learned.copy(eventCount = profile.eventCount + 1)
    }

    /** "Not interested" first drops whatever [genre] had earned, so -5 always lands below neutral. */
    private fun withoutPositiveWeight(learned: Map<String, Double>, genre: String?): Map<String, Double> =
        if (genre != null && (learned[genre] ?: 0.0) > 0.0) learned + (genre to 0.0) else learned

    /**
     * Adds [mainDelta] to the main genre and [sideDelta] to the others (half for inherited genres),
     * and moves the type affinity by [typePoints] x [FeedLearningWeights.typeAffinityPerPoint].
     */
    private fun nudged(
        profile: FeedProfile,
        candidate: FeedCandidate,
        mainDelta: Double,
        sideDelta: Double,
        typePoints: Double
    ): FeedProfile {
        val scale = if (candidate.genresInherited) inheritedGenreScale else 1.0
        val learned = profile.learnedGenreWeights.toMutableMap()
        candidate.genres.forEachIndexed { index, genre ->
            val delta = (if (index == 0) mainDelta else sideDelta) * scale
            learned[genre] = clampLearned((learned[genre] ?: 0.0) + delta)
        }
        val typeDelta = typePoints * weights.typeAffinityPerPoint
        val affinity = ((profile.typeAffinity[candidate.type] ?: 0.0) + typeDelta)
            .coerceIn(-typeAffinityClamp, typeAffinityClamp)
        return profile.copy(
            learnedGenreWeights = learned,
            typeAffinity = profile.typeAffinity + (candidate.type to affinity)
        )
    }

    private fun learnHomeFocus(profile: FeedProfile, event: FeedEvent.HomeFocus): FeedProfile {
        if (event.dwellMs < weights.homeFocusMinDwellMs) return profile
        val today = FeedTime.epochDayOf(now())
        val gains = if (profile.homeFocusDay == today) profile.homeFocusGains.toMutableMap() else mutableMapOf()
        val learned = profile.learnedGenreWeights.toMutableMap()
        FeedGenreNormalizer.normalize(event.genres).forEach { genre ->
            val room = weights.homeFocusDailyCap - (gains[genre] ?: 0.0)
            val gain = minOf(weights.homeFocusDelta, room)
            if (gain <= 0.0) return@forEach
            learned[genre] = clampLearned((learned[genre] ?: 0.0) + gain)
            gains[genre] = (gains[genre] ?: 0.0) + gain
        }
        return profile.copy(learnedGenreWeights = learned, homeFocusDay = today, homeFocusGains = gains)
    }

    private fun clampLearned(value: Double): Double = value.coerceIn(-weights.learnedClamp, weights.learnedClamp)

    private fun scaleAndPrune(
        values: Map<String, Double>,
        factor: Double,
        pruneBelow: Double = PRUNE_BELOW
    ): Map<String, Double> = values
        .mapValues { (_, value) -> value * factor }
        .filterValues { abs(it) >= pruneBelow }

    private companion object {
        const val PRUNE_BELOW = 1e-3
    }
}
