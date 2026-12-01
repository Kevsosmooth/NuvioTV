package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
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
import com.nuvio.tv.ui.navigation.RootRailVisibility
import com.nuvio.tv.ui.theme.NuvioComponents
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

private val CaptionsBottom = 44.dp
private val CaptionsGap = 22.dp
private val UpNextTop = 56.dp
private val PlayIconCircle = 72.dp
private val PlayIconGlyph = 30.dp
private const val PLAY_ICON_ALPHA = 0.6f
private const val RAIL_SLIDE_MS = 300
private const val LOADING_SPINNER_DELAY_MS = 1_000L

/**
 * The Trailer Feed screen, stateless: draws [state] over the feed [player] and reports every
 * button press and toast completion through [onIntent]. Remote keys are mapped by the route.
 * While the side menu shows, the whole feed (video included) sits beside it; once the info first
 * hides, the menu hides with it and the feed grows to full screen.
 */
@Composable
fun TrailerFeedContent(
    state: TrailerFeedUiState,
    player: Player?,
    onIntent: (TrailerFeedIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    SideEffect { RootRailVisibility.hiddenByFeed = state.railHidden }
    DisposableEffect(Unit) { onDispose { RootRailVisibility.hiddenByFeed = false } }
    val railWidth = if (LocalRootContentInset.current > 0.dp) NuvioComponents.tokens.sidebar.legacyCollapsedWidth else 0.dp
    val start by animateDpAsState(
        targetValue = if (state.railHidden) 0.dp else railWidth,
        animationSpec = tween(RAIL_SLIDE_MS),
        label = "feedRailInset"
    )
    val grabber = remember { FeedFrameGrabber() }
    Box(modifier = modifier.fillMaxSize().background(NuvioTheme.colors.Background)) {
        Box(modifier = Modifier.fillMaxSize().padding(start = start).clipToBounds()) {
            if (player != null) FeedVideoSurface(player = player, grabber = grabber, modifier = Modifier.fillMaxSize())
            when {
                state.item != null -> {
                    FeedItemStage(state = state, grabber = grabber, onIntent = onIntent)
                    FeedChrome(state = state)
                    FeedCastOverlay(state = state)
                }
                state.phase == FeedPhase.EMPTY -> FeedEmptyMessage()
                else -> FeedLoadingSpinner()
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

/** The chrome that stays put while titles slide: up-next chip, captions, play icon, progress bar. */
@Composable
private fun BoxScope.FeedChrome(state: TrailerFeedUiState) {
    val infoShown = state.infoVisible || state.mode != FeedMode.WATCH
    val edge = NuvioTheme.spacing.xxxl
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

/** The cast panel over the still-playing trailer while in cast mode; no fade, so focus never lingers in a closing panel. */
@Composable
private fun BoxScope.FeedCastOverlay(state: TrailerFeedUiState) {
    val meta = state.item?.meta ?: return
    val cast = remember(meta) { feedCastOf(meta) }
    if (state.mode != FeedMode.CAST || !cast.hasPeople) return
    val edge = NuvioTheme.spacing.xxxl
    FeedCastPanel(
        cast = cast,
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = edge, end = edge, bottom = edge)
            .fillMaxWidth()
    )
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
private fun BoxScope.FeedEmptyMessage() {
    Text(
        text = stringResource(R.string.trailer_feed_empty),
        style = MaterialTheme.typography.titleMedium,
        color = NuvioTheme.colors.TextSecondary,
        modifier = Modifier.align(Alignment.Center)
    )
}

/** A cold feed stays blank; only a slow start (over a second) shows a small spinner. */
@Composable
private fun BoxScope.FeedLoadingSpinner() {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(LOADING_SPINNER_DELAY_MS)
        show = true
    }
    if (show) LoadingIndicator(modifier = Modifier.align(Alignment.Center))
}
