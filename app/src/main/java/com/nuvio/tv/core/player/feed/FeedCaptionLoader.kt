package com.nuvio.tv.core.player.feed

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.SubtitleStyleSettings
import com.nuvio.tv.data.trailer.InAppYouTubeExtractor
import com.nuvio.tv.data.trailer.pickTrailerSubtitle
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Picks the caption track for a feed trailer from the captions the extractor found for its stream,
 * in the viewer's subtitle languages. Unlike the home trailer there is no trailer-settings gate: the
 * feed's own captions toggle enables or disables the text track on the player.
 */
@Singleton
class FeedCaptionLoader @Inject constructor(
    private val youTubeExtractor: InAppYouTubeExtractor,
    playerSettingsDataStore: PlayerSettingsDataStore
) {
    private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var style: SubtitleStyleSettings = SubtitleStyleSettings()

    init {
        settingsScope.launch {
            runCatching {
                playerSettingsDataStore.playerSettings.collect { style = it.subtitleStyle }
            }
        }
    }

    fun subtitleFor(videoUrl: String): MediaItem.SubtitleConfiguration? {
        val current = style
        val track = pickTrailerSubtitle(
            youTubeExtractor.captionTracks(videoUrl),
            current.preferredLanguage,
            current.secondaryPreferredLanguage
        ) ?: return null
        return MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
            .setMimeType(MimeTypes.TEXT_VTT)
            .setLanguage(track.languageCode)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
    }
}
