package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.detail.formatPlaybackTime
import com.nuvio.tv.ui.theme.NuvioTheme

private val ThinHeight = 2.dp
private val ThickHeight = 6.dp
private const val HEIGHT_ANIM_MS = 150
private const val FILL_ANIM_MS = 100

/**
 * The one progress bar on the bottom edge: a 2 dp line that thickens in place to 6 dp when
 * [FeedProgressUi.expanded], with the skip amount and the time shown above it.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FeedProgressBar(progress: FeedProgressUi, modifier: Modifier = Modifier) {
    val height by animateDpAsState(
        targetValue = if (progress.expanded) ThickHeight else ThinHeight,
        animationSpec = tween(HEIGHT_ANIM_MS),
        label = "feedProgressHeight"
    )
    val fraction by animateFloatAsState(
        targetValue = FeedInfoFormatter.progressFraction(progress.positionMs, progress.durationMs),
        animationSpec = tween(FILL_ANIM_MS),
        label = "feedProgressFill"
    )
    val trackAlpha = if (progress.expanded) 0.3f else 0.18f
    Column(modifier = modifier.fillMaxWidth()) {
        AnimatedVisibility(visible = progress.expanded, enter = fadeIn(), exit = fadeOut()) {
            FeedProgressLabels(progress)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .background(NuvioTheme.colors.TextPrimary.copy(alpha = trackAlpha))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(NuvioTheme.colors.Secondary)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FeedProgressLabels(progress: FeedProgressUi) {
    val skip = FeedInfoFormatter.skipLabel(progress.skipSeconds)
    val skipText = when {
        skip == null -> null
        skip.forward -> stringResource(R.string.trailer_feed_skip_forward, skip.seconds)
        else -> stringResource(R.string.trailer_feed_skip_back, skip.seconds)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = NuvioTheme.spacing.xxl, vertical = NuvioTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = skipText.orEmpty(),
            style = MaterialTheme.typography.titleSmall,
            color = NuvioTheme.colors.TextPrimary
        )
        Text(
            text = "${formatPlaybackTime(progress.positionMs)} / ${formatPlaybackTime(progress.durationMs)}",
            style = MaterialTheme.typography.bodyMedium,
            color = NuvioTheme.colors.TextPrimary.copy(alpha = 0.9f)
        )
    }
}
