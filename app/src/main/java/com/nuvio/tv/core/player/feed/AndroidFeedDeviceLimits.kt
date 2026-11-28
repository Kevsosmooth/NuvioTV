package com.nuvio.tv.core.player.feed

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import com.nuvio.tv.domain.feed.session.FeedDeviceLimits
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidFeedDeviceLimits @Inject constructor(
    @ApplicationContext private val context: Context
) : FeedDeviceLimits {
    override val maxVideoHeight: Int
        get() = FeedVideoPolicy.maxHeight(displayHeightPx(), MemoryBudget.isLowRamTier)

    override val preloadAhead: Int
        get() = FeedVideoPolicy.preloadAhead(MemoryBudget.isLowRamTier)

    override val preloadBehind: Int
        get() = FeedVideoPolicy.preloadBehind

    private fun displayHeightPx(): Int =
        context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
            ?.mode
            ?.physicalHeight
            ?: FALLBACK_HEIGHT_PX

    private companion object {
        const val FALLBACK_HEIGHT_PX = 1080
    }
}
