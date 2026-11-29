package com.nuvio.tv.ui.screens.trailerfeed

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.LocalSidebarExpanded
import com.nuvio.tv.ui.navigation.RootRailVisibility
import com.nuvio.tv.ui.screens.ambient.LocalAmbientIdleController
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames

/**
 * The Trailer Feed destination: wires [TrailerFeedViewModel] to the screen lifecycle (enter on
 * composition and ON_START, park on ON_STOP or under the app screensaver, park or leave on
 * dispose), maps remote keys through [FeedKeyMapper], opens the side menu on Back while watching
 * and hands Detail trips to [onOpenDetail].
 */
@Composable
fun TrailerFeedRoute(
    onOpenDetail: (FeedDetailTrip) -> Unit,
    viewModel: TrailerFeedViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val player by viewModel.player.collectAsState()
    val currentOnOpenDetail by rememberUpdatedState(onOpenDetail)
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapper = remember { FeedKeyMapper() }
    val surfaceFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    DisposableEffect(lifecycleOwner, viewModel) {
        viewModel.enter()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.enter()
                Lifecycle.Event.ON_STOP -> viewModel.park()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.onScreenDisposed()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.detailTrips.collect { trip -> currentOnOpenDetail(trip) }
    }

    // The app screensaver covers the feed without stopping the activity: park under it like ON_STOP.
    val ambient = LocalAmbientIdleController.current
    LaunchedEffect(ambient, viewModel, lifecycleOwner) {
        ambient?.isShowing?.collect { showing ->
            when {
                showing -> viewModel.park()
                lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> viewModel.enter()
            }
        }
    }

    LaunchedEffect(state.mode) {
        if (state.mode == FeedMode.WATCH) surfaceFocus.requestFocusAfterFrames()
    }

    // Above the nav host's own Back (which would pop to Home) until the side menu is open.
    BackHandler(enabled = !LocalSidebarExpanded.current) {
        val intent = FeedKeyMapper.backIntent(state.mode)
        if (intent != null) viewModel.onIntent(intent) else RootRailVisibility.requestMenu()
    }
    // The root scaffold hands focus back through this when the side menu closes.
    val contentFocus = LocalContentFocusRequester.current

    TrailerFeedContent(
        state = state,
        player = player,
        onIntent = viewModel::onIntent,
        modifier = Modifier
            .focusRequester(surfaceFocus)
            .then(if (contentFocus != FocusRequester.Default) Modifier.focusRequester(contentFocus) else Modifier)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                handleFeedKey(keyEvent.nativeKeyEvent, state.mode, mapper, focusManager, viewModel::onIntent)
            }
    )
}

private fun handleFeedKey(
    native: KeyEvent,
    mode: FeedMode,
    mapper: FeedKeyMapper,
    focusManager: FocusManager,
    onIntent: (TrailerFeedIntent) -> Unit
): Boolean {
    val down = when (native.action) {
        KeyEvent.ACTION_DOWN -> true
        KeyEvent.ACTION_UP -> false
        else -> return false
    }
    if (down) onIntent(TrailerFeedIntent.UserActivity)
    val event = FeedKeyEvent(
        key = feedKeyOf(native.keyCode),
        down = down,
        repeatCount = native.repeatCount,
        longPress = native.isLongPress
    )
    return when (val action = mapper.map(event, mode)) {
        FeedKeyAction.PassThrough -> false
        FeedKeyAction.Consume -> true
        is FeedKeyAction.Send -> {
            onIntent(action.intent)
            true
        }
        is FeedKeyAction.MoveFocus -> {
            focusManager.moveFocus(if (action.right) FocusDirection.Right else FocusDirection.Left)
            true
        }
    }
}

private fun feedKeyOf(keyCode: Int): FeedKey = when (keyCode) {
    KeyEvent.KEYCODE_DPAD_UP -> FeedKey.UP
    KeyEvent.KEYCODE_DPAD_DOWN -> FeedKey.DOWN
    KeyEvent.KEYCODE_DPAD_LEFT -> FeedKey.LEFT
    KeyEvent.KEYCODE_DPAD_RIGHT -> FeedKey.RIGHT
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER -> FeedKey.OK
    KeyEvent.KEYCODE_MENU -> FeedKey.MENU
    else -> FeedKey.OTHER
}
