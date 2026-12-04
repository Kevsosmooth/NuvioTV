package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.local.TrailerSettingsDataStore
import com.nuvio.tv.domain.feed.rank.FeedWatchState
import com.nuvio.tv.domain.feed.source.FeedWatchedFilter
import com.nuvio.tv.domain.feed.source.FeedWatchedMode
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.domain.repository.WatchProgressRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import javax.inject.Inject

/**
 * What the viewer has watched plus the "Titles I've watched" mode. The queue filter and the
 * watched badge both read this one snapshot, so they always agree.
 */
data class FeedWatchSnapshot(
    val progress: List<WatchProgress> = emptyList(),
    val finishedIds: Set<String> = emptySet(),
    val mode: FeedWatchedMode = FeedWatchedMode.DEFAULT,
    val history: FeedWatchHistory = FeedWatchHistory()
) {
    /** Lowercase alias -> watch state, from FeedWatchedFilter.watchStates. */
    val states: Map<String, FeedWatchState> by lazy {
        FeedWatchedFilter.watchStates(progress, finishedIds, history.items, history.siblings)
    }
}

/** The tracker's watch history and the id siblings (IMDb <-> TMDB) of the titles in it. */
data class FeedWatchHistory(
    val items: List<WatchedItem> = emptyList(),
    val siblings: Map<String, Set<String>> = emptyMap()
)

/** Live [FeedWatchSnapshot]s from watch progress, finished ids, watch history and the trailer settings. */
class FeedWatchSnapshots @Inject constructor(
    private val watchProgressRepository: WatchProgressRepository,
    private val trailerSettingsDataStore: TrailerSettingsDataStore
) {
    fun observe(): Flow<FeedWatchSnapshot> = combine(
        watchProgressRepository.allProgress,
        watchProgressRepository.observeWatchedMovieIds(),
        trailerSettingsDataStore.settings.map { it.feedWatchedMode }.distinctUntilChanged(),
        history()
    ) { progress, finishedIds, mode, history -> FeedWatchSnapshot(progress, finishedIds, mode, history) }
        .distinctUntilChanged()

    /** Starts empty so a slow history load never holds back the first snapshot. */
    private fun history(): Flow<FeedWatchHistory> = watchProgressRepository.watchedItems
        .map { items -> FeedWatchHistory(items, siblings()) }
        .onStart { emit(FeedWatchHistory()) }
        .distinctUntilChanged()

    private suspend fun siblings(): Map<String, Set<String>> = try {
        watchProgressRepository.getShowIdSiblings()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        emptyMap()
    }
}
