package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.feed.FeedCandidateMixer
import com.nuvio.tv.data.feed.FeedMixRequest
import com.nuvio.tv.data.feed.FeedTierPlan
import com.nuvio.tv.data.feed.FeedTierResolver
import com.nuvio.tv.domain.feed.rank.FeedAssemblyContext
import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedGenreBlock
import com.nuvio.tv.domain.feed.rank.FeedPlanStages
import com.nuvio.tv.domain.feed.rank.FeedProfile
import com.nuvio.tv.domain.feed.rank.FeedQueuePlanner
import com.nuvio.tv.domain.feed.rank.FeedRankContext
import com.nuvio.tv.domain.feed.rank.FeedReasonTitle
import com.nuvio.tv.domain.feed.rank.FeedScoredCandidate
import com.nuvio.tv.domain.feed.rank.FeedScorer
import com.nuvio.tv.domain.feed.rank.FeedSessionSignals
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
 * assemble with the pinned head). [fetchPage] and [fetchOffer] do the network work and change
 * nothing; the session adds their results with [merge] and [offer] under its queue lock, which also
 * guards every other call.
 */
class FeedSessionPool internal constructor(
    private val seedProvider: FeedSeedProvider,
    private val tierResolver: FeedTierResolver,
    private val mixer: FeedCandidateMixer,
    private val aliasResolver: FeedAliasResolver,
    clock: FeedSessionClock,
    private val stages: FeedPlanStages
) {
    @Inject
    constructor(
        seedProvider: FeedSeedProvider,
        tierResolver: FeedTierResolver,
        mixer: FeedCandidateMixer,
        aliasResolver: FeedAliasResolver,
        clock: FeedSessionClock
    ) : this(seedProvider, tierResolver, mixer, aliasResolver, clock, FeedPlanStages(FeedWeights.DEFAULT, clock.now))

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

    /** True when the last [plan] found too few unseen titles; the session may page to catch up. */
    var freshShort: Boolean = false
        private set

    /** Catch-up pages one session may fetch while [freshShort]. */
    val maxCatchUpPages: Int
        get() = weights.seen.maxCatchUpPages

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
        freshShort = false
    }

    /** The next page's inputs; read under the queue lock, then passed to [fetchPage]. */
    fun nextPageRequest(profile: FeedProfile, watch: FeedWatchSnapshot, queuedIds: Set<String>): FeedMixRequest =
        offerRequest(profile, watch, queuedIds).copy(queuedIds = queuedIds + aliasesOf(candidates))

    /**
     * The inputs to screen follow-up titles with ([fetchOffer]): like [nextPageRequest] but pool
     * titles pass, so [offer] can tag them as follow-ups.
     */
    fun offerRequest(profile: FeedProfile, watch: FeedWatchSnapshot, queuedIds: Set<String>): FeedMixRequest =
        FeedMixRequest(
            pageIndex = pageIndex,
            seeds = seeds,
            preferredGenres = tastePrior.effectiveWeights(prior, profile)
                .filterValues { it > 0.0 }
                .entries.sortedByDescending { it.value }
                .map { it.key },
            queuedIds = queuedIds,
            hiddenIds = profile.hiddenIds,
            watchStates = watch.states,
            watchedMode = watch.mode
        )

    /**
     * One page: mix and rank, then alias-resolve, dedupe and re-filter it ([screened]).
     */
    suspend fun fetchPage(request: FeedMixRequest, profile: FeedProfile): List<FeedCandidate> {
        val plan = tierPlan ?: return emptyList()
        val mixed = mixer.mix(plan, request)
        val effective = tastePrior.effectiveWeights(prior, profile)
        val ranked = scorer.rank(mixed, FeedRankContext(profile, effective, request.watchStates)).map { it.candidate }
        return screened(ranked, request)
    }

    /** Titles found outside paging (follow-ups), screened like a page: [request] ([offerRequest]) says what is queued, hidden and watched. */
    suspend fun fetchOffer(extra: List<FeedCandidate>, request: FeedMixRequest): List<FeedCandidate> =
        screened(extra, request)

    /** Adds a fetched page to the pool; a page with nothing new marks the pool [dry]. */
    fun merge(page: List<FeedCandidate>) {
        val known = aliasesOf(candidates)
        val fresh = page.filterNot { it.sharesAliasWith(known) }
        if (fresh.isEmpty()) dry = true
        candidates = (candidates + fresh).dedupeByAlias()
        pageIndex++
    }

    /**
     * Adds fetched offers ([fetchOffer]); unlike [merge] it is no page, so it never marks the pool
     * [dry]. A title already in the pool stays as it is but takes the offer's follow-up anchor, the
     * latest one winning, so it says "More like" that trailer.
     */
    fun offer(titles: List<FeedCandidate>) {
        val known = aliasesOf(candidates)
        val (pooled, fresh) = titles.partition { it.sharesAliasWith(known) }
        val tagged = candidates.map { title ->
            val anchor = pooled.firstOrNull { it.sharesAliasWith(title.ids) }?.followUpOf
            if (anchor == null) title else title.copy(followUpOf = anchor)
        }
        candidates = (tagged + fresh).dedupeByAlias()
    }

    /** Every title in the pool, in the order it was added. */
    fun candidates(): List<FeedCandidate> = candidates

    /**
     * The plan after the [pinned] head: the whole pool minus [excludedIds], hidden and watched
     * titles, re-ranked for [profile], passed through the plan stages with [signals], then assembled
     * after [played] and [pinned] with [block] and the follow-up boost.
     */
    fun plan(
        profile: FeedProfile,
        watch: FeedWatchSnapshot,
        played: List<FeedCandidate>,
        pinned: List<FeedCandidate>,
        block: FeedGenreBlock?,
        excludedIds: Set<String>,
        signals: FeedSessionSignals
    ): List<FeedScoredCandidate> {
        val available = FeedWatchedFilter.apply(
            candidates.withoutAliases(excludedIds + profile.hiddenIds),
            watch.states,
            watch.mode
        )
        val effective = tastePrior.effectiveWeights(prior, profile)
        val ranked = scorer.rank(available, FeedRankContext(profile, effective, watch.states))
        val staged = stages.apply(ranked, profile, signals, wanted = weights.assembly.pageSize)
        freshShort = staged.freshShort
        val context = FeedAssemblyContext(
            effective,
            profile.eventCount,
            profile.hiddenIds,
            block = block,
            followUp = signals.followUp
        )
        val pinnedScored = pinned.map { FeedScoredCandidate(it, PINNED_SCORE) }
        return planner.rebuild(staged.ranked, played, pinnedScored, context).drop(pinned.size)
    }

    fun nextBlock(current: FeedGenreBlock?, notInterestedGenre: String?): FeedGenreBlock? =
        planner.nextBlock(current, notInterestedGenre)

    /**
     * Alias-resolves the top [ALIAS_RESOLVE_TOP] of [ranked], then dedupes and drops hidden, queued
     * and watched titles again, since the wider aliases can reveal more matches.
     */
    private suspend fun screened(ranked: List<FeedCandidate>, request: FeedMixRequest): List<FeedCandidate> {
        val widened = resolveAliases(ranked.take(ALIAS_RESOLVE_TOP)) + ranked.drop(ALIAS_RESOLVE_TOP)
        val allowed = widened.dedupeByAlias().withoutAliases(request.queuedIds + request.hiddenIds)
        return FeedWatchedFilter.apply(allowed, request.watchStates, request.watchedMode)
    }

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
