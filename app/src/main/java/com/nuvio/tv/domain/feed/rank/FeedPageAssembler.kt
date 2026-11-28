package com.nuvio.tv.domain.feed.rank

import kotlin.math.abs
import kotlin.math.floor

/** Keep [mainGenre] out of the first [slots] positions filled, when any other title is available. */
data class FeedGenreBlock(val mainGenre: String, val slots: Int)

/**
 * What assembly needs besides the ranked pool. [genreWeights] are the blended w[g] (explore and
 * probe eligibility); [previous] is the queue already shown or pinned before the slots being filled,
 * so run and share rules continue across page boundaries.
 */
data class FeedAssemblyContext(
    val genreWeights: Map<String, Double>,
    val eventCount: Int,
    val hiddenIds: Set<String> = emptySet(),
    val previous: List<FeedCandidate> = emptyList(),
    val block: FeedGenreBlock? = null
)

/**
 * Turns a ranked pool into a page, slot by slot, best score first under these rules (highest
 * priority first, each relaxed only when no remaining title satisfies it): genre block, no third
 * same main genre in a row, one main genre at most 40% of any 30 in a row, at most 2 in a row from
 * one seed. Explore slots (positions 4, 11, 18, 25) take the best title of a main genre with
 * |w| < 1 and w > -3; while the profile has fewer than 10 events, 8 probe slots instead cycle the
 * least-shown main genres (w > -3). An explore or probe slot with no eligible title is filled by rank.
 */
class FeedPageAssembler(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    private val weights = feedWeights.assembly

    fun assemble(ranked: List<FeedScoredCandidate>, context: FeedAssemblyContext): List<FeedScoredCandidate> {
        val pool = ranked
            .filterNot { it.candidate.sharesAliasWith(context.hiddenIds) }
            .sortedByDescending { it.score }
        return fill(pool, pageTemplate(context.eventCount), context)
    }

    /**
     * Re-ranks the queue ahead after a "Not interested": the first [pinnedCount] items (current and
     * buffered) stay exactly as they are; the rest are re-scored with [scoreOf], hidden titles drop
     * out, and [blockedMainGenre] is kept out of the next 5 slots when alternatives exist. Each slot
     * keeps its kind, so explore positions stay explore positions.
     */
    fun rerankAhead(
        queue: List<FeedScoredCandidate>,
        pinnedCount: Int,
        blockedMainGenre: String?,
        context: FeedAssemblyContext,
        scoreOf: (FeedCandidate) -> Double
    ): List<FeedScoredCandidate> {
        val pinned = queue.take(pinnedCount.coerceIn(0, queue.size))
        val ahead = queue.drop(pinned.size)
        val pool = ahead
            .filterNot { it.candidate.sharesAliasWith(context.hiddenIds) }
            .map { it.copy(score = scoreOf(it.candidate)) }
            .sortedByDescending { it.score }
        val tailContext = context.copy(
            previous = context.previous + pinned.map { it.candidate },
            block = blockedMainGenre?.let { FeedGenreBlock(it, weights.notInterestedBlockSlots) } ?: context.block
        )
        return pinned + fill(pool, ahead.map { it.slot }.take(pool.size), tailContext)
    }

    private fun pageTemplate(eventCount: Int): List<FeedSlotKind> = (1..weights.pageSize).map { position ->
        val probing = eventCount < weights.probeUntilEvents
        when {
            probing && position in weights.probeSlots -> FeedSlotKind.PROBE
            !probing && position in weights.exploreSlots -> FeedSlotKind.EXPLORE
            else -> FeedSlotKind.RANKED
        }
    }

    private fun fill(
        pool: List<FeedScoredCandidate>,
        slots: List<FeedSlotKind>,
        context: FeedAssemblyContext
    ): List<FeedScoredCandidate> {
        val remaining = pool.toMutableList()
        val placed = mutableListOf<FeedScoredCandidate>()
        val recent = context.previous.toMutableList()
        for ((index, kind) in slots.withIndex()) {
            if (remaining.isEmpty()) break
            val rules = hardRules(index, recent, context.block)
            val pick = (rules.size downTo 0).firstNotNullOf { keep ->
                val allowed = remaining.filter { item -> rules.take(keep).all { rule -> rule(item.candidate) } }
                allowed.takeIf { it.isNotEmpty() }?.let { pickForSlot(kind, it, placed, context) }
            }
            remaining.removeAll { it.candidate.sharesAliasWith(pick.candidate.ids) }
            placed += pick
            recent += pick.candidate
        }
        return placed
    }

    private fun pickForSlot(
        kind: FeedSlotKind,
        allowed: List<FeedScoredCandidate>,
        placed: List<FeedScoredCandidate>,
        context: FeedAssemblyContext
    ): FeedScoredCandidate {
        val special = when (kind) {
            FeedSlotKind.EXPLORE -> allowed.firstOrNull { isExploreGenre(it.candidate.mainGenre, context) }
            FeedSlotKind.PROBE -> allowed
                .filter { isProbeGenre(it.candidate.mainGenre, context) }
                .minByOrNull { item -> placed.count { it.candidate.mainGenre == item.candidate.mainGenre } }
            FeedSlotKind.RANKED -> null
        }
        return special?.copy(slot = kind) ?: allowed.first().copy(slot = FeedSlotKind.RANKED)
    }

    private fun isExploreGenre(genre: String?, context: FeedAssemblyContext): Boolean {
        if (genre == null) return false
        val weight = context.genreWeights[genre] ?: 0.0
        return abs(weight) < weights.exploreMaxAbsWeight && weight > weights.neverExploreAtOrBelow
    }

    private fun isProbeGenre(genre: String?, context: FeedAssemblyContext): Boolean {
        if (genre == null) return false
        return (context.genreWeights[genre] ?: 0.0) > weights.neverExploreAtOrBelow
    }

    /** Placement rules for the slot at [index], highest priority first. */
    private fun hardRules(
        index: Int,
        recent: List<FeedCandidate>,
        block: FeedGenreBlock?
    ): List<(FeedCandidate) -> Boolean> {
        val genreRun = recent.takeLast(weights.maxSameGenreRun)
        val seedRun = recent.takeLast(weights.maxSameSeedRun)
        val shareWindow = recent.takeLast(weights.pageSize - 1)
        val shareCap = floor(weights.maxGenreShare * weights.pageSize).toInt()
        val blockRule: (FeedCandidate) -> Boolean = { candidate ->
            block == null || index >= block.slots || candidate.mainGenre != block.mainGenre
        }
        val genreRunRule: (FeedCandidate) -> Boolean = { candidate ->
            val genre = candidate.mainGenre
            genre == null || genreRun.size < weights.maxSameGenreRun || genreRun.any { it.mainGenre != genre }
        }
        val shareRule: (FeedCandidate) -> Boolean = { candidate ->
            val genre = candidate.mainGenre
            genre == null || shareWindow.count { it.mainGenre == genre } + 1 <= shareCap
        }
        val seedRunRule: (FeedCandidate) -> Boolean = { candidate ->
            val seed = candidate.seedName
            seed == null || seedRun.size < weights.maxSameSeedRun || seedRun.any { it.seedName != seed }
        }
        return listOf(blockRule, genreRunRule, shareRule, seedRunRule)
    }
}
