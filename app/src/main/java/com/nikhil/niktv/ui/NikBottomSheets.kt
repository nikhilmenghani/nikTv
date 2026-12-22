package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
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

internal object SheetStyle {
    val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val row = Color(0xFF151515)
    val outline = Color(0xFF363636)
    val selected = Color(0xFF2B080D)
    val accent = Color(0xFFFF2336)
    val focus = Color(0xFF333333)
    fun fill(focused: Boolean, chosen: Boolean = false) = when {
        chosen -> selected
        focused -> focus
        else -> row
    }
    fun edge(focused: Boolean, chosen: Boolean = false) = when {
        focused -> Color.White
        chosen -> accent
        else -> outline
    }
}

internal fun Modifier.sheetFrame() = clip(SheetStyle.shape).background(Color.Black)
    .border(1.dp, SheetStyle.outline, SheetStyle.shape)

@Composable
internal fun SheetTheme(content: @Composable () -> Unit) {
    val palette = MaterialTheme.colorScheme
    val colors = remember(palette) {
        palette.copy(background = Color.Black, surface = Color.Black, surfaceVariant = SheetStyle.row,
            primaryContainer = SheetStyle.selected, outlineVariant = SheetStyle.outline,
            surfaceContainer = SheetStyle.row, surfaceContainerLow = SheetStyle.row,
            surfaceContainerHigh = SheetStyle.row, surfaceContainerHighest = SheetStyle.row,
            onSurface = Color.White, onBackground = Color.White)
    }
    CompositionLocalProvider(LocalNikBottomSheet provides true) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}

/** Selection/settings sheets keep their title and actions visible while the body scrolls. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NikChoiceSheet(
    onDismissRequest: () -> Unit,
    confirmButton: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    properties: DialogProperties = DialogProperties(),
    scrollBody: Boolean = true,
    sheetMaxWidth: Dp = tileActionSheetWidth(),
    closeModifier: Modifier? = null,
    closeEnabled: Boolean = true
) {
    TileOptionsSheet(onDismissRequest, maxHeightFraction = .92f, sheetMaxWidth = sheetMaxWidth,
        scrollContent = false, modifier = modifier, properties = properties) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                icon?.invoke()
                Box(Modifier.weight(1f)) {
                    ProvideTextStyle(MaterialTheme.typography.titleMedium.copy(color = Color.White)) { title() }
                }
                if (closeModifier != null) TileSheetCloseButton(onDismissRequest, closeModifier,
                    label = "Close", size = 48.dp, enabled = closeEnabled)
            }
            HorizontalDivider(color = SheetStyle.outline)
            Box(Modifier.fillMaxWidth().weight(1f, fill = false)
                .then(if (scrollBody) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
                ProvideTextStyle(MaterialTheme.typography.bodyMedium.copy(color = Color.White)) { text() }
            }
            if (confirmButton != null || dismissButton != null) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                dismissButton?.invoke()
                confirmButton?.invoke()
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
    content: @Composable () -> Unit
) {
    TileOptionsSheet(onDismissRequest, maxHeightFraction = .94f, sheetMaxWidth = sheetMaxWidth,
        scrollContent = false, properties = properties, contentPadding = PaddingValues(0.dp)) {
        content()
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
                SheetTitleRow(title, onDismissRequest, Modifier.focusRequester(closeEntry))
            }, content = { content() })
        return
    }
    TileOptionsSheet(onDismissRequest, maxHeightFraction = .92f, sheetMaxWidth = sheetWidth,
        scrollContent = false, modifier = modifier.then(initialFocus?.let { Modifier.initialFocusEntry(it, enabled = playerUsesDirectionalInput()) } ?: Modifier)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SheetTitleRow(title, onDismissRequest)
            HorizontalDivider(color = SheetStyle.outline)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                CompositionLocalProvider(LocalTileActionWidth provides maxWidth) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
                }
            }
        }
    }
}

@Composable
internal fun SheetTitleRow(title: String, close: () -> Unit, closeModifier: Modifier = Modifier,
    label: String = "Close $title") {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        TileSheetCloseButton(close, closeModifier, label = label, size = 40.dp)
    }
}
