package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.feed.FeedCandidateMixer
import com.nuvio.tv.data.feed.FeedMixRequest
import com.nuvio.tv.data.feed.FeedTierPlan
import com.nuvio.tv.data.feed.FeedTierResolver
import com.nuvio.tv.domain.feed.rank.FeedAssemblyContext
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedGenreBlock
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedQueuePlanner
import com.nuvio.tv.domain.feed.rank.FeedRankContext
import com.nuvio.tv.domain.feed.rank.FeedReasonTitle
import com.nuvio.tv.domain.feed.rank.FeedScoredCandidate
import com.nuvio.tv.domain.feed.rank.FeedScorer
import com.nuvio.tv.domain.feed.rank.FeedTastePrior
import com.nuvio.tv.domain.feed.rank.FeedWeights
import com.nuvio.tv.domain.feed.rank.dedupeByAlias
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import com.nuvio.tv.domain.feed.rank.withoutAliases
import com.nuvio.tv.domain.feed.source.FeedAliasResolver
import com.nuvio.tv.domain.feed.source.FeedSeed
import com.nuvio.tv.domain.feed.source.FeedSeedProvider
import com.nuvio.tv.domain.feed.source.FeedWatchedFilter
import com.nuvio.tv.domain.feed.source.normalizedGenres
import com.nuvio.tv.domain.feed.source.toPriorSeed
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * The candidate pool of one feed session and its planning: open (seeds, tier plan, taste prior),
 * paging (mix, rank, alias-resolve the top, re-filter) and the plan ahead (re-rank the whole pool,
 * assemble with the pinned head). [fetchPage] does the network work and changes nothing; the
 * session merges its result with [merge] under its queue lock, which also guards every other call.
 */
class FeedSessionPool @Inject constructor(
    private val seedProvider: FeedSeedProvider,
    private val tierResolver: FeedTierResolver,
    private val mixer: FeedCandidateMixer,
    private val aliasResolver: FeedAliasResolver,
    clock: FeedSessionClock
) {
    private val weights = FeedWeights.DEFAULT
    private val scorer = FeedScorer(weights, clock.now, clock.random)
    private val tastePrior = FeedTastePrior(weights, clock.now)
    private val planner = FeedQueuePlanner(weights)

    private var tierPlan: FeedTierPlan? = null
    private var seeds: List<FeedSeed> = emptyList()
    private var prior: Map<String, Double> = emptyMap()
    private var candidates: List<FeedCandidate> = emptyList()
    private var pageIndex = 0

    /** True once a page added no new title: every source is used up for this session. */
    var dry: Boolean = false
        private set

    /** Titles for the reason line, most recent seed first. */
    var reasonTitles: List<FeedReasonTitle> = emptyList()
        private set

    suspend fun loadSeeds(): List<FeedSeed> = try {
        seedProvider.seeds()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyList()
    }

    /** Starts a session: tier plan from [seeds], taste prior with the cached seed genres. */
    suspend fun start(seeds: List<FeedSeed>, profile: FeedProfile) {
        this.seeds = seeds
        tierPlan = tierResolver.resolve(hasLocalHistory = seeds.isNotEmpty())
        prior = tastePrior.build(seeds.map { it.toPriorSeed(profile.seedGenres) })
        reasonTitles = seeds.map { seed ->
            FeedReasonTitle(
                ids = feedAliasesOf(seed.meta.id, seed.meta.imdbId),
                name = seed.meta.name,
                genres = seed.normalizedGenres(profile.seedGenres)
            )
        }
        candidates = emptyList()
        pageIndex = 0
        dry = false
    }

    /** The next page's inputs; read under the queue lock, then passed to [fetchPage]. */
    fun nextPageRequest(profile: FeedProfile, watch: FeedWatchSnapshot, queuedIds: Set<String>): FeedMixRequest =
        FeedMixRequest(
            pageIndex = pageIndex,
            seeds = seeds,
            preferredGenres = tastePrior.effectiveWeights(prior, profile)
                .filterValues { it > 0.0 }
                .entries.sortedByDescending { it.value }
                .map { it.key },
            queuedIds = queuedIds + aliasesOf(candidates),
            hiddenIds = profile.hiddenIds,
            watchStates = watch.states,
            watchedMode = watch.mode
        )

    /**
     * One page: mix, rank, alias-resolve the top [ALIAS_RESOLVE_TOP], then dedupe and drop hidden,
     * queued and watched titles again, since the wider aliases can reveal more matches.
     */
    suspend fun fetchPage(request: FeedMixRequest, profile: FeedProfile): List<FeedCandidate> {
        val plan = tierPlan ?: return emptyList()
        val mixed = mixer.mix(plan, request)
        val effective = tastePrior.effectiveWeights(prior, profile)
        val ranked = scorer.rank(mixed, FeedRankContext(profile, effective, request.watchStates)).map { it.candidate }
        val widened = resolveAliases(ranked.take(ALIAS_RESOLVE_TOP)) + ranked.drop(ALIAS_RESOLVE_TOP)
        val allowed = widened.dedupeByAlias().withoutAliases(request.queuedIds + request.hiddenIds)
        return FeedWatchedFilter.apply(allowed, request.watchStates, request.watchedMode)
    }

    /** Adds a fetched page to the pool; a page with nothing new marks the pool [dry]. */
    fun merge(page: List<FeedCandidate>) {
        val known = aliasesOf(candidates)
        val fresh = page.filterNot { it.sharesAliasWith(known) }
        if (fresh.isEmpty()) dry = true
        candidates = (candidates + fresh).dedupeByAlias()
        pageIndex++
    }

    /**
     * The plan after the [pinned] head: the whole pool minus [excludedIds], hidden and watched
     * titles, re-ranked for [profile], then assembled after [played] and [pinned] with [block].
     */
    fun plan(
        profile: FeedProfile,
        watch: FeedWatchSnapshot,
        played: List<FeedCandidate>,
        pinned: List<FeedCandidate>,
        block: FeedGenreBlock?,
        excludedIds: Set<String>
    ): List<FeedScoredCandidate> {
        val available = FeedWatchedFilter.apply(
            candidates.withoutAliases(excludedIds + profile.hiddenIds),
            watch.states,
            watch.mode
        )
        val effective = tastePrior.effectiveWeights(prior, profile)
        val ranked = scorer.rank(available, FeedRankContext(profile, effective, watch.states))
        val context = FeedAssemblyContext(effective, profile.eventCount, profile.hiddenIds, block = block)
        val pinnedScored = pinned.map { FeedScoredCandidate(it, PINNED_SCORE) }
        return planner.rebuild(ranked, played, pinnedScored, context).drop(pinned.size)
    }

    fun nextBlock(current: FeedGenreBlock?, notInterestedGenre: String?): FeedGenreBlock? =
        planner.nextBlock(current, notInterestedGenre)

    private suspend fun resolveAliases(top: List<FeedCandidate>): List<FeedCandidate> = try {
        aliasResolver.resolve(top)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        top
    }

    private fun aliasesOf(list: List<FeedCandidate>): Set<String> = list.flatMapTo(HashSet()) { it.ids }

    private companion object {
        const val ALIAS_RESOLVE_TOP = 40
        const val PINNED_SCORE = 0.0
    }
}
