package com.nikhil.niktv.discovery

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.layout.layout

internal val easyBottomDestinations = listOf(EasyHomeAction.LIVE, EasyHomeAction.MOVIES,
    EasyHomeAction.SERIES, EasyHomeAction.SEARCH, EasyHomeAction.SAVED)

internal data class EasyNavigation(
    val selected: EasyHomeAction?,
    val requesters: Map<EasyHomeAction, FocusRequester>,
    val select: (EasyHomeAction) -> Unit
)

internal val LocalEasyNavigation = staticCompositionLocalOf<EasyNavigation?> { null }

/** A bounded sibling of the scrolling page, so cards never disappear beneath the dock. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EasyBottomNavigation(navigation: EasyNavigation) {
    val keyboardVisible = WindowInsets.isImeVisible
    val blocked = com.nikhil.niktv.data.ProfilePortalAccess.LocalBlockedTabs.current
    val easyBottomDestinations = easyBottomDestinations.filter { it.label !in blocked }
    val showPortals = LocalDirectPortalActions.current.size > 1
    val portal = remember { FocusRequester() }
    val openPortals = rememberPhonePortalMenu(portal, true)
    PortalPhoneDock(Modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        // Keep targets mounted across IME dismissal, as on Standard mobile Search.
        layout(placeable.width, if (keyboardVisible) 0 else placeable.height) {
            if (!keyboardVisible) placeable.placeRelative(0, 0)
        }
    }) {
        easyBottomDestinations.forEachIndexed { index, action ->
            val active = navigation.selected == action
            val icon = if (active) action.icon else when (action) {
                EasyHomeAction.LIVE -> Icons.Outlined.LiveTv
                EasyHomeAction.MOVIES -> Icons.Outlined.Movie
                EasyHomeAction.SERIES -> Icons.Outlined.Tv
                EasyHomeAction.SEARCH -> Icons.Outlined.Search
                EasyHomeAction.SAVED -> Icons.Outlined.VideoLibrary
                else -> action.icon
            }
            PortalPhoneNavigationItem(action.label, icon, active,
                click = { navigation.select(action) },
                modifier = Modifier.weight(1f).focusRequester(navigation.requesters.getValue(action))
                    .focusProperties {
                        left = easyBottomDestinations.getOrNull(index - 1)?.let(navigation.requesters::getValue) ?: FocusRequester.Cancel
                        right = easyBottomDestinations.getOrNull(index + 1)?.let(navigation.requesters::getValue) ?: if (showPortals) portal else FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    })
        }
        if (showPortals) PortalPhoneNavigationItem("Portals", Icons.Outlined.Subscriptions, false,
            tab = false, click = openPortals, modifier = Modifier.weight(1f).focusRequester(portal)
                .focusProperties {
                    left = navigation.requesters.getValue(easyBottomDestinations.last())
                    right = FocusRequester.Cancel
                    down = FocusRequester.Cancel
                })
    }
}
