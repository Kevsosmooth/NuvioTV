package com.nuvio.tv.ui.screens.settings

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.domain.feed.source.FeedWatchedMode

/** "Trailer feed" group inside Layout > Detail. */
@Composable
internal fun TrailerFeedSettingsSection(
    viewModel: TrailerFeedSettingsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val feed = uiState.feed
    var showWatchedDialog by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val resetDoneMessage = stringResource(R.string.trailer_feed_settings_reset_done)

    LaunchedEffect(viewModel) {
        viewModel.resetDone.collect {
            Toast.makeText(context, resetDoneMessage, Toast.LENGTH_SHORT).show()
        }
    }

    SettingsSectionLabel(text = stringResource(R.string.trailer_feed_settings_group))
    SettingsActionRow(
        title = stringResource(R.string.trailer_feed_settings_watched),
        subtitle = stringResource(R.string.trailer_feed_settings_watched_sub),
        value = watchedModeLabel(uiState.watchedMode),
        onClick = { showWatchedDialog = true }
    )
    SettingsToggleRow(
        title = stringResource(R.string.trailer_feed_settings_auto_advance),
        subtitle = stringResource(R.string.trailer_feed_settings_auto_advance_sub),
        checked = feed.autoAdvance,
        onToggle = { viewModel.setAutoAdvance(!feed.autoAdvance) }
    )
    SettingsToggleRow(
        title = stringResource(R.string.trailer_feed_settings_sound),
        subtitle = stringResource(R.string.trailer_feed_settings_sound_sub),
        checked = feed.startWithSound,
        onToggle = { viewModel.setStartWithSound(!feed.startWithSound) }
    )
    SettingsToggleRow(
        title = stringResource(R.string.trailer_feed_settings_captions),
        subtitle = stringResource(R.string.trailer_feed_settings_captions_sub),
        checked = feed.captions,
        onToggle = { viewModel.setCaptions(!feed.captions) }
    )
    SettingsToggleRow(
        title = stringResource(R.string.trailer_feed_settings_up_next),
        subtitle = stringResource(R.string.trailer_feed_settings_up_next_sub),
        checked = feed.upNextChip,
        onToggle = { viewModel.setUpNextChip(!feed.upNextChip) }
    )
    SettingsActionRow(
        title = stringResource(R.string.trailer_feed_settings_reset),
        subtitle = stringResource(R.string.trailer_feed_settings_reset_sub),
        onClick = viewModel::resetLearning
    )

    if (showWatchedDialog) {
        WatchedModeDialog(
            currentMode = uiState.watchedMode,
            onModeSelected = { mode ->
                viewModel.setWatchedMode(mode)
                showWatchedDialog = false
            },
            onDismiss = { showWatchedDialog = false }
        )
    }
}

@Composable
private fun watchedModeLabel(mode: FeedWatchedMode): String =
    when (mode) {
        FeedWatchedMode.HIDE_STARTED_OR_FINISHED -> stringResource(R.string.trailer_feed_settings_watched_hide_started)
        FeedWatchedMode.HIDE_FINISHED -> stringResource(R.string.trailer_feed_settings_watched_hide_finished)
        FeedWatchedMode.SHOW_ALL -> stringResource(R.string.trailer_feed_settings_watched_show_all)
    }

@Composable
private fun WatchedModeDialog(
    currentMode: FeedWatchedMode,
    onModeSelected: (FeedWatchedMode) -> Unit,
    onDismiss: () -> Unit
) {
    val options = FeedWatchedMode.entries.map { mode ->
        SettingsPickerOption(mode, watchedModeLabel(mode))
    }

    SettingsSingleChoiceDialog(
        title = stringResource(R.string.trailer_feed_settings_watched),
        subtitle = stringResource(R.string.trailer_feed_settings_watched_sub),
        options = options,
        selectedValue = currentMode,
        onOptionSelected = onModeSelected,
        onDismiss = onDismiss,
        width = 420.dp,
        maxHeight = 340.dp
    )
}
