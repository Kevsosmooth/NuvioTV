package com.nuvio.tv.core.player.feed

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedVideoPolicyTest {

    @Test
    fun `low ram tier is capped at 720`() {
        assertEquals(720, FeedVideoPolicy.maxHeight(displayHeightPx = 2160, lowRam = true))
        assertEquals(720, FeedVideoPolicy.maxHeight(displayHeightPx = 1080, lowRam = true))
    }

    @Test
    fun `display height is used between 720 and 2160`() {
        assertEquals(1080, FeedVideoPolicy.maxHeight(displayHeightPx = 1080, lowRam = false))
        assertEquals(1440, FeedVideoPolicy.maxHeight(displayHeightPx = 1440, lowRam = false))
    }

    @Test
    fun `display height is clamped to 720 and 2160`() {
        assertEquals(720, FeedVideoPolicy.maxHeight(displayHeightPx = 480, lowRam = false))
        assertEquals(720, FeedVideoPolicy.maxHeight(displayHeightPx = 0, lowRam = false))
        assertEquals(2160, FeedVideoPolicy.maxHeight(displayHeightPx = 4320, lowRam = false))
    }

    @Test
    fun `preload ahead is one on low ram and two otherwise`() {
        assertEquals(1, FeedVideoPolicy.preloadAhead(lowRam = true))
        assertEquals(2, FeedVideoPolicy.preloadAhead(lowRam = false))
    }

    @Test
    fun `preload behind is one`() {
        assertEquals(1, FeedVideoPolicy.preloadBehind)
    }
}
