package com.nuvio.tv.ui.screens.trailerfeed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedKeyMapperTest {
    private val mapper = FeedKeyMapper()

    private fun down(key: FeedKey, repeat: Int = 0, longPress: Boolean = false) =
        FeedKeyEvent(key, down = true, repeatCount = repeat, longPress = longPress)

    private fun up(key: FeedKey) = FeedKeyEvent(key, down = false)

    private fun send(intent: TrailerFeedIntent) = FeedKeyAction.Send(intent)

    @Test
    fun watchModeMapsTheRemote() {
        assertEquals(send(TrailerFeedIntent.Next), mapper.map(down(FeedKey.DOWN), FeedMode.WATCH))
        assertEquals(send(TrailerFeedIntent.Previous), mapper.map(down(FeedKey.UP), FeedMode.WATCH))
        assertEquals(send(TrailerFeedIntent.Seek(-10_000L)), mapper.map(down(FeedKey.LEFT), FeedMode.WATCH))
        assertEquals(send(TrailerFeedIntent.Seek(10_000L)), mapper.map(down(FeedKey.RIGHT), FeedMode.WATCH))
        assertEquals(send(TrailerFeedIntent.OpenButtons), mapper.map(down(FeedKey.MENU), FeedMode.WATCH))
    }

    @Test
    fun watchModeConsumesEveryMappedKeyIncludingKeyUpsAndRepeats() {
        FeedKey.entries.filter { it != FeedKey.OTHER && it != FeedKey.OK }.forEach { key ->
            assertEquals(key.name, FeedKeyAction.Consume, mapper.map(up(key), FeedMode.WATCH))
        }
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.DOWN, repeat = 3), FeedMode.WATCH))
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.UP, repeat = 1), FeedMode.WATCH))
        assertEquals(send(TrailerFeedIntent.Seek(10_000L)), mapper.map(down(FeedKey.RIGHT, repeat = 4), FeedMode.WATCH))
    }

    @Test
    fun unknownKeysPassThroughInBothModes() {
        FeedMode.entries.forEach { mode ->
            assertEquals(FeedKeyAction.PassThrough, mapper.map(down(FeedKey.OTHER), mode))
            assertEquals(FeedKeyAction.PassThrough, mapper.map(up(FeedKey.OTHER), mode))
        }
    }

    @Test
    fun shortOkTogglesPlayOnRelease() {
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.OK), FeedMode.WATCH))
        assertEquals(send(TrailerFeedIntent.TogglePlay), mapper.map(up(FeedKey.OK), FeedMode.WATCH))
    }

    @Test
    fun longOkOpensButtonsOnceAndSwallowsTheRestOfThePress() {
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.OK), FeedMode.WATCH))
        assertEquals(send(TrailerFeedIntent.OpenButtons), mapper.map(down(FeedKey.OK, repeat = 1, longPress = true), FeedMode.WATCH))
        // The buttons are open now; the held key and its release must not reach the focused button.
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.OK, repeat = 2), FeedMode.BUTTONS))
        assertEquals(FeedKeyAction.Consume, mapper.map(up(FeedKey.OK), FeedMode.BUTTONS))
        // A fresh press in buttons mode clicks the focused button.
        assertEquals(FeedKeyAction.PassThrough, mapper.map(down(FeedKey.OK), FeedMode.BUTTONS))
        assertEquals(FeedKeyAction.PassThrough, mapper.map(up(FeedKey.OK), FeedMode.BUTTONS))
    }

    @Test
    fun buttonsModeConsumesUpDownAndMovesFocusItself() {
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.UP), FeedMode.BUTTONS))
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.DOWN), FeedMode.BUTTONS))
        assertEquals(FeedKeyAction.MoveFocus(right = false), mapper.map(down(FeedKey.LEFT), FeedMode.BUTTONS))
        assertEquals(FeedKeyAction.MoveFocus(right = true), mapper.map(down(FeedKey.RIGHT), FeedMode.BUTTONS))
        assertEquals(FeedKeyAction.Consume, mapper.map(up(FeedKey.LEFT), FeedMode.BUTTONS))
        assertEquals(send(TrailerFeedIntent.CloseButtons), mapper.map(down(FeedKey.MENU), FeedMode.BUTTONS))
    }

    @Test
    fun castModeClosesOnUpAndWalksTheCards() {
        assertEquals(send(TrailerFeedIntent.CloseCast), mapper.map(down(FeedKey.UP), FeedMode.CAST))
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.UP, repeat = 1), FeedMode.CAST))
        assertEquals(FeedKeyAction.Consume, mapper.map(up(FeedKey.UP), FeedMode.CAST))
        assertEquals(FeedKeyAction.MoveFocus(right = false), mapper.map(down(FeedKey.LEFT), FeedMode.CAST))
        assertEquals(FeedKeyAction.MoveFocus(right = true), mapper.map(down(FeedKey.RIGHT, repeat = 2), FeedMode.CAST))
        assertEquals(FeedKeyAction.Consume, mapper.map(up(FeedKey.RIGHT), FeedMode.CAST))
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.DOWN), FeedMode.CAST))
        assertEquals(FeedKeyAction.Consume, mapper.map(down(FeedKey.MENU), FeedMode.CAST))
    }

    @Test
    fun castModeNeverSeeksOrMovesTheFeed() {
        FeedKey.entries.forEach { key ->
            listOf(down(key), down(key, repeat = 1), up(key)).forEach { event ->
                val action = mapper.map(event, FeedMode.CAST)
                val intent = (action as? FeedKeyAction.Send)?.intent
                assertTrue(key.name, intent == null || intent == TrailerFeedIntent.CloseCast)
            }
        }
    }

    @Test
    fun okReachesTheFocusedCardInCastMode() {
        assertEquals(FeedKeyAction.PassThrough, mapper.map(down(FeedKey.OK), FeedMode.CAST))
        assertEquals(FeedKeyAction.PassThrough, mapper.map(up(FeedKey.OK), FeedMode.CAST))
    }

    @Test
    fun backClosesButtonsButFallsThroughWhileWatching() {
        assertEquals(TrailerFeedIntent.CloseButtons, FeedKeyMapper.backIntent(FeedMode.BUTTONS))
        assertEquals(TrailerFeedIntent.CloseCast, FeedKeyMapper.backIntent(FeedMode.CAST))
        assertNull(FeedKeyMapper.backIntent(FeedMode.WATCH))
    }
}
