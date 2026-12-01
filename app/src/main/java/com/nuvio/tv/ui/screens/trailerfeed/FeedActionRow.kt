package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme

private const val FOCUSED_SCALE = 1.1f
private val PlayIconSize = 18.dp
private val ActionIconSize = 22.dp

/**
 * Watch now, Details, Cast (only when [hasCast]), My List and Not interested. Shown only in buttons
 * mode; Watch now takes focus when the row appears, and Cast takes it back when the cast panel
 * ([castOpen]) closes. Focus grows a button to 1.1x with a solid white ring.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FeedActionRow(
    inMyList: Boolean,
    onIntent: (TrailerFeedIntent) -> Unit,
    modifier: Modifier = Modifier,
    hasCast: Boolean = false,
    castOpen: Boolean = false
) {
    val firstFocus = remember { FocusRequester() }
    // Remember which action has focus, not its text, so the hint follows a My List toggle.
    var focusedAction by remember { mutableStateOf<FocusedAction?>(null) }
    LaunchedEffect(Unit) { firstFocus.requestFocusAfterFrames() }
    val castFocus = rememberCastFocusReturn(castOpen)

    val detailsLabel = stringResource(R.string.trailer_feed_action_details)
    val castLabel = stringResource(R.string.trailer_feed_action_cast)
    val myListLabel = stringResource(
        if (inMyList) R.string.trailer_feed_action_my_list_remove else R.string.trailer_feed_action_my_list_add
    )
    val notInterestedLabel = stringResource(R.string.trailer_feed_action_not_interested)

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
    ) {
        WatchNowButton(
            focusRequester = firstFocus,
            onFocused = { focusedAction = null },
            onClick = { onIntent(TrailerFeedIntent.WatchNow) }
        )
        FeedIconAction(Icons.Outlined.Info, detailsLabel, { focusedAction = FocusedAction.DETAILS }) {
            onIntent(TrailerFeedIntent.Details)
        }
        if (hasCast) {
            FeedIconAction(Icons.Outlined.Groups, castLabel, { focusedAction = FocusedAction.CAST }, Modifier.focusRequester(castFocus)) {
                onIntent(TrailerFeedIntent.OpenCast)
            }
        }
        FeedIconAction(if (inMyList) Icons.Default.Check else Icons.Default.Add, myListLabel, { focusedAction = FocusedAction.MY_LIST }) {
            onIntent(TrailerFeedIntent.ToggleMyList)
        }
        FeedIconAction(Icons.Outlined.ThumbDown, notInterestedLabel, { focusedAction = FocusedAction.NOT_INTERESTED }) {
            onIntent(TrailerFeedIntent.NotInterested)
        }
        val focusedLabel = when (focusedAction) {
            FocusedAction.DETAILS -> detailsLabel
            FocusedAction.CAST -> castLabel
            FocusedAction.MY_LIST -> myListLabel
            FocusedAction.NOT_INTERESTED -> notInterestedLabel
            null -> null
        }
        focusedLabel?.let { label ->
            Text(
                text = label,
                // The panel is narrower than the row plus a long hint; let the hint run past it, never cut it.
                modifier = Modifier.wrapContentWidth(align = Alignment.Start, unbounded = true),
                style = MaterialTheme.typography.labelMedium,
                color = NuvioTheme.colors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

private enum class FocusedAction { DETAILS, CAST, MY_LIST, NOT_INTERESTED }

/** The Cast button's focus requester; focus goes back to it once [castOpen] turns false after being true. */
@Composable
private fun rememberCastFocusReturn(castOpen: Boolean): FocusRequester {
    val castFocus = remember { FocusRequester() }
    var castWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(castOpen) {
        when {
            castOpen -> castWasOpen = true
            castWasOpen -> {
                castWasOpen = false
                castFocus.requestFocusAfterFrames()
            }
        }
    }
    return castFocus
}

private fun Modifier.feedActionFocus(onFocused: () -> Unit): Modifier = this
    .onFocusChanged { if (it.isFocused) onFocused() }
    .focusProperties {
        up = FocusRequester.Cancel
        down = FocusRequester.Cancel
    }

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun WatchNowButton(focusRequester: FocusRequester, onFocused: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(NuvioTheme.spacing.xxl)
    val colors = NuvioTheme.colors
    Button(
        onClick = onClick,
        modifier = Modifier
            .focusRequester(focusRequester)
            .feedActionFocus(onFocused),
        scale = ButtonDefaults.scale(focusedScale = FOCUSED_SCALE),
        colors = ButtonDefaults.colors(
            containerColor = colors.TextPrimary,
            focusedContainerColor = colors.TextPrimary,
            contentColor = colors.TextInverse,
            focusedContentColor = colors.TextInverse
        ),
        shape = ButtonDefaults.shape(shape = shape),
        border = ButtonDefaults.border(
            focusedBorder = Border(BorderStroke(NuvioTheme.spacing.xxs, colors.FocusRing), shape = shape)
        ),
        contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.xl, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(PlayIconSize))
            Text(text = stringResource(R.string.trailer_feed_action_watch_now), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FeedIconAction(
    icon: ImageVector,
    label: String,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = NuvioTheme.colors
    IconButton(
        onClick = onClick,
        modifier = modifier
            .size(NuvioTheme.spacing.xxxl)
            .feedActionFocus(onFocused),
        scale = IconButtonDefaults.scale(focusedScale = FOCUSED_SCALE),
        colors = IconButtonDefaults.colors(
            containerColor = colors.BackgroundCard,
            focusedContainerColor = colors.Secondary,
            contentColor = colors.TextPrimary,
            focusedContentColor = colors.OnSecondary
        ),
        border = IconButtonDefaults.border(
            focusedBorder = Border(BorderStroke(NuvioTheme.spacing.xxs, colors.FocusRing), shape = CircleShape)
        ),
        shape = IconButtonDefaults.shape(shape = CircleShape)
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(ActionIconSize))
    }
}
