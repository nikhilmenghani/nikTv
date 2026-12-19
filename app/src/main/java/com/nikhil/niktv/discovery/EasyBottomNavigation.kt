package com.nikhil.niktv.discovery

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.layout.layout

internal val DiscoveryPhoneDestination.easyAction: EasyHomeAction?
    get() = when (this) {
        DiscoveryPhoneDestination.HOME -> EasyHomeAction.HOME
        DiscoveryPhoneDestination.MOVIES -> EasyHomeAction.MOVIES
        DiscoveryPhoneDestination.SERIES -> EasyHomeAction.SERIES
        DiscoveryPhoneDestination.LIVE -> EasyHomeAction.LIVE
        DiscoveryPhoneDestination.LIBRARY -> EasyHomeAction.SAVED
        DiscoveryPhoneDestination.PROVIDERS -> null // The shared dock opens the portal menu.
    }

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
    val selected = DiscoveryPhoneDestination.entries.firstOrNull { it.easyAction != null && it.easyAction == navigation.selected }
    DiscoveryPhoneBottomNavigation(
        selected = selected,
        select = { it.easyAction?.let(navigation.select) },
        tabModifier = { destination ->
            val requester = destination.easyAction?.let(navigation.requesters::getValue)
            if (requester != null) Modifier.focusRequester(requester) else Modifier
        },
        modifier = Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            // Keep the targets mounted across keyboard dismissal.
            layout(placeable.width, if (keyboardVisible) 0 else placeable.height) {
                if (!keyboardVisible) placeable.placeRelative(0, 0)
            }
        })
}
