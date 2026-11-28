package com.nuvio.tv.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Lets a full-screen root destination (the Trailer Feed) hide the collapsed side menu. The root
 * scaffolds skip drawing the collapsed rail while [hiddenByFeed]; an opened menu always draws.
 */
object RootRailVisibility {
    var hiddenByFeed by mutableStateOf(false)
}
