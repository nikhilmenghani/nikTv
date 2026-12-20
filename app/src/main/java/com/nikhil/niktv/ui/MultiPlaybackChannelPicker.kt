package com.nikhil.niktv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.model.Category
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PortalCatalogPage
import kotlinx.coroutines.CancellationException

internal class MultiPlaybackBrowseState {
    var categories: List<Category>? = null
    val pages = mutableMapOf<Pair<String, Int>, PortalCatalogPage>()
}

@Composable
internal fun MultiPlaybackChannelPicker(environment: MultiPlaybackEnvironment, cache: MultiPlaybackBrowseState,
    usedIds: Set<String>, initialItem: MediaItem? = null, onDismiss: () -> Unit, onSelect: (MediaItem) -> Unit) {
    val configuration = LocalConfiguration.current
    val close = remember { FocusRequester() }
    var categories by remember { mutableStateOf(cache.categories.orEmpty()) }
    var categoriesReady by remember { mutableStateOf(cache.categories != null) }
    val categoryList = rememberLazyListState()
    val categoryFocus = remember { mutableMapOf<String, FocusRequester>() }
    var categoryReturnId by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf(initialItem?.portalCategoryId?.takeIf { it.isNotBlank() }?.let { Category(it, "Current category", com.nikhil.niktv.model.CatalogType.LIVE_TV) }) }
    var channels by remember { mutableStateOf(listOfNotNull(initialItem)) }
    var page by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val current = remember { FocusRequester() }
    LaunchedEffect(category?.id, page, refresh) {
        loading = true; error = null
        try {
            val selected = category
            if (selected == null) {
                categories = cache.categories ?: environment.categories().also { cache.categories = it }
                categoriesReady = true
            } else {
                val result = cache.pages[selected.id to page] ?: environment.channels(selected, page).also { cache.pages[selected.id to page] = it }
                channels = if (page == 1) {
                    if (result.items.any { it.id == initialItem?.id }) result.items
                    else (listOfNotNull(initialItem?.takeIf { it.portalCategoryId == selected.id }) + result.items).distinctBy { it.id }
                } else (channels + result.items).distinctBy { it.id }
                hasMore = result.hasMore
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            error = "Could not load channels. Check portal diagnostics before retrying."
            if (category == null) categoriesReady = true
        }
        finally { loading = false }
    }
    fun showCategories() {
        categoryReturnId = category?.id
        category = null; channels = emptyList(); page = 1
    }
    val categoryReturnFocus = remember(categoryReturnId) {
        categoryReturnId?.let { categoryFocus.getOrPut(it) { FocusRequester() } }
    }
    val entry = when {
        category != null && initialItem != null && category?.id == initialItem.portalCategoryId -> current
        category == null && categoriesReady && categories.any { it.id == categoryReturnId } ->
            requireNotNull(categoryReturnFocus)
        else -> close
    }
    NikContentSheet(onDismissRequest = { if (category != null) showCategories() else onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = category == null), sheetMaxWidth = 760.dp) {
        NikPopupSurface(Modifier.widthIn(max = 760.dp).fillMaxWidth().heightIn(max = (configuration.screenHeightDp * .85f).dp)
            .initialFocusEntry(entry, targetReady = category != null || categoryReturnId == null || categoriesReady)) {
            Column(Modifier.padding(NikDesign.popupPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MultiPlaybackAction("Close channel picker", Icons.Default.Close, Modifier.focusRequester(close), onDismiss)
                    Text(category?.title ?: "Choose a live category", Modifier.weight(1f), color = Color.White,
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (category != null) MultiPlaybackAction("Categories", Icons.Default.Category, onClick = ::showCategories)
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = NikColors.primary)
                error?.let { Text(it, color = Color(0xFFFFBE87), style = MaterialTheme.typography.bodySmall) }
                error?.let { CopyErrorDiagnostics(it, "Multi-View") }
                key(category?.id) {
                    val channelList = rememberLazyListState()
                    val list = if (category == null) categoryList else channelList
                    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(min = 100.dp), state = list,
                        contentPadding = PaddingValues(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (category == null) items(categories, key = { it.id }) { item ->
                            val requester = remember(item.id) { categoryFocus.getOrPut(item.id) { FocusRequester() } }
                            MultiPlaybackPickerRow(item.title, false, Modifier.focusRequester(requester)) {
                                close.requestFocus(); channels = emptyList(); page = 1; category = item
                            }
                        } else items(channels, key = { it.id }) { item ->
                            MultiPlaybackPickerRow(item.title, item.id in usedIds, if (item.id == initialItem?.id) Modifier.focusRequester(current) else Modifier) { if (item.id !in usedIds) onSelect(item) }
                        }
                        if (!loading && error == null && category != null && hasMore) item("more") {
                            MultiPlaybackPickerRow("Load more channels", false) { page++ }
                        }
                        if (!loading && error == null && (if (category == null) categories.isEmpty() else channels.isEmpty())) item("empty") {
                            Text("No enabled channels in this selection.", Modifier.padding(12.dp), color = Color.LightGray)
                        }
                        if (!loading && error != null) item("retry") { MultiPlaybackPickerRow("Retry loading", false) { refresh++ } }
                    }
                }
            }
        }
    }
}

@Composable
private fun MultiPlaybackPickerRow(title: String, alreadyOpen: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = NikDesign.fieldShape
    Surface(onClick = onClick, shape = shape, color = Color.White.copy(alpha = .035f),
        modifier = modifier.fillMaxWidth().remoteFocusFrame(shape)) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = if (alreadyOpen) Color.Gray else Color.White,
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (alreadyOpen) Icon(Icons.Default.Check, "Already open", tint = Color.Gray)
        }
    }
}
