package com.nuvio.tv.domain.feed.session

import com.nuvio.tv.domain.feed.rank.FeedCandidate
import com.nuvio.tv.domain.feed.rank.FeedReason
import com.nuvio.tv.domain.model.Meta

/** A resolved trailer: [videoUrl] plays on its own, [audioUrl] is the separate audio track when the source splits them. */
data class FeedTrailer(
    val videoUrl: String,
    val audioUrl: String?,
    val youtubeKey: String?
)

/** The watched marker shown with a feed title. */
sealed interface FeedWatchBadge {
    data object None : FeedWatchBadge

    data object Finished : FeedWatchBadge

    data class MovieProgress(val fraction: Float) : FeedWatchBadge

    data class SeriesEpisode(val season: Int, val episode: Int, val isNext: Boolean) : FeedWatchBadge
}

/** One title in the feed queue, ready to show and play. [key] is the Meta id. */
data class FeedItem(
    val key: String,
    val candidate: FeedCandidate,
    val meta: Meta,
    val trailer: FeedTrailer,
    val reason: FeedReason,
    val badge: FeedWatchBadge
)
