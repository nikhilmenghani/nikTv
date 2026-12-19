package com.nikhil.niktv.discovery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import kotlinx.coroutines.launch
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.ui.StableTileFocusViewport
import com.nikhil.niktv.ui.isTvLikeDevice
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

internal data class PortalMenuItem(val label: String, val icon: ImageVector, val selected: Boolean,
    val modifier: Modifier = Modifier, val click: () -> Unit)

/** Shared wide chrome: stable focus origins, content-sized menu and inline search. */
@Composable
internal fun PortalWideNavigation(profile: String, openProfile: () -> Unit, back: () -> Unit,
    items: List<PortalMenuItem>, backModifier: Modifier = Modifier, searchModifier: Modifier = Modifier,
    searchOpen: Boolean = false, openSearch: (() -> Unit)? = null, closeSearch: () -> Unit = {},
    query: (@Composable (Modifier) -> Unit)? = null,
    entryWhenNoSelectedTab: FocusRequester? = null, submitSearch: (() -> Unit)? = null,
    showBack: Boolean = true,
    options: @Composable (Modifier) -> Unit) {
    val modernSearch = com.nikhil.niktv.ui.SearchLayoutPreferences.rememberModern()
    val inlineSearchOpen = searchOpen && modernSearch
    val owner = remember { SharedDiscoveryHeader() }
    val television = LocalContext.current.isTvLikeDevice(LocalConfiguration.current)
    val backTarget = remember { FocusRequester() }
    val optionsTarget = remember { FocusRequester() }
    val closeTarget = remember { FocusRequester() }
    val submitTarget = remember { FocusRequester() }
    val queryTarget = remember { FocusRequester() }
    val targets = remember(items.map { it.label }) { items.map { FocusRequester() } }
    val selectedIndex = items.indexOfFirst { it.selected }
    val explicitUnselectedEntry = entryWhenNoSelectedTab?.takeIf { selectedIndex < 0 }
    val entry = targets.getOrNull(selectedIndex) ?: explicitUnselectedEntry ?: targets.firstOrNull() ?: backTarget
    if (showBack) owner.focusTargets["Back"] = backTarget else owner.focusTargets.remove("Back")
    owner.focusTargets["Options"] = optionsTarget
    owner.focusTargets["Query"] = queryTarget
    owner.focusTargets["Close search"] = closeTarget
    items.forEachIndexed { index, item -> owner.focusTargets[item.label] = targets[index] }
    val keyboard = LocalSoftwareKeyboardController.current
    val reveal = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(searchOpen) { if (searchOpen) reveal.animateTo(1f, tween(220, easing = LinearEasing)) else reveal.snapTo(0f) }
    fun close() {
        if (closing) return
        closing = true
        owner.focusedTab = "Search"
        owner.searchRequester.requestFocus()
        keyboard?.hide()
        scope.launch {
            if (modernSearch) reveal.animateTo(0f, tween(220, easing = LinearEasing))
            closeSearch()
            closing = false
        }
    }
    val imeShown = rememberPortalImeVisibility()
    BackHandler(searchOpen) { if (imeShown) keyboard?.hide() else close() }
    fun Modifier.target(label: String, requester: FocusRequester, left: FocusRequester? = null,
        right: FocusRequester? = null): Modifier = focusRequester(requester)
        .onFocusChanged { if (it.isFocused) owner.focusedTab = label }
        .focusProperties { left?.let { this.left = it }; right?.let { this.right = it } }
        .onPreviewKeyEvent { event ->
            val next = when (event.key) { Key.DirectionLeft -> left; Key.DirectionRight -> right; else -> null }
            if (next == null) false else { if (event.type == KeyEventType.KeyDown) next.requestFocus(); true }
        }
    CompositionLocalProvider(LocalSharedDiscoveryHeader provides owner,
        LocalInlineSearchClose provides if (modernSearch && searchOpen) ({ close() }) else null) {
      Column(Modifier.fillMaxWidth()) {
        PortalWideHeader(profile, openProfile,
            Modifier.discoveryHeaderFocusEntry(if (searchOpen) queryTarget else entry,
                selectedNow = {
                    // A nested destination such as Categories has no selected
                    // main tab. Its explicit origin outranks a remembered tab.
                    if (!searchOpen && explicitUnselectedEntry != null) explicitUnselectedEntry
                    else owner.entryRequester(if (searchOpen) queryTarget else entry)
                }), unified = true, attachedSearch = inlineSearchOpen) {
            if (showBack) DiscoveryAction("Back", Icons.AutoMirrored.Filled.ArrowBack, iconOnly = true,
                focusHint = false, modifier = backModifier.target("Back", backTarget,
                    right = if (openSearch != null) owner.searchRequester else targets.firstOrNull()), onClick = { if (searchOpen) close() else back() })
            if (openSearch != null) DiscoveryAction("Search", Icons.Default.Search, iconOnly = true,
                selected = searchOpen, focusHint = false,
                modifier = searchModifier.target("Search", owner.searchRequester,
                    left = backTarget.takeIf { showBack }, right = if (inlineSearchOpen) queryTarget else targets.firstOrNull())
                    .focusProperties { if (searchOpen && !modernSearch) down = queryTarget },
                onClick = openSearch)
            Box(Modifier.weight(1f, fill = inlineSearchOpen).fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
            Row(Modifier.graphicsLayer { alpha = if (inlineSearchOpen) 1f - reveal.value else 1f }
                .then(if (inlineSearchOpen) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                StableTileFocusViewport {
                    Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        items.forEachIndexed { index, item ->
                            PortalWideTab(item.label, selected = item.selected,
                                modifier = item.modifier.target(item.label, targets[index],
                                    left = targets.getOrNull(index - 1) ?: if (openSearch != null) owner.searchRequester else backTarget.takeIf { showBack },
                                    right = targets.getOrNull(index + 1) ?: optionsTarget)
                                    .focusProperties { canFocus = !inlineSearchOpen }
                                    .semantics { contentDescription = item.label; role = Role.Tab; selected = item.selected }) {
                                // A pointer can click a different tab while the remote still owns Home.
                                val previous = owner.focusedTab
                                owner.focusedTab = item.label
                                if (television && previous != item.label) targets[index].requestFocus()
                                item.click()
                            }
                        }
                    }
                }
                options(Modifier.target("Options", optionsTarget, left = targets.lastOrNull() ?: backTarget)
                    .focusProperties { canFocus = !inlineSearchOpen })
            }
            if (inlineSearchOpen && query != null) Row(Modifier.matchParentSize().portalSearchReveal(reveal.value), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                query(Modifier.weight(1f).focusRequester(queryTarget)
                    .onFocusChanged { if (it.isFocused) owner.focusedTab = "Query" }
                    .focusProperties { left = owner.searchRequester; right = closeTarget }
                    )
                DiscoveryAction("Close search", Icons.Default.Close, iconOnly = true, focusHint = false,
                    modifier = Modifier.target("Close search", closeTarget, left = queryTarget), onClick = ::close)
            }
            }
        }
        if (searchOpen && !modernSearch && query != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                query(Modifier.weight(1f).focusRequester(queryTarget)
                    .onFocusChanged { if (it.isFocused) owner.focusedTab = "Query" }
                    .focusProperties { up = owner.searchRequester; right = if (submitSearch == null) closeTarget else submitTarget })
                if (submitSearch != null) DiscoveryAction("Submit search", Icons.Default.Search, iconOnly = true, focusHint = false,
                    modifier = Modifier.target("Submit search", submitTarget, left = queryTarget, right = closeTarget),
                    onClick = { keyboard?.hide(); submitSearch() })
                DiscoveryAction("Close search", Icons.Default.Close, iconOnly = true, focusHint = false,
                    modifier = Modifier.target("Close search", closeTarget, left = if (submitSearch == null) queryTarget else submitTarget), onClick = ::close)
            }
        }
      }
    }
}
