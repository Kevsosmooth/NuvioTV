package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

private val ChipMaxWidth = 260.dp
private const val CHIP_ALPHA = 0.8f

/** Small top-right label naming the next trailer, so it hides almost no video. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FeedUpNextChip(name: String, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.trailer_feed_up_next, name),
        modifier = modifier
            .widthIn(max = ChipMaxWidth)
            .background(NuvioTheme.colors.Background.copy(alpha = CHIP_ALPHA), RoundedCornerShape(NuvioTheme.spacing.md))
            .padding(horizontal = NuvioTheme.spacing.md, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium,
        color = NuvioTheme.colors.TextSecondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
