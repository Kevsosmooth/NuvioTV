package com.nuvio.tv.ui.screens.trailerfeed

import android.view.LayoutInflater
import android.view.TextureView
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.nuvio.tv.R

private const val GRAB_SCALE_DOWN = 3

/** Holds the live [PlayerView] so the stage can freeze the outgoing trailer's last frame. */
class FeedFrameGrabber {
    internal var view: PlayerView? = null

    /** The frame on screen now at a third of the size, or null before the first frame. */
    fun grab(): ImageBitmap? {
        val texture = view?.videoSurfaceView as? TextureView ?: return null
        if (!texture.isAvailable) return null
        val width = texture.width / GRAB_SCALE_DOWN
        val height = texture.height / GRAB_SCALE_DOWN
        if (width <= 0 || height <= 0) return null
        return texture.getBitmap(width, height)?.asImageBitmap()
    }
}

/**
 * The feed [player] cropped to fill. Backdrops and frozen frames are drawn above it by the stage;
 * captions by [FeedCaptionsBox], so the view's own subtitle layer stays hidden.
 */
@OptIn(UnstableApi::class)
@Composable
fun FeedVideoSurface(player: Player, grabber: FeedFrameGrabber, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { context ->
            (LayoutInflater.from(context).inflate(R.layout.trailer_player_view, null) as PlayerView).apply {
                isFocusable = false
                isFocusableInTouchMode = false
                keepScreenOn = true
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                subtitleView?.visibility = View.GONE
                this.player = player
                grabber.view = this
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
        },
        onRelease = { view ->
            view.player = null
            view.keepScreenOn = false
            if (grabber.view === view) grabber.view = null
        },
        modifier = modifier
    )
}
