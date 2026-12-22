package com.nikhil.niktv.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun compactTileOptionsLayout(): Boolean {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val context = androidx.compose.ui.platform.LocalContext.current
    return configuration.mobileLandscapeFontRatio(context.isTvLikeDevice(configuration)) < 1f
}

@Composable
internal fun tileActionSheetWidth(): androidx.compose.ui.unit.Dp {
    val fraction = if (compactTileOptionsLayout()) .6f else .92f
    return (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * fraction).dp.coerceAtMost(560.dp)
}

/** Content-sized rows keep visual and remote/touch bounds inside the sheet. */
@Composable
internal fun TileActionSheet(title: String, close: () -> Unit, heading: String = "Tile options",
    content: @Composable ColumnScope.() -> Unit) {
    val menuEntry = remember { TileMenuEntry() }
    CompositionLocalProvider(LocalTileMenuEntry provides menuEntry) {
    ProgressiveOptionsSheet(close, modifier = Modifier.tileMenuEntry(menuEntry), bodyFocus = menuEntry.body,
        header = { TileSheetHeader(close, title, closeFocus = menuEntry.close, heading = heading) }, content = content)
    }
}

@Composable
internal fun TileSheetAction(label: String, icon: ImageVector?, modifier: Modifier = Modifier,
    enabled: Boolean = true, supportingText: String? = null, preferredEntry: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val directionalInput = playerUsesDirectionalInput()
    val showFocus = focused && directionalInput
    val shape = RoundedCornerShape(10.dp)
    Surface(onClick = onClick, enabled = enabled, shape = shape,
        modifier = (if (preferredEntry) modifier.preferredTileMenuAction() else modifier)
            .sheetActionCell().fillMaxWidth().onFocusChanged { focused = it.isFocused },
        color = SheetStyle.fill(showFocus),
        contentColor = if (enabled) Color.White else Color(0xFF7E8797),
        border = BorderStroke(if (showFocus) 2.dp else 1.dp, SheetStyle.edge(showFocus))) {
        // Tile action menus use concise titles with consistent row geometry.
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        Row(Modifier.heightIn(min = 48.dp * fontScale).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp))
            Text(label, Modifier.weight(1f), lineHeight = 17.sp, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (icon != Icons.Default.Close) Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = Color(0xFFADB5C5))
        }
    }
}

/** Popup actions keep their callbacks and accessibility labels in the sheet grid. */
@Composable
internal fun TileSheetGridAction(text: @Composable () -> Unit, onClick: () -> Unit,
    modifier: Modifier, width: androidx.compose.ui.unit.Dp, leadingIcon: (@Composable () -> Unit)?,
    trailingIcon: (@Composable () -> Unit)?, enabled: Boolean, selected: Boolean) {
    val compact = compactTileOptionsLayout()
    var focused by remember { mutableStateOf(false) }
    val directionalInput = playerUsesDirectionalInput()
    val showFocus = focused && directionalInput
    val shape = RoundedCornerShape(10.dp)
    Surface(onClick = onClick, enabled = enabled, shape = shape,
        modifier = modifier.sheetActionCell().fillMaxWidth().onFocusChanged { focused = it.isFocused }
            .semantics { this.selected = selected },
        color = SheetStyle.fill(showFocus, selected),
        contentColor = if (enabled) Color.White else Color(0xFF7E8797),
        border = BorderStroke(if (showFocus) 2.dp else 1.dp, SheetStyle.edge(showFocus, selected))) {
        Row(Modifier.heightIn(min = if (compact) 48.dp else 52.dp)
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 6.dp else 7.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
            leadingIcon?.let { Box(Modifier.size(if (compact) 18.dp else 22.dp), contentAlignment = Alignment.Center) { it() } }
            Box(Modifier.weight(1f)) {
                ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp)) { text() }
            }
            trailingIcon?.invoke()
        }
    }
}

@Composable
internal fun TileSheetHeader(close: () -> Unit, title: String? = null, closeFocus: FocusRequester? = null,
    heading: String = "Tile options") {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(heading, fontSize = if (title == null) 18.sp else 12.sp,
                fontWeight = if (title == null) FontWeight.SemiBold else FontWeight.Normal,
                color = if (title == null) Color.White else Color(0xFFADB5C5))
            if (title != null) {
                // Keep Close and the actions reachable even for exceptionally long filenames.
                val screen = LocalConfiguration.current
                val small = screen.screenWidthDp < 400 || screen.screenHeightDp < 460
                Text(title, Modifier.heightIn(max = screen.screenHeightDp.dp * .24f)
                    .verticalScroll(rememberScrollState()), fontSize = if (small) 16.sp else 18.sp,
                    lineHeight = if (small) 20.sp else 23.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        TileSheetCloseButton(close, closeFocus?.let { Modifier.focusRequester(it) } ?: Modifier)
    }
}

@Composable
internal fun TileSheetCloseButton(close: () -> Unit, modifier: Modifier = Modifier,
    label: String = "Close tile options", size: androidx.compose.ui.unit.Dp = 48.dp,
    easy: Boolean = LocalNikBottomSheet.current && LocalViewerLayout.current == com.nikhil.niktv.data.ViewerLayout.EASY,
    enabled: Boolean = true) {
    var focused by remember { mutableStateOf(false) }
    val directionalInput = playerUsesDirectionalInput()
    val showFocus = focused && directionalInput
    val shape = RoundedCornerShape(10.dp)
    val bounds = if (easy) Modifier.heightIn(min = size).widthIn(min = 72.dp) else Modifier.size(size)
    Surface(onClick = close, enabled = enabled, shape = shape,
        modifier = modifier.then(bounds).onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label },
        color = SheetStyle.fill(showFocus), contentColor = Color.White,
        border = BorderStroke(if (showFocus) 2.dp else 1.dp, SheetStyle.edge(showFocus))) {
        Box(contentAlignment = Alignment.Center) {
            if (easy) Text("Close", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge)
            else Icon(Icons.Default.Close, null, Modifier.size(22.dp))
        }
    }
}
