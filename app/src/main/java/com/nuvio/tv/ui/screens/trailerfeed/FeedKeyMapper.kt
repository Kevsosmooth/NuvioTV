package com.nuvio.tv.ui.screens.trailerfeed

/** The remote keys the feed reacts to. The route maps Android key codes onto these. */
enum class FeedKey { UP, DOWN, LEFT, RIGHT, OK, MENU, OTHER }

/** One remote key event: [down] is a key-down (false = key-up); [repeatCount] and [longPress] come from the platform. */
data class FeedKeyEvent(
    val key: FeedKey,
    val down: Boolean,
    val repeatCount: Int = 0,
    val longPress: Boolean = false
)

/** What the route does with a key event. */
sealed interface FeedKeyAction {
    /** Not the feed's key: focus targets and the app's root handlers see it. */
    data object PassThrough : FeedKeyAction

    /** The feed's key, nothing to do. */
    data object Consume : FeedKeyAction

    data class Send(val intent: TrailerFeedIntent) : FeedKeyAction

    /** Buttons mode moves focus along the row itself, so the root Left handler never opens the sidebar. */
    data class MoveFocus(val right: Boolean) : FeedKeyAction
}

/**
 * Pure remote-key rules for the feed. Watching: Down/Up next/previous, OK toggles play, a long OK or
 * Menu opens the buttons, Left/Right seek 10 s; every mapped key is consumed. Buttons: Up/Down are
 * consumed, Left/Right move along the row, OK reaches the focused button. Cast: Up closes the
 * panel, Left/Right move along the cards. Back is not mapped here
 * (see [backIntent]). An OK press that starts while watching is owned by the mapper until its
 * key-up, so the button that takes focus after a long press never sees that press.
 */
class FeedKeyMapper {
    private var okTracked = false
    private var okLongFired = false

    fun map(event: FeedKeyEvent, mode: FeedMode): FeedKeyAction = when {
        event.key == FeedKey.OK -> mapOk(event, mode)
        mode == FeedMode.WATCH -> mapWatch(event)
        mode == FeedMode.CAST -> mapCast(event)
        else -> mapButtons(event)
    }

    private fun mapOk(event: FeedKeyEvent, mode: FeedMode): FeedKeyAction {
        if (!event.down) {
            if (!okTracked) return FeedKeyAction.PassThrough
            okTracked = false
            return if (okLongFired) FeedKeyAction.Consume else FeedKeyAction.Send(TrailerFeedIntent.TogglePlay)
        }
        val held = event.repeatCount > 0 || event.longPress
        if (!held) {
            okTracked = mode == FeedMode.WATCH
            okLongFired = false
            return if (okTracked) FeedKeyAction.Consume else FeedKeyAction.PassThrough
        }
        if (!okTracked) return FeedKeyAction.PassThrough
        if (okLongFired) return FeedKeyAction.Consume
        okLongFired = true
        return FeedKeyAction.Send(TrailerFeedIntent.OpenButtons)
    }

    private fun mapWatch(event: FeedKeyEvent): FeedKeyAction {
        if (event.key == FeedKey.OTHER) return FeedKeyAction.PassThrough
        if (!event.down) return FeedKeyAction.Consume
        val firstPress = event.repeatCount == 0
        val intent = when (event.key) {
            FeedKey.DOWN -> TrailerFeedIntent.Next.takeIf { firstPress }
            FeedKey.UP -> TrailerFeedIntent.Previous.takeIf { firstPress }
            FeedKey.LEFT -> TrailerFeedIntent.Seek(-SEEK_STEP_MS)
            FeedKey.RIGHT -> TrailerFeedIntent.Seek(SEEK_STEP_MS)
            FeedKey.MENU -> TrailerFeedIntent.OpenButtons.takeIf { firstPress }
            FeedKey.OK, FeedKey.OTHER -> null
        }
        return intent?.let(FeedKeyAction::Send) ?: FeedKeyAction.Consume
    }

    private fun mapButtons(event: FeedKeyEvent): FeedKeyAction = when (event.key) {
        FeedKey.UP, FeedKey.DOWN -> FeedKeyAction.Consume
        FeedKey.LEFT, FeedKey.RIGHT ->
            if (event.down) FeedKeyAction.MoveFocus(right = event.key == FeedKey.RIGHT) else FeedKeyAction.Consume
        FeedKey.MENU ->
            if (event.down && event.repeatCount == 0) FeedKeyAction.Send(TrailerFeedIntent.CloseButtons) else FeedKeyAction.Consume
        FeedKey.OK, FeedKey.OTHER -> FeedKeyAction.PassThrough
    }

    /** Cast panel: Up closes it like Back; Left/Right walk the cards (never the sidebar); Down and Menu do nothing. */
    private fun mapCast(event: FeedKeyEvent): FeedKeyAction = when (event.key) {
        FeedKey.UP ->
            if (event.down && event.repeatCount == 0) FeedKeyAction.Send(TrailerFeedIntent.CloseCast) else FeedKeyAction.Consume
        FeedKey.LEFT, FeedKey.RIGHT ->
            if (event.down) FeedKeyAction.MoveFocus(right = event.key == FeedKey.RIGHT) else FeedKeyAction.Consume
        FeedKey.DOWN, FeedKey.MENU -> FeedKeyAction.Consume
        FeedKey.OK, FeedKey.OTHER -> FeedKeyAction.PassThrough
    }

    companion object {
        const val SEEK_STEP_MS = 10_000L

        /** Back closes the cast panel or the buttons; while watching (null) the route opens the side menu instead (D2). */
        fun backIntent(mode: FeedMode): TrailerFeedIntent? = when (mode) {
            FeedMode.BUTTONS -> TrailerFeedIntent.CloseButtons
            FeedMode.CAST -> TrailerFeedIntent.CloseCast
            FeedMode.WATCH -> null
        }
    }
}
