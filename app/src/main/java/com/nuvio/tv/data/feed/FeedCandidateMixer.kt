package com.nuvio.tv.data.feed

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.rank.FeedWatchState
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.rank.dedupeByAlias
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import com.nuvio.tv.domain.feed.rank.withoutAliases
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSeed
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.feed.source.FeedWatchedFilter
import com.nuvio.tv.domain.feed.source.FeedWatchedMode
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * One page to mix. [queuedIds] are lowercase aliases already in the feed queue, [hiddenIds] the
 * "Not interested" aliases, [watchStates] come from FeedWatchedFilter.watchStates.
 */
data class FeedMixRequest(
    val pageIndex: Int = 0,
    val seeds: List<FeedSeed> = emptyList(),
    val preferredGenres: List<String> = emptyList(),
    val queuedIds: Set<String> = emptySet(),
    val hiddenIds: Set<String> = emptySet(),
    val watchStates: Map<String, FeedWatchState> = emptyMap(),
    val watchedMode: FeedWatchedMode = FeedWatchedMode.DEFAULT
)

private enum class MixBucket { MY_LIST, RELATED, TRENDING, DISCOVER, CATALOG }

/**
 * Builds the candidate pool of one feed page from every bound source, by the tier quotas. Quotas are
 * caps; slots a source leaves empty spill related -> discover -> catalog, and the catalog is the
 * floor that is always asked again, so the page is only empty when every source is. Titles are
 * deduped by alias (the stronger source keeps its fields) and hidden or watched titles are dropped.
 */
class FeedCandidateMixer @Inject constructor(
    private val sources: Set<@JvmSuppressWildcards FeedCandidateSource>
) {
    private val pageSize: Int = FeedWeights.DEFAULT.assembly.pageSize

    suspend fun mix(plan: FeedTierPlan, request: FeedMixRequest): List<FeedCandidate> {
        val blocked = request.queuedIds + request.hiddenIds + watchedAliases(request)
        var page = emptyList<FeedCandidate>()
        val filled = mutableSetOf<MixBucket>()
        FILL_ORDER.forEach { bucket ->
            val quota = quotaOf(plan.tier, bucket)
            if (quota <= 0) return@forEach
            val loaded = load(bucket, plan, request, quota, blocked + aliasesOf(page))
            page = addUpTo(page, loaded, quota, request)
            // A source that returned less than its quota is exhausted and gets no spill.
            if (loaded.size >= quota) filled += bucket
        }
        SPILL_ORDER.forEach { bucket ->
            val shortfall = pageSize - page.size
            if (shortfall <= 0) return page
            if (bucket != MixBucket.CATALOG && bucket !in filled) return@forEach
            val loaded = load(bucket, plan, request, shortfall, blocked + aliasesOf(page))
            page = addUpTo(page, loaded, shortfall, request)
        }
        return page
    }

    private fun quotaOf(tier: FeedTier, bucket: MixBucket): Int = when (bucket) {
        MixBucket.MY_LIST -> tier.myList
        MixBucket.RELATED -> tier.related
        MixBucket.TRENDING -> tier.trending
        MixBucket.DISCOVER -> tier.discover
        MixBucket.CATALOG -> tier.catalog
    }

    /**
     * Related takes the first provider in the plan order that returns anything; discover fills from
     * genre discover first, then plain discover; the other buckets have one kind each. Trending
     * slots left empty spill on as a shortfall like any other.
     */
    private suspend fun load(
        bucket: MixBucket,
        plan: FeedTierPlan,
        request: FeedMixRequest,
        limit: Int,
        exclude: Set<String>
    ): List<FeedCandidate> {
        val kinds = when (bucket) {
            MixBucket.MY_LIST -> listOf(FeedSourceKind.MY_LIST)
            MixBucket.RELATED -> plan.relatedOrder
            MixBucket.TRENDING -> listOf(FeedSourceKind.TMDB_TRENDING)
            MixBucket.DISCOVER -> listOf(FeedSourceKind.TMDB_DISCOVER_GENRE, FeedSourceKind.TMDB_DISCOVER)
            MixBucket.CATALOG -> listOf(FeedSourceKind.ADDON_CATALOG)
        }
        val firstNonEmptyOnly = bucket == MixBucket.RELATED
        val collected = mutableListOf<FeedCandidate>()
        for (kind in kinds) {
            val remaining = limit - collected.size
            if (remaining <= 0) break
            val sourceRequest = FeedSourceRequest(
                limit = remaining,
                pageIndex = request.pageIndex,
                seeds = request.seeds,
                preferredGenres = request.preferredGenres,
                excludeIds = exclude + aliasesOf(collected)
            )
            collected += loadKind(kind, sourceRequest)
            if (firstNonEmptyOnly && collected.isNotEmpty()) break
        }
        return collected
    }

    private suspend fun loadKind(kind: FeedSourceKind, request: FeedSourceRequest): List<FeedCandidate> =
        sources.filter { it.kind == kind }.flatMap { source -> loadSafely(source, request) }

    private suspend fun loadSafely(source: FeedCandidateSource, request: FeedSourceRequest): List<FeedCandidate> =
        try {
            if (source.isAvailable()) source.load(request) else emptyList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }

    /**
     * Appends at most [cap] new titles. An incoming title that shares an alias with one already on
     * the page merges into it (aliases united, stronger source kept) and takes no slot.
     */
    private fun addUpTo(
        page: List<FeedCandidate>,
        incoming: List<FeedCandidate>,
        cap: Int,
        request: FeedMixRequest
    ): List<FeedCandidate> {
        val allowed = FeedWatchedFilter.apply(
            incoming.withoutAliases(request.queuedIds + request.hiddenIds),
            request.watchStates,
            request.watchedMode
        )
        if (allowed.isEmpty()) return page
        val pageAliases = aliasesOf(page)
        val (existing, fresh) = (page + allowed).dedupeByAlias().partition { it.sharesAliasWith(pageAliases) }
        return existing + fresh.take(cap)
    }

    private fun watchedAliases(request: FeedMixRequest): Set<String> = when (request.watchedMode) {
        FeedWatchedMode.SHOW_ALL -> emptySet()
        FeedWatchedMode.HIDE_FINISHED -> request.watchStates.filterValues { it == FeedWatchState.FINISHED }.keys
        FeedWatchedMode.HIDE_STARTED_OR_FINISHED -> request.watchStates.filterValues { it != FeedWatchState.NONE }.keys
    }

    private fun aliasesOf(candidates: List<FeedCandidate>): Set<String> = candidates.flatMapTo(mutableSetOf()) { it.ids }

    private companion object {
        /** Strongest source first, so an alias merge keeps the stronger copy in place. */
        val FILL_ORDER =
            listOf(MixBucket.MY_LIST, MixBucket.RELATED, MixBucket.TRENDING, MixBucket.DISCOVER, MixBucket.CATALOG)
        val SPILL_ORDER = listOf(MixBucket.RELATED, MixBucket.DISCOVER, MixBucket.CATALOG)
    }
}
