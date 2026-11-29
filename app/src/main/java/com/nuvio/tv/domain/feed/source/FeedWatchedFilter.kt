package com.nuvio.tv.domain.feed.source

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedWatchState
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.feed.rank.watchStateIn
import com.nuvio.tv.domain.model.WatchProgress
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
 * reads both the progress rows and the finished-id set.
 */
object FeedWatchedFilter {
    /**
     * Lowercase alias -> watch state. [allProgress] is WatchProgressRepository.allProgress: a movie
     * row past its completion threshold is finished, any other row with progress is started; a show
     * with any progress counts as started (episode rows never finish the show). [finishedIds] are
     * finished titles from WatchProgressRepository.observeWatchedMovieIds (all id variants).
     * Finished wins over started.
     */
    fun watchStates(allProgress: List<WatchProgress>, finishedIds: Set<String>): Map<String, FeedWatchState> {
        val states = mutableMapOf<String, FeedWatchState>()
        allProgress.forEach { progress ->
            val state = stateOf(progress) ?: return@forEach
            feedAliasesOf(progress.contentId).forEach { alias -> states.merge(alias, state, ::stronger) }
        }
        feedAliasesOf(*finishedIds.toTypedArray()).forEach { alias -> states[alias] = FeedWatchState.FINISHED }
        return states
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

    private fun stronger(first: FeedWatchState, second: FeedWatchState): FeedWatchState =
        if (first == FeedWatchState.FINISHED || second == FeedWatchState.FINISHED) {
            FeedWatchState.FINISHED
        } else {
            FeedWatchState.IN_PROGRESS
        }
}
