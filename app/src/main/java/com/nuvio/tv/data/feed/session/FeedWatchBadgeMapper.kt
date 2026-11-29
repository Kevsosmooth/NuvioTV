package com.nuvio.tv.data.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.feedAliasesOf
import com.nuvio.tv.domain.feed.session.FeedWatchBadge
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.domain.model.isSeriesLikeType

/**
 * The watched badge of a feed item, from the same [FeedWatchSnapshot] the queue filter uses.
 * Movies: finished, or the fraction watched while in progress. Shows: the latest progress row
 * decides; a finished episode points at the next one ("S1 E6 next"), an unfinished one is shown as
 * started ("S1 E5 started"); a finished last episode makes the show finished.
 */
object FeedWatchBadgeMapper {
    fun badgeFor(candidate: FeedCandidate, meta: Meta, watch: FeedWatchSnapshot): FeedWatchBadge {
        val aliases = candidate.ids + feedAliasesOf(meta.id, meta.imdbId)
        val rows = watch.progress.filter { row -> feedAliasesOf(row.contentId).any(aliases::contains) }
        val finished = feedAliasesOf(*watch.finishedIds.toTypedArray()).any(aliases::contains)
        return if (isSeriesLikeType(meta.apiType)) {
            seriesBadge(rows, meta, finished)
        } else {
            movieBadge(rows, finished)
        }
    }

    private fun movieBadge(rows: List<WatchProgress>, finished: Boolean): FeedWatchBadge {
        if (finished || rows.any { it.isCompleted() }) return FeedWatchBadge.Finished
        val latest = rows.filter { it.isInProgress() }.maxByOrNull { it.lastWatched }
            ?: return FeedWatchBadge.None
        return FeedWatchBadge.MovieProgress(latest.progressPercentage)
    }

    private fun seriesBadge(rows: List<WatchProgress>, meta: Meta, finished: Boolean): FeedWatchBadge {
        val latest = rows.filter { it.season != null && it.episode != null }.maxByOrNull { it.lastWatched }
            ?: return if (finished) FeedWatchBadge.Finished else FeedWatchBadge.None
        val season = latest.season ?: return FeedWatchBadge.None
        val episode = latest.episode ?: return FeedWatchBadge.None
        if (!latest.isCompleted()) return FeedWatchBadge.SeriesEpisode(season, episode, isNext = false)
        val next = nextEpisode(meta, season, episode)
        return when {
            next != null -> FeedWatchBadge.SeriesEpisode(next.first, next.second, isNext = true)
            meta.videos.isEmpty() -> FeedWatchBadge.SeriesEpisode(season, episode + 1, isNext = true)
            else -> FeedWatchBadge.Finished
        }
    }

    private fun nextEpisode(meta: Meta, season: Int, episode: Int): Pair<Int, Int>? = meta.watchableEpisodes()
        .mapNotNull { video -> video.season?.let { s -> video.episode?.let { e -> s to e } } }
        .distinct()
        .sortedWith(compareBy({ it.first }, { it.second }))
        .firstOrNull { (s, e) -> s > season || (s == season && e > episode) }
}
