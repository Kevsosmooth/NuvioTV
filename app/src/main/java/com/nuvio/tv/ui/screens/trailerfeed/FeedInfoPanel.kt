package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.domain.feed.session.FeedItem
import com.nuvio.tv.ui.components.ImdbRatingSourceLabel
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.localizedGenreLabel

private val LogoHeight = 100.dp
private val LogoMinWidth = 100.dp
private val LogoMaxWidth = 220.dp
private val ImdbLogoWidth = 24.dp
private val ImdbLogoHeight = 12.dp
private val DotSize = 4.dp
private const val DESCRIPTION_LINES = 3
private const val CARD_ALPHA = 0.55f
private val CardShape = RoundedCornerShape(12.dp)

/**
 * Bottom-left title block on a filled dark card (readable over any scene): logo or title, facts
 * row, genres, description, reason, and the buttons row.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FeedInfoPanel(
    item: FeedItem,
    showActions: Boolean,
    inMyList: Boolean,
    castOpen: Boolean,
    onIntent: (TrailerFeedIntent) -> Unit,
    modifier: Modifier = Modifier
) {
    val meta = item.meta
    val hasCast = remember(meta) { feedCastOf(meta).hasPeople }
    val shadow = feedTextShadow()
    Column(
        modifier = modifier
            .background(NuvioPrimitives.black.copy(alpha = CARD_ALPHA), CardShape)
            .padding(NuvioTheme.spacing.lg)
    ) {
        FeedTitle(name = meta.name, logo = meta.logo, shadow = shadow)
        FeedFactsRow(item = item, shadow = shadow, modifier = Modifier.padding(top = NuvioTheme.spacing.md))
        FeedGenresLine(genres = meta.genres, shadow = shadow)
        meta.description?.takeIf { it.isNotBlank() }?.let { description ->
            Text(
                text = description,
                modifier = Modifier.padding(top = NuvioTheme.spacing.md),
                style = MaterialTheme.typography.bodyMedium.merge(shadow),
                color = NuvioTheme.colors.TextSecondary,
                maxLines = DESCRIPTION_LINES,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = feedReasonText(item.reason),
            modifier = Modifier.padding(top = NuvioTheme.spacing.md),
            style = MaterialTheme.typography.labelMedium.merge(shadow),
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (showActions) {
            FeedActionRow(
                inMyList = inMyList,
                onIntent = onIntent,
                modifier = Modifier.padding(top = NuvioTheme.spacing.lg),
                hasCast = hasCast,
                castOpen = castOpen
            )
        }
    }
}

/** A soft drop shadow keeps text readable over bright video without a gradient scrim. */
@Composable
private fun feedTextShadow(): TextStyle =
    TextStyle(shadow = Shadow(color = NuvioTheme.colors.Background.copy(alpha = 0.8f), blurRadius = 8f))

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FeedTitle(name: String, logo: String?, shadow: TextStyle) {
    var logoFailed by remember(logo) { mutableStateOf(false) }
    if (logo != null && !logoFailed) {
        AsyncImage(
            model = logo,
            contentDescription = name,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            onError = { logoFailed = true },
            modifier = Modifier
                .height(LogoHeight)
                .widthIn(min = LogoMinWidth, max = LogoMaxWidth)
        )
    } else {
        Text(
            text = name,
            style = MaterialTheme.typography.headlineLarge.merge(shadow),
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FeedFactsRow(item: FeedItem, shadow: TextStyle, modifier: Modifier = Modifier) {
    val facts = remember(item.meta, item.candidate.year) {
        FeedInfoFormatter.facts(item.meta, item.candidate.year)
    }
    val style = MaterialTheme.typography.labelMedium.merge(shadow)
    val secondary = NuvioTheme.colors.TextSecondary
    val seasonsText = facts.seasons?.let { pluralStringResource(R.plurals.trailer_feed_seasons, it, it) }
    val textParts = listOfNotNull(facts.year?.toString(), facts.runtime, seasonsText)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    ) {
        FeedTypeBadge(facts.type)
        textParts.forEach { part ->
            FactDot()
            Text(part, style = style, color = secondary, maxLines = 1)
        }
        facts.imdbRating?.let { rating ->
            FactDot()
            FeedImdbRating(rating, style)
        }
        FeedWatchedBadge(badge = item.badge, modifier = Modifier.padding(start = NuvioTheme.spacing.xs))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FeedTypeBadge(type: FeedTypeLabel) {
    val label = stringResource(
        when (type) {
            FeedTypeLabel.MOVIE -> R.string.trailer_feed_type_movie
            FeedTypeLabel.SERIES -> R.string.trailer_feed_type_series
        }
    )
    Text(
        text = label,
        modifier = Modifier
            .background(NuvioTheme.colors.TextPrimary, RoundedCornerShape(6.dp))
            .padding(horizontal = NuvioTheme.spacing.sm, vertical = NuvioTheme.spacing.xs),
        style = MaterialTheme.typography.labelMedium,
        color = NuvioTheme.colors.TextInverse,
        maxLines = 1
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FeedImdbRating(rating: String, style: TextStyle) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ImdbRatingSourceLabel(
            logoModifier = Modifier.size(width = ImdbLogoWidth, height = ImdbLogoHeight),
            textStyle = style,
            textColor = NuvioTheme.colors.TextSecondary
        )
        Text(rating, style = style, color = NuvioTheme.colors.TextSecondary)
    }
}

@Composable
private fun FactDot() {
    Box(
        modifier = Modifier
            .size(DotSize)
            .background(NuvioTheme.colors.TextTertiary, CircleShape)
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun FeedGenresLine(genres: List<String>, shadow: TextStyle) {
    val context = LocalContext.current
    val text = remember(genres, context) {
        FeedInfoFormatter.genres(genres).joinToString(" • ") { localizedGenreLabel(context, it) }
    }
    if (text.isEmpty()) return
    Text(
        text = text,
        modifier = Modifier.padding(top = NuvioTheme.spacing.sm),
        style = MaterialTheme.typography.labelMedium.merge(shadow),
        color = NuvioTheme.colors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
