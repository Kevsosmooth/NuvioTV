package com.nuvio.tv.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue

/**
 * Lets a full-screen root destination (the Trailer Feed) drive the side menu. The root scaffolds
 * skip drawing the collapsed rail while [hiddenByFeed]; an opened menu always draws. [requestMenu]
 * opens the menu: the nav host owns Back on every root tab but Home, so the root scaffold's own
 * "Back opens the menu" handler never runs there.
 */
object RootRailVisibility {
    var hiddenByFeed by mutableStateOf(false)

    var menuRequested by mutableStateOf(false)
        private set

    fun requestMenu() {
        menuRequested = true
    }

    internal fun consumeMenuRequest(): Boolean = menuRequested.also { menuRequested = false }
}

/** Root scaffold side of [RootRailVisibility.requestMenu]: runs [open] once per request while [enabled]. */
@Composable
fun RootMenuRequestEffect(enabled: Boolean, open: () -> Unit) {
    val currentOpen by rememberUpdatedState(open)
    val requested = RootRailVisibility.menuRequested
    LaunchedEffect(requested, enabled) {
        if (requested && RootRailVisibility.consumeMenuRequest() && enabled) currentOpen()
    }
}
