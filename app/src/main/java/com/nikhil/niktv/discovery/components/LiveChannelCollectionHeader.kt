package com.nikhil.niktv.discovery.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.ui.SettingsMuted
import com.nikhil.niktv.ui.liveCategoryLabelParts

/** One toolbar contract for portrait, tablet, TV and short mobile landscape. */
@Composable
internal fun LiveChannelCollectionHeader(title: String, count: Int, phone: Boolean, shortWide: Boolean,
    modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit) {
    val parts = remember(title) { liveCategoryLabelParts(title) }
    val heading: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(parts?.last() ?: title, color = Color.White, fontWeight = FontWeight.SemiBold,
                style = if (shortWide || phone) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                maxLines = if (phone) 2 else 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(parts?.first(), "$count channels").joinToString(" · "),
                color = SettingsMuted, style = MaterialTheme.typography.bodySmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (phone) Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        heading()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp), content = actions)
    } else Row(modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (shortWide) 8.dp else 12.dp)) {
        Box(Modifier.weight(1f)) { heading() }
        actions()
    }
}

/** Selection is an underline; remote focus uses the same rounded target bounds. */
@Composable
internal fun LiveChannelUnderlineTab(label: String, count: Int?, active: Boolean, modifier: Modifier,
    onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    Surface(modifier.width(IntrinsicSize.Max).height(40.dp).semantics { selected = active; role = Role.Tab }
        .onFocusChanged { focused = it.isFocused }.clip(shape)
        .clickable(interaction, indication = null, onClick = onClick),
        shape = shape, color = if (focused) Color(0xFF293140) else Color.Transparent,
        border = BorderStroke(2.dp, if (focused) Color.White else Color.Transparent)) {
        Box(contentAlignment = Alignment.Center) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, color = if (active) Color.White else SettingsMuted,
                    style = MaterialTheme.typography.labelLarge)
                count?.let { Text(it.toString(), color = SettingsMuted, style = MaterialTheme.typography.labelSmall) }
            }
            if (active) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp)
                .fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
        }
    }
}

/** Compact editor with explicit activation; focus alone never opens a keyboard. */
@Composable
internal fun LiveChannelSearchField(value: String, change: (String) -> Unit, editing: Boolean,
    activate: () -> Unit, submit: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    var focused by remember { mutableStateOf(false) }
    val style = MaterialTheme.typography.bodySmall.copy(color = Color.White)
    BasicTextField(value, change, modifier.height(40.dp).onFocusChanged { focused = it.isFocused }
        .clip(shape).background(Color(0xFF151922)).border(1.dp, if (focused) Color.White else Color(0xFF363D49), shape)
        .semantics { contentDescription = "Find channel or programme" }
        .then(if (!editing) Modifier.pointerInput(Unit) { detectTapGestures { activate() } } else Modifier),
        singleLine = true, readOnly = !editing, textStyle = style, cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, showKeyboardOnFocus = false),
        keyboardActions = KeyboardActions(onSearch = { submit() }),
        decorationBox = { field -> Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text("Find channel or programme", color = SettingsMuted,
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            field()
        } })
}
