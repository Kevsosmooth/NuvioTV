package com.nuvio.tv.core.player.feed

import androidx.media3.common.Player
import com.nuvio.tv.domain.feed.session.FeedItem
import kotlinx.coroutines.flow.StateFlow

data class FeedPlaybackState(
    val key: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val isPlaying: Boolean = false,
    val firstFrameShown: Boolean = false,
    val ended: Boolean = false,
    val errorKey: String? = null,
    val captionText: String? = null
)

/** The item to play plus the neighbours worth preloading. */
data class FeedPlaybackWindow(
    val current: FeedItem,
    val previous: List<FeedItem>,
    val next: List<FeedItem>
)

/** The single feed player. [park] keeps preloaded sources for a quick return; [release] frees everything. */
interface FeedPlayback {
    val state: StateFlow<FeedPlaybackState>
    val player: StateFlow<Player?>

    fun activate(soundOn: Boolean, captionsOn: Boolean)

    /** Preloads [window] in the background before the feed screen opens; ignored once it has. */
    fun warm(window: FeedPlaybackWindow, captionsOn: Boolean)

    /** Frees a warmed player whose preloads belong to a queue the feed screen did not adopt. */
    fun discardWarm()

    fun show(window: FeedPlaybackWindow, startPositionMs: Long = 0L)

    fun setPlaying(playing: Boolean)

    fun seekBy(deltaMs: Long)

    /** Stops playback, frees the decoder and returns the position to resume from. */
    fun park(): Long

    fun release()
}
