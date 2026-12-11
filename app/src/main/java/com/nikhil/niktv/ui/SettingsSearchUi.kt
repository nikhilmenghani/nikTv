package com.nikhil.niktv.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Isolated device fixtures can diagnose IME ownership without logging user queries. */
internal fun traceSettingsSearch(context: Context, detail: String) {
    if (com.nikhil.niktv.BuildConfig.DEBUG && context.packageName.endsWith(".regression"))
        android.util.Log.d("SettingsSearchTrace", detail)
}

/** Settings search is a local label index. It never reads credential values or calls providers. */
internal class SettingsSearchHistory(private val context: Context) {
    private fun prefs() = context.getSharedPreferences("settings_search_history", Context.MODE_PRIVATE)
    fun queries() = prefs().getString("queries", "").orEmpty().lines().filter(String::isNotBlank).take(8)
    fun recentIds() = prefs().getString("settings", "").orEmpty().lines().filter(String::isNotBlank).take(6)
    fun save(queries: List<String>, ids: List<String>) {
        prefs().edit().putString("queries", queries.take(8).joinToString("\n"))
            .putString("settings", ids.take(6).joinToString("\n")).apply()
    }
}

@Composable
internal fun SamsungSettingsTopBar(title: String?, back: () -> Unit, description: String = "Back", profile: String? = null,
    compact: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (compact) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(onClick = back, modifier = Modifier.remoteFocusFrame(CircleShape)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, description, tint = Color.White) }
        if (title != null) Text(title, Modifier.weight(1f), color = Color.White, style = SettingsTypography.heading, maxLines = 2, overflow = TextOverflow.Ellipsis)
        else Spacer(Modifier.weight(1f))
        profile?.let { Text(it, Modifier.widthIn(max = 180.dp), color = SettingsMuted, style = SettingsTypography.body,
            maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
internal fun SettingsSearchDock(open: Boolean, editorState: TextFieldState,
    onOpen: () -> Unit, clear: () -> Unit, submit: () -> Unit,
    dockRequester: FocusRequester, editorRequester: FocusRequester, modifier: Modifier = Modifier,
    showKeyboardOnEntry: Boolean = true) {
    val keyboard = LocalSoftwareKeyboardController.current
    val traceContext = LocalContext.current
    val query = editorState.text.toString()
    val shape = RoundedCornerShape(50)
    var focused by remember { mutableStateOf(false) }
    // Entry is an explicit activation, separate from later directional focus.
    // Latch the policy once: restoring results must not reopen IME when typing
    // or selection updates subsequently change the caller's restore state.
    var keyboardRequested by remember(open, editorRequester) { mutableStateOf(open && showKeyboardOnEntry) }
    val input = LocalInputModeManager.current.inputMode
    val window = LocalWindowInfo.current.isWindowFocused
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    SideEffect { traceSettingsSearch(traceContext,
        "dock open=$open length=${query.length} ime=$imeVisible requested=$keyboardRequested focused=$focused") }
    LaunchedEffect(open, imeVisible) {
        if (!open || imeVisible) keyboardRequested = false
    }
    val border = if (focused && input == InputMode.Keyboard && window) Color.White else NikDesign.samsungSettingsDivider
    Surface(modifier = modifier.onFocusChanged { focused = it.hasFocus }, shape = shape,
        color = NikDesign.samsungSettingsSurface, border = BorderStroke(if (focused && input == InputMode.Keyboard && window) 2.dp else 1.dp, border)) {
        if (!open) Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(shape)
            .focusRequester(dockRequester).focusProperties { canFocus = true }
            .semantics { contentDescription = "Search settings" }.clickable(onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.Search, null, tint = Color(0xFFB4B4B8))
            Text("Search", color = SettingsMuted, style = SettingsTypography.title)
        } else Row(Modifier.fillMaxWidth().backgroundSearchGradient().padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TextField(state = editorState, lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = SettingsTypography.title,
                placeholder = { Text("Search settings", maxLines = 1, style = SettingsTypography.title) },
                modifier = Modifier.weight(1f).focusRequester(editorRequester)
                    .onPreviewKeyEvent { event ->
                        if (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.DirectionCenter) {
                            if (event.type == KeyEventType.KeyUp) {
                                if (imeVisible) { keyboardRequested = false; submit(); keyboard?.hide() }
                                else keyboardRequested = true
                            }
                            true
                        } else false
                    },
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent, cursorColor = Color.White,
                    focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                // A state-based field needs an explicit activation to establish
                // its input session; directional focus and result restoration
                // alone must never open it. Native taps already activate it.
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, showKeyboardOnFocus = keyboardRequested),
                onKeyboardAction = { keyboardRequested = false; submit(); keyboard?.hide() })
            if (query.isNotEmpty()) IconButton(onClick = clear, modifier = Modifier.remoteFocusFrame(CircleShape)) { Icon(Icons.Default.Close, "Clear settings search", tint = Color.White) }
            else Icon(Icons.Default.Search, null, Modifier.padding(12.dp), tint = Color.White)
        }
    }
}

@Composable
private fun Modifier.backgroundSearchGradient() = this.then(Modifier.background(
    Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f), NikDesign.samsungSettingsSurface))))

@Composable
internal fun SettingsSearchPage(query: String, entries: List<SettingsSearchEntry>, results: List<SettingsSearchEntry>,
    recentQueries: List<String>, recentIds: List<String>, listState: LazyListState,
    resultRequesters: MutableMap<String, FocusRequester>, pick: (SettingsSearchEntry) -> Unit,
    useQuery: (String) -> Unit, removeQuery: (String) -> Unit, clearQueries: () -> Unit,
    modifier: Modifier = Modifier, bottomPadding: androidx.compose.ui.unit.Dp = 88.dp,
    compactResults: Boolean = false) {
    LazyColumn(modifier, state = listState,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = if (compactResults) 0.dp else 20.dp,
            bottom = bottomPadding + 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (compactResults) 6.dp else 20.dp)) {
        if (query.isBlank()) {
            val recent = recentIds.mapNotNull { id -> entries.firstOrNull { it.id == id } }
            if (recent.isNotEmpty()) {
                item("recent-settings") {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Recently used settings", color = Color.White, style = SettingsTypography.title)
                        SettingsSearchChips(recent.map { it.title to { pick(it) } })
                    }
                }
            }
            item("recent-queries") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recent searches", Modifier.weight(1f), color = SettingsMuted, fontWeight = FontWeight.SemiBold)
                        if (recentQueries.isNotEmpty()) TextButton(onClick = clearQueries, modifier = Modifier.remoteFocusFrame(CircleShape), shape = CircleShape) { Text("Clear all", color = SettingsMuted) }
                    }
                    if (recentQueries.isEmpty()) Text("Search all NikTV settings", color = SettingsMuted, style = SettingsTypography.body)
                    else SettingsRecentQueryChips(recentQueries, useQuery, removeQuery)
                }
            }
        } else {
            if (!compactResults || results.isEmpty()) item("count") {
                Text(if (results.isEmpty()) "No results found" else "Results (${results.size})", color = Color.White,
                    style = SettingsTypography.title)
            }
            results.groupBy { it.page.destination }.forEach { (category, matches) ->
                item("group:${category.name}") {
                    Surface(Modifier.fillMaxWidth(), shape = if (compactResults) NikDesign.settingsRowShape else NikDesign.samsungSettingsGroupShape,
                        color = NikDesign.samsungSettingsSurface) {
                        Column(Modifier.padding(if (compactResults) 0.dp else 4.dp)) {
                            if (!compactResults) Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Surface(Modifier.size(28.dp), CircleShape, color = settingsCategoryColor(category)) {
                                    Box(contentAlignment = Alignment.Center) { Icon(category.icon(), null, Modifier.size(18.dp), tint = Color.White) }
                                }
                                Text(category.title, color = SettingsMuted, fontWeight = FontWeight.SemiBold)
                            }
                            matches.forEachIndexed { index, entry ->
                                val requester = remember(entry.id, resultRequesters) {
                                    resultRequesters.getOrPut(entry.id) { FocusRequester() }
                                }
                                CompositionLocalProvider(LocalCompactSettingsRows provides compactResults) {
                                    SettingsControlRow(entry.title, description = entry.breadcrumb.takeUnless { compactResults },
                                        leadingIcon = category.icon().takeIf { compactResults },
                                        leadingIconBackground = settingsCategoryColor(category).takeIf { compactResults },
                                        modifier = Modifier.focusRequester(requester).semantics { stateDescription = entry.breadcrumb },
                                        onClick = { pick(entry) })
                                }
                                if (index < matches.lastIndex) SettingsDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsSearchChips(chips: List<Pair<String, () -> Unit>>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEach { (label, click) -> Surface(onClick = click, modifier = Modifier.remoteFocusFrame(CircleShape), shape = CircleShape, color = NikDesign.samsungSettingsSurface) {
            Text(label, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = Color.White, style = SettingsTypography.body)
        } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsRecentQueryChips(queries: List<String>, use: (String) -> Unit, remove: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        queries.forEach { query -> Surface(shape = RoundedCornerShape(50), color = NikDesign.samsungSettingsSurface) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { use(query) }, modifier = Modifier.weight(1f, fill = false).remoteFocusFrame(CircleShape), shape = CircleShape) {
                    Text(query, color = Color.White, style = SettingsTypography.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { remove(query) }, Modifier.size(36.dp).remoteFocusFrame(CircleShape)) { Icon(Icons.Default.Close, "Remove recent search $query", Modifier.size(16.dp)) }
            }
        } }
    }
}
