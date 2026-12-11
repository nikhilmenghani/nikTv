package com.nikhil.niktv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.niktv.discovery.DiscoveryAction

internal val LocalSamsungSettingsStyle = staticCompositionLocalOf { false }
internal val LocalSettingsHighlightedId = staticCompositionLocalOf<String?> { null }

internal val LocalSettingsPage = staticCompositionLocalOf { SettingsPage.PLAYBACK }
internal val LocalSettingsTv = staticCompositionLocalOf { false }
internal val LocalSettingsRailFocus = staticCompositionLocalOf<FocusRequester?> { null }
internal val LocalOpenSettingsPage = staticCompositionLocalOf<(SettingsPage) -> Unit> { {} }
internal val LocalSettingsPageRequesters = staticCompositionLocalOf<Map<SettingsPage, FocusRequester>> { emptyMap() }
internal class SettingsFocusEntries {
    private val entries = linkedMapOf<Any, FocusRequester>()
    fun register(key: Any, requester: FocusRequester) { entries[key] = requester }
    fun remove(key: Any) { entries.remove(key) }
    fun contains(key: Any) = entries.containsKey(key)
    fun request(key: Any) = entries[key]?.let { runCatching { it.requestFocus() }.getOrDefault(false) } ?: false
    var revealTop: (() -> Unit)? = null
    fun focused(key: Any) { if (entries.keys.firstOrNull() == key) revealTop?.invoke() }
    fun requestFirst() = entries.values.firstOrNull()?.let { runCatching { it.requestFocus() }.getOrDefault(false) } ?: false
}
internal val LocalSettingsFocusEntries = staticCompositionLocalOf<SettingsFocusEntries?> { null }

@Composable
internal fun Modifier.settingsFocusEntry(enabled: Boolean = true, key: Any? = null): Modifier {
    val samsung = LocalSamsungSettingsStyle.current
    val entries = LocalSettingsFocusEntries.current
    val fallbackKey = remember { Any() }
    val entryKey = key ?: fallbackKey
    val requester = remember { FocusRequester() }
    DisposableEffect(entries, enabled, entryKey) {
        if (enabled) entries?.register(entryKey, requester)
        onDispose { entries?.remove(entryKey) }
    }
    // Search may reveal a control from touch input. Keep it logically focusable;
    // remote chrome is independently gated by input mode on the visible row.
    return if (enabled) this.focusRequester(requester).focusProperties { if (samsung) canFocus = true }
        .onFocusChanged { if (it.isFocused) entries?.focused(entryKey) } else this
}

@Composable
internal fun CompactSettingsTopBar(profile: String?, back: () -> Unit, compact: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = if (compact) 12.dp else 24.dp, vertical = if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DiscoveryAction("Back", Icons.AutoMirrored.Filled.ArrowBack, iconOnly = true, onClick = back)
                Text("Settings", Modifier.padding(end = 16.dp), color = Color.White,
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        Spacer(Modifier.weight(1f))
        profile?.let { Text(it, Modifier.widthIn(max = 240.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = SettingsMuted, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** Category groups follow the same visual roles as their child settings. */
@Composable
internal fun SettingsCategoryIndex(modifier: Modifier = Modifier, scrollState: ScrollState = rememberScrollState(),
    requesters: Map<SettingsDestination, FocusRequester> = emptyMap(),
    onSelect: (SettingsDestination) -> Unit) {
    val samsung = LocalSamsungSettingsStyle.current
    Column(modifier.verticalScroll(scrollState).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (samsung) 20.dp else 8.dp)) {
        if (samsung) {
            Column(Modifier.fillMaxWidth().padding(top = 78.dp, bottom = 70.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Settings", color = Color.White, fontSize = 42.sp, lineHeight = 50.sp,
                    fontWeight = FontWeight.Bold)
            }
        }
        val groups = if (samsung) SettingsDestination.entries.chunked(2) else SettingsDestination.entries.map { listOf(it) }
        groups.forEach { group ->
            Surface(Modifier.fillMaxWidth(), shape = if (samsung) NikDesign.samsungSettingsGroupShape else NikDesign.settingsRowShape,
                color = if (samsung) NikDesign.samsungSettingsSurface else SettingsSurface,
                border = if (samsung) null else BorderStroke(1.dp, SettingsOutline)) {
                Column(if (samsung) Modifier.padding(4.dp) else Modifier) {
                    group.forEachIndexed { index, destination ->
                        SettingsControlRow(destination.title, description = destination.subtitle.takeUnless { samsung },
                            modifier = requesters[destination]?.let { Modifier.focusRequester(it) } ?: Modifier,
                            leadingIcon = destination.icon(),
                            leadingIconBackground = if (samsung) settingsCategoryColor(destination) else null,
                            onClick = { onSelect(destination) })
                        if (index < group.lastIndex) HorizontalDivider(Modifier.padding(start = 62.dp, end = 16.dp),
                            color = if (samsung) NikDesign.samsungSettingsDivider else SettingsOutline)
                    }
                }
            }
        }
    }
}

internal fun settingsCategoryColor(destination: SettingsDestination): Color = when (destination) {
    SettingsDestination.PLAYBACK -> Color(0xFF7653FF)
    SettingsDestination.GENERAL -> Color(0xFF94C818)
    SettingsDestination.PROFILES -> Color(0xFF3979FF)
    SettingsDestination.CATALOG -> Color(0xFF2997DE)
    SettingsDestination.SYSTEM -> Color(0xFF9061EA)
}

internal val LocalCompactSettingsRows = staticCompositionLocalOf { false }

/** The entire row is one target, including its decorative switch/value. */
@Composable
internal fun SettingsControlRow(
    title: String,
    value: String = "",
    description: String? = null,
    modifier: Modifier = Modifier,
    checked: Boolean? = null,
    onToggle: ((Boolean) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    leadingIconBackground: Color? = null
) {
    val samsung = LocalSamsungSettingsStyle.current
    val rowId = settingsSearchId(LocalSettingsPage.current, title)
    val highlighted = LocalSettingsHighlightedId.current == rowId
    val shape = NikDesign.settingsRowShape
    val rail = LocalSettingsRailFocus.current
    val tv = LocalSettingsTv.current
    val dense = LocalCompactSettingsRows.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val inputMode = LocalInputModeManager.current.inputMode
    val showRemoteBorder = windowFocused && (!samsung || tv || inputMode == InputMode.Keyboard)
    val interaction = if (checked != null && onToggle != null) Modifier.toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onToggle)
        else if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier
    Surface(modifier = modifier.fillMaxWidth()
        .settingsFocusEntry(enabled && (onClick != null || onToggle != null), rowId)
        .focusProperties { if (rail != null) left = rail }
        .remoteFocusFrame(shape, drawBorder = showRemoteBorder).clip(shape).then(interaction), shape = shape,
        color = if (highlighted) NikDesign.samsungSettingsHighlight else Color.Transparent, contentColor = Color.White) {
        BoxWithConstraints {
            val stackValue = samsung || maxWidth < if (dense) 340.dp else 520.dp
            Row(Modifier.heightIn(min = if (dense) 44.dp else if (samsung) 66.dp else if (tv) 68.dp else 60.dp)
                .padding(horizontal = if (dense) 10.dp else 16.dp, vertical = if (dense) 6.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                leadingIcon?.let { icon ->
                    if (leadingIconBackground != null) Surface(Modifier.size(30.dp), shape = CircleShape, color = leadingIconBackground) {
                        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(20.dp), tint = Color.White) }
                    } else Icon(icon, null, Modifier.size(22.dp), tint = SettingsMuted)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = if (danger) MaterialTheme.colorScheme.error else Color(0xFFF3F5F8),
                        fontSize = if (dense) 14.sp else if (samsung) 18.sp else if (tv) 17.sp else 15.sp, lineHeight = if (dense) 18.sp else if (samsung) 25.sp else if (tv) 23.sp else 21.sp,
                        fontWeight = if (samsung) FontWeight.Normal else FontWeight.Medium)
                    description?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    if (stackValue && checked == null && value.isNotBlank()) Text(value, color = SettingsMuted,
                        style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (checked != null) Switch(checked, onCheckedChange = null,
                    modifier = Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {},
                    colors = SwitchDefaults.colors(checkedTrackColor = if (samsung) NikDesign.samsungSettingsSwitch else NikColors.primary,
                        checkedThumbColor = Color.White, uncheckedTrackColor = if (samsung) NikDesign.samsungSettingsSwitch else SettingsOutline,
                        uncheckedThumbColor = if (samsung) Color.White else SettingsMuted))
                else {
                    if (!stackValue && value.isNotBlank()) Text(value, color = SettingsMuted,
                        modifier = Modifier.widthIn(max = 220.dp), textAlign = TextAlign.End,
                        maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = if (tv) 15.sp else 14.sp)
                    if (onClick != null && !samsung) Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = SettingsMuted)
                }
            }
        }
    }
}

@Composable
internal fun SettingsLinkRow(page: SettingsPage, value: String = "", title: String = page.title) {
    val open = LocalOpenSettingsPage.current
    val requester = LocalSettingsPageRequesters.current[page]
    SettingsControlRow(title, value,
        modifier = if (requester != null) Modifier.focusRequester(requester) else Modifier,
        onClick = { open(page) })
}

@Composable
internal fun <T> SettingsPickerRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    description: String = "",
    modifier: Modifier = Modifier
) {
    val samsung = LocalSamsungSettingsStyle.current
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val tv = LocalSettingsTv.current || context.isTvLikeDevice(configuration)
    val parentWindowFocused = LocalWindowInfo.current.isWindowFocused
    val dialogWidth = (configuration.screenWidthDp - 32).coerceIn(240, 520).dp
    val dialogHeight = (configuration.screenHeightDp * .9f).dp
    var open by rememberSaveable { mutableStateOf(false) }
    var restoreFocus by remember { mutableStateOf(false) }
    val rowFocus = remember { FocusRequester() }
    val selectedFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    fun dismiss() { open = false; restoreFocus = true }
    LaunchedEffect(open, restoreFocus, parentWindowFocused) {
        if (!open && restoreFocus && parentWindowFocused) {
            if (runCatching { rowFocus.requestFocus() }.getOrDefault(false)) restoreFocus = false
        }
    }
    SettingsControlRow(title, options.firstOrNull { it.first == selected }?.second.orEmpty(),
        modifier = modifier.focusRequester(rowFocus), onClick = { open = true })
    if (open) NikContentSheet(onDismissRequest = ::dismiss) {
        NikPopupSurface(Modifier.widthIn(max = dialogWidth).fillMaxWidth().heightIn(max = dialogHeight)) {
            Column(Modifier.padding(NikDesign.popupPadding)
                .initialFocusEntry(if (options.isEmpty()) cancelFocus else selectedFocus),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.heightIn(max = dialogHeight * .3f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
                    if (description.isNotBlank()) Text(description, color = SettingsMuted, style = MaterialTheme.typography.bodyMedium)
                }
                val initial = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
                val listState = rememberLazyListState(initialFirstVisibleItemIndex = initial)
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = (configuration.screenHeightDp * .55f).dp),
                    state = listState, contentPadding = PaddingValues(4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(options) { index, (value, label) ->
                        val isSelected = value == selected
                        val optionShape = RoundedCornerShape(8.dp)
                        Surface(onClick = { onSelect(value); dismiss() }, shape = optionShape,
            modifier = Modifier.fillMaxWidth()
                                .semantics { role = Role.RadioButton; this.selected = isSelected }
                                .then(if (index == initial) Modifier.focusRequester(selectedFocus) else Modifier)
                                .focusProperties { if (tv) canFocus = true }
                                .remoteFocusFrame(optionShape),
            color = Color.Transparent,
            contentColor = Color.White) {
                            Row(Modifier.heightIn(min = 52.dp).padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (samsung) {
                                    RadioButton(isSelected, onClick = null,
                                        modifier = Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {},
                                        colors = RadioButtonDefaults.colors(selectedColor = Color(0xFFCDCDD1), unselectedColor = Color(0xFF77777D)))
                                    Spacer(Modifier.width(12.dp))
                                }
                                Text(label, Modifier.weight(1f), color = Color.White)
                                if (isSelected && !samsung) Icon(Icons.Default.Check, "Selected", tint = Color(0xFFFF697A))
                            }
                        }
                    }
                }
                NikTvSecondaryActionButton(onClick = ::dismiss,
                    modifier = Modifier.align(Alignment.End).focusRequester(cancelFocus)) { Text("Cancel") }
            }
        }
    }
}

/** Focus selects a row; an explicit click/OK opens the editor and its keyboard. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsTextEditRow(title: String, value: String, onValueChange: (String) -> Unit,
    description: String, modifier: Modifier = Modifier, placeholder: String? = null, password: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, showKeyboardOnFocus = false)) {
    val configuration = LocalConfiguration.current
    val dialogWidth = (configuration.screenWidthDp - 32).coerceIn(240, 520).dp
    val dialogHeight = (configuration.screenHeightDp * .9f).dp
    var open by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var restore by remember { mutableStateOf(false) }
    val row = remember { FocusRequester() }
    val field = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun dismiss(save: Boolean) {
        if (save) onValueChange(draft)
        keyboard?.hide()
        open = false
        restore = true
    }
    LaunchedEffect(open) {
        if (open) {
            withFrameNanos { }
            field.requestFocus()
            keyboard?.show()
        } else if (restore) {
            withFrameNanos { }
            runCatching { row.requestFocus() }
            restore = false
        }
    }
    SettingsControlRow(title, if (value.isBlank()) placeholder ?: "Not set" else if (password) "••••••••" else value,
        modifier = modifier.focusRequester(row), onClick = { draft = value; open = true })
    if (open) NikContentSheet(onDismissRequest = { dismiss(false) }) {
        val sheetKeyboard = LocalSoftwareKeyboardController.current
        val sheetView = LocalView.current
        var ownsImeBack by remember { mutableStateOf(false) }
        Surface(Modifier.widthIn(max = dialogWidth).fillMaxWidth().heightIn(max = dialogHeight),
            color = Color.Transparent,
            contentColor = Color.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text(description, color = SettingsMuted)
                OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth().focusRequester(field)
                    .focusProperties { down = cancel }
                    .onPreInterceptKeyBeforeSoftKeyboard { event ->
                        if (event.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_BACK) false
                        else if (ownsImeBack) {
                            // Keep the entire physical gesture out of the native
                            // IME, which otherwise moves focus to the final button.
                            if (event.type == KeyEventType.KeyUp) {
                                ownsImeBack = false
                                sheetKeyboard?.hide()
                            }
                            true
                        } else if (event.type == KeyEventType.KeyDown &&
                            androidx.core.view.ViewCompat.getRootWindowInsets(sheetView)
                                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true) {
                            ownsImeBack = true
                            true
                        } else false
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                            sheetKeyboard?.hide()
                            cancel.requestFocus()
                            true
                        } else if (event.type == KeyEventType.KeyDown &&
                            event.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
                            sheetKeyboard?.show()
                            true
                        } else false
                    },
                    singleLine = true, shape = RoundedCornerShape(10.dp),
                    visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = KeyboardActions(onDone = { dismiss(true) }))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NikTvSecondaryActionButton(onClick = { dismiss(false) },
                        modifier = Modifier.focusRequester(cancel).focusProperties { up = field }) { Text("Cancel") }
                    NikTvPrimaryActionButton(onClick = { dismiss(true) }) { Text("Done") }
                }
            }
        }
    }
}
