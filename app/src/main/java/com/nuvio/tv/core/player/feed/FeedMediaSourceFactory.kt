package com.nuvio.tv.core.player.feed

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.nuvio.tv.data.trailer.YoutubeChunkedDataSourceFactory
import com.nuvio.tv.domain.feed.session.FeedItem

/** Carried on a feed MediaItem when the trailer's audio is a separate stream. */
data class FeedAudioTag(val audioUrl: String)

/**
 * The MediaItem for [item]: id = feed key, uri = video stream, [FeedAudioTag] when audio is split,
 * plus the sideloaded caption track when there is one. Built the same way every time so the preload
 * manager can find the source again by MediaItem equality.
 */
fun feedMediaItem(item: FeedItem, subtitle: MediaItem.SubtitleConfiguration?): MediaItem =
    MediaItem.Builder()
        .setMediaId(item.key)
        .setUri(item.trailer.videoUrl)
        .apply {
            item.trailer.audioUrl?.takeIf { it.isNotBlank() }?.let { setTag(FeedAudioTag(it)) }
            if (subtitle != null) setSubtitleConfigurations(listOf(subtitle))
        }
        .build()

/**
 * Builds feed sources through the YouTube chunked data source; a MediaItem tagged with
 * [FeedAudioTag] becomes MergingMediaSource(video, audio), as the home trailer player does.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class FeedMediaSourceFactory(
    private val delegate: DefaultMediaSourceFactory = DefaultMediaSourceFactory(YoutubeChunkedDataSourceFactory())
) : MediaSource.Factory {
    override fun setDrmSessionManagerProvider(drmSessionManagerProvider: DrmSessionManagerProvider): MediaSource.Factory {
        delegate.setDrmSessionManagerProvider(drmSessionManagerProvider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(loadErrorHandlingPolicy: LoadErrorHandlingPolicy): MediaSource.Factory {
        delegate.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
        return this
    }

    override fun getSupportedTypes(): IntArray = delegate.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val videoSource = delegate.createMediaSource(mediaItem)
        val audioTag = mediaItem.localConfiguration?.tag as? FeedAudioTag ?: return videoSource
        val audioSource = delegate.createMediaSource(MediaItem.fromUri(audioTag.audioUrl))
        return MergingMediaSource(videoSource, audioSource)
    }
}
