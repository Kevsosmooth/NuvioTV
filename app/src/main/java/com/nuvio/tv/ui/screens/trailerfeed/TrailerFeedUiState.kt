package com.nuvio.tv.ui.screens.trailerfeed

import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.domain.feed.session.FeedPhase

enum class FeedMode { WATCH, BUTTONS, CAST }

enum class FeedToast { FIRST, LAST, ADDED, REMOVED, NOT_INTERESTED }

enum class FeedPlayIcon { PLAY, PAUSE }

data class FeedProgressUi(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val expanded: Boolean = false,
    val skipSeconds: Int? = null
)

data class TrailerFeedUiState(
    val phase: FeedPhase = FeedPhase.LOADING,
    val item: FeedItem? = null,
    val upNextName: String? = null,
    val mode: FeedMode = FeedMode.WATCH,
    val infoVisible: Boolean = true,
    val playIcon: FeedPlayIcon? = null,
    val progress: FeedProgressUi = FeedProgressUi(),
    val captionText: String? = null,
    val inMyList: Boolean = false,
    val toast: FeedToast? = null,
    val firstFrameShown: Boolean = false,
    /** The last move went forward (Down); the switch slides up, else down. */
    val movedForward: Boolean = true,
    /** Latched once the info panel first hides while playing: side menu hidden, video full-bleed until the feed is left. */
    val railHidden: Boolean = false
)

sealed interface TrailerFeedIntent {
    data object Next : TrailerFeedIntent
    data object Previous : TrailerFeedIntent
    data object TogglePlay : TrailerFeedIntent
    data class Seek(val deltaMs: Long) : TrailerFeedIntent
    data object OpenButtons : TrailerFeedIntent
    data object CloseButtons : TrailerFeedIntent
    data object OpenCast : TrailerFeedIntent
    data object CloseCast : TrailerFeedIntent
    data object WatchNow : TrailerFeedIntent
    data object Details : TrailerFeedIntent
    data object ToggleMyList : TrailerFeedIntent
    data object NotInterested : TrailerFeedIntent
    data object ToastShown : TrailerFeedIntent
    data object UserActivity : TrailerFeedIntent
}
