package com.nikhil.niktv.discovery.components

import com.nikhil.niktv.ui.*


import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import com.nikhil.niktv.data.artworkRequest
import com.nikhil.niktv.discovery.portalSearchDropReveal
import com.nikhil.niktv.discovery.portalSearchOutline
import com.nikhil.niktv.discovery.DiscoveryAction
import com.nikhil.niktv.discovery.EasyBrowseEntry
import com.nikhil.niktv.discovery.EasyMediaAction
import com.nikhil.niktv.discovery.EasyMediaTile
import com.nikhil.niktv.discovery.easySaveAction
import com.nikhil.niktv.discovery.EasyPage
import com.nikhil.niktv.discovery.easyEpisodeLabel
import com.nikhil.niktv.model.*
import kotlinx.coroutines.launch

private val searchVisibleTypes = listOf(
    SearchContentType.ALL,
    SearchContentType.MOVIES,
    SearchContentType.SERIES,
    SearchContentType.LIVE_TV
)

private val SearchBackground = Color(0xFF090B10)
private val SearchSurface = Color(0xFF151720)
private val SearchRaised = Color(0xFF1B1E28)
private val SearchOutline = Color(0xFF2A2D36)
private val SearchMuted = Color(0xFFA7ABB5)
private val SearchAccent = Color(0xFFE50925)

private data class SearchCategoryOption(
    val id: String,
    val title: String
)

private fun searchSegmentShape(index: Int, count: Int): RoundedCornerShape = when (index) {
    0 -> RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
    count - 1 -> RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
    else -> RoundedCornerShape(0.dp)
}

private fun Context.isSearchTvLikeDevice(configuration: Configuration): Boolean =
    packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
            Configuration.UI_MODE_TYPE_TELEVISION ||
        !packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)

private fun SearchContentType.searchFavoriteKind() = when (this) {
    SearchContentType.ALL -> error("A global result must carry its media type")
    SearchContentType.LIVE_TV -> FavoriteKind.CHANNEL
    SearchContentType.MOVIES -> FavoriteKind.MOVIE
    SearchContentType.SERIES -> FavoriteKind.SERIES
    SearchContentType.EPISODES -> FavoriteKind.EPISODE
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DiscoverySearchContent(
    state: NikTvState,
    close: () -> Unit,
    setType: (SearchContentType) -> Unit,
    setCategory: (String) -> Unit,
    setQuery: (String) -> Unit,
    search: (Boolean) -> Unit,
    useRecent: (RecentSearch) -> Unit,
    deleteRecent: (RecentSearch) -> Unit,
    openResult: (MediaItem) -> Unit,
    loadMore: () -> Unit,
    toggleFavorite: (FavoriteItem) -> Unit,
    headerFocusRequester: FocusRequester? = null,
    queryFocusRequester: FocusRequester? = null,
    headerHasFocus: Boolean = false,
    cancelSearch: () -> Unit = {},
    easyHome: (() -> Unit)? = null,
    editingChanged: (Boolean) -> Unit = {}
) {
    val easy = easyHome != null
    val inlineHeader = com.nikhil.niktv.discovery.LocalInlineSearchHeader.current.takeUnless { easy }
    val inlineClose = com.nikhil.niktv.discovery.LocalInlineSearchClose.current
    val inlineProgress = com.nikhil.niktv.discovery.LocalInlineSearchProgress.current ?: 1f
    val sharedHeader = com.nikhil.niktv.discovery.LocalSharedDiscoveryHeader.current
    val easyHomeRequester = remember { FocusRequester() }
    val headerRequester = if (easy) easyHomeRequester else if (inlineHeader != null)
        sharedHeader?.closeSearchRequester ?: headerFocusRequester else headerFocusRequester
    var categoryPickerOpen by rememberSaveable(state.searchType) {
        mutableStateOf(false)
    }
    var restoreCategoryFocus by rememberSaveable(state.searchType) {
        mutableStateOf(false)
    }
    var searchEditing by remember { mutableStateOf(false) }
    var queryActivationKey by remember { mutableStateOf<Int?>(null) }
    val currentEditingChanged by rememberUpdatedState(editingChanged)
    DisposableEffect(searchEditing) {
        currentEditingChanged(searchEditing)
        onDispose { }
    }
    DisposableEffect(Unit) { onDispose { currentEditingChanged(false) } }
    val queryEditor = com.nikhil.niktv.discovery.rememberPortalQueryState(state.searchQuery, setQuery)
    var editSessionSawIme by remember { mutableStateOf(false) }
    var editSessionLostWindow by remember { mutableStateOf(false) }
    var restoreQueryFocus by rememberSaveable { mutableStateOf(false) }
    var queryFocused by remember { mutableStateOf(false) }
    var showLocalSearchProgress by remember { mutableStateOf(false) }

    val fallbackSearchRequester = remember { FocusRequester() }
    val searchRequester = queryFocusRequester ?: fallbackSearchRequester
    val queryEntry = remember { com.nikhil.niktv.ui.InitialFocusEntry() }
    val returnResultRequester = remember { FocusRequester() }
    var lastOpenedResult by rememberSaveable(state.searchQuery) { mutableStateOf<String?>(null) }
    val returnResult = remember { lastOpenedResult }
    val initialQuery = remember { state.searchQuery }
    val restoreResult = if (easy && state.searchQuery == initialQuery) {
        returnResult?.takeIf { key -> state.searchResults.any { it.searchIdentity(state.searchType) == key } }
    } else null
    val clearSearchRequester = remember { FocusRequester() }
    val submitSearchRequester = remember { FocusRequester() }
    val categoryRequester = remember { FocusRequester() }
    val contentRequester = remember { FocusRequester() }
    var resultsEntryRequest by remember { mutableIntStateOf(0) }
    val providerSearchRequester = remember { FocusRequester() }
    val searchVisibleTypes = searchVisibleTypes.filter { it.title !in state.blockedTabs }
    val typeRequesters = remember(searchVisibleTypes) { searchVisibleTypes.associateWith { FocusRequester() } }
    val keyboard = LocalSoftwareKeyboardController.current
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val isTv = context.isSearchTvLikeDevice(configuration)
    val inlineEasyBack = easy && configuration.usesShortWideLayout(isTv) &&
        com.nikhil.niktv.discovery.LocalEasyNavigation.current != null
    val wideControls = !configuration.usesPhoneLayout(isTv) && configuration.screenWidthDp >=
        (if (configuration.usesShortWideLayout(isTv)) 480 else 600) * configuration.fontScale.coerceAtLeast(1f)
    val controlHeight = if (inlineHeader != null) { if (configuration.usesShortWideLayout(isTv)) 36.dp else 46.dp } else if (easy) 48.dp else searchControlHeight()
    val remoteNavigationActive = context.usesRemoteNavigation(configuration) ||
        androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard

    LaunchedEffect(state.searchLocalLoading, state.searchServerLoading) {
        if (state.searchLocalLoading && !state.searchServerLoading) {
            // Avoid flashing a partial spinner for cache hits that finish within
            // a frame or two. Longer index searches still get clear feedback.
            kotlinx.coroutines.delay(180L)
            showLocalSearchProgress =
                state.searchLocalLoading && !state.searchServerLoading
        } else {
            showLocalSearchProgress = false
        }
    }

    val selectedCategoryTitle =
        state.searchCategories
            .firstOrNull { it.id == state.searchCategoryId }
            ?.title
            ?: "All categories"
    val searchingSpecificCategory = state.searchCategoryId != "*"
    val selectedTypeRequester = typeRequesters[state.searchType] ?: typeRequesters.getValue(searchVisibleTypes.first())
    val activeProfileKey = state.session?.profile?.cacheKey()
    val visibleRecentSearches = remember(
        state.recentSearches,
        activeProfileKey,
        state.searchScopeLocked,
        state.searchType,
        easy
    ) {
        state.recentSearches
            .filter {
                it.type in searchVisibleTypes &&
                    it.profileKey == activeProfileKey &&
                    (state.searchType == SearchContentType.ALL || it.type == state.searchType) &&
                    (!state.searchScopeLocked || it.type == state.searchType)
            }
            .take(8)
    }
    val recentListState = rememberLazyListState()
    val recentRequesters = remember(activeProfileKey) { mutableMapOf<String, FocusRequester>() }
    var recentRemovalFocus by remember(activeProfileKey, state.searchType, state.searchQuery) {
        mutableStateOf<Triple<String, Int, String?>?>(null)
    }
    fun removeRecent(recent: RecentSearch) {
        if (remoteNavigationActive) {
            val index = visibleRecentSearches.indexOfFirst { it.key == recent.key }
            if (index >= 0) {
                // Move off the disappearing X before the asynchronous store update.
                // Otherwise Compose restores focus to the screen's header.
                val neighbour = visibleRecentSearches.getOrNull(index + 1)
                    ?: visibleRecentSearches.getOrNull(index - 1)
                val prefocused = if (neighbour == null) {
                    runCatching { searchRequester.requestFocus() }
                    null
                } else neighbour.key.takeIf {
                    runCatching { recentRequesters[it]?.requestFocus() }.getOrNull() == true
                }
                recentRemovalFocus = Triple(recent.key, index, prefocused)
            }
        }
        deleteRecent(recent)
    }
    LaunchedEffect(visibleRecentSearches, recentRemovalFocus) {
        val (removedKey, index, prefocusedKey) = recentRemovalFocus ?: return@LaunchedEffect
        if (visibleRecentSearches.any { it.key == removedKey }) return@LaunchedEffect
        val targetIndex = index.coerceAtMost(visibleRecentSearches.lastIndex)
        if (targetIndex < 0) {
            runCatching { searchRequester.requestFocus() }
        } else {
            // The eight-row window can reveal an older entry after deletion.
            // Prefer that replacement, including when it needs to be composed first.
            val targetKey = visibleRecentSearches[targetIndex].key
            if (targetKey == prefocusedKey) {
                recentRemovalFocus = null
                return@LaunchedEffect
            }
            if (recentListState.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) {
                recentListState.scrollToItem(targetIndex)
            }
            repeat(6) {
                withFrameNanos { }
                if (runCatching { recentRequesters[targetKey]?.requestFocus() }.getOrNull() == true) {
                    recentRemovalFocus = null
                    return@LaunchedEffect
                }
            }
        }
        recentRemovalFocus = null
    }
    val hasContentFocusTarget =
        state.searchResults.isNotEmpty() ||
            state.searchHasMore ||
            (state.searchQuery.isBlank() && visibleRecentSearches.isNotEmpty())
    val belowFiltersRequester = if (hasContentFocusTarget) contentRequester else FocusRequester.Cancel
    val typeBelowSearch = when {
        state.searchScopeLocked -> categoryRequester
        else -> selectedTypeRequester
    }


    fun activateSearchField() {
        queryActivationKey = null
        if (!searchEditing) {
            searchEditing = true
        } else keyboard?.show()
    }

    fun dismissEditing() {
        queryActivationKey = null
        searchEditing = false
        keyboard?.hide()
        // Ending keyboard editing must not dismiss the result surface. Keep
        // the mounted query focused so the next Down can select a result.
        restoreQueryFocus = !queryFocused
    }

    fun submitEditedQuery() {
        queryActivationKey = null
        searchEditing = false
        keyboard?.hide()
        // The IME action already belongs to this stable field. Scheduling a
        // redundant request can pull focus back after the user's next arrow.
        restoreQueryFocus = !queryFocused
        if (state.searchQuery.isNotBlank()) search(false)
    }

    // Keep the same editor focus target in both navigation and editing mode.
    // Removing/replacing a focused node lets the sidebar/header steal focus.
    LaunchedEffect(searchEditing) {
        if (searchEditing) {
            editSessionSawIme = false
            editSessionLostWindow = false
            withFrameNanos { }
            runCatching { searchRequester.requestFocus() }
        }
    }

    LaunchedEffect(sharedHeader?.searchActivation, inlineHeader != null) {
        if (inlineHeader != null && sharedHeader != null && sharedHeader.searchActivation != sharedHeader.consumedSearchActivation) {
            sharedHeader.consumedSearchActivation = sharedHeader.searchActivation
            if (isTv || remoteNavigationActive) {
                withFrameNanos { }
                searchRequester.requestFocus()
            } else activateSearchField()
        }
    }
    val imeVisible = com.nikhil.niktv.discovery.rememberPortalImeVisibility()
    val editorWindowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val editorView = LocalView.current
    LaunchedEffect(searchEditing, imeVisible, editorWindowFocused) {
        if (!searchEditing) {
            editSessionSawIme = false
            editSessionLostWindow = false
        } else if (imeVisible) {
            editSessionSawIme = true
        } else if (editorWindowFocused && editSessionLostWindow) {
            dismissEditing()
        } else if (!editorWindowFocused && editorView.onCheckIsTextEditor()) {
            // Fire TV's floating IME can keep insets at zero. Observe its real
            // window handoff so a consumed Back ends editing without closing results.
            editSessionLostWindow = true
        }
    }

    LaunchedEffect(restoreQueryFocus, searchEditing, state.searchQuery) {
        if (restoreQueryFocus && !searchEditing) {
            withFrameNanos { }
            runCatching { searchRequester.requestFocus() }
            restoreQueryFocus = false
        }
    }

    BackHandler {
        if (searchEditing) dismissEditing() else (inlineClose ?: close)()
    }

    LaunchedEffect(remoteNavigationActive) {
        if (remoteNavigationActive && !easy) {
            withFrameNanos { }
            queryEntry.request { runCatching { searchRequester.requestFocus() }.getOrDefault(false) }
        }
    }

    LaunchedEffect(categoryPickerOpen) {
        if (!categoryPickerOpen && restoreCategoryFocus && remoteNavigationActive) {
            withFrameNanos { }
            runCatching { categoryRequester.requestFocus() }
            restoreCategoryFocus = false
        }
    }

    @Composable
    fun SearchFilters(modifier: Modifier = Modifier) {
        val iconCategory = !wideControls && !state.searchScopeLocked
        @Composable fun CategoryControl(modifier: Modifier) {
            SearchCategoryButton(selectedCategoryTitle, onClick = {
                restoreCategoryFocus = true
                categoryPickerOpen = true
            }, compact = iconCategory, active = searchingSpecificCategory,
                modifier = modifier.focusRequester(categoryRequester).focusProperties {
                up = searchRequester
                left = if (state.searchScopeLocked) searchRequester else typeRequesters.getValue(searchVisibleTypes.last())
                down = if (!easy && state.searchQuery.isNotBlank()) providerSearchRequester else belowFiltersRequester
                right = FocusRequester.Cancel
            })
        }
        Column(modifier) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (iconCategory) 4.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val fillTabs = iconCategory && LocalConfiguration.current.run {
                    screenWidthDp >= 84 + searchVisibleTypes.size * 68 * fontScale
                }
                if (!state.searchScopeLocked) Row(Modifier.weight(1f).then(if (fillTabs) Modifier else Modifier.horizontalScroll(rememberScrollState())),
                    horizontalArrangement = Arrangement.spacedBy(if (iconCategory || inlineHeader != null) 4.dp else 12.dp)) {
                    searchVisibleTypes.forEachIndexed { index, type ->
                        val count = when {
                            state.searchQuery.isBlank() -> null
                            state.searchType == SearchContentType.ALL -> if (type == SearchContentType.ALL) state.searchResults.size
                                else state.searchResults.count { it.searchResultType == type }
                            state.searchType == type -> state.searchResults.size
                            else -> null
                        }
                        SearchScopeButton(type.title, state.searchType == type, { setType(type) }, count.takeUnless { fillTabs },
                            (if (fillTabs) Modifier.weight(1f) else Modifier).focusRequester(typeRequesters.getValue(type)).focusProperties {
                                up = searchRequester
                                down = if (!easy && state.searchQuery.isNotBlank()) providerSearchRequester else belowFiltersRequester
                                left = typeRequesters[searchVisibleTypes.getOrNull(index - 1)] ?: searchRequester
                                right = typeRequesters[searchVisibleTypes.getOrNull(index + 1)] ?: categoryRequester
                            }, compact = inlineHeader != null)
                    }
                }
                CategoryControl(when {
                    state.searchScopeLocked -> Modifier.weight(1f)
                    iconCategory -> Modifier.width(controlHeight)
                    else -> Modifier.widthIn(max = 180.dp)
                })
            }
            if (iconCategory && searchingSpecificCategory) Text(selectedCategoryTitle,
                modifier = Modifier.padding(start = 8.dp, bottom = 6.dp), color = SearchMuted,
                style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (inlineHeader == null) HorizontalDivider(color = SearchOutline)
        }
    }

    @Composable
    fun SearchBody() = Column(
        Modifier
            .fillMaxSize()
            .then(if (easy || inlineHeader != null) Modifier else Modifier.background(SearchBackground)
                .padding(horizontal = if (configuration.screenWidthDp < 600) 14.dp else 20.dp))
    ) {

        if (inlineHeader == null) Spacer(Modifier.height(6.dp))

        val palette = MaterialTheme.colorScheme
        val fieldMuted = if (easy) palette.onSurfaceVariant else SearchMuted
        val fieldAccent = if (easy) palette.primary else SearchAccent
        val searching = state.searchServerLoading || showLocalSearchProgress
        val providerPaused = state.searchServerLoading && state.searchActivityTitle == "Provider rate limit"
        val searchBarShape = RoundedCornerShape(if (easy) 12.dp else 10.dp)
        val remoteFocusColor = LocalRemoteFocusColor.current
        val queryFocusBorder =
            if (easy) {
                if (queryFocused) remoteFocusColor else palette.outlineVariant
            } else if (queryFocused && remoteNavigationActive) {
                Color(0xFFFF3340)
            } else if (queryFocused) {
                SearchAccent
            } else {
                SearchOutline
            }
        val queryFocusBorderWidth =
            if (queryFocused && remoteNavigationActive) {
                3.dp
            } else if (queryFocused) {
                2.dp
            } else {
                1.dp
            }

        /*
         * Clear remains a sibling of the query editor inside the visual field; Submit is outside.
         * The outer Surface is visual-only and never becomes a focus target.
         * This prevents TextField's internal EditText from owning Clear/Search
         * and lets Compose focus routing move between three independent nodes.
         */
        @Composable fun QueryBar() {
        Row(
            Modifier.fillMaxWidth().widthIn(max = 1120.dp).align(Alignment.CenterHorizontally),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (inlineEasyBack) NikTvSecondaryActionButton(close,
                Modifier.size(controlHeight).focusRequester(easyHomeRequester), contentPadding = PaddingValues(0.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", Modifier.size(22.dp))
            }
            Row(Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .height(controlHeight),
                    shape = searchBarShape,
                    color = if (inlineHeader != null) Color.Transparent else if (easy) palette.surfaceVariant else if (queryFocused) SearchRaised else SearchSurface,
                    border = if (inlineHeader != null && !(queryFocused && remoteNavigationActive)) null else BorderStroke(queryFocusBorderWidth, if (inlineHeader != null) Color.White else queryFocusBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 13.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (inlineHeader == null) Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = if (queryFocused) fieldAccent else fieldMuted
                        )
                        if (inlineHeader == null) Spacer(Modifier.width(8.dp))

                        BasicTextField(
                            state = queryEditor,
                            readOnly = !searchEditing,
                            lineLimits = androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = Color.White
                            ),
                            cursorBrush = SolidColor(fieldAccent),
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Search
                            ),
                            onKeyboardAction = { submitEditedQuery() },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .then(if (easy) Modifier.semantics { contentDescription = "Search title or channel" } else Modifier)
                                .focusRequester(searchRequester)
                                .focusProperties {
                                    headerRequester?.let { up = it }
                                    right =
                                        if (state.searchQuery.isNotEmpty()) {
                                            clearSearchRequester
                                        } else {
                                            submitSearchRequester
                                        }
                                    down = typeBelowSearch
                                }
                                .onFocusChanged {
                                    queryFocused = it.isFocused
                                    if (it.isFocused) queryEntry.request { true }
                                    if (!it.isFocused) queryActivationKey = null
                                    if (!it.isFocused && searchEditing) {
                                        searchEditing = false
                                        keyboard?.hide()
                                    }
                                }
                                .onPreInterceptKeyBeforeSoftKeyboard { event ->
                                    if (event.key == Key.Back) {
                                        if (event.type == KeyEventType.KeyUp) {
                                            if (searchEditing) dismissEditing() else (inlineClose ?: close)()
                                        }
                                        true
                                    } else false
                                }
                                .onPreviewKeyEvent { event ->
                                    if (!searchEditing || (easy && !imeVisible && editSessionSawIme)) {
                                        when (event.key) {
                                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                                                // An editing Enter can submit on DOWN. Its UP
                                                // must not reopen the now-read-only field.
                                                val code = event.nativeKeyEvent.keyCode
                                                if (event.type == KeyEventType.KeyDown) queryActivationKey = code
                                                else if (event.type == KeyEventType.KeyUp) {
                                                    val activate = queryActivationKey == code && !event.nativeKeyEvent.isCanceled
                                                    queryActivationKey = null
                                                    if (activate) activateSearchField()
                                                }
                                                true
                                            }
                                            Key.DirectionLeft -> {
                                                if (inlineHeader != null && event.type == KeyEventType.KeyDown) {
                                                    sharedHeader?.searchRequester?.let { runCatching { it.requestFocus() } }; true
                                                } else inlineHeader != null
                                            }
                                            Key.DirectionRight -> {
                                                if (event.type == KeyEventType.KeyDown) {
                                                    val target = if (state.searchQuery.isNotEmpty())
                                                        clearSearchRequester else submitSearchRequester
                                                    runCatching { target.requestFocus() }
                                                }
                                                true
                                            }
                                            Key.DirectionDown -> {
                                                if (event.type == KeyEventType.KeyDown) {
                                                    runCatching { typeBelowSearch.requestFocus() }
                                                }
                                                true
                                            }
                                            Key.DirectionUp -> {
                                                // A read-only text editor can consume Up as caret
                                                // movement before Compose follows focusProperties.
                                                val header = headerRequester
                                                if (header != null) {
                                                    if (event.type == KeyEventType.KeyDown) {
                                                        runCatching { header.requestFocus() }
                                                    }
                                                    true
                                                } else false
                                            }
                                            else -> false
                                        }
                                    } else false
                                }
                                .pointerInput(Unit) {
                                    // Observe before the text field consumes its tap;
                                    // read-only fields still handle selection gestures.
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                        activateSearchField()
                                    }
                                },
                            decorator = androidx.compose.foundation.text.input.TextFieldDecorator { innerTextField ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (state.searchQuery.isEmpty()) {
                                        Text(
                                            if (easy) {
                                                "Enter a title or channel"
                                            } else if (state.searchScopeLocked) {
                                                "Search ${state.searchType.title.lowercase()}"
                                            } else {
                                                "Search NikTV"
                                            },
                                            color = fieldMuted,
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                        if (state.searchQuery.isNotEmpty()) {
                            val clear: () -> Unit = {
                                searchEditing = false
                                keyboard?.hide()
                                // X disappears with the query. Transfer focus while both targets
                                // still exist so the header cannot take it for an intermediate frame.
                                restoreQueryFocus = false
                                if (remoteNavigationActive && !queryFocused) searchRequester.requestFocus()
                                setQuery("")
                            }
                            val clearModifier = Modifier
                                    .width(controlHeight)
                                    .focusRequester(clearSearchRequester)
                                    .focusProperties {
                                        left = searchRequester
                                        right = submitSearchRequester
                                        down = typeBelowSearch
                                    }
                            if (easy) NikTvSecondaryActionButton(clear, clearModifier.height(controlHeight), contentPadding = PaddingValues(0.dp)) {
                                Icon(Icons.Default.Close, "Clear search", Modifier.size(20.dp))
                            } else SearchIconControl("Clear search", if (inlineHeader != null) Icons.Default.Backspace else Icons.Default.Close, clear, clearModifier)
                        } else {
                            // Reserve the clear action inside the painted field so typing does not resize the editor.
                            Spacer(Modifier.width(controlHeight))
                        }
                    }
                }
                val submit: () -> Unit = {
                    searchEditing = false
                    keyboard?.hide()
                    if (state.searchQuery.isNotBlank() && !state.searchServerLoading) search(false)
                }
                val submitModifier = Modifier.focusRequester(submitSearchRequester).onPreviewKeyEvent { event ->
                    if (inlineHeader != null && event.key == Key.DirectionRight) {
                        if (event.type == KeyEventType.KeyDown) headerRequester?.requestFocus()
                        true
                    } else false
                }.focusProperties {
                    left = if (state.searchQuery.isNotEmpty()) clearSearchRequester else searchRequester
                    right = if (inlineHeader != null) headerRequester ?: FocusRequester.Cancel else FocusRequester.Cancel
                    down = typeBelowSearch
                    headerRequester?.let { up = it }
                }
                val canSubmit = state.searchQuery.isNotBlank() && !state.searchServerLoading
                if (easy) NikTvPrimaryActionButton(submit,
                    Modifier.size(controlHeight).then(submitModifier)
                        .semantics { contentDescription = if (searching) "Searching" else "Search" },
                    contentPadding = PaddingValues(0.dp)) {
                    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                        if (providerPaused) Icon(Icons.Default.Schedule, null, Modifier.size(20.dp))
                        else if (searching) SearchButtonProgress(state.searchActivityProgress)
                        else Icon(Icons.Default.Search, null, Modifier.size(19.dp))
                    }
                } else SearchControl(submit, Modifier.width(controlHeight).then(submitModifier)
                    .semantics { contentDescription = if (providerPaused) "Provider paused search" else if (searching) "Searching" else "Search" },
                    selected = canSubmit, contentPadding = PaddingValues(0.dp)) {
                    if (providerPaused) Icon(Icons.Default.Schedule, null, Modifier.size(20.dp), tint = Color.White)
                    else if (searching) SearchButtonProgress(state.searchActivityProgress)
                    else Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(20.dp), tint = Color.White)
                }
                if (inlineHeader != null) SearchIconControl("Close search", Icons.Default.Close, {
                    keyboard?.hide()
                    sharedHeader?.searchRequester?.requestFocus()
                    (inlineClose ?: close)()
                }, Modifier.width(controlHeight).then(if (headerRequester != null) Modifier.focusRequester(headerRequester) else Modifier)
                    .focusProperties { left = submitSearchRequester; down = typeBelowSearch })

            }
        }
        }
        if (inlineHeader != null) inlineHeader { QueryBar() } else QueryBar()
        val shortHeader = configuration.usesShortWideLayout(isTv)
        val headerHeight = if (shortHeader) maxOf(46.dp, (20f * configuration.fontScale + 22f).dp) else maxOf(56.dp, (24f * configuration.fontScale + 24f).dp)
        val outerInset = if (shortHeader) 12.dp else 24.dp
        val profileWidth = com.nikhil.niktv.discovery.discoveryProfileHeaderWidth(clock = !shortHeader)
        Column((if (inlineHeader != null) Modifier.weight(1f, fill = false).heightIn(max = (configuration.screenHeightDp * .68f).dp.coerceAtMost(560.dp)) else Modifier.weight(1f)).then(if (inlineHeader != null) Modifier
            .padding(start = outerInset + headerHeight + 8.dp, end = outerInset + profileWidth + 12.dp, bottom = 16.dp)
            .width(com.nikhil.niktv.discovery.LocalSharedDiscoveryHeader.current?.menuWidth ?: 720.dp).portalSearchDropReveal(inlineProgress)
            .background(Color(0xF2171B24), RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
            .portalSearchOutline(top = false, progress = inlineProgress).padding(12.dp) else Modifier.fillMaxWidth())) {

        if (inlineHeader == null) Spacer(Modifier.height(6.dp))
        SearchFilters()
        Spacer(Modifier.height(4.dp))

        // Keep one provider action mounted throughout loading and empty states.
        // Removing the focused empty-state button sends TV focus to the sidebar.
        if (easy && (searching || state.searchResults.isNotEmpty())) {
            val resultLabel = if (state.searchResults.size == 1) "1 result" else "${state.searchResults.size} results"
            Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (searching) state.searchActivityTitle
                    ?: if (state.searchServerLoading) "Searching IPTV" else "Checking saved results" else resultLabel,
                    style = MaterialTheme.typography.bodyMedium, color = fieldMuted,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (searching) {
                    state.searchActivityDetail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = fieldMuted) }
                    val progress = state.searchActivityProgress
                    if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    else LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(2.dp))
                }
            }
        } else if (!easy && state.searchQuery.isNotBlank()) {
            val resultLabel = if (state.searchResults.size == 1) "result" else "results"
            Row(
                Modifier.fillMaxWidth().heightIn(min = controlHeight),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    when {
                        providerPaused -> "Provider rate limit"
                        state.searchLocalLoading -> "Checking device cache…"
                        state.searchServerLoading -> "${state.searchResults.size} found so far"
                        state.searchUsedServer -> "${state.searchResults.size} $resultLabel"
                        else -> "${state.searchResults.size} cached $resultLabel" + if (!state.automaticProviderSearch) " · Press Search for IPTV" else ""
                    },
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = SearchMuted
                )
                if (wideControls && (state.searchServerLoading || showLocalSearchProgress)) {
                    Text(state.searchActivityDetail ?: state.searchActivityTitle ?: "Searching…",
                        Modifier.weight(2f), style = MaterialTheme.typography.bodySmall,
                        color = SearchMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SearchProviderAction(state, { search(true) }, cancelSearch, Modifier.height(controlHeight)
                        .focusRequester(providerSearchRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.key == Key.DirectionDown && state.searchResults.isNotEmpty()) {
                                if (event.type == KeyEventType.KeyDown) resultsEntryRequest++
                                true
                            } else false
                        }
                        .focusProperties {
                            up = categoryRequester
                            left = submitSearchRequester
                            down = if (hasContentFocusTarget) contentRequester else FocusRequester.Default
                        }, showProgress = inlineHeader == null
                )
            }
            if (!wideControls && inlineHeader == null && (state.searchQuery.isNotBlank() || state.searchServerLoading || showLocalSearchProgress)) {
                SearchActivityCard(
                    title = if (!state.searchServerLoading && !showLocalSearchProgress) "Search finished" else state.searchActivityTitle ?: if (state.searchServerLoading) "Searching provider" else "Checking device cache",
                    detail = if (!state.searchServerLoading && !showLocalSearchProgress) "${state.searchResults.size} results" else state.searchActivityDetail ?: if (state.searchServerLoading) "Waiting for provider results" else "Checking saved results",
                    progress = if (!state.searchServerLoading && !showLocalSearchProgress) 1f else state.searchActivityProgress,
                    providerSearch = state.searchServerLoading)
            }
            if (wideControls && inlineHeader == null) Box(Modifier.fillMaxWidth().height(4.dp)) {
                if (state.searchServerLoading || showLocalSearchProgress) {
                    val progress = state.searchActivityProgress
                    if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    else LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(2.dp))
                }
            }
        }

        state.searchProviderMessage?.let { message ->
            Text(if (easy) "Search couldn’t finish. Select Search to try again." else message, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 4.dp))
        }

        if (
            state.searchQuery.isBlank() &&
            visibleRecentSearches.isNotEmpty() &&
            state.searchResults.isEmpty()
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Recent searches", style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, color = Color.White)
                Text(visibleRecentSearches.size.toString(), style = MaterialTheme.typography.labelSmall,
                    color = SearchMuted)
            }
            LazyColumn(
                state = recentListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (easy) palette.surfaceVariant else SearchSurface),
                contentPadding = PaddingValues(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                itemsIndexed(
                    visibleRecentSearches,
                    key = { _, recent -> "recent-${recent.key}" }
                ) { index, recent ->
                    SearchRecentRow(
                        recent = recent,
                        rowRequester = remember(recent.key) {
                            recentRequesters.getOrPut(recent.key) { FocusRequester() }
                        },
                        onClick = {
                            // The recent rows disappear as soon as a query is set.
                            // Keep remote focus on a node that survives that change.
                            if (remoteNavigationActive) searchRequester.requestFocus()
                            useRecent(recent)
                        },
                        onRemove = { removeRecent(recent) },
                        showRemoveButton = true,
                        easy = easy,
                        // The first history row may be offscreen after scrolling.
                        modifier = if (index == recentListState.firstVisibleItemIndex)
                            Modifier.focusRequester(contentRequester) else Modifier
                    )
                }
            }
        }
        if (
            state.searchQuery.isNotBlank() &&
            state.searchResults.isEmpty() &&
            !state.searchHasMore &&
            !state.searchLocalLoading &&
            !state.searchServerLoading
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    Icons.Default.SearchOff,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = Color(0xFF7C818A)
                )
                Text(
                    when {
                        easy && !state.searchUsedServer && state.searchProviderMessage == null -> "No cached matches"
                        easy && state.searchProviderMessage == null -> "No matching titles"
                        state.searchProviderMessage != null -> "Search incomplete"
                        state.searchUsedServer && searchingSpecificCategory ->
                            "No provider matches in $selectedCategoryTitle"
                        state.searchUsedServer ->
                            "No provider matches"
                        else ->
                            "No matches in the device cache"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    when {
                        !state.searchUsedServer ->
                            "Press Search to check IPTV for titles not cached on this device."
                        easy -> "Try a different title or channel name."
                        else ->
                            "Try another title or category."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!easy && state.searchUsedServer && searchingSpecificCategory) {
                    NikTvSecondaryActionButton(
                        onClick = {
                            // This broaden action disappears when its category
                            // changes. Move focus to the persistent action first.
                            if (remoteNavigationActive) providerSearchRequester.requestFocus()
                            setCategory("*")
                            search(true)
                        },
                        enabled = !state.searchServerLoading
                    ) {
                        Icon(Icons.Default.SelectAll, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Search all categories")
                    }
                }
            }
        }

        if (state.searchResults.isNotEmpty() || state.searchHasMore) {
            /*
             * SEARCH_RESULTS_ADAPTIVE_V4
             *
             * Live TV remains row-based because logos, channel titles and
             * programme context scan better vertically. Wide displays use compact
             * two-column rows; narrow touch displays retain poster cards.
             */
            SearchResultsContent(
                state = state,
                isTv = isTv,
                screenWidthDp = configuration.screenWidthDp,
                openResult = { item ->
                    if (easy) lastOpenedResult = item.searchIdentity(state.searchType)
                    openResult(item)
                },
                loadMore = loadMore,
                toggleFavorite = toggleFavorite,
                firstItemRequester = contentRequester,
                entryRequest = resultsEntryRequest,
                topRequester = if (state.searchScopeLocked) categoryRequester else selectedTypeRequester,
                modifier = Modifier.weight(1f), easy = easy,
                restoreResult = restoreResult, returnResultRequester = returnResultRequester
            )
        }
    }

    }

    if (easyHome != null) {
        val entryRequester = if (restoreResult != null) returnResultRequester else searchRequester
        EasyPage("Search", easyHome, close, easyHomeRequester,
            Modifier.initialFocusEntry(entryRequester, remoteNavigationActive), keyboardInsets = true, inlineHeader = inlineEasyBack) { SearchBody() }
    } else SearchBody()

    if (categoryPickerOpen) {
        SearchCategoryPicker(
            categories = state.searchCategories,
            selectedCategoryId = state.searchCategoryId,
            contentType = state.searchType,
            onSelect = { categoryId ->
                setCategory(categoryId)
                categoryPickerOpen = false
            },
            close = { categoryPickerOpen = false }
        )
    }
}

@Composable
private fun searchControlHeight(): androidx.compose.ui.unit.Dp {
    val configuration = LocalConfiguration.current
    val tv = LocalContext.current.isSearchTvLikeDevice(configuration)
    return if (tv) 36.dp else if (configuration.usesShortWideLayout(tv)) 40.dp else 48.dp
}

@Composable
private fun SearchButtonProgress(progress: Float?) {
    if (progress == null) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
    else CircularProgressIndicator(progress = { progress.coerceIn(0f, 1f) },
        modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
}

@Composable
private fun searchFocusVisible(): Boolean {
    val input = androidx.compose.ui.platform.LocalInputModeManager.current.inputMode
    val active = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val tv = LocalContext.current.isSearchTvLikeDevice(LocalConfiguration.current)
    return active && (tv || input == androidx.compose.ui.input.InputMode.Keyboard)
}

@Composable
private fun SearchQuietControl(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    val remoteFocusColor = LocalRemoteFocusColor.current
    val isTv = LocalContext.current.isSearchTvLikeDevice(LocalConfiguration.current)
    val shape = RoundedCornerShape(6.dp)
    var focused by remember { mutableStateOf(false) }
    val showFocus = searchFocusVisible() && focused
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
    Surface(onClick = onClick, color = if (showFocus) SearchRaised else Color.Transparent,
        shape = shape, border = if (showFocus) BorderStroke(2.dp, remoteFocusColor) else null, modifier = modifier.height(searchControlHeight())
            .onFocusChanged { focused = it.isFocused }.remoteFocusFrame(shape, drawBorder = false)) {
        Row(Modifier.fillMaxHeight().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center, content = content)
    }
    }
}

@Composable
private fun SearchControl(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp),
    content: @Composable RowScope.() -> Unit
) {
    val remoteFocusColor = LocalRemoteFocusColor.current
    val isTv = LocalContext.current.isSearchTvLikeDevice(LocalConfiguration.current)
    val flat = com.nikhil.niktv.discovery.LocalUnifiedPortalMenu.current
    val height = if (flat) com.nikhil.niktv.discovery.discoveryHeaderActionSize() else searchControlHeight()
    val shape = RoundedCornerShape(10.dp)
    var focused by remember { mutableStateOf(false) }
    val showFocus = searchFocusVisible() && focused
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (isTv || flat) 0.dp else height) {
        Surface(onClick = onClick,
            modifier = modifier.height(height).onFocusChanged { focused = it.isFocused }.remoteFocusFrame(shape, drawBorder = false),
            shape = shape, color = if (flat) Color.Transparent else if (selected) SearchAccent else SearchSurface,
            border = if (flat && !showFocus) null else BorderStroke(if (showFocus) 2.dp else 1.dp, if (showFocus) remoteFocusColor else if (selected) SearchAccent else SearchOutline)) {
            Row(Modifier.fillMaxHeight().padding(contentPadding),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center, content = content)
        }
    }
}

@Composable
private fun SearchIconControl(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false
) {
    SearchControl(onClick, modifier, selected, PaddingValues(0.dp)) {
        Icon(icon, label, Modifier.size(20.dp), tint = Color.White)
    }
}

@Composable
private fun SearchProviderAction(state: NikTvState, search: () -> Unit, cancel: () -> Unit, modifier: Modifier = Modifier, showProgress: Boolean = true) {
    val busy = state.searchServerLoading || state.searchLocalLoading
    SearchQuietControl({ if (busy) cancel() else search() }, modifier) {
        if (busy && showProgress) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = SearchAccent)
        else if (busy) Icon(Icons.Default.Stop, null, Modifier.size(16.dp), tint = SearchMuted)
        else Icon(Icons.Default.Refresh, null, Modifier.size(16.dp), tint = SearchMuted)
        Spacer(Modifier.width(6.dp))
        Text(when {
            busy -> "Stop search"
            state.searchProviderMessage != null -> "Retry provider"
            state.searchUsedServer -> "Search provider again"
            else -> "Search provider"
        }, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun SearchActivityCard(
    title: String,
    detail: String,
    progress: Float?,
    providerSearch: Boolean
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(if (providerSearch) Icons.Default.CloudDownload else Icons.Default.Storage,
                contentDescription = null, modifier = Modifier.size(16.dp), tint = SearchAccent)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelSmall, color = SearchMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.labelSmall,
                    color = SearchMuted, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        else LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(2.dp))
    }
}

@Composable
private fun SyncProgressCard(
    message: String,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val percent = (progress.coerceIn(0f, 1f) * 100).toInt()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = SearchSurface,
        border = BorderStroke(1.dp, SearchAccent.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Sync, null, tint = SearchAccent)
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when {
                            progress < 0.82f -> "Scanning IPTV catalogue"
                            progress < 1f -> "Synchronizing shared index"
                            else -> "Synchronization complete"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = SearchMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    "$percent%",
                    style = MaterialTheme.typography.titleMedium,
                    color = SearchAccent,
                    fontWeight = FontWeight.Bold
                )
            }
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Provider scan", style = MaterialTheme.typography.labelSmall, color = SearchMuted)
                Text("Local merge", style = MaterialTheme.typography.labelSmall, color = SearchMuted)
                Text("GitHub upload", style = MaterialTheme.typography.labelSmall, color = SearchMuted)
            }
        }
    }
}

@Composable
internal fun PortalSearchScopes(labels: List<String>, active: String, modifier: Modifier = Modifier,
    selectedFocus: FocusRequester? = null, select: (String) -> Unit) {
    val configuration = LocalConfiguration.current
    val distribute = configuration.screenWidthDp < 600 && labels.size in 2..4 &&
        labels.all { it.length <= 8 } && configuration.screenWidthDp >= 40 + labels.size * 80 * configuration.fontScale
    Row(modifier.fillMaxWidth().then(if (distribute) Modifier else Modifier.horizontalScroll(rememberScrollState())),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEach { label ->
            val selected = label == active
            SearchScopeButton(label, selected, { if (!selected) select(label) }, null,
                (if (distribute) Modifier.weight(1f) else Modifier)
                    .then(if (selected && selectedFocus != null) Modifier.focusRequester(selectedFocus) else Modifier))
        }
    }
}

@Composable
internal fun SearchScopeButton(title: String, selected: Boolean, onClick: () -> Unit,
    count: Int?, modifier: Modifier = Modifier, compact: Boolean = false) {
    val remoteFocusColor = LocalRemoteFocusColor.current
    val isTv = LocalContext.current.isSearchTvLikeDevice(LocalConfiguration.current)
    val shape = RoundedCornerShape(6.dp)
    var focused by remember { mutableStateOf(false) }
    val showFocus = searchFocusVisible() && focused
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
    Surface(onClick = onClick, color = when {
        compact && showFocus -> Color.White.copy(alpha = .22f)
        showFocus -> SearchRaised
        selected -> Color(0xFF35202B)
        else -> SearchSurface
    }, shape = shape,
        border = if (showFocus) BorderStroke(2.dp, remoteFocusColor) else null,
        modifier = modifier.widthIn(min = 48.dp).width(IntrinsicSize.Max).height(if (compact) 34.dp else searchControlHeight()).onFocusChanged { focused = it.isFocused }.remoteFocusFrame(shape, drawBorder = false)
            .semantics { this.selected = selected; contentDescription = "Search type: $title" }) {
        Column(Modifier.fillMaxWidth().padding(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.weight(1f).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(title, color = if (selected) Color.White else SearchMuted,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
                if (!compact) count?.let { Text(it.toString(), color = SearchMuted, style = MaterialTheme.typography.labelSmall) }
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(if (selected) SearchAccent else Color.Transparent))
        }
    }
    }
}

@Composable
private fun SearchCategoryButton(title: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    compact: Boolean = false, active: Boolean = false) {
    SearchQuietControl(onClick, modifier) {
        Box {
            Icon(Icons.Default.Tune, if (compact) "Choose category" else null, Modifier.size(if (compact) 20.dp else 16.dp),
                tint = if (active) SearchAccent else SearchMuted)
            if (compact && active) Box(Modifier.size(5.dp).align(Alignment.TopEnd).background(SearchAccent, CircleShape))
        }
        if (!compact) {
            Spacer(Modifier.width(6.dp))
            Text(title, Modifier.weight(1f), color = Color.White,
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.ExpandMore, "Choose category", Modifier.size(20.dp), tint = SearchMuted)
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun SearchCategoryPicker(
    categories: List<Category>,
    selectedCategoryId: String,
    contentType: SearchContentType,
    onSelect: (String) -> Unit,
    close: () -> Unit
) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val isTv = context.isSearchTvLikeDevice(configuration)
    val options = remember(categories) {
        buildList {
            add(SearchCategoryOption("*", "All categories"))
            categories.filter { it.id != "*" }.distinctBy { it.id }.forEach {
                add(SearchCategoryOption(it.id, it.title))
            }
        }
    }
    NikContentSheet(onDismissRequest = close, sheetMaxWidth = 760.dp) {
        val remoteNavigationActive = context.usesRemoteNavigation(configuration) ||
            androidx.compose.ui.platform.LocalInputModeManager.current.inputMode == androidx.compose.ui.input.InputMode.Keyboard
        Box(Modifier.fillMaxWidth().heightIn(max = (configuration.screenHeightDp * .88f).dp)) {
            SearchCategoryPickerContent(options, selectedCategoryId, contentType, isTv,
                remoteNavigationActive, onSelect, close)
        }
    }
}

private fun Modifier.searchPickerDpadNavigation(
    index: Int,
    columns: Int,
    itemCount: Int,
    topRequester: FocusRequester,
    moveFocus: (Int) -> Unit
): Modifier = onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    when (event.key) {
        Key.DirectionUp -> {
            val target = index - columns
            if (target < 0) topRequester.requestFocus() else moveFocus(target)
            true
        }
        Key.DirectionDown -> {
            val target = index + columns
            if (target < itemCount) moveFocus(target)
            true
        }
        Key.DirectionLeft -> {
            if (index % columns > 0) moveFocus(index - 1)
            true
        }
        Key.DirectionRight -> {
            val target = index + 1
            if (index % columns < columns - 1 && target < itemCount) moveFocus(target)
            true
        }
        else -> false
    }
}

@Composable
private fun SearchCategoryPickerContent(
    options: List<SearchCategoryOption>,
    selectedCategoryId: String,
    contentType: SearchContentType,
    isTv: Boolean,
    remoteNavigationActive: Boolean,
    onSelect: (String) -> Unit,
    close: () -> Unit
) {
    var categoryQuery by rememberSaveable(contentType) { mutableStateOf("") }
    var categorySearchEditing by rememberSaveable(contentType) { mutableStateOf(false) }
    val accent = SearchAccent
    val configuration = LocalConfiguration.current
    val columns = if (isTv || configuration.screenWidthDp >= 700) 2 else 1
    val keyboard = LocalSoftwareKeyboardController.current
    val searchRequester = remember { FocusRequester() }
    val closeRequester = remember { FocusRequester() }
    val clearRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val optionRequesters = remember(options) { options.associate { it.id to FocusRequester() } }
    val filteredOptions = remember(options, categoryQuery) {
        val query = categoryQuery.trim()
        if (query.isBlank()) options else options.filter { it.title.contains(query, ignoreCase = true) }
    }
    val entryIndex = remember(filteredOptions, selectedCategoryId) {
        filteredOptions.indexOfFirst { it.id == selectedCategoryId }.takeIf { it >= 0 } ?: 0
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = entryIndex)
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = entryIndex)
    // The selection is the initial destination only. Finishing an edit must
    // leave the field focused until the user explicitly navigates down.
    val entry = remember(contentType) {
        filteredOptions.getOrNull(entryIndex)?.let { optionRequesters[it.id] } ?: searchRequester
    }
    var movement by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(filteredOptions, columns) { onDispose { movement?.cancel() } }
    fun requestOptionFocus(targetIndex: Int) {
        movement?.cancel()
        val option = filteredOptions.getOrNull(targetIndex) ?: return
        val requester = optionRequesters.getValue(option.id)
        if (runCatching { requester.requestFocus() }.getOrDefault(false)) return
        movement = scope.launch {
            if (columns > 1) gridState.scrollToItem(targetIndex) else listState.scrollToItem(targetIndex)
            repeat(5) {
                withFrameNanos { }
                if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@launch
            }
        }
    }
    fun activateCategorySearch() {
        categorySearchEditing = true
        searchRequester.requestFocus()
        keyboard?.show()
    }
    BackHandler(enabled = categorySearchEditing) {
        categorySearchEditing = false
        keyboard?.hide()
        searchRequester.requestFocus()
    }
    Column(Modifier.fillMaxSize().initialFocusEntry(entry, enabled = remoteNavigationActive,
        entryHandled = categorySearchEditing, fallback = searchRequester)
        .padding(horizontal = if (isTv) 22.dp else 18.dp, vertical = if (isTv) 18.dp else 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Choose category", style = if (isTv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White)
                Text("${contentType.title} · ${options.size - 1} available", style = MaterialTheme.typography.bodySmall, color = SearchMuted)
            }
            IconButton(onClick = close, modifier = Modifier.focusRequester(closeRequester)
                .focusProperties { down = searchRequester }.remoteFocusFrame(CircleShape)) {
                Icon(Icons.Default.Close, "Close category picker")
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = categoryQuery,
            onValueChange = { categoryQuery = it },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(searchRequester)
                .focusProperties {
                    down = filteredOptions.getOrNull(entryIndex)?.let { optionRequesters.getValue(it.id) } ?: FocusRequester.Default
                }
                .onFocusChanged {
                    if (it.isFocused) movement?.cancel()
                    if (it.isFocused && !remoteNavigationActive) categorySearchEditing = true
                    if (!it.isFocused && categorySearchEditing) { categorySearchEditing = false; keyboard?.hide() }
                }
                .onPreviewKeyEvent { event ->
                    if (!categorySearchEditing && event.key == Key.DirectionUp) {
                        if (event.type == KeyEventType.KeyDown) closeRequester.requestFocus()
                        true
                    } else if (!categorySearchEditing && event.key == Key.DirectionRight && categoryQuery.isNotEmpty()) {
                        if (event.type == KeyEventType.KeyDown) clearRequester.requestFocus()
                        true
                    } else if (!categorySearchEditing && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                        if (filteredOptions.isNotEmpty()) requestOptionFocus(entryIndex)
                        true
                    } else if (!categorySearchEditing && event.type == KeyEventType.KeyUp && event.key in listOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)) {
                        activateCategorySearch(); true
                    } else false
                }
                .pointerInput(categorySearchEditing, remoteNavigationActive) {
                    if (remoteNavigationActive && !categorySearchEditing) detectTapGestures { activateCategorySearch() }
                }
                .remoteFocusFrame(RoundedCornerShape(14.dp), drawBorder = false),
            singleLine = true,
            readOnly = remoteNavigationActive && !categorySearchEditing,
            shape = RoundedCornerShape(14.dp),
            placeholder = { Text("Find a category") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (categoryQuery.isNotEmpty()) {{
                IconButton(onClick = {
                    if (remoteNavigationActive) searchRequester.requestFocus()
                    categoryQuery = ""
                }, modifier = Modifier.focusRequester(clearRequester)
                    .focusProperties { left = searchRequester; up = closeRequester }
                    .remoteFocusFrame(CircleShape)) {
                    Icon(Icons.Default.Close, "Clear category search")
                }
            }} else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { categorySearchEditing = false; keyboard?.hide() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = SearchRaised,
                unfocusedContainerColor = SearchSurface,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = accent,
                unfocusedBorderColor = SearchOutline,
                focusedLeadingIconColor = accent,
                unfocusedLeadingIconColor = SearchMuted,
                cursorColor = accent
            )
        )
        Spacer(Modifier.height(10.dp))
        if (filteredOptions.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.FilterListOff, null, Modifier.size(36.dp), tint = SearchMuted)
                    Text("No categories match “${categoryQuery.trim()}”", color = SearchMuted)
                }
            }
        } else if (columns > 1) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = gridState,
                contentPadding = PaddingValues(bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                gridItemsIndexed(filteredOptions, key = { _, option -> option.id }) { index, option ->
                    SearchCategoryOptionTile(
                        option = option,
                        selected = option.id == selectedCategoryId,
                        accent = accent,
                        isTv = isTv,
                        onSelect = { onSelect(option.id) },
                        modifier = Modifier
                            .focusRequester(optionRequesters.getValue(option.id))
                            .searchPickerDpadNavigation(index, columns, filteredOptions.size, searchRequester, ::requestOptionFocus)
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = listState,
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                items(filteredOptions, key = { it.id }) { option ->
                    val index = filteredOptions.indexOf(option)
                    SearchCategoryOptionTile(
                        option = option,
                        selected = option.id == selectedCategoryId,
                        accent = accent,
                        isTv = isTv,
                        onSelect = { onSelect(option.id) },
                        modifier = Modifier
                            .focusRequester(optionRequesters.getValue(option.id))
                            .searchPickerDpadNavigation(index, 1, filteredOptions.size, searchRequester, ::requestOptionFocus)
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchCategoryOptionTile(
    option: SearchCategoryOption,
    selected: Boolean,
    accent: Color,
    isTv: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val remoteFocusColor = LocalRemoteFocusColor.current
    val shape = RoundedCornerShape(14.dp)
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onSelect,
        modifier = modifier.fillMaxWidth().heightIn(min = if (isTv) 58.dp else 54.dp).onFocusChanged { focused = it.isFocused }.remoteFocusFrame(shape, drawBorder = false),
        shape = shape,
        color = if (selected) accent.copy(alpha = 0.18f) else SearchSurface,
        border = BorderStroke(if (focused || selected) 2.dp else 1.dp, if (focused) remoteFocusColor else if (selected) accent.copy(alpha = 0.9f) else SearchOutline)
    ) {
        Row(Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (option.id == "*") Icons.Default.SelectAll else Icons.Default.FolderOpen, null, Modifier.size(20.dp), tint = if (selected) accent else SearchMuted)
            Spacer(Modifier.width(10.dp))
            Text(option.title, Modifier.weight(1f), color = Color.White, style = if (isTv) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (selected) Icon(Icons.Default.CheckCircle, "Selected", Modifier.size(20.dp), tint = accent)
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SearchRecentRow(
    recent: RecentSearch,
    rowRequester: FocusRequester,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    showRemoveButton: Boolean,
    modifier: Modifier = Modifier,
    easy: Boolean = false
) {
    val remoteFocusColor = LocalRemoteFocusColor.current
    var rowFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    val palette = MaterialTheme.colorScheme
    val muted = if (easy) palette.onSurfaceVariant else SearchMuted
    val removeRequester = remember { FocusRequester() }
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current.inputMode
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val remote = context.isSearchTvLikeDevice(configuration) || inputMode == androidx.compose.ui.input.InputMode.Keyboard
    val showRowFocus = rowFocused && remote && windowFocused
    // Android expands smaller IconButton touch bounds to 48dp. Reserve that
    // space in every orientation so the X never protrudes into the next row.
    val actionHeight = 48.dp
    val metadata = listOfNotNull(
        recent.type.title.takeIf { recent.type != SearchContentType.ALL },
        recent.categoryTitle.takeIf { recent.categoryId != "*" && it.isNotBlank() }
    ).joinToString(" · ")
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(rowRequester)
            .onFocusChanged { rowFocused = it.isFocused }
            .semantics(mergeDescendants = true) { focused = rowFocused }
            .focusProperties { right = removeRequester }
            .remoteFocusFrame(shape, drawBorder = false)
            // The X owns its own click/OK handling; the row must not intercept it.
            .combinedClickable(
                indication = if (remote) null else LocalIndication.current,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onClick, onLongClick = onRemove
            ),
        shape = shape,
        color = if (showRowFocus) { if (easy) palette.secondaryContainer else SearchRaised } else Color.Transparent,
        // Reserve one border slot in every state, without changing measured bounds.
        border = BorderStroke(2.dp, if (showRowFocus) remoteFocusColor else Color.Transparent)
    ) {
        Row(
            Modifier.heightIn(min = if (easy) 56.dp else actionHeight + 4.dp)
                .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Default.History, null, Modifier.size(if (easy) 20.dp else 18.dp), tint = muted)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(recent.query, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium, color = Color.White,
                    maxLines = if (easy) 2 else 1, overflow = TextOverflow.Ellipsis)
                if (!easy && metadata.isNotEmpty()) Text(metadata, style = MaterialTheme.typography.labelSmall,
                    color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showRemoveButton) {
                CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides actionHeight) {
                    IconButton(onClick = onRemove,
                        modifier = Modifier.size(actionHeight).focusRequester(removeRequester)
                            .focusProperties { left = rowRequester }
                            .remoteFocusFrame(CircleShape, drawBorder = remote && windowFocused)) {
                        Icon(Icons.Default.Close, "Remove ${recent.query}", Modifier.size(18.dp), tint = muted)
                    }
                }
            }
        }
    }
}

private data class SearchResultEntry(val key: String, val media: MediaItem? = null, val heading: String? = null)

@Composable
private fun SearchResultsContent(
    state: NikTvState,
    isTv: Boolean,
    screenWidthDp: Int,
    openResult: (MediaItem) -> Unit,
    loadMore: () -> Unit,
    toggleFavorite: (FavoriteItem) -> Unit,
    firstItemRequester: FocusRequester,
    entryRequest: Int,
    topRequester: FocusRequester,
    modifier: Modifier = Modifier,
    easy: Boolean = false,
    restoreResult: String? = null,
    returnResultRequester: FocusRequester? = null
) {
    val all = state.searchType == SearchContentType.ALL
    val download = com.nikhil.niktv.discovery.LocalDownloadProviderDiscovery.current
    val configuration = LocalConfiguration.current
    val phoneLayout = com.nikhil.niktv.discovery.usesDiscoveryPhoneLayout(configuration,
        LocalContext.current.isTvLikeDevice(configuration))
    val resultRequester = firstItemRequester
    val denseResults = !phoneLayout
    val columns = if (easy || phoneLayout || com.nikhil.niktv.discovery.LocalInlineSearchHeader.current != null) 1 else 2
    val entries = remember(state.searchResults, state.searchType) {
        state.searchResults.map { SearchResultEntry(it.searchIdentity(state.searchType), media = it) }
    }
    val results = entries.mapNotNull { it.media }
    val keys = results.map { it.searchIdentity(state.searchType) }
    val resultIndices = keys.withIndex().associate { it.value to it.index }
    val lazyIndices = entries.withIndex().associate { it.value.key to it.index }
    val footer = state.searchHasMore || (state.searchUsedServer && results.isNotEmpty())
    val footerKey = "search-pagination"
    val gridState = if (easy) key(state.searchQuery) {
        rememberLazyGridState(initialFirstVisibleItemIndex = lazyIndices[restoreResult] ?: 0)
    } else rememberLazyGridState()
    val resultScope = Triple(state.searchType, state.searchQuery, state.searchCategoryId)
    var browsingResults by remember(resultScope) { mutableStateOf(restoreResult != null) }
    val draggingResults by gridState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(draggingResults) { if (draggingResults) browsingResults = true }
    LaunchedEffect(resultScope, keys) {
        // Reset on the measure that applies the new batch, not against the old
        // loading/footer layout. Stop pinning as soon as the user browses results.
        if (!easy && !browsingResults) gridState.requestScrollToItem(0)
    }
    PrefetchCatalogPage(
        scope = "search:${state.session?.profile?.cacheKey()}:${state.searchQuery}:${state.searchType}:${state.searchCategoryId}",
        ids = keys,
        enabled = state.searchHasMore && !state.searchLocalLoading,
        loading = state.searchServerLoading,
        grid = gridState,
        // Automatic appends leave the currently focused result in place. Only
        // explicit footer activation moves focus to the first new result.
        loadMore = loadMore
    )
    val scope = rememberCoroutineScope()
    val requesters = remember(state.searchType, state.searchQuery, state.searchCategoryId) { mutableMapOf<String, FocusRequester>() }
    val footerRequester = remember { FocusRequester() }
    var footerFocused by remember(state.searchType) { mutableStateOf(false) }
    var navigationJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    LaunchedEffect(state.searchType) { navigationJob?.cancel() }
    var pendingPage by remember(state.searchType, state.searchQuery, state.searchCategoryId) {
        mutableStateOf<Pair<Int, Set<String>>?>(null)
    }
    fun requesterAt(index: Int): FocusRequester = when {
        index == results.size -> if (results.isEmpty()) resultRequester else footerRequester
        index == 0 -> resultRequester
        else -> requesters.getOrPut(keys[index]) { FocusRequester() }
    }
    fun moveTo(index: Int) {
        if (index < 0) { runCatching { topRequester.requestFocus() }; return }
        if (index > results.size || (index == results.size && !footer)) return
        val requester = requesterAt(index)
        val lazyIndex = if (index == results.size) entries.size else lazyIndices.getValue(keys[index])
        navigationJob?.cancel()
        navigationJob = scope.launch {
            if (gridState.layoutInfo.visibleItemsInfo.none { it.index == lazyIndex }) gridState.scrollToItem(lazyIndex)
            repeat(6) {
                withFrameNanos { }
                if (runCatching { requester.requestFocus() }.getOrDefault(false)) return@launch
            }
        }
    }
    LaunchedEffect(entryRequest) {
        if (entryRequest > 0 && results.isNotEmpty()) moveTo(0)
    }
    fun navigation(index: Int): Modifier = Modifier.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionUp, Key.DirectionDown -> {
                val target = searchVerticalTarget(index, columns, results.size, event.key == Key.DirectionDown, footer)
                // The phone dock is below the results. At the last row, leave
                // ordinary focus search free to reach Home and the other tabs.
                if (phoneLayout && event.key == Key.DirectionDown && target == index) false
                else { moveTo(target); true }
            }
            Key.DirectionLeft -> {
                when {
                    index < results.size && index % columns > 0 -> { moveTo(index - 1); true }
                    all -> { moveTo(-1); true }
                    // Allow focus to leave the first column for the sidebar.
                    else -> false
                }
            }
            Key.DirectionRight -> {
                if (index < results.size && index % columns < columns - 1 && index + 1 < results.size) {
                    moveTo(index + 1)
                }
                true
            }
            else -> false
        }
    }
    LaunchedEffect(state.searchPaginationGeneration, state.searchServerLoading) {
        val pending = pendingPage ?: return@LaunchedEffect
        if (state.searchServerLoading || state.searchPaginationGeneration == pending.first) return@LaunchedEffect
        pendingPage = null
        // Never steal focus if the user navigated away while the request was running.
        if (footerFocused) {
            val firstNew = keys.indexOfFirst { it !in pending.second }
            if (firstNew >= 0) moveTo(firstNew)
        }
    }
    Column(modifier.fillMaxWidth()) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        modifier = Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(if (denseResults) 6.dp else 10.dp)
    ) {
        gridItems(entries, key = { it.key }, span = { if (it.media == null) GridItemSpan(maxLineSpan) else GridItemSpan(1) }) { entry ->
            val item = entry.media
            if (item == null) {
                Text(entry.heading.orEmpty(), color = SearchAccent, style = MaterialTheme.typography.titleSmall)
            } else {
                val index = resultIndices.getValue(entry.key)
                val type = item.searchResultType ?: state.searchType
                val category = if (!all) state.searchCategoryTitle(item) else {
                    val catalog = when (type) {
                        SearchContentType.LIVE_TV -> CatalogType.LIVE_TV
                        SearchContentType.MOVIES -> CatalogType.MOVIES
                        else -> CatalogType.SERIES
                    }
                    state.browseCachesByType[catalog]?.categories?.firstOrNull { it.id == item.portalCategoryId }?.title
                }
                val badge = type.title.takeIf { all }
                val toggle = { toggleFavorite(state.searchFavoriteItem(item, category)) }
                val itemModifier = Modifier.focusRequester(requesterAt(index))
                    .onFocusChanged { if (it.hasFocus) browsingResults = true }
                    .then(navigation(index))
                if (easy) {
                    val isSeries = type == SearchContentType.SERIES
                    EasyMediaTile(
                        EasyBrowseEntry(entry.key, item.title, if (isSeries) Icons.Default.Tv else Icons.Default.PlayArrow,
                            item.easyEpisodeLabel(), opensList = isSeries, kindLabel = type.title,
                            artwork = item, logoArtwork = type == SearchContentType.LIVE_TV),
                        { openResult(item) }, buildList {
                            add(easySaveAction(state.isSearchFavorite(item), toggle = toggle))
                            if (type == SearchContentType.MOVIES) add(EasyMediaAction("Download", Icons.Default.Download) {
                                download(CatalogType.MOVIES, item)
                            })
                        },
                        itemModifier.then(if (entry.key == restoreResult && returnResultRequester != null)
                            Modifier.focusRequester(returnResultRequester) else Modifier)
                    )
                } else if (type == SearchContentType.LIVE_TV) {
                    ModernSearchLiveResultRow(item, category, state.isSearchFavorite(item), toggle,
                        { openResult(item) }, isTv, itemModifier, kindBadge = badge)
                } else {
                    ModernSearchMediaResultRow(item, type, category, state.isSearchFavorite(item), toggle,
                        { openResult(item) }, isTv, itemModifier, kindBadge = badge)
                }
            }
        }
        if (footer) item(key = footerKey, span = { GridItemSpan(maxLineSpan) }) {
            val footerModifier = Modifier.focusRequester(requesterAt(results.size))
                .onFocusChanged { footerFocused = it.hasFocus; if (it.hasFocus) browsingResults = true }
                .then(navigation(results.size))
            val click: () -> Unit = {
                if (!state.searchServerLoading && !state.searchLocalLoading) {
                    if (state.searchHasMore) {
                        pendingPage = state.searchPaginationGeneration to keys.toSet()
                        loadMore()
                    } else topRequester.requestFocus()
                }
            }
            val content: @Composable RowScope.() -> Unit = {
                when {
                    state.searchServerLoading || state.searchLocalLoading -> {
                        if (com.nikhil.niktv.discovery.LocalInlineSearchHeader.current == null) {
                            SearchButtonProgress(state.searchActivityProgress)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text("Loading more results…")
                    }
                    state.searchHasMore -> {
                        Icon(Icons.Default.ExpandMore, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.searchProviderMessage == null) "Show more results" else "Retry loading results")
                    }
                    else -> {
                        Text(if (state.searchProviderMessage == null) "No more results" else "Search incomplete")
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Default.KeyboardArrowUp, "Back to search", Modifier.size(18.dp))
                    }
                }
            }
            if (easy) NikTvSecondaryActionButton(click, footerModifier.fillMaxWidth(), content = content)
            else SearchQuietControl(click, footerModifier, content = content)
        }
    }
    }
}

private fun NikTvState.searchCategoryTitle(item: MediaItem): String? =
    searchCategories
        .firstOrNull { it.id == item.portalCategoryId }
        ?.title
        ?: searchCategories
            .firstOrNull { it.id == searchCategoryId }
            ?.title

private fun NikTvState.isSearchFavorite(item: MediaItem): Boolean =
    favorites.any { favorite ->
        favorite.media.id == item.id &&
            favorite.kind == (item.searchResultType ?: searchType).searchFavoriteKind()
    }

private fun NikTvState.searchFavoriteItem(
    item: MediaItem,
    categoryTitle: String?
): FavoriteItem =
    FavoriteItem(
        kind = (item.searchResultType ?: searchType).searchFavoriteKind(),
        media = item,
        categoryTitle = categoryTitle
    )

@Composable
private fun ModernSearchLiveResultRow(
    item: MediaItem,
    categoryTitle: String?,
    isFavorite: Boolean,
    toggleFavorite: () -> Unit,
    onClick: () -> Unit,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    kindBadge: String? = null
) {
    val remoteFocusColor = LocalRemoteFocusColor.current
    var menuOpen by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val artworkModel = remember(item.id, item.title, item.logo) {
        artworkRequest(context, item)
    }
    val dense = !LocalConfiguration.current.usesPhoneLayout(isTv)
    val compact = LocalConfiguration.current.usesPhoneLayout(isTv)
    val shape = RoundedCornerShape(14.dp)
    val programme = rememberCurrentLiveProgramme(item).value?.title

    Box {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .drawBehind { drawLine(SearchOutline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
                .onFocusChanged { focused = it.isFocused }.remoteFocusFrame(shape, drawBorder = false)
                .remoteCombinedClickable(
                    onClick = onClick,
                    onLongClick = { menuOpen = true }
                ),
            shape = shape,
            border = if (focused) BorderStroke(2.dp, remoteFocusColor) else null,
            color = Color.Transparent
        ) {
            Row(
                Modifier.padding(if (dense) 6.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                /*
                 * SEARCH_LIVE_FIT_V4
                 *
                 * Channel artwork is a logo, not a poster. Fit it inside a
                 * bounded neutral canvas instead of cropping it to 16:9.
                 */
                Surface(
                    modifier = Modifier
                        .width(if (dense) 72.dp else if (compact) 104.dp else 142.dp)
                        .aspectRatio(16f / 9f),
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFF0F1F3)
                ) {
                    Box(
                        Modifier.padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (item.logo.isNullOrBlank()) {
                            Icon(
                                Icons.Default.LiveTv,
                                null,
                                Modifier.size(if (isTv) 28.dp else 34.dp),
                                tint = Color(0xFF454A52)
                            )
                        } else {
                            SubcomposeAsyncImage(
                                artworkModel,
                                item.title,
                                Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            ) {
                                val artworkState by painter.state.collectAsState()
                                when (artworkState) {
                                    is coil3.compose.AsyncImagePainter.State.Success ->
                                        SubcomposeAsyncImageContent()

                                    else ->
                                        Icon(
                                            Icons.Default.LiveTv,
                                            null,
                                            Modifier.size(34.dp),
                                            tint = Color(0xFF454A52)
                                        )
                                }
                            }
                        }
                    }
                }

                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        item.title,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = if (!LocalConfiguration.current.usesPhoneLayout(isTv)) 12.sp else 11.sp,
                            lineHeight = if (!LocalConfiguration.current.usesPhoneLayout(isTv)) 14.sp else 13.sp
                        ),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = if (dense) 2 else 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    SearchResultCategory(kindBadge, categoryTitle)

                    programme?.let {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.FiberManualRecord,
                                contentDescription = null,
                                modifier = Modifier.size(9.dp),
                                tint = Color(0xFFE50914)
                            )
                            Text(
                                "Now playing: $it",
                                color = Color(0xFFCACDD2),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Icon(
                    Icons.Default.PlayArrow,
                    "Open ${item.title}",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        SearchFavoriteMenu(
            item = item.copy(searchResultType = SearchContentType.LIVE_TV),
            expanded = menuOpen,
            isFavorite = isFavorite,
            onDismiss = { menuOpen = false },
            onToggle = {
                menuOpen = false
                toggleFavorite()
            }
        )
    }
}

@Composable
private fun ModernSearchMediaResultRow(
    item: MediaItem,
    type: SearchContentType,
    categoryTitle: String?,
    isFavorite: Boolean,
    toggleFavorite: () -> Unit,
    onClick: () -> Unit,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    kindBadge: String? = null
) {
    val remoteFocusColor = LocalRemoteFocusColor.current
    var menuOpen by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val dense = !LocalConfiguration.current.usesPhoneLayout(isTv)
    val artworkModel = remember(item.id, item.title, item.logo) {
        artworkRequest(context, item)
    }
    val shape = RoundedCornerShape(14.dp)
    val description = item.description?.takeIf { it.isNotBlank() }
    val fallbackIcon =
        if (type == SearchContentType.SERIES) {
            Icons.Default.VideoLibrary
        } else {
            Icons.Default.Movie
        }

    Box {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .drawBehind { drawLine(SearchOutline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) }
                .onFocusChanged { focused = it.isFocused }.remoteFocusFrame(shape, drawBorder = false)
                .remoteCombinedClickable(
                    onClick = onClick,
                    onLongClick = { menuOpen = true }
                ),
            shape = shape,
            border = if (focused) BorderStroke(2.dp, remoteFocusColor) else null,
            color = Color.Transparent
        ) {
            Row(
                Modifier.padding(if (dense) 6.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Box(
                    Modifier
                        .width(if (dense) 32.dp else 48.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF292D34)),
                    contentAlignment = Alignment.Center
                ) {
                    if (item.logo.isNullOrBlank()) {
                        Icon(
                            fallbackIcon,
                            null,
                            Modifier.size(34.dp),
                            tint = Color.LightGray
                        )
                    } else {
                        SubcomposeAsyncImage(
                            artworkModel,
                            item.title,
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        ) {
                            val artworkState by painter.state.collectAsState()
                            when (artworkState) {
                                is coil3.compose.AsyncImagePainter.State.Success ->
                                    SubcomposeAsyncImageContent()

                                else ->
                                    Icon(
                                        fallbackIcon,
                                        null,
                                        Modifier.size(34.dp),
                                        tint = Color.LightGray
                                    )
                            }
                        }
                    }
                }

                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(if (dense) 2.dp else 5.dp)
                ) {
                    Text(
                        item.title,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = if (!LocalConfiguration.current.usesPhoneLayout(isTv)) 12.sp else 11.sp,
                            lineHeight = if (!LocalConfiguration.current.usesPhoneLayout(isTv)) 14.sp else 13.sp
                        ),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = if (dense) 2 else 3,
                        overflow = TextOverflow.Ellipsis
                    )

                    SearchResultCategory(kindBadge, categoryTitle)

                    description?.takeUnless { dense }?.let {
                        Text(
                            it,
                            color = Color(0xFFB8BCC4),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    "Open ${item.title}",
                    tint = Color(0xFFB8BCC4)
                )
            }
        }

        SearchFavoriteMenu(
            item = item.copy(searchResultType = type),
            expanded = menuOpen,
            isFavorite = isFavorite,
            onDismiss = { menuOpen = false },
            onToggle = {
                menuOpen = false
                toggleFavorite()
            }
        )
    }
}

@Composable
private fun ModernSearchPosterResultCard(
    item: MediaItem,
    type: SearchContentType,
    categoryTitle: String?,
    isFavorite: Boolean,
    toggleFavorite: () -> Unit,
    onClick: () -> Unit,
    isTv: Boolean,
    modifier: Modifier = Modifier
) {
    ModernCompactMediaCard(
        item = item.copy(searchResultType = type),
        subtitle = categoryTitle.orEmpty(),
        onClick = onClick,
        isFavorite = isFavorite,
        onFavorite = toggleFavorite,
        // Match Continue Watching's smaller TV typography without shrinking
        // the result grid's posters. Give long provider titles more lines.
        titleScale = if (isTv) 0.82f else 1f,
        titleMaxLines = 5,
        subtitleMaxLines = 2,
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun SearchFavoriteMenu(
    item: MediaItem? = null,
    expanded: Boolean,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onToggle: () -> Unit
) {
    ModernTileActionsMenu(expanded, isFavorite, onDismiss, onToggle,
        clear = null, recommendationItem = item)
}

@Composable
private fun SearchResultCategory(badge: String?, category: String?) {
    if (badge == null && category.isNullOrBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        badge?.let { SearchMetadataBadge(it, SearchRaised) }
        category?.takeIf { it.isNotBlank() }?.let {
            Text(it, Modifier.weight(1f, fill = false), color = SearchMuted, style = MaterialTheme.typography.labelSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SearchMetadataBadge(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = color
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
