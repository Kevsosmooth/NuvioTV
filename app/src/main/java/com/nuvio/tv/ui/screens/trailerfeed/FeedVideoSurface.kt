package com.nuvio.tv.ui.screens.trailerfeed

import android.view.LayoutInflater
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

private const val BACKDROP_FADE_MS = 120

/**
 * Full-bleed media layer: the feed [player] cropped to fill, with the title's [backdropUrl]
 * covering it until [firstFrameShown]. Captions are drawn by [FeedCaptionsBox], so the view's
 * own subtitle layer stays hidden.
 */
@Composable
fun FeedVideoSurface(
    player: Player?,
    backdropUrl: String?,
    firstFrameShown: Boolean,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize().background(NuvioTheme.colors.Background)) {
        if (player != null) {
            FeedPlayerView(player = player, modifier = Modifier.fillMaxSize())
        }
        AnimatedVisibility(
            visible = !firstFrameShown && backdropUrl != null,
            enter = fadeIn(tween(BACKDROP_FADE_MS)),
            exit = fadeOut(tween(BACKDROP_FADE_MS)),
            modifier = Modifier.fillMaxSize()
        ) {
            AsyncImage(
                model = backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FeedPlayerView(player: Player, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            (LayoutInflater.from(context).inflate(R.layout.trailer_player_view, null) as PlayerView).apply {
                isFocusable = false
                isFocusableInTouchMode = false
                keepScreenOn = true
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                subtitleView?.visibility = View.GONE
                this.player = player
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
        },
        onRelease = { view ->
            view.player = null
            view.keepScreenOn = false
        },
        modifier = modifier
    )
}
