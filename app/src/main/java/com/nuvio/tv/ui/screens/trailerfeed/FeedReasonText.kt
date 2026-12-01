package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.domain.feed.rank.FeedReason

/** The localised reason line for a feed title; never uses [FeedReason.englishText]. */
@Composable
fun feedReasonText(reason: FeedReason): String = when (reason) {
    is FeedReason.BecauseYouWatched ->
        stringResource(R.string.trailer_feed_reason_because_watched, reason.title)
    is FeedReason.MoreLike -> stringResource(R.string.trailer_feed_reason_more_like, reason.title)
    FeedReason.NewThisYear -> stringResource(R.string.trailer_feed_reason_new_this_year)
    FeedReason.PopularRightNow -> stringResource(R.string.trailer_feed_reason_popular)
}
