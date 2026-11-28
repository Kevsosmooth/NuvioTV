package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

const val FEED_TOAST_DURATION_MS = 2_000L
private const val TOAST_ALPHA = 0.85f

/** Short top-centre message; reports [onShown] once it has been on screen for [FEED_TOAST_DURATION_MS]. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FeedToastHost(toast: FeedToast?, onShown: () -> Unit, modifier: Modifier = Modifier) {
    val currentOnShown by rememberUpdatedState(onShown)
    var lastToast by remember { mutableStateOf(toast) }
    LaunchedEffect(toast) {
        if (toast != null) {
            lastToast = toast
            delay(FEED_TOAST_DURATION_MS)
            currentOnShown()
        }
    }
    AnimatedVisibility(visible = toast != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        (toast ?: lastToast)?.let { shown ->
            Text(
                text = stringResource(shown.messageRes()),
                modifier = Modifier
                    .background(NuvioPrimitives.black.copy(alpha = TOAST_ALPHA), RoundedCornerShape(NuvioTheme.spacing.md))
                    .padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.sm),
                style = MaterialTheme.typography.labelMedium,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

private fun FeedToast.messageRes(): Int = when (this) {
    FeedToast.FIRST -> R.string.trailer_feed_toast_first
    FeedToast.LAST -> R.string.trailer_feed_toast_last
    FeedToast.ADDED -> R.string.trailer_feed_toast_added
    FeedToast.REMOVED -> R.string.trailer_feed_toast_removed
    FeedToast.NOT_INTERESTED -> R.string.trailer_feed_toast_not_interested
}
