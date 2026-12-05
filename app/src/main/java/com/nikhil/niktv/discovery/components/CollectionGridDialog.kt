package com.nikhil.niktv.discovery.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.nikhil.niktv.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal data class CollectionGridChoice(val id: String, val label: String, val selected: Boolean,
    val section: String = "", val multiple: Boolean = false, val choose: () -> Unit)
internal data class CollectionGridAction(val label: String, val primary: Boolean = false,
    val enabled: Boolean = true, val click: () -> Unit)
private data class CollectionGridRow(val key: String, val heading: String? = null,
    val choices: List<CollectionGridChoice> = emptyList())

/** Fixed header/footer and real lazy rows: no oversized item containing a whole category. */
@Composable
internal fun CollectionGridDialog(title: String, subtitle: String, icon: ImageVector,
    choices: List<CollectionGridChoice>, initial: String?, close: () -> Unit,
    actions: List<CollectionGridAction>) {
    val config = LocalConfiguration.current
    val columns = if (config.usesPhoneLayout(LocalContext.current.isTvLikeDevice(config))) 1 else 2
    val rows = remember(choices, columns) { buildList {
        choices.groupBy { it.section }.forEach { (section, values) ->
            if (section.isNotEmpty()) add(CollectionGridRow("heading:$section", section))
            values.chunked(columns).forEach { add(CollectionGridRow("row:${it.first().id}", choices = it)) }
        }
    } }
    val ids = choices.map { it.id }
    val mountedTargets = remember { mutableMapOf<String, FocusRequester>() }
    val targets = remember(ids, mountedTargets) {
        ids.associateWith { mountedTargets.getOrPut(it) { FocusRequester() } }
    }
    val footers = remember(actions.size) { List(actions.size) { FocusRequester() } }
    // AlertDialog may keep its footer composition while the lazy body updates.
    // Event callbacks must resolve the current catalogue, not their opening snapshot.
    val currentRows by rememberUpdatedState(rows)
    val currentTargets by rememberUpdatedState(targets)
    val selected = initial?.takeIf { it in ids } ?: ids.firstOrNull()
    val startRow = rows.indexOfFirst { row -> row.choices.any { it.id == selected } }.coerceAtLeast(0)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = startRow)
    val scope = rememberCoroutineScope()
    val moveJob = remember { arrayOfNulls<Job>(1) }
    val pending = remember { arrayOfNulls<String>(1) }
    var lastFocused by remember { mutableStateOf(selected) }
    DisposableEffect(ids, columns) {
        onDispose { moveJob[0]?.cancel(); pending[0] = null }
    }
    val choiceRows = rows.filter { it.choices.isNotEmpty() }
    fun focus(id: String) {
        moveJob[0]?.cancel()
        val index = currentRows.indexOfFirst { row -> row.choices.any { it.id == id } }
        if (index < 0) return
        val layout = list.layoutInfo
        val visible = layout.visibleItemsInfo.firstOrNull { it.index == index }
        if (visible != null && visible.offset >= layout.viewportStartOffset &&
            visible.offset + visible.size <= layout.viewportEndOffset) {
            pending[0] = null
            currentTargets[id]?.requestFocus()
            return
        }
        // A held/repeated arrow must advance the requested cursor even while
        // its lazy row is being attached. Never restart from the old focused tile.
        pending[0] = id
        moveJob[0] = scope.launch {
            list.scrollToItem(index)
            withFrameNanos { }
            if (pending[0] == id) {
                currentTargets[id]?.requestFocus()
                pending[0] = null
            }
        }
    }
    val entry = selected?.let(targets::get) ?: footers.firstOrNull()
    NikChoiceSheet(onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        // Size the actual sheet, not only its inner Column. A legacy dialog
        // width here can leave a wider modal surface empty on the right.
        sheetMaxWidth = tileActionSheetWidth(), scrollBody = false,
        modifier = if (entry != null) Modifier.initialFocusEntry(entry) else Modifier,
        title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleLarge)
        } },
        text = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(subtitle, color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = (config.screenHeightDp * .50f).dp), state = list,
                contentPadding = PaddingValues(2.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(rows, key = { _, row -> row.key }) { _, row ->
                    if (row.heading != null) Text(row.heading, style = MaterialTheme.typography.labelMedium,
                        color = SettingsMuted, modifier = Modifier.padding(top = 6.dp))
                    else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.choices.forEach { item ->
                            CollectionChoice(item.label, item.selected, item.choose, item.multiple,
                                Modifier.weight(1f).fillMaxHeight().focusRequester(targets.getValue(item.id))
                                    .onFocusChanged { if (it.isFocused) lastFocused = item.id }
                                    .onPreviewKeyEvent { event ->
                                        if (event.type != KeyEventType.KeyDown) false else {
                                            val cursor = pending[0] ?: item.id
                                            val r = choiceRows.indexOfFirst { it.choices.any { choice -> choice.id == cursor } }
                                            val cursorRow = choiceRows.getOrNull(r)?.choices ?: row.choices
                                            val cursorColumn = cursorRow.indexOfFirst { it.id == cursor }.coerceAtLeast(0)
                                            val target = when (event.key) {
                                                Key.DirectionLeft -> cursorRow.getOrNull(cursorColumn - 1)
                                                Key.DirectionRight -> cursorRow.getOrNull(cursorColumn + 1)
                                                Key.DirectionUp -> choiceRows.getOrNull(r - 1)?.choices?.let { it[cursorColumn.coerceAtMost(it.lastIndex)] }
                                                Key.DirectionDown -> choiceRows.getOrNull(r + 1)?.choices?.let { it[cursorColumn.coerceAtMost(it.lastIndex)] }
                                                else -> null
                                            }
                                            when {
                                                target != null -> { focus(target.id); true }
                                                event.key == Key.DirectionDown -> {
                                                    moveJob[0]?.cancel(); pending[0] = null; lastFocused = cursor
                                                    footers.getOrNull(cursorColumn.coerceAtMost(footers.lastIndex))?.requestFocus(); true
                                                }
                                                event.key in listOf(Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight) -> true
                                                else -> false
                                            }
                                        }
                                    })
                        }
                        repeat(columns - row.choices.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        } },
        confirmButton = { Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.forEachIndexed { index, action ->
                val modifier = Modifier.weight(1f).fillMaxHeight().focusRequester(footers[index]).onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                        Key.DirectionUp -> { lastFocused?.let(::focus); true }
                        Key.DirectionLeft -> { footers.getOrNull(index - 1)?.requestFocus(); true }
                        Key.DirectionRight -> { footers.getOrNull(index + 1)?.requestFocus(); true }
                        Key.DirectionDown -> true
                        else -> false
                    }
                }
                if (action.primary) NikTvPrimaryActionButton(action.click, modifier, enabled = action.enabled) { Text(action.label) }
                else NikTvSecondaryActionButton(action.click, modifier, enabled = action.enabled) { Text(action.label) }
            }
        } })
}
