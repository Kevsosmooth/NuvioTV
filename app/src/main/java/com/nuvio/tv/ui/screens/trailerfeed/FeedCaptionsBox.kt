package com.nuvio.tv.ui.screens.trailerfeed

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme

private const val SLIDE_MS = 300
private const val BOX_ALPHA = 0.85f

/**
 * Solid dark caption box above the progress bar. While the info panel shows it sits to the
 * right of it ([besidePanelStart]); otherwise it is centred across the screen.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FeedCaptionsBox(
    text: String,
    infoVisible: Boolean,
    besidePanelStart: Dp,
    modifier: Modifier = Modifier
) {
    val edge = NuvioTheme.spacing.xxxl
    val start by animateDpAsState(
        targetValue = if (infoVisible) besidePanelStart else edge,
        animationSpec = tween(SLIDE_MS),
        label = "feedCaptionsStart"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = start, end = edge),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            modifier = Modifier
                .background(NuvioPrimitives.black.copy(alpha = BOX_ALPHA), RoundedCornerShape(6.dp))
                .padding(horizontal = NuvioTheme.spacing.md, vertical = 6.dp),
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 26.sp),
            color = NuvioTheme.colors.TextPrimary,
            textAlign = TextAlign.Center
        )
    }
}
