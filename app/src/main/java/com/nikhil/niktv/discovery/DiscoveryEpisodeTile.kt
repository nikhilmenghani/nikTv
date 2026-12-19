package com.nikhil.niktv.discovery

import com.nikhil.niktv.discovery.components.*

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nikhil.niktv.data.thumbnailArtworkUrl
import com.nikhil.niktv.ui.remoteCombinedClickable
import com.nikhil.niktv.ui.EpisodeViewingStatus
import com.nikhil.niktv.ui.usesShortWideLayout
import com.nikhil.niktv.ui.isTvLikeDevice
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.interaction.MutableInteractionSource

internal val LocalSeriesArtworkGlass = staticCompositionLocalOf { false }

/** Shared landscape episode treatment. Provider-specific actions remain with the caller. */
@Composable
internal fun DiscoveryEpisodeTile(title: String, artwork: String?, label: String, metadata: String,
    modifier: Modifier = Modifier, progress: Float? = null, remaining: String? = null,
    resume: Boolean = false, listView: Boolean = false, overview: String? = null, compactList: Boolean = false,
    portrait: Boolean = false, isNew: Boolean = false, downloadMedia: com.nikhil.niktv.model.MediaItem? = null,
    onFocus: () -> Unit = {}, onClick: () -> Unit, onLongClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    val television = LocalContext.current.isTvLikeDevice(configuration)
    val shortWide = configuration.usesShortWideLayout(television)
    val compactTvList = compactList && television
    val compact = configuration.screenWidthDp < 600
    val shape = com.nikhil.niktv.ui.NikDesign.episodeShape
    val showFocus = com.nikhil.niktv.ui.actionFocusVisible(focused)
    Surface(modifier.then(if (compactList) Modifier.fillMaxHeight() else Modifier)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
        .remoteCombinedClickable(onClick = onClick, onLongClick = onLongClick,
            interactionSource = remember { MutableInteractionSource() }, showIndication = false),
        shape = shape, color = if (showFocus) com.nikhil.niktv.ui.NikDesign.episodeFocusedSurface else com.nikhil.niktv.ui.NikDesign.episodeSurface,
        border = BorderStroke(if (showFocus) 2.dp else 1.dp,
            Color.White.copy(alpha = if (showFocus) .95f else .15f))) {
        val image: @Composable (Modifier) -> Unit = { imageModifier ->
            Box(imageModifier.aspectRatio(16f / 9f).clip(shape).background(Color(0xFF222936)), contentAlignment = Alignment.Center) {
                if (artwork.isNullOrBlank()) Icon(Icons.Default.Movie, null, tint = Color.Gray)
                else AsyncImage(thumbnailArtworkUrl(artwork, 342), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                if (!listView) downloadMedia?.let { com.nikhil.niktv.ui.MediaDownloadBadge(it,
                    Modifier.align(Alignment.TopEnd).padding(3.dp)) }
                progress?.takeIf { it > 0 }?.let {
                    LinearProgressIndicator(progress = { it.coerceIn(0f, 1f) }, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                        color = Color(0xFFE50925), trackColor = Color(0xFF4B4F58), drawStopIndicator = {})
                }
            }
        }
        if (portrait) Box(Modifier.fillMaxSize()) {
            // Artwork can be bright directly behind the caption. Keep the fade
            // gentle and give the glyphs a small, density-scaled contrast halo.
            val captionStyle = LocalTextStyle.current.copy(shadow = with(LocalDensity.current) {
                Shadow(Color.Black.copy(alpha = .85f), Offset(0f, 1.dp.toPx()), 3.dp.toPx())
            })
            if (!artwork.isNullOrBlank()) AsyncImage(thumbnailArtworkUrl(artwork, 342), null,
                Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Default.Movie, null, Modifier.align(Alignment.Center), tint = Color.Gray)
            // On short cards the episode number can sit well above the midpoint.
            // Anchor the fade to the four text lines, status slot and spacing.
            Box(Modifier.matchParentSize().drawWithCache {
                val captionHeight = (78.dp * fontScale.coerceAtLeast(1f) + 22.dp).toPx()
                val start = (1f - captionHeight / size.height.coerceAtLeast(1f)).coerceIn(.12f, .55f)
                val fade = Brush.verticalGradient(
                    0f to Color.Transparent, start * .5f to Color(0x35090B10),
                    start to Color(0x98090B10), .75f to Color(0xBD090B10), 1f to Color(0xE0090B10))
                onDrawBehind { drawRect(fade) }
            })
            downloadMedia?.let { com.nikhil.niktv.ui.MediaDownloadBadge(it,
                Modifier.align(Alignment.TopEnd).padding(4.dp)) }
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, color = Color.White, style = captionStyle, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
                Text(title, color = Color.White, fontSize = 10.sp, lineHeight = 12.sp,
                    style = captionStyle, fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(metadata.ifBlank { " " }, color = Color(0xFFB9BDC7), fontSize = 10.sp,
                    style = captionStyle, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.fillMaxWidth().height(30.dp * scale)) {
                    EpisodeViewingStatus(remaining, resume, isNew, compact = true, stacked = true)
                }
            }
            progress?.takeIf { it > 0 }?.let {
                LinearProgressIndicator(progress = { it.coerceIn(0f, 1f) },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                    color = Color(0xFFE50925), trackColor = Color(0xFF4B4F58), drawStopIndicator = {})
            }
        } else if (listView) Row(Modifier.padding(if (shortWide || compactList) 5.dp else 10.dp), horizontalArrangement = Arrangement.spacedBy(if (shortWide) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            image(Modifier.width(if (shortWide || compactList) 64.dp else 104.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (shortWide || compactList) 2.dp else 4.dp)) {
                Text(com.nikhil.niktv.data.readableEpisodeTitle(title), Modifier.fillMaxWidth(), color = Color.White, style = if (shortWide || compactList) MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 14.sp) else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = if (shortWide || compactTvList) 1 else 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(label.takeIf(String::isNotBlank), metadata.takeIf(String::isNotBlank),
                    overview?.takeIf { shortWide && it.isNotBlank() }).joinToString(" · "),
                    color = Color(0xFFB9BDC7), style = if (shortWide || compactList) MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp) else MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        EpisodeViewingStatus(remaining, resume, isNew, compact = shortWide || compactList)
                    }
                    downloadMedia?.let { com.nikhil.niktv.ui.MediaDownloadBadge(it, compact = true) }
                }
                if (!shortWide && !compactList && !overview.isNullOrBlank()) Text(overview, color = Color(0xFFB9BDC7),
                    style = MaterialTheme.typography.bodySmall, maxLines = if (compact) 2 else 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.PlayArrow, null, Modifier.size(if (shortWide) 18.dp else 24.dp), tint = Color.White)
        } else Column {
            image(Modifier.fillMaxWidth())
            Column(Modifier.padding(if (shortWide || compactList) 5.dp else 10.dp), verticalArrangement = Arrangement.spacedBy(if (shortWide) 2.dp else 5.dp)) {
                Text(label, color = Color(0xFFB9BDC7), style = if (shortWide) MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp) else MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(title, color = Color.White, style = if (shortWide) MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp, lineHeight = 14.sp) else MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
                Text(metadata.ifBlank { " " }, color = Color(0xFFB9BDC7),
                    style = if (shortWide) MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp) else MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Every card reserves one status line, including unwatched episodes.
                // A watch/progress update must not change the grid's card geometry.
                val statusHeight = if (shortWide) (14f * LocalDensity.current.fontScale.coerceAtLeast(1f)).dp
                    else with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }.coerceAtLeast(18.dp)
                Box(Modifier.fillMaxWidth().height(statusHeight), contentAlignment = Alignment.CenterStart) {
                    EpisodeViewingStatus(remaining, resume, isNew, compact = shortWide || compact)
                }
            }
        }
    }
}
