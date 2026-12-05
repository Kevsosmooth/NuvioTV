package com.nuvio.tv.data.feed

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedSourceKind
import com.nuvio.tv.domain.feed.rank.FeedWatchState
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.feed.rank.sharesAliasWith
import com.nuvio.tv.domain.feed.rank.watchStateIn
import com.nuvio.tv.domain.feed.source.FeedCandidateMapper
import com.nuvio.tv.domain.feed.source.FeedCandidateSource
import com.nuvio.tv.domain.feed.source.FeedSourceRequest
import com.nuvio.tv.domain.feed.source.FeedWatchedFilter
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** My List titles the viewer has not started or finished, newest listed first. */
@Singleton
class LibraryFeedSource @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val watchProgressRepository: WatchProgressRepository
) : FeedCandidateSource {
    override val kind: FeedSourceKind = FeedSourceKind.MY_LIST

    override suspend fun isAvailable(): Boolean = true

    override suspend fun load(request: FeedSourceRequest): List<FeedCandidate> {
        if (request.limit <= 0) return emptyList()
        val entries = libraryRepository.libraryItems.first().sortedByDescending { it.listedAt }
        if (entries.isEmpty()) return emptyList()
        val states = FeedWatchedFilter.watchStates(
            allProgress = watchProgressRepository.allProgress.first(),
            finishedIds = watchProgressRepository.observeWatchedMovieIds().first(),
            watchedItems = watchProgressRepository.watchedItems.first()
        )
        return entries
            .mapIndexed { index, entry -> entry.toCandidate(index, entries.size) }
            .filter { it.watchStateIn(states) == FeedWatchState.NONE }
            .filterNot { it.sharesAliasWith(request.excludeIds) }
            .take(request.limit)
    }

    private fun LibraryEntry.toCandidate(rank: Int, size: Int): FeedCandidate {
        val candidate = FeedCandidateMapper.fromMetaPreview(
            item = toMetaPreview(),
            source = FeedSourceKind.MY_LIST,
            sourceRank = rank,
            sourceSize = size
        )
        return candidate.copy(ids = candidate.ids + feedAliasesOf(imdbId, tmdbId?.let { "tmdb:$it" }))
    }
}
