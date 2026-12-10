package com.nikhil.niktv.discovery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.nikhil.niktv.data.thumbnailArtworkUrl
import com.nikhil.niktv.ui.*

/** Both collections share a footprint; metadata never changes sheet or card height. */
internal data class SeriesExtrasCardSize(val width: Dp, val imageHeight: Dp, val height: Dp,
    val bodyHeight: Dp, val grid: Boolean)
internal val LocalSeriesExtrasCardSize = staticCompositionLocalOf<SeriesExtrasCardSize?> { null }

@Composable
internal fun seriesExtrasCardSize(availableWidth: Dp, maxBodyHeight: Dp): SeriesExtrasCardSize {
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val grid = config.usesSeriesPhoneLayout(LocalContext.current.isTvLikeDevice(config))
    val width = if (grid) (availableWidth - 20.dp) / 2 else 132.dp * density.fontScale.coerceIn(1f, 1.5f)
    val textHeight = with(density) { 17.sp.toDp() * 2 + 15.sp.toDp() } + 30.dp
    val imageHeight = ((width - 16.dp) * 1.15f).coerceAtMost((maxBodyHeight - textHeight - 8.dp).coerceAtLeast(24.dp))
    val height = imageHeight + textHeight
    return SeriesExtrasCardSize(width, imageHeight, height,
        if (grid) (height * 2 + 20.dp).coerceAtMost(maxBodyHeight) else height + 8.dp, grid)
}

@Composable
internal fun SeriesExtrasCard(title: String, subtitle: String, artwork: String?, person: Boolean,
    modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val dimensions = LocalSeriesExtrasCardSize.current ?: seriesExtrasCardSize(300.dp, 300.dp)
    val input = LocalInputModeManager.current.inputMode
    val window = LocalWindowInfo.current.isWindowFocused
    val context = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    var imageFailed by remember(artwork) { mutableStateOf(false) }
    val showFocus = focused && input == InputMode.Keyboard && window
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.width(dimensions.width).height(dimensions.height)
        .onFocusChanged { focused = it.isFocused }
        .semantics(mergeDescendants = true) { contentDescription = title }
        .clip(shape).background(if (showFocus) Color(0xFF343D4B) else Color(0xFF252D38))
        .border(if (showFocus) 2.dp else 1.dp, if (showFocus) Color.White else Color(0xFF424B59), shape)
        .remoteCombinedClickable(onClick, onLongClick, enabled = enabled, showIndication = false).padding(8.dp)) {
        Box(Modifier.fillMaxWidth().height(dimensions.imageHeight).clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF19202A)), contentAlignment = Alignment.Center) {
            AsyncImage(ImageRequest.Builder(context).data(if (person) artwork else thumbnailArtworkUrl(artwork, 342)).size(342, 456).build(),
                null, Modifier.fillMaxSize(), contentScale = if (person) ContentScale.Crop else ContentScale.Fit,
                onError = { imageFailed = true })
            if (artwork.isNullOrBlank() || imageFailed) Icon(if (person) Icons.Default.Person else Icons.Default.Movie,
                null, Modifier.size(32.dp), tint = Color(0xFF9DA7B6))
        }
        Spacer(Modifier.height(6.dp))
        Text(title, color = Color.White, fontSize = 13.sp, lineHeight = 17.sp,
            fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = Color(0xFFB4BDCB), fontSize = 11.sp, lineHeight = 15.sp,
            minLines = 1, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Portrait touch windows use two columns; wide windows keep one compact rail. */
@Composable
internal fun <T> SeriesExtrasCollection(items: List<T>, key: (T) -> String,
    requester: (Int, T) -> FocusRequester, content: @Composable (Int, T, Modifier) -> Unit) {
    val dimensions = requireNotNull(LocalSeriesExtrasCardSize.current)
    val close = LocalSeriesExtrasClose.current
    val rememberCard = LocalSeriesExtrasCardFocused.current
    val modifier = Modifier.fillMaxWidth().height(dimensions.bodyHeight)
    if (dimensions.grid) StableEpisodeGrid(items, 2, rememberLazyGridState(), key,
        requester = { requester(items.indexOf(it), it) }, preferredHeight = dimensions.height, fitRows = false,
        modifier = modifier, verticalGap = 12.dp, contentPadding = PaddingValues(4.dp)) { index, item, cell ->
        content(index, item, cell.focusRequester(requester(index, item)).onFocusChanged { if (it.isFocused) rememberCard(requester(index, item)) }.onPreviewKeyEvent {
            if (index < 2 && it.key == Key.DirectionUp) {
                if (it.type == KeyEventType.KeyDown) close?.requestFocus(); true
            } else false
        })
    } else LazyRow(modifier.onPreviewKeyEvent {
        if (it.key == Key.DirectionUp) { if (it.type == KeyEventType.KeyDown) close?.requestFocus(); true } else false
    }, contentPadding = PaddingValues(4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
            content(index, item, Modifier.focusRequester(requester(index, item)).onFocusChanged { if (it.isFocused) rememberCard(requester(index, item)) })
        }
    }
}


/** Original edge-to-edge Related poster, sized to the Cast footprint only. */
@Composable
internal fun SeriesRelatedPosterTile(title: String, subtitle: String, artwork: String?,
    modifier: Modifier = Modifier, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val dimensions = requireNotNull(LocalSeriesExtrasCardSize.current)
    DiscoveryPhoneMediaCard(title, artwork, subtitle, dimensions.width, wide = false,
        modifier = modifier, source = DiscoveryTileSource.TMDB, cardHeight = dimensions.height,
        directionalFocusOnly = true, onClick = onClick, onLongClick = onLongClick, onFocus = {})
}
