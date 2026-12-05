package com.nuvio.tv.domain.feed.source

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedWatchState
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.feed.rank.watchStateIn
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.domain.model.isSeriesLikeType

/** The "Titles I've watched" setting. */
enum class FeedWatchedMode {
    HIDE_STARTED_OR_FINISHED,
    HIDE_FINISHED,
    SHOW_ALL;

    companion object {
        val DEFAULT = HIDE_STARTED_OR_FINISHED
    }
}

/**
 * Watched handling for the feed. Post-play only knows finished titles
 * (ui/screens/player/PostPlayRecommendationState.kt:156); the feed also needs started ones, so it
 * reads the progress rows, the finished-id set and the tracker's watch history.
 */
object FeedWatchedFilter {
    /**
     * Lowercase alias -> watch state. [allProgress] is WatchProgressRepository.allProgress: a movie
     * row past its completion threshold is finished, any other row with progress is started; a show
     * with any progress counts as started (episode rows never finish the show). [finishedIds] are
     * finished titles from WatchProgressRepository.observeWatchedMovieIds (all id variants).
     * [watchedItems] is WatchProgressRepository.watchedItems, the watch history: a watched movie is
     * finished, a show with any watched episode is started (Simkl and Trakt playback rows only cover
     * paused titles, so a binged show is only in the history). [siblings] (getShowIdSiblings) maps
     * an id to the same title's other ids, so a title watched as `tt1` also matches a `tmdb:N`-only
     * candidate. Finished wins over started.
     */
    fun watchStates(
        allProgress: List<WatchProgress>,
        finishedIds: Set<String>,
        watchedItems: List<WatchedItem> = emptyList(),
        siblings: Map<String, Set<String>> = emptyMap()
    ): Map<String, FeedWatchState> {
        val states = mutableMapOf<String, FeedWatchState>()
        allProgress.forEach { progress ->
            val state = stateOf(progress) ?: return@forEach
            feedAliasesOf(progress.contentId).forEach { alias -> states.merge(alias, state, ::stronger) }
        }
        watchedItems.forEach { item ->
            feedAliasesOf(item.contentId).forEach { alias -> states.merge(alias, stateOf(item), ::stronger) }
        }
        feedAliasesOf(*finishedIds.toTypedArray()).forEach { alias -> states[alias] = FeedWatchState.FINISHED }
        return withSiblings(states, siblings)
    }

    /** Copies each state onto the title's sibling ids; a sibling's own stronger state is kept. */
    private fun withSiblings(
        states: Map<String, FeedWatchState>,
        siblings: Map<String, Set<String>>
    ): Map<String, FeedWatchState> {
        if (siblings.isEmpty()) return states
        val byAlias = mutableMapOf<String, Set<String>>()
        siblings.forEach { (id, others) ->
            val otherAliases = feedAliasesOf(*others.toTypedArray())
            feedAliasesOf(id).forEach { alias -> byAlias.merge(alias, otherAliases) { old, new -> old + new } }
        }
        val widened = states.toMutableMap()
        states.forEach { (alias, state) ->
            byAlias[alias].orEmpty().forEach { sibling -> widened.merge(sibling, state, ::stronger) }
        }
        return widened
    }

    fun apply(
        candidates: List<FeedCandidate>,
        states: Map<String, FeedWatchState>,
        mode: FeedWatchedMode
    ): List<FeedCandidate> = when (mode) {
        FeedWatchedMode.SHOW_ALL -> candidates
        FeedWatchedMode.HIDE_FINISHED -> candidates.filterNot { it.watchStateIn(states) == FeedWatchState.FINISHED }
        FeedWatchedMode.HIDE_STARTED_OR_FINISHED -> candidates.filter { it.watchStateIn(states) == FeedWatchState.NONE }
    }

    private fun stateOf(progress: WatchProgress): FeedWatchState? = when {
        isSeriesLikeType(progress.contentType) -> FeedWatchState.IN_PROGRESS
        progress.isCompleted() -> FeedWatchState.FINISHED
        progress.isInProgress() -> FeedWatchState.IN_PROGRESS
        else -> null
    }

    private fun stateOf(item: WatchedItem): FeedWatchState =
        if (item.episode != null || isSeriesLikeType(item.contentType)) {
            FeedWatchState.IN_PROGRESS
        } else {
            FeedWatchState.FINISHED
        }

    private fun stronger(first: FeedWatchState, second: FeedWatchState): FeedWatchState =
        if (first == FeedWatchState.FINISHED || second == FeedWatchState.FINISHED) {
            FeedWatchState.FINISHED
        } else {
            FeedWatchState.IN_PROGRESS
        }
}
