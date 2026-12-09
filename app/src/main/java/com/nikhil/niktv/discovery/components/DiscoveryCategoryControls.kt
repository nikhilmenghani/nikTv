package com.nikhil.niktv.discovery.components

import com.nikhil.niktv.ui.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.nikhil.niktv.data.adultContentLabel
import com.nikhil.niktv.model.Category
import com.nikhil.niktv.model.CategoryBrowseMode
import com.nikhil.niktv.model.CategoryOrganization

internal val LocalRefreshProviderCategories = staticCompositionLocalOf<(com.nikhil.niktv.model.CatalogType) -> Unit> { {} }

@Composable
internal fun collectionFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Color(0xFF1B1E24), unfocusedContainerColor = SettingsSurface,
    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
    focusedBorderColor = Color(0xFFE7E9EF), unfocusedBorderColor = SettingsOutline,
    focusedLabelColor = Color.White, unfocusedLabelColor = SettingsMuted,
    focusedLeadingIconColor = Color.White, unfocusedLeadingIconColor = SettingsMuted,
    cursorColor = MaterialTheme.colorScheme.primary
)

@Composable
private fun CollectionField(value: String, change: (String) -> Unit, label: String,
    modifier: Modifier = Modifier, icon: ImageVector = Icons.Default.Search,
    dismissSearch: (() -> Unit)? = null) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(value, change, modifier.fillMaxWidth().onPreInterceptKeyBeforeSoftKeyboard { event ->
        if (dismissSearch != null && event.key == Key.Back) {
            if (event.type == KeyEventType.KeyUp) dismissSearch()
            true
        } else false
    }, singleLine = true,
        shape = RoundedCornerShape(14.dp), colors = collectionFieldColors(),
        label = { Text(label) }, leadingIcon = { Icon(icon, null) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
        trailingIcon = if (value.isNotEmpty()) {{
            IconButton(onClick = { change("") }) { Icon(Icons.Default.Close, "Clear $label") }
        }} else null)
}

@Composable
internal fun CategoryBrowseControls(
    mode: CategoryBrowseMode, query: String,
    onMode: (CategoryBrowseMode) -> Unit, onQuery: (String) -> Unit,
    create: () -> Unit,
    refresh: () -> Unit = {}, refreshing: Boolean = false, organized: Boolean = true,
    visibleCount: Int? = null, totalCount: Int? = null, arrange: (() -> Unit)? = null
) {
    var menu by remember { mutableStateOf(false) }
    val browseOrigin = remember { FocusRequester() }
    var searchOpen by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
    val searchFocus = remember { FocusRequester() }
    val searchOrigin = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun closeSearch() {
        searchOrigin.requestFocus()
        keyboard?.hide()
        searchOpen = false
        onQuery("")
    }
    androidx.activity.compose.BackHandler(enabled = searchOpen, onBack = ::closeSearch)
    SeriesSearchKeyboardDismiss(searchOpen, ::closeSearch)
    val phone = LocalConfiguration.current.usesPhoneLayout(LocalContext.current.isModernTileTv(LocalConfiguration.current))
    @Composable fun heading(modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (organized) mode.label else "Categories", color = Color.White,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(when {
                visibleCount != null && totalCount != null && visibleCount < totalCount -> "$visibleCount of $totalCount categories"
                visibleCount != null -> "$visibleCount categories"
                else -> "IPTV categories"
            }, color = SettingsMuted, style = MaterialTheme.typography.bodySmall)
        }
    }
    @Composable fun action(label: String, icon: ImageVector, click: () -> Unit) {
        val origin = when (label) {
            "Browse by" -> Modifier.focusRequester(browseOrigin)
            "Find a category" -> Modifier.focusRequester(searchOrigin)
            else -> Modifier
        }
        if (phone) NikTvSecondaryActionButton(click, origin.size(40.dp).semantics { contentDescription = label },
            shape = RoundedCornerShape(10.dp), contentPadding = PaddingValues(0.dp)) {
            Icon(icon, null, Modifier.size(20.dp))
        } else ModernHeaderOptionsIcon(label, icon, origin, click)
    }
    Column {
        if (phone) heading(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!phone) heading(Modifier.weight(1f))
            action("Find a category", Icons.AutoMirrored.Filled.ManageSearch) {
                if (searchOpen) closeSearch() else searchOpen = true
            }
            action("Refresh categories", Icons.Default.Refresh, refresh)
            arrange?.let { action("Arrange categories", Icons.Default.SwapVert, it) }
            if (organized) {
                action("Browse by", Icons.Default.AccountTree) {
                    // Touch activation must also save the real opener. Otherwise
                    // the dialog's D-pad return restores the previously focused top tab.
                    browseOrigin.requestFocus()
                    menu = true
                }
                action("Create collection", Icons.Default.Add) { create() }
            }
        }
        // Match the existing header's reserved space for captions below focused icons.
        Box(Modifier.fillMaxWidth().height(if (phone) 8.dp else 38.dp), contentAlignment = Alignment.Center) {
            if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        }
        AnimatedVisibility(searchOpen, enter = fadeIn(), exit = fadeOut()) {
            CollectionField(query, onQuery, "Find a category or collection", Modifier.focusRequester(searchFocus),
                icon = Icons.AutoMirrored.Filled.ManageSearch, dismissSearch = ::closeSearch)
        }
    }
    LaunchedEffect(searchOpen) {
        if (searchOpen) { withFrameNanos { }; searchFocus.requestFocus(); keyboard?.show() }
    }
    fun closeBrowse() {
        browseOrigin.requestFocus()
        menu = false
    }
    if (menu) BrowseModeDialog(mode, dismiss = ::closeBrowse, select = {
        onMode(it)
        closeBrowse()
    })
}

@Composable
private fun BrowseModeDialog(mode: CategoryBrowseMode, dismiss: () -> Unit, select: (CategoryBrowseMode) -> Unit) {
    CollectionGridDialog("Browse by", "Choose how to organize your IPTV categories.", Icons.Default.AccountTree,
        CategoryBrowseMode.entries.map { option ->
            CollectionGridChoice(option.name, option.label, option == mode) { select(option) }
        }, mode.name, dismiss, listOf(CollectionGridAction("Done", click = dismiss)))
}

/** Same surface, corner radius and full-row actions as the app's exit/settings dialogs. */
@Composable
internal fun CollectionDialog(
    title: String, subtitle: String, icon: ImageVector, dismiss: () -> Unit,
    actions: @Composable () -> Unit, listState: LazyListState = rememberLazyListState(),
    dialogWidth: Dp? = null,
    entry: FocusRequester? = null,
    content: LazyListScope.() -> Unit
) {
    val configuration = LocalConfiguration.current
    val bodyHeight = (configuration.screenHeightDp * .52f).dp
    NikChoiceSheet(modifier = (if (dialogWidth != null) Modifier.width(dialogWidth) else Modifier)
            .then(if (entry != null) Modifier.initialFocusEntry(entry) else Modifier),
        properties = DialogProperties(usePlatformDefaultWidth = dialogWidth == null),
        onDismissRequest = dismiss,
        icon = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = bodyHeight),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(2.dp)) {
                item("description") {
                    Text(subtitle, color = SettingsMuted, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 4.dp))
                }
                content()
            }
        },
        confirmButton = actions, scrollBody = false, sheetMaxWidth = 1120.dp)
}

@Composable
internal fun CollectionChoice(label: String, chosen: Boolean, onClick: () -> Unit, multiple: Boolean = false,
    modifier: Modifier = Modifier, singleLine: Boolean = false) {
    NikTvSecondaryActionButton(onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics {
            role = if (multiple) Role.Checkbox else Role.RadioButton
            selected = chosen
        }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Icon(if (chosen) Icons.Default.CheckCircle else Icons.Default.FolderOpen,
            if (chosen) "Selected" else null, Modifier.size(20.dp),
            tint = if (chosen) MaterialTheme.colorScheme.primary else SettingsMuted)
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            maxLines = if (singleLine) 1 else Int.MAX_VALUE,
            overflow = if (singleLine) TextOverflow.Ellipsis else TextOverflow.Clip,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
internal fun CreateCategoryCollectionDialog(
    categories: List<Category>, dismiss: () -> Unit, save: (String, List<String>) -> Unit
) {
    var name by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val available = remember(categories, query) {
        categories.filterNot { it.isAdult || adultContentLabel(it.title) }
            .filter { CategoryOrganization.matchesTitle(it.title, query) }
    }
    CollectionDialog("Create collection", "Choose the provider categories to include.", Icons.Default.Add,
        dismiss, actions = {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NikTvSecondaryActionButton(onClick = dismiss, modifier = Modifier.weight(1f).fillMaxHeight()) { Text("Cancel") }
                NikTvPrimaryActionButton(onClick = { save(name.trim(), selected) },
                    modifier = Modifier.weight(1f).fillMaxHeight(), enabled = name.isNotBlank() && selected.isNotEmpty()) {
                    Text("Create", fontWeight = FontWeight.Bold)
                }
            }
        }
    ) {
        item("name") { CollectionField(name, { name = it.take(60) }, "Collection name", icon = Icons.Default.FolderOpen) }
        item("search") { CollectionField(query, { query = it }, "Find provider categories") }
        item("selection-count") {
            Text("${selected.size} categories selected", color = SettingsMuted,
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(vertical = 4.dp))
        }
        items(available, key = { "category:${it.id}" }) { category ->
            CollectionChoice(category.title, category.id in selected, multiple = true, onClick = {
                selected = if (category.id in selected) selected - category.id else selected + category.id
            })
        }
    }
}

@Composable
internal fun CollectionSourceFilter(categories: List<Category>, selected: String?, select: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val qualities = remember(categories) {
        categories.flatMap { CategoryOrganization.labels(it, CategoryBrowseMode.QUALITY) }.distinct().sorted()
    }
    val label = if (selected?.startsWith("@quality:") == true) "Quality: ${selected.substringAfter(':')}"
        else categories.firstOrNull { it.id == selected }?.title ?: "All included categories"
    NikTvSecondaryActionButton(onClick = { query = ""; open = true }, modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)) {
        Icon(Icons.Default.Tune, null, Modifier.size(20.dp), tint = SettingsMuted)
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Icon(Icons.Default.ExpandMore, "Filter this collection", Modifier.size(20.dp))
    }
    if (open) CollectionDialog("Filter this collection", "Browse all titles or narrow by quality or provider category.",
        Icons.Default.Tune, dismiss = { open = false }, actions = {
            NikTvSecondaryActionButton(onClick = { open = false }, modifier = Modifier.fillMaxWidth()) { Text("Close") }
        }
    ) {
        item("search") { CollectionField(query, { query = it }, "Find a provider category") }
        item("all") { CollectionChoice("All included categories", selected == null, { select(null); open = false }) }
        items(qualities.filter { CategoryOrganization.matchesTitle(it, query) }, key = { "quality:$it" }) { quality ->
            CollectionChoice("Quality: $quality", selected == "@quality:$quality", { select("@quality:$quality"); open = false })
        }
        items(categories.filter { CategoryOrganization.matchesTitle(it.title, query) }, key = { "category:${it.id}" }) { category ->
            CollectionChoice(category.title, category.id == selected, { select(category.id); open = false })
        }
    }
}
