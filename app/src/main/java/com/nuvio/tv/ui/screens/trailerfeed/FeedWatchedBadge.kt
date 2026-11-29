package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.feed.session.FeedWatchBadge
import com.nuvio.tv.ui.theme.NuvioTheme

private val CheckSize = 16.dp
private val CheckIconSize = 12.dp
private val BarWidth = 28.dp
private val BarHeight = 4.dp

/** Watched state in the info row: a check (WatchedMarker look) or a small progress bar, plus text. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FeedWatchedBadge(badge: FeedWatchBadge, modifier: Modifier = Modifier) {
    val text = when (badge) {
        FeedWatchBadge.None -> return
        FeedWatchBadge.Finished -> stringResource(R.string.trailer_feed_badge_watched)
        is FeedWatchBadge.MovieProgress -> stringResource(
            R.string.trailer_feed_badge_percent_watched,
            FeedInfoFormatter.percentWatched(badge.fraction)
        )
        is FeedWatchBadge.SeriesEpisode -> stringResource(
            if (badge.isNext) R.string.trailer_feed_badge_episode_next else R.string.trailer_feed_badge_episode_started,
            badge.season,
            badge.episode
        )
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
    ) {
        when (badge) {
            FeedWatchBadge.Finished -> WatchedCheck()
            is FeedWatchBadge.SeriesEpisode -> if (badge.isNext) WatchedCheck()
            is FeedWatchBadge.MovieProgress -> WatchedBar(badge.fraction)
            FeedWatchBadge.None -> Unit
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun WatchedCheck() {
    Box(
        modifier = Modifier
            .size(CheckSize)
            .background(NuvioTheme.colors.Secondary, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Check,
            contentDescription = null,
            tint = NuvioTheme.colors.OnSecondary,
            modifier = Modifier.size(CheckIconSize)
        )
    }
}

@Composable
private fun WatchedBar(fraction: Float) {
    val shape = RoundedCornerShape(NuvioTheme.spacing.xxs)
    Box(
        modifier = Modifier
            .size(width = BarWidth, height = BarHeight)
            .clip(shape)
            .background(NuvioTheme.colors.TextPrimary.copy(alpha = 0.3f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(NuvioTheme.colors.Secondary)
        )
    }
}
