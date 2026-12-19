package com.nikhil.niktv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.niktv.model.FavoriteKind
import com.nikhil.niktv.model.WatchedSeries

internal fun List<WatchedSeries>.newEpisodeIds(profile: String, seriesId: String): Set<String> =
    asSequence().filter { it.profileKey == profile && it.series.id == seriesId }
        .flatMap { it.newEpisodes }.mapTo(mutableSetOf()) { it.id }

internal fun NikTvState.lastSeriesEpisode(profile: String, seriesId: String) =
    recentlyPlayed.firstOrNull { it.profileKey == profile && it.kind == FavoriteKind.SERIES &&
        (it.media.id == seriesId || it.series?.id == seriesId) }?.lastPlayed

/** An opaque label stays readable on bright artwork and leaves the focus outline independent. */
@Composable
internal fun EpisodeViewingStatus(remaining: String?, lastWatched: Boolean, isNew: Boolean = false,
    compact: Boolean = false, stacked: Boolean = false) {
    val watched = remaining == "Watched"
    val background = when {
        lastWatched -> Color(0xFFAB1839)
        watched -> Color(0xFF414C60)
        remaining != null -> Color(0xFF1757A3)
        isNew -> Color(0xFF006950)
        else -> return
    }
    val label = when {
        lastWatched && remaining != null && !watched ->
            "Last watched" + (if (stacked) "\n" else " · ") + remaining
        lastWatched && watched && stacked -> "Last watched\nCompleted"
        lastWatched -> "Last watched"
        else -> remaining ?: "New"
    }
    val icon = when {
        watched -> Icons.Default.Check
        lastWatched -> Icons.Default.History
        remaining != null -> Icons.Default.Schedule
        else -> null
    }
    Row(Modifier.background(background, RoundedCornerShape(5.dp))
        .padding(horizontal = if (stacked) 4.dp else 6.dp, vertical = if (compact) 1.dp else 2.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null && !stacked) Icon(icon, "Watched".takeIf { watched && lastWatched }, Modifier.size(if (compact) 11.dp else 13.dp), tint = Color.White)
        val size = if (compact && !stacked) 11.sp else 12.sp
        BasicText(label, style = MaterialTheme.typography.labelSmall.copy(
            color = Color.White, fontWeight = FontWeight.Bold, letterSpacing = 0.sp,
            fontSize = size, lineHeight = if (compact && !stacked) 12.sp else 14.sp),
            maxLines = if (stacked) 2 else 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = size, stepSize = .5.sp))
    }
}
