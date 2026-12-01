package com.nuvio.tv.domain.feed.rank

import kotlin.math.abs
import kotlin.math.floor

/** Keep [mainGenre] out of the first [slots] positions filled, when any other title is available. */
data class FeedGenreBlock(val mainGenre: String, val slots: Int)

/**
 * What assembly needs besides the ranked pool. [genreWeights] are the blended w[g] (explore,
 * probe and coverage eligibility); [previous] is the queue already played or pinned before the
 * slots being filled, so no-repeat, run and share rules continue across page boundaries.
 * [followUp] is the follow-up boost in force, if any.
 */
data class FeedAssemblyContext(
    val genreWeights: Map<String, Double>,
    val eventCount: Int,
    val hiddenIds: Set<String> = emptySet(),
    val previous: List<FeedCandidate> = emptyList(),
    val block: FeedGenreBlock? = null,
    val followUp: FeedFollowUpBoost? = null
)

/**
 * Turns a ranked pool into queue slots, best score first under these rules (highest priority
 * first, each relaxed only when no remaining title satisfies it): no title from the last 60
 * slots, no [FeedScoredCandidate.lastResort] title, genre block, no third same main genre in a row, one main genre at most 40% of any 30 in
 * a row, [FeedCreatorRunRule], [FeedFollowUpRule], at most 2 in a row from one seed, and in ranked slots a main genre with w <= 0 at most
 * once in any 10 in a row. Slot kinds follow the absolute queue position (page of 30): explore slots (positions 4,
 * 11, 18, 25) take the main genre with -3.5 < w < 1 shown least on the page (then nearest 0, then
 * best score); while the profile has fewer than 10 events and no genre at w >= 1, 8 probe slots
 * instead cycle the least-probed, then least-shown main genres (w > -3.5). Coverage never favours
 * a genre at w <= -3.5. An explore or probe slot with no eligible title is filled by rank.
 */
class FeedPageAssembler(feedWeights: FeedWeights = FeedWeights.DEFAULT) {
    private val weights = feedWeights.assembly
    private val creatorRun = FeedCreatorRunRule(feedWeights)
    private val followUp = FeedFollowUpRule(feedWeights)

    /**
     * Fills [count] slots starting at 0-based queue position [startPosition]; [context] previous
     * must hold the [startPosition] titles before them.
     */
    fun assemble(
        ranked: List<FeedScoredCandidate>,
        context: FeedAssemblyContext,
        startPosition: Int = 0,
        count: Int = weights.pageSize
    ): List<FeedScoredCandidate> {
        val pool = ranked
            .filterNot { it.candidate.sharesAliasWith(context.hiddenIds) }
            .sortedByDescending { it.score }
        val probing = context.eventCount < weights.probeUntilEvents &&
            context.genreWeights.values.none { it >= weights.probeUntilGenreWeight }
        val slots = (startPosition until startPosition + count).map { slotKind(it, probing) }
        return fill(pool, slots, startPosition, context)
    }

    private fun slotKind(queueIndex: Int, probing: Boolean): FeedSlotKind {
        val position = queueIndex % weights.pageSize + 1
        return when {
            probing && position in weights.probeSlots -> FeedSlotKind.PROBE
            !probing && position in weights.exploreSlots -> FeedSlotKind.EXPLORE
            else -> FeedSlotKind.RANKED
        }
    }

    private fun fill(
        pool: List<FeedScoredCandidate>,
        slots: List<FeedSlotKind>,
        startPosition: Int,
        context: FeedAssemblyContext
    ): List<FeedScoredCandidate> {
        val remaining = pool.toMutableList()
        val placed = mutableListOf<FeedScoredCandidate>()
        val recent = context.previous.toMutableList()
        for ((index, kind) in slots.withIndex()) {
            if (remaining.isEmpty()) break
            val rules = hardRules(index, kind, recent, remaining, context)
            val pageSoFar = recent.takeLast((startPosition + index) % weights.pageSize)
            val passed = remaining.map { item ->
                rules.indexOfFirst { rule -> !rule(item.candidate) }.takeIf { it >= 0 } ?: rules.size
            }
            val best = passed.max()
            val allowed = remaining.filterIndexed { i, _ -> passed[i] == best }
            val pick = pickForSlot(kind, allowed, pageSoFar, context)
            remaining.removeAll { it.candidate.sharesAliasWith(pick.candidate.ids) }
            placed += pick
            recent += pick.candidate
        }
        return placed
    }

    private fun pickForSlot(
        kind: FeedSlotKind,
        allowed: List<FeedScoredCandidate>,
        pageSoFar: List<FeedCandidate>,
        context: FeedAssemblyContext
    ): FeedScoredCandidate {
        val special = when (kind) {
            FeedSlotKind.EXPLORE -> allowed
                .filter { isExploreGenre(it.candidate.mainGenre, context) }
                .minWithOrNull(
                    compareBy<FeedScoredCandidate> { item -> pageSoFar.count { it.mainGenre == item.candidate.mainGenre } }
                        .thenBy { abs(context.genreWeights[it.candidate.mainGenre] ?: 0.0) }
                )
            FeedSlotKind.PROBE -> {
                val probed = pageSoFar.filterIndexed { i, _ -> i + 1 in weights.probeSlots }
                allowed
                    .filter { isProbeGenre(it.candidate.mainGenre, context) }
                    .minWithOrNull(
                        compareBy<FeedScoredCandidate> { item -> probed.count { it.mainGenre == item.candidate.mainGenre } }
                            .thenBy { item -> pageSoFar.count { it.mainGenre == item.candidate.mainGenre } }
                    )
            }
            FeedSlotKind.RANKED -> null
        }
        return special?.copy(slot = kind) ?: allowed.first().copy(slot = FeedSlotKind.RANKED)
    }

    private fun isExploreGenre(genre: String?, context: FeedAssemblyContext): Boolean {
        if (genre == null) return false
        val weight = context.genreWeights[genre] ?: 0.0
        return weight < weights.exploreMaxWeight && weight > weights.neverExploreAtOrBelow
    }

    private fun isProbeGenre(genre: String?, context: FeedAssemblyContext): Boolean {
        if (genre == null) return false
        return (context.genreWeights[genre] ?: 0.0) > weights.neverExploreAtOrBelow
    }

    /**
     * Placement rules for the slot at [index], highest priority first. A slot takes from the titles
     * that pass the longest run of leading rules, which equals relaxing rules from the last one.
     */
    private fun hardRules(
        index: Int,
        kind: FeedSlotKind,
        recent: List<FeedCandidate>,
        remaining: List<FeedScoredCandidate>,
        context: FeedAssemblyContext
    ): List<(FeedCandidate) -> Boolean> {
        val block = context.block
        val recentIds = recent.takeLast(weights.noRepeatSlots).flatMapTo(HashSet()) { it.ids }
        val genreRun = recent.takeLast(weights.maxSameGenreRun)
        val runGenre = genreRun.map { it.mainGenre }.distinct().singleOrNull()
            ?.takeIf { genreRun.size == weights.maxSameGenreRun }
        val shareCounts = recent.takeLast(weights.pageSize - 1).groupingBy { it.mainGenre }.eachCount()
        val shareCap = floor(weights.maxGenreShare * weights.pageSize).toInt()
        val coverageGenres = recent.takeLast(weights.coverageWindow - 1).mapTo(HashSet()) { it.mainGenre }
        val seedRun = recent.takeLast(weights.maxSameSeedRun)
        val runSeed = seedRun.map { it.seedName }.distinct().singleOrNull()
            ?.takeIf { seedRun.size == weights.maxSameSeedRun }
        val lastResortIds = remaining.filter { it.lastResort }.flatMapTo(HashSet()) { it.candidate.ids }
        val noRepeatRule: (FeedCandidate) -> Boolean = { candidate -> !candidate.sharesAliasWith(recentIds) }
        val lastResortRule: (FeedCandidate) -> Boolean = { candidate -> !candidate.sharesAliasWith(lastResortIds) }
        val blockRule: (FeedCandidate) -> Boolean = { candidate ->
            block == null || index >= block.slots || candidate.mainGenre != block.mainGenre
        }
        val genreRunRule: (FeedCandidate) -> Boolean = { candidate ->
            candidate.mainGenre == null || candidate.mainGenre != runGenre
        }
        val shareRule: (FeedCandidate) -> Boolean = { candidate ->
            candidate.mainGenre == null || (shareCounts[candidate.mainGenre] ?: 0) + 1 <= shareCap
        }
        val coverageRule: (FeedCandidate) -> Boolean = { candidate ->
            val genre = candidate.mainGenre
            val weight = context.genreWeights[genre] ?: 0.0
            kind != FeedSlotKind.RANKED || genre == null || weight > weights.coverageMaxWeight ||
                (weight > weights.neverExploreAtOrBelow && genre !in coverageGenres)
        }
        val seedRunRule: (FeedCandidate) -> Boolean = { candidate ->
            candidate.seedName == null || candidate.seedName != runSeed
        }
        val creatorRunRule = creatorRun.ruleFor(recent)
        val followUpRule = followUp.ruleFor(index, remaining, context)
        return listOf(noRepeatRule, lastResortRule, blockRule, genreRunRule, shareRule, creatorRunRule, followUpRule, seedRunRule, coverageRule)
    }
}
