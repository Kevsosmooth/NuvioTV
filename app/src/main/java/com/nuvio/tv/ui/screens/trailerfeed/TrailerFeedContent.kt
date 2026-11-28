package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.LocalRootContentInset
import com.nuvio.tv.R
import com.nuvio.tv.domain.feed.session.FeedPhase
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme

private val InfoPanelWidth = 430.dp
private val InfoPanelBottom = 64.dp
private val CaptionsBottom = 44.dp
private val CaptionsGap = 22.dp
private val UpNextTop = 56.dp
private val PlayIconCircle = 72.dp
private val PlayIconGlyph = 30.dp
private const val INFO_FADE_MS = 500
private const val PLAY_ICON_ALPHA = 0.6f

/**
 * The Trailer Feed screen, stateless: draws [state] over the feed [player] and reports every
 * button press and toast completion through [onIntent]. Remote keys are mapped by the route.
 */
@Composable
fun TrailerFeedContent(
    state: TrailerFeedUiState,
    player: Player?,
    onIntent: (TrailerFeedIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize().background(NuvioTheme.colors.Background)) {
        FeedVideoSurface(
            player = player,
            backdropUrl = state.item?.meta?.backdropUrl,
            firstFrameShown = state.firstFrameShown
        )
        // Video stays full-bleed; the chrome starts after the collapsed side rail so it is never hidden under it.
        Box(modifier = Modifier.fillMaxSize().padding(start = LocalRootContentInset.current)) {
            when {
                state.item != null -> FeedChrome(state = state, onIntent = onIntent)
                state.phase == FeedPhase.EMPTY -> FeedMessage(text = stringResource(R.string.trailer_feed_empty), loading = false)
                else -> FeedMessage(text = stringResource(R.string.trailer_feed_loading), loading = true)
            }
            FeedToastHost(
                toast = state.toast,
                onShown = { onIntent(TrailerFeedIntent.ToastShown) },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = NuvioTheme.spacing.xl)
            )
        }
    }
}

@Composable
private fun BoxScope.FeedChrome(state: TrailerFeedUiState, onIntent: (TrailerFeedIntent) -> Unit) {
    val item = state.item ?: return
    val showActions = state.mode == FeedMode.BUTTONS
    val infoShown = state.infoVisible || showActions
    val edge = NuvioTheme.spacing.xxxl
    AnimatedVisibility(
        visible = infoShown,
        enter = fadeIn(tween(INFO_FADE_MS)),
        exit = fadeOut(tween(INFO_FADE_MS)),
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = edge, bottom = InfoPanelBottom)
            .width(InfoPanelWidth)
    ) {
        FeedInfoPanel(item = item, showActions = showActions, inMyList = state.inMyList, onIntent = onIntent)
    }
    val upNext = state.upNextName
    AnimatedVisibility(
        visible = upNext != null && infoShown,
        enter = fadeIn(tween(INFO_FADE_MS)),
        exit = fadeOut(tween(INFO_FADE_MS)),
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(top = UpNextTop, end = edge)
    ) {
        rememberLastNonNull(upNext)?.let { FeedUpNextChip(name = it) }
    }
    state.captionText?.takeIf { it.isNotBlank() }?.let { caption ->
        FeedCaptionsBox(
            text = caption,
            infoVisible = infoShown,
            besidePanelStart = edge + InfoPanelWidth + CaptionsGap,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = CaptionsBottom)
        )
    }
    FeedPlayIconBadge(icon = state.playIcon, modifier = Modifier.align(Alignment.Center))
    FeedProgressBar(progress = state.progress, modifier = Modifier.align(Alignment.BottomCenter))
}

private class LastValue<T : Any> {
    var value: T? = null
}

/** [value], or the last non-null one while it is null, so exit animations still have something to draw. */
@Composable
private fun <T : Any> rememberLastNonNull(value: T?): T? {
    val last = remember { LastValue<T>() }
    SideEffect { if (value != null) last.value = value }
    return value ?: last.value
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FeedPlayIconBadge(icon: FeedPlayIcon?, modifier: Modifier = Modifier) {
    val shownIcon = rememberLastNonNull(icon)
    AnimatedVisibility(
        visible = icon != null,
        enter = fadeIn() + scaleIn(initialScale = 0.85f),
        exit = fadeOut() + scaleOut(targetScale = 0.85f),
        modifier = modifier
    ) {
        val shown = shownIcon ?: return@AnimatedVisibility
        Box(
            modifier = Modifier
                .size(PlayIconCircle)
                .background(NuvioPrimitives.black.copy(alpha = PLAY_ICON_ALPHA), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (shown == FeedPlayIcon.PLAY) Icons.Default.PlayArrow else Icons.Default.Pause,
                contentDescription = stringResource(
                    if (shown == FeedPlayIcon.PLAY) R.string.trailer_feed_cd_play else R.string.trailer_feed_cd_pause
                ),
                tint = NuvioTheme.colors.TextPrimary,
                modifier = Modifier.size(PlayIconGlyph)
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BoxScope.FeedMessage(text: String, loading: Boolean) {
    Column(
        modifier = Modifier.align(Alignment.Center),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
    ) {
        if (loading) LoadingIndicator()
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = NuvioTheme.colors.TextSecondary
        )
    }
}
