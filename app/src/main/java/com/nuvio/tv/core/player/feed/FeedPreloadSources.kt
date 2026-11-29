package com.nuvio.tv.core.player.feed

import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.preload.DefaultPreloadManager
import androidx.media3.exoplayer.source.preload.PreloadException
import androidx.media3.exoplayer.source.preload.PreloadManagerListener
import androidx.media3.exoplayer.source.preload.TargetPreloadStatusControl
import com.nuvio.tv.domain.feed.session.FeedItem

/**
 * Preload target per ranking ordinal. Every loaded source is in the window, so each gets a target;
 * the playing one keeps one too, because a null target clears its preloaded period.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class FeedPreloadTargets : TargetPreloadStatusControl<Int, DefaultPreloadManager.PreloadStatus> {
    var currentOrdinal: Int = 0
    var currentStartPositionMs: Long = 0L

    override fun getTargetPreloadStatus(rankingData: Int): DefaultPreloadManager.PreloadStatus {
        val target = FeedPreloadWindow.target(rankingData - currentOrdinal, currentStartPositionMs)
        return DefaultPreloadManager.PreloadStatus.specifiedRangeLoaded(target.startPositionMs, target.durationMs)
    }
}

/** The source to play for the current key, whether its preload had finished, and keys to drop after the switch. */
class FeedShowSource(
    val source: MediaSource,
    val preloaded: Boolean,
    val staleKeys: List<String>
)

/**
 * Keeps the preload manager in step with the feed window: adds new neighbours once (a second add of
 * the same MediaItem would replace the source without releasing it), ranks by queue position and
 * removes titles that left the window. Main thread only.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class FeedPreloadSources(private val parts: FeedPlayerParts) {
    private class Loaded(val ordinal: Int, val mediaItem: MediaItem, val source: MediaSource?)

    private val loaded = LinkedHashMap<String, Loaded>()
    private val completed = HashSet<String>()

    init {
        parts.manager.addListener(object : PreloadManagerListener {
            override fun onCompleted(mediaItem: MediaItem) {
                completed += mediaItem.mediaId
                Log.d(TAG, "preloaded ${mediaItem.mediaId}")
            }

            override fun onError(exception: PreloadException) {
                Log.w(TAG, "Preload failed for ${exception.mediaItem.mediaId}", exception)
            }
        })
    }

    fun prepare(
        window: FeedPlaybackWindow,
        startPositionMs: Long,
        preloadAhead: Int,
        preloadBehind: Int,
        mediaItemFor: (FeedItem) -> MediaItem
    ): FeedShowSource {
        val items = (window.previous + window.current + window.next).associateBy { it.key }
        val currentKey = window.current.key
        val plan = FeedPreloadWindow.plan(
            loaded = loaded.mapValues { it.value.ordinal },
            current = currentKey,
            previous = window.previous.map { it.key },
            next = window.next.map { it.key },
            preloadAhead = preloadAhead,
            preloadBehind = preloadBehind
        )
        parts.targets.currentOrdinal = plan.currentOrdinal
        parts.targets.currentStartPositionMs = startPositionMs
        parts.manager.setCurrentPlayingIndex(plan.currentOrdinal)
        plan.adds.forEach { key -> add(key, plan.ordinals.getValue(key), mediaItemFor(items.getValue(key))) }
        parts.manager.invalidate()
        val current = loaded.getValue(currentKey)
        val source = current.source ?: parts.mediaSourceFactory.createMediaSource(current.mediaItem)
        return FeedShowSource(source, preloaded = currentKey in completed, staleKeys = plan.removes)
    }

    /** Call after the player moved off these sources. */
    fun drop(keys: List<String>) {
        keys.forEach { key ->
            val entry = loaded.remove(key) ?: return@forEach
            completed -= key
            if (entry.source != null) parts.manager.remove(entry.source) else parts.manager.remove(entry.mediaItem)
        }
    }

    fun release() {
        loaded.clear()
        completed.clear()
        parts.manager.release()
    }

    private fun add(key: String, ordinal: Int, mediaItem: MediaItem) {
        parts.manager.add(mediaItem, ordinal)
        val source = parts.manager.getMediaSource(mediaItem)
        if (source == null) Log.w(TAG, "Preload manager has no source for $key; playing it unpreloaded")
        loaded[key] = Loaded(ordinal, mediaItem, source)
    }

    private companion object {
        const val TAG = "FeedPlayer"
    }
}
