package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.ui.theme.NuvioTheme

internal val InfoPanelWidth = 430.dp
internal const val INFO_FADE_MS = 500
private val InfoPanelBottom = 64.dp
private const val SLIDE_MS = 320
private const val BACKDROP_FADE_MS = 120

/** The outgoing trailer's last frame, grabbed the moment the current title changes. */
private class FrozenFrame {
    var shownKey: String? = null
    var key: String? = null
    var bitmap: ImageBitmap? = null
}

/**
 * The sliding part of the feed: one slot per title with its backdrop (or the frozen last frame
 * when it is leaving) and its info panel. Down slides the next title up from the bottom, Up slides
 * the previous one down. The live video sits under the stage; the current slot's backdrop fades
 * once [TrailerFeedUiState.firstFrameShown].
 */
@Composable
fun FeedItemStage(
    state: TrailerFeedUiState,
    grabber: FeedFrameGrabber,
    onIntent: (TrailerFeedIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val frozen = remember { FrozenFrame() }
    val currentKey = state.item?.key
    if (currentKey != frozen.shownKey) {
        frozen.key = frozen.shownKey
        frozen.bitmap = frozen.shownKey?.let { grabber.grab() }
        frozen.shownKey = currentKey
    }
    AnimatedContent(
        targetState = state.item,
        contentKey = { it?.key },
        transitionSpec = { feedSlide(forward = state.movedForward) },
        label = "feedItemStage",
        modifier = modifier.fillMaxSize()
    ) { item ->
        if (item == null) return@AnimatedContent
        val isCurrent = item.key == currentKey
        val frame = frozen.bitmap.takeIf { !isCurrent && frozen.key == item.key }
        val settled = transition.currentState == EnterExitState.Visible &&
            transition.targetState == EnterExitState.Visible
        Box(modifier = Modifier.fillMaxSize()) {
            FeedSlotCover(
                backdropUrl = item.meta.backdropUrl,
                frame = frame,
                visible = !(isCurrent && state.firstFrameShown && settled)
            )
            FeedSlotInfo(item = item, state = state, onIntent = onIntent)
        }
    }
}

private fun AnimatedContentTransitionScope<FeedItem?>.feedSlide(forward: Boolean): ContentTransform {
    if (initialState == null) return fadeIn(tween(BACKDROP_FADE_MS)) togetherWith fadeOut(tween(BACKDROP_FADE_MS))
    val spec = tween<IntOffset>(SLIDE_MS, easing = FastOutSlowInEasing)
    val sign = if (forward) 1 else -1
    return (slideInVertically(spec) { height -> sign * height } togetherWith
        slideOutVertically(spec) { height -> -sign * height }).using(null)
}

/**
 * Covers the slot until its video shows and its slide has settled: the frozen frame when leaving,
 * else the backdrop. Appears at once (no fade-in) so a leaving slot never blends with the new video.
 */
@Composable
private fun FeedSlotCover(backdropUrl: String?, frame: ImageBitmap?, visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = EnterTransition.None,
        exit = fadeOut(tween(BACKDROP_FADE_MS)),
        modifier = Modifier.fillMaxSize()
    ) {
        val cover = Modifier.fillMaxSize().background(NuvioTheme.colors.Background)
        when {
            frame != null -> Image(bitmap = frame, contentDescription = null, contentScale = ContentScale.Crop, modifier = cover)
            backdropUrl != null -> AsyncImage(model = backdropUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = cover)
            else -> Box(modifier = cover)
        }
    }
}

@Composable
private fun BoxScope.FeedSlotInfo(
    item: FeedItem,
    state: TrailerFeedUiState,
    onIntent: (TrailerFeedIntent) -> Unit
) {
    // The cast panel opens over the row, so the row stays composed and focus can return to Cast.
    val showActions = state.mode != FeedMode.WATCH
    AnimatedVisibility(
        visible = state.infoVisible || showActions,
        enter = fadeIn(tween(INFO_FADE_MS)),
        exit = fadeOut(tween(INFO_FADE_MS)),
        modifier = Modifier
            .align(Alignment.BottomStart)
            .padding(start = NuvioTheme.spacing.xxxl, bottom = InfoPanelBottom)
            .width(InfoPanelWidth)
    ) {
        FeedInfoPanel(
            item = item,
            showActions = showActions,
            inMyList = state.inMyList,
            castOpen = state.mode == FeedMode.CAST,
            onIntent = onIntent
        )
    }
}
