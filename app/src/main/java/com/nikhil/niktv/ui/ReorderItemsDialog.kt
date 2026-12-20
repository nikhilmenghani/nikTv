package com.nikhil.niktv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private class OrderDrag(val id: String, val original: List<OrderChoice>, val height: Int,
    val grabOffset: Float, initialY: Float) {
    var y by mutableFloatStateOf(initialY)
    fun topIn(viewportHeight: Int) =
        (y - grabOffset).coerceIn(0f, (viewportHeight - height).coerceAtLeast(0).toFloat())
}

/** Stable row keys keep focus on the moved item, including at the first/last boundary. */
@Composable
internal fun ReorderItemsDialog(title: String, choices: List<OrderChoice>, close: () -> Unit,
    save: suspend (List<String>) -> Unit) {
    val available = remember { choices.distinctBy { it.id } }
    var ordered by remember { mutableStateOf(available) }
    var moving by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val maxHeight = (LocalConfiguration.current.screenHeightDp * .88f).dp
    val list = rememberLazyListState()
    var drag by remember { mutableStateOf<OrderDrag?>(null) }
    val haptics = LocalHapticFeedback.current
    fun cancelDrag() {
        val interrupted = drag ?: return
        drag = null
        ordered = interrupted.original
    }
    fun updateDrag(held: OrderDrag) {
        val layout = list.layoutInfo
        val rows = layout.visibleItemsInfo
        val from = ordered.indexOfFirst { it.id == held.id }
        // Work in lazy-list coordinates. Wait for a pending move to be measured
        // before crossing another neighbour, including variable-height rows.
        if (from < 0 || rows.none { it.key == held.id && it.index == from }) return
        val top = held.topIn(layout.viewportSize.height) + layout.viewportStartOffset
        val to = rows.lastOrNull { it.index > from && top + held.height > it.offset + it.size / 2f }
            ?: rows.firstOrNull { it.index < from && top < it.offset + it.size / 2f }
            ?: return
        ordered = ordered.toMutableList().apply { add(to.index, removeAt(from)) }
        list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
    }
    fun dropRow() {
        val held = drag ?: return
        drag = null
        // The final slot may be partly outside the viewport after edge scrolling.
        scope.launch {
            withFrameNanos { }
            if (drag != null) return@launch
            val layout = list.layoutInfo
            val row = layout.visibleItemsInfo.firstOrNull { it.key == held.id } ?: return@launch
            val start = layout.viewportStartOffset + layout.beforeContentPadding
            val end = layout.viewportEndOffset - layout.afterContentPadding
            when {
                row.offset < start -> list.scrollBy((row.offset - start).toFloat())
                row.offset + row.size > end -> list.scrollBy((row.offset + row.size - end).toFloat())
            }
        }
    }
    val edge = with(LocalDensity.current) { 52.dp.toPx() }
    LaunchedEffect(drag) {
        val held = drag ?: return@LaunchedEffect
        var lastFrame = withFrameNanos { it }
        while (drag === held) {
            val frame = withFrameNanos { it }
            if (drag !== held) break
            val seconds = (frame - lastFrame).coerceAtMost(50_000_000L) / 1_000_000_000f
            lastFrame = frame
            val height = list.layoutInfo.viewportSize.height
            val band = minOf(edge, height / 3f)
            val distance = when {
                held.y < band -> held.y - band
                held.y > height - band -> held.y - (height - band)
                else -> 0f
            }
            if (distance != 0f) list.scrollBy(distance.coerceIn(-band, band) * 12f * seconds)
            if (drag === held) updateDrag(held)
        }
    }
    val firstFocus = remember { FocusRequester() }
    val moveFocus = remember { FocusRequester() }
    val rowFocus = remember { available.associate { it.id to FocusRequester() } }
    var beforePickup by remember { mutableStateOf(available) }
    var dropping by remember { mutableStateOf(false) }
    var entered by remember { mutableStateOf(false) }
    fun finishMoving(undo: Boolean = false) {
        val id = moving ?: return
        if (dropping) return
        dropping = true
        if (undo) ordered = beforePickup
        val index = ordered.indexOfFirst { it.id == id }
        val layout = list.layoutInfo
        val slot = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if (slot == null || slot.offset < layout.viewportStartOffset ||
            slot.offset + slot.size > layout.viewportEndOffset) {
            list.requestScrollToItem(index)
        } else if (undo) {
            list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        }
        scope.launch {
            // Undo can bring a recycled row back from several pages away.
            snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.index == index && it.key == id } }.first { it }
            if (moving == id && rowFocus.getValue(id).requestFocus()) moving = null
            dropping = false
        }
    }
    fun startMoving(id: String) {
        if (dropping) return
        beforePickup = ordered
        moving = id
        scope.launch {
            withFrameNanos { }
            if (moving == id && !dropping) moveFocus.requestFocus()
        }
    }
    fun move(id: String, delta: Int) {
        if (saving || dropping || drag != null) return
        val index = ordered.indexOfFirst { it.id == id }
        val destination = index + delta
        if (index < 0 || destination !in ordered.indices) return
        val visible = list.layoutInfo.visibleItemsInfo.filter {
            it.offset >= list.layoutInfo.viewportStartOffset && it.offset + it.size <= list.layoutInfo.viewportEndOffset
        }
        val first = list.firstVisibleItemIndex
        val offset = list.firstVisibleItemScrollOffset
        ordered = ordered.toMutableList().apply { add(destination, removeAt(index)) }
        // Index anchoring prevents LazyColumn from following a moved first key and
        // hiding its new predecessor. Keep a moved focused row composed at the edges.
        when {
            destination < first -> list.requestScrollToItem(destination)
            destination > (visible.lastOrNull()?.index ?: destination) ->
                list.requestScrollToItem((destination - visible.size.coerceAtLeast(1) + 1).coerceAtLeast(0))
            else -> list.requestScrollToItem(first, offset)
        }
    }
    fun dismiss() { if (!saving) close() }
    NikContentSheet(onDismissRequest = { if (drag != null) cancelDrag() else if (moving != null) finishMoving(undo = true) else dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = moving == null && drag == null && !saving),
        sheetMaxWidth = 660.dp) {
        // Observe the dialog's window: never request focus while the background owns it.
        val dialogFocused = LocalWindowInfo.current.isWindowFocused
        val inputMode = LocalInputModeManager.current.inputMode
        LaunchedEffect(dialogFocused, inputMode) {
            if (!entered && dialogFocused && inputMode == InputMode.Keyboard && available.isNotEmpty()) {
                withFrameNanos { }
                entered = firstFocus.requestFocus()
            }
        }
        BackHandler(moving != null) { finishMoving(undo = true) }
        BackHandler(drag != null) { cancelDrag() }
        Surface(Modifier.fillMaxWidth().heightIn(max = maxHeight),
            color = Color.Transparent,
            contentColor = Color.White) {
            // Lazy rows may be disposed as their indices cross the viewport. This
            // continuously mounted target owns keyboard focus for the entire move.
            Column(Modifier.padding(16.dp).focusRequester(moveFocus)
                .focusProperties { canFocus = moving != null }
                .onPreviewKeyEvent { event ->
                    val id = moving
                    // Handle the first direction even during the handoff to the controller.
                    if (id == null || saving) false else when (event.key) {
                        Key.DirectionUp -> { if (event.type == KeyEventType.KeyDown) move(id, -1); true }
                        Key.DirectionDown -> { if (event.type == KeyEventType.KeyDown) move(id, 1); true }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionLeft, Key.DirectionRight -> {
                            if (event.type == KeyEventType.KeyUp) finishMoving(); true
                        }
                        else -> false
                    }
                }.semantics { moving?.let { id -> contentDescription = "Moving ${available.first { it.id == id }.title}" } }
                .focusable(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text(when {
                    moving != null -> "Moving ${ordered.indexOfFirst { it.id == moving } + 1} of ${ordered.size}  ·  OK to drop  ·  Back to undo"
                    inputMode == InputMode.Touch -> "Hold and drag a row to reorder, or use the arrows."
                    else -> "OK to pick up  ·  Up/Down to move  ·  OK to drop"
                },
                    color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
                // Reserve two label lines for every row, including at larger system font sizes.
                val labelLine = MaterialTheme.typography.bodyMedium.lineHeight
                val rowHeight = with(LocalDensity.current) { (labelLine.toDp() * 2 + 12.dp).coerceAtLeast(52.dp) }
                StableTileFocusViewport {
                    // Own the gesture on the list, so recycling a row cannot cancel a long drag.
                    LazyColumn(Modifier.weight(1f, fill = false).pointerInput(list, saving) {
                        if (saving || available.size < 2) return@pointerInput
                        detectDragGesturesAfterLongPress(
                            onDragStart = { point ->
                                val layout = list.layoutInfo
                                val y = point.y + layout.viewportStartOffset
                                val row = layout.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }
                                if (row != null && !dropping) {
                                    moving = null
                                    drag = OrderDrag(row.key as String, ordered, row.size, y - row.offset, point.y)
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            },
                            onDrag = { change, _ ->
                                drag?.let { held ->
                                    change.consume()
                                    held.y = change.position.y
                                    updateDrag(held)
                                }
                            },
                            onDragEnd = ::dropRow,
                            onDragCancel = { cancelDrag() }
                        )
                    }, state = list, userScrollEnabled = drag == null && !dropping, contentPadding = PaddingValues(3.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(ordered, key = { _, choice -> choice.id }) { index, choice ->
                            val held = drag?.takeIf { it.id == choice.id }
                            val rowShape = RoundedCornerShape(12.dp)
                            Row(Modifier.fillMaxWidth().height(rowHeight).then(if (held == null) Modifier else Modifier.zIndex(1f)
                                .graphicsLayer {
                                    val layout = list.layoutInfo
                                    val row = layout.visibleItemsInfo.firstOrNull { it.key == held.id }
                                    if (row != null) translationY = held.topIn(layout.viewportSize.height) +
                                        layout.viewportStartOffset - row.offset
                                }.background(NikColors.surface, rowShape)), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OrderAction(onClick = {
                                    if (drag == null && !saving) {
                                        if (moving == choice.id) finishMoving() else startMoving(choice.id)
                                    }
                                }, modifier = Modifier.weight(1f).fillMaxHeight()
                                    .focusRequester(rowFocus.getValue(choice.id))
                                    .then(if (choice.id == available.firstOrNull()?.id) Modifier.focusRequester(firstFocus) else Modifier)
                                    .semantics { selected = moving == choice.id; contentDescription = "Arrange ${choice.title}" },
                                    shape = rowShape, emphasized = moving == choice.id || held != null,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                                    BasicText("${index + 1}", Modifier.width(28.dp), style = MaterialTheme.typography.bodyMedium.copy(color = SettingsMuted))
                                    BasicText(choice.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium.copy(color = Color.White))
                                    if (moving == choice.id) OrderIcon(Icons.Default.SwapVert, "Moving", Color.White)
                                    else OrderIcon(Icons.Default.DragHandle, null, SettingsMuted)
                                }
                                // Boundary controls remain mounted and focusable; pressing them is a no-op.
                                // Disabling a focused arrow would send focus to another control after a move.
                                OrderAction({ move(choice.id, -1) }, Modifier.width(48.dp).fillMaxHeight()
                                    .semantics { contentDescription = "Move ${choice.title} up" },
                                    contentPadding = PaddingValues(0.dp), shape = RoundedCornerShape(12.dp)) {
                                    OrderIcon(Icons.Default.KeyboardArrowUp, null, if (index > 0) Color.White else SettingsMuted.copy(alpha = .35f))
                                }
                                OrderAction({ move(choice.id, 1) }, Modifier.width(48.dp).fillMaxHeight()
                                    .semantics { contentDescription = "Move ${choice.title} down" },
                                    contentPadding = PaddingValues(0.dp), shape = RoundedCornerShape(12.dp)) {
                                    OrderIcon(Icons.Default.KeyboardArrowDown, null, if (index < ordered.lastIndex) Color.White else SettingsMuted.copy(alpha = .35f))
                                }
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NikTvSecondaryActionButton(::dismiss, Modifier.weight(1f), enabled = !saving) { Text("Cancel") }
                    NikTvPrimaryActionButton({
                        if (!saving && drag == null) {
                            saving = true; error = null
                            scope.launch {
                                try { save(ordered.map { it.id }); close() }
                                catch (failure: Exception) {
                                    if (failure is kotlinx.coroutines.CancellationException) throw failure
                                    error = "Could not save order. Try again."; saving = false
                                }
                            }
                        }
                    }, Modifier.weight(1f)) {
                        if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text("Apply")
                    }
                }
            }
        }
    }
}

/** Same action geometry/colors as NikTvActionSurface, using foundation nodes in
 * relocating lazy items. Material3 ChildSemanticsNode currently crashes when
 * its observed semantics invalidate after a reordered item detaches. */
@Composable
private fun OrderAction(onClick: () -> Unit, modifier: Modifier = Modifier, emphasized: Boolean = false,
    shape: RoundedCornerShape = RoundedCornerShape(12.dp), contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable RowScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(modifier.onFocusChanged { focused = it.isFocused }.clip(shape)
        .background(when {
            emphasized -> NikColors.primary.copy(alpha = .28f)
            focused -> Color(0xFF303A49)
            else -> Color.White.copy(alpha = .055f)
        }, shape)
        .border(if (focused || emphasized) 2.dp else 1.dp,
            if (focused || emphasized) Color(0xFFE7E9EF) else Color.White.copy(alpha = .14f), shape)
        .semantics(mergeDescendants = true) { role = Role.Button }
        .clickable(role = Role.Button, onClick = onClick)
        .defaultMinSize(minHeight = 44.dp).padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, content = content)
}

@Composable
private fun OrderIcon(vector: ImageVector, description: String?, tint: Color) {
    Image(vector, description, Modifier.size(20.dp), colorFilter = ColorFilter.tint(tint))
}
