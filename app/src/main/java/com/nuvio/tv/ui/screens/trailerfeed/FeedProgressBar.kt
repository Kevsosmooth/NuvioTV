package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.player.feed.FeedPlayerHolder
import com.nuvio.tv.ui.screens.detail.formatPlaybackTime
import com.nuvio.tv.ui.theme.NuvioTheme

private val ThinHeight = 2.dp
private val ThickHeight = 6.dp
private const val HEIGHT_ANIM_MS = 150
private const val FILL_ANIM_MS = FeedPlayerHolder.PROGRESS_INTERVAL_MS.toInt()

/**
 * The one progress bar on the bottom edge: a 2 dp line that thickens in place to 6 dp when
 * [FeedProgressUi.expanded], with the skip amount and the time shown above it. The fill glides
 * linearly across each progress sample interval (no stall between samples), snaps on a backward
 * jump (new title, seek back), and is drawn in the draw phase so it never relayouts per frame.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FeedProgressBar(progress: FeedProgressUi, modifier: Modifier = Modifier) {
    val height by animateDpAsState(
        targetValue = if (progress.expanded) ThickHeight else ThinHeight,
        animationSpec = tween(HEIGHT_ANIM_MS),
        label = "feedProgressHeight"
    )
    val target = FeedInfoFormatter.progressFraction(progress.positionMs, progress.durationMs)
    val fill = remember { Animatable(target) }
    LaunchedEffect(target) {
        if (target < fill.value) fill.snapTo(target)
        else fill.animateTo(target, tween(FILL_ANIM_MS, easing = LinearEasing))
    }
    val trackColor = NuvioTheme.colors.TextPrimary.copy(alpha = if (progress.expanded) 0.3f else 0.18f)
    val fillColor = NuvioTheme.colors.Secondary
    Column(modifier = modifier.fillMaxWidth()) {
        AnimatedVisibility(visible = progress.expanded, enter = fadeIn(), exit = fadeOut()) {
            FeedProgressLabels(progress)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .drawBehind {
                    drawRect(trackColor)
                    drawRect(fillColor, size = Size(size.width * fill.value, size.height))
                }
        )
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
