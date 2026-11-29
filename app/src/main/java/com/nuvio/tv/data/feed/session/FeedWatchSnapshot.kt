package com.nuvio.tv.data.feed.session

import com.nuvio.tv.data.local.TrailerSettingsDataStore
import com.nuvio.tv.domain.feed.rank.FeedWatchState
import com.nuvio.tv.domain.feed.source.FeedWatchedFilter
import com.nuvio.tv.domain.feed.source.FeedWatchedMode
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.repository.WatchProgressRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * What the viewer has watched plus the "Titles I've watched" mode. The queue filter and the
 * watched badge both read this one snapshot, so they always agree.
 */
data class FeedWatchSnapshot(
    val progress: List<WatchProgress> = emptyList(),
    val finishedIds: Set<String> = emptySet(),
    val mode: FeedWatchedMode = FeedWatchedMode.DEFAULT
) {
    /** Lowercase alias -> watch state, from FeedWatchedFilter.watchStates. */
    val states: Map<String, FeedWatchState> by lazy { FeedWatchedFilter.watchStates(progress, finishedIds) }
}

/** Live [FeedWatchSnapshot]s from watch progress, finished ids and the trailer settings. */
class FeedWatchSnapshots @Inject constructor(
    private val watchProgressRepository: WatchProgressRepository,
    private val trailerSettingsDataStore: TrailerSettingsDataStore
) {
    fun observe(): Flow<FeedWatchSnapshot> = combine(
        watchProgressRepository.allProgress,
        watchProgressRepository.observeWatchedMovieIds(),
        trailerSettingsDataStore.settings.map { it.feedWatchedMode }.distinctUntilChanged()
    ) { progress, finishedIds, mode -> FeedWatchSnapshot(progress, finishedIds, mode) }
        .distinctUntilChanged()
}
