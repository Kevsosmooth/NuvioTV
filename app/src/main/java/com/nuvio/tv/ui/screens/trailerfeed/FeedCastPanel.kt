package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme

private const val FOCUSED_SCALE = 1.1f
private const val MAX_DIRECTORS = 2
private val PanelShape = RoundedCornerShape(12.dp)
private val PortraitSize = 88.dp
private val CardWidth = 112.dp

/**
 * The cast strip over the still-playing trailer: a filled surface with the title, the director
 * line and a row of focusable (not clickable, v1) cast cards. The first card takes focus on open;
 * focus never leaves the strip while it shows, so Left/Right at either end stay put.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FeedCastPanel(cast: FeedCastModel, modifier: Modifier = Modifier) {
    val firstCard = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstCard.requestFocusAfterFrames() }
    Column(
        modifier = modifier
            .background(NuvioTheme.colors.BackgroundCard, PanelShape)
            .padding(NuvioTheme.spacing.lg)
            .focusProperties { onExit = { cancelFocusChange() } }
            .focusGroup()
    ) {
        Text(
            text = stringResource(R.string.trailer_feed_cast_title),
            style = MaterialTheme.typography.titleMedium,
            color = NuvioTheme.colors.TextPrimary
        )
        cast.directors.takeIf { it.isNotEmpty() }?.let { directors ->
            Text(
                text = stringResource(R.string.trailer_feed_cast_directed_by, directors.take(MAX_DIRECTORS).joinToString(", ")),
                modifier = Modifier.padding(top = NuvioTheme.spacing.xs),
                style = MaterialTheme.typography.labelMedium,
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        LazyRow(
            modifier = Modifier.padding(top = NuvioTheme.spacing.md),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            // Room for the focused card's 1.1x scale and ring, so the row never clips it.
            contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.sm, vertical = NuvioTheme.spacing.sm)
        ) {
            itemsIndexed(cast.people, key = { index, person -> "$index:${person.name}" }) { index, person ->
                FeedCastCard(
                    person = person,
                    modifier = if (index == 0) Modifier.focusRequester(firstCard) else Modifier
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FeedCastCard(person: FeedCastPerson, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val colors = NuvioTheme.colors
    val description = person.role?.let { stringResource(R.string.trailer_feed_cast_card_with_role, person.name, it) }
        ?: person.name
    Column(modifier = Modifier.width(CardWidth), horizontalAlignment = Alignment.Start) {
        Box(
            modifier = modifier
                .size(PortraitSize)
                .scale(if (focused) FOCUSED_SCALE else 1f)
                .onFocusChanged { focused = it.isFocused }
                .clearAndSetSemantics { contentDescription = description }
                .focusable()
                .then(if (focused) Modifier.border(NuvioTheme.spacing.xxs, colors.FocusRing, CircleShape) else Modifier)
                .clip(CircleShape)
                .background(if (focused) colors.FocusBackground else colors.SurfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            val photo = person.photo
            if (photo != null) {
                AsyncImage(
                    model = photo,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(PortraitSize)
                )
            } else {
                Text(
                    text = person.name.first().uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.TextPrimary
                )
            }
        }
        Text(
            text = person.name,
            modifier = Modifier.padding(top = NuvioTheme.spacing.sm),
            style = MaterialTheme.typography.labelMedium,
            color = colors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        person.role?.let { role ->
            Text(
                text = role,
                style = MaterialTheme.typography.labelSmall,
                color = colors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
