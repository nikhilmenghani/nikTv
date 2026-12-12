package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/** Nested option groups share the sheet's surface instead of drawing a second dialog. */
internal val LocalNikBottomSheet = staticCompositionLocalOf { false }

/** Selection/settings sheets keep their title and actions visible while the body scrolls. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NikChoiceSheet(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    properties: DialogProperties = DialogProperties(),
    scrollBody: Boolean = true,
    sheetMaxWidth: Dp = tileActionSheetWidth()
) {
    TileOptionsSheet(onDismissRequest, maxHeightFraction = .92f, sheetMaxWidth = sheetMaxWidth,
        scrollContent = false, modifier = modifier, properties = properties) {
        CompositionLocalProvider(LocalNikBottomSheet provides true) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    icon?.invoke()
                    Box(Modifier.weight(1f)) {
                        ProvideTextStyle(MaterialTheme.typography.titleMedium.copy(color = Color.White)) { title() }
                    }
                }
                HorizontalDivider(color = Color(0xFF343945))
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)
                    .then(if (scrollBody) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
                    ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(color = Color.White)) { text() }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dismissButton?.invoke()
                    confirmButton()
                }
            }
        }
    }
}

/** A bounded bottom-sheet window for richer editors and independently scrolling lists. */
@Composable
internal fun NikContentSheet(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    sheetMaxWidth: Dp = tileActionSheetWidth(),
    containerColor: Color = Color(0xF51D222D),
    content: @Composable () -> Unit
) {
    TileOptionsSheet(onDismissRequest, maxHeightFraction = .94f, sheetMaxWidth = sheetMaxWidth,
        scrollContent = false, properties = properties, contentPadding = PaddingValues(0.dp), containerColor = containerColor) {
        CompositionLocalProvider(LocalNikBottomSheet provides true) { content() }
    }
}

/** Menus use the same action surface as Continue Watching, without an anchored popup window. */
@Composable
internal fun NikMenuSheet(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Options",
    initialFocus: androidx.compose.ui.focus.FocusRequester? = null,
    scrollContent: Boolean = true,
    sheetWidth: Dp = actionOptionsSheetWidth(),
    content: @Composable ColumnScope.() -> Unit
) {
    if (!expanded) return
    if (scrollContent) {
        val entry = initialFocus ?: remember { androidx.compose.ui.focus.FocusRequester() }
        val closeEntry = remember { androidx.compose.ui.focus.FocusRequester() }
        ProgressiveOptionsSheet(onDismissRequest,
            modifier = modifier.initialFocusEntry(entry, enabled = playerUsesDirectionalInput(), fallback = closeEntry),
            bodyFocus = entry.takeIf { initialFocus == null },
            maxWidth = sheetWidth,
            header = {
                Box(Modifier.fillMaxWidth()) {
                    Text(title, Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(end = 48.dp),
                        style = MaterialTheme.typography.titleMedium)
                    TileSheetCloseButton(onDismissRequest, Modifier.align(Alignment.TopEnd)
                        .then(Modifier.focusRequester(closeEntry)), label = "Close $title", size = 40.dp)
                }
            }, content = { content() })
        return
    }
    TileOptionsSheet(onDismissRequest, maxHeightFraction = .92f, sheetMaxWidth = sheetWidth,
        scrollContent = false, modifier = modifier.then(initialFocus?.let { Modifier.initialFocusEntry(it, enabled = playerUsesDirectionalInput()) } ?: Modifier)) {
        CompositionLocalProvider(LocalNikBottomSheet provides true) {
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(end = 48.dp), contentAlignment = Alignment.CenterStart) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                    }
                    HorizontalDivider(color = Color(0xFF343945))
                    if (scrollContent) AdaptiveSheetActions(Modifier.fillMaxWidth().weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())) { content() }
                    else BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        CompositionLocalProvider(LocalTileActionWidth provides maxWidth) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
                        }
                    }
                }
                // Compose Close after the options so automatic entry starts in the
                // list, while its visual position remains in the sheet header.
                TileSheetCloseButton(onDismissRequest, Modifier.align(Alignment.TopEnd), label = "Close $title", size = 40.dp)
            }
        }
    }
}
