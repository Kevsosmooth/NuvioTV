package com.nuvio.tv.core.player.feed

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.TrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.nuvio.tv.ui.screens.settings.MemoryBudget

/** The preload manager and the one player built from the same DefaultPreloadManager.Builder. */
class FeedPlayerParts(
    val manager: DefaultPreloadManager,
    val player: ExoPlayer,
    val targets: FeedPreloadTargets,
    val mediaSourceFactory: FeedMediaSourceFactory
)

/**
 * Builds the feed's preload manager and player. The player must come from
 * [DefaultPreloadManager.Builder.buildExoPlayer] so both share the playback looper, load control,
 * bandwidth meter and renderers; one player means at most one video decoder.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object FeedPlayerFactory {
    private const val LOW_RAM_BUFFER_MB = 48
    private const val BUFFER_MB = 100
    private const val MIN_BUFFER_MS = 15_000
    private const val MAX_BUFFER_MS = 60_000
    private const val BUFFER_FOR_PLAYBACK_MS = 1_500
    private const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 3_000
    private const val INITIAL_BITRATE_ESTIMATE = 50_000_000L

    /** Call on the main thread: the manager binds to the calling thread's looper. */
    fun build(context: Context, maxVideoHeight: Int, captionsOn: Boolean): FeedPlayerParts {
        val targets = FeedPreloadTargets()
        val mediaSourceFactory = FeedMediaSourceFactory()
        val builder = DefaultPreloadManager.Builder(context, targets)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl())
            .setTrackSelectorFactory(trackSelectorFactory(maxVideoHeight, captionsOn))
            .setBandwidthMeter(
                DefaultBandwidthMeter.Builder(context)
                    .setInitialBitrateEstimate(INITIAL_BITRATE_ESTIMATE)
                    .build()
            )
        val player = builder.buildExoPlayer(
            ExoPlayer.Builder(context)
                .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
        ).apply { repeatMode = Player.REPEAT_MODE_OFF }
        return FeedPlayerParts(builder.build(), player, targets, mediaSourceFactory)
    }

    // Byte-capped like the home trailer player so preloads plus playback cannot outgrow the tier.
    private fun loadControl(): LoadControl {
        val bufferMb = if (MemoryBudget.isLowRamTier) LOW_RAM_BUFFER_MB else BUFFER_MB
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                MIN_BUFFER_MS,
                MAX_BUFFER_MS,
                BUFFER_FOR_PLAYBACK_MS,
                BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
            )
            .setTargetBufferBytes(bufferMb * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    }

    // Used for both the preload manager's and the player's selector, so preloaded tracks match.
    private fun trackSelectorFactory(maxVideoHeight: Int, captionsOn: Boolean) = TrackSelector.Factory { context ->
        DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setMaxVideoSize(maxVideoHeight * 16 / 9, maxVideoHeight)
                    .setForceHighestSupportedBitrate(true)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captionsOn)
            )
        }
    }
}
