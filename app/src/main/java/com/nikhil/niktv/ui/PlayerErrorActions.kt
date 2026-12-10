package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private data class ErrorAction(val id: String, val label: String, val accessibleLabel: String, val icon: ImageVector,
    val click: () -> Unit, val modifier: Modifier = Modifier, val enabled: Boolean = true, val primary: Boolean = false)

/** Stable, equally sized actions; only explicit Retry is the primary recovery action. */
@Composable
internal fun PlayerErrorActions(
    compact: Boolean,
    canNavigate: Boolean,
    onPrevious: () -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onNext: () -> Unit,
    onSwitchPlayer: () -> Unit,
    retryModifier: Modifier = Modifier,
    switchPlayerModifier: Modifier = Modifier,
    showAlternatePlayer: Boolean = true,
    onReauthenticate: (() -> Unit)? = null,
    reauthenticating: Boolean = false,
    onChooseSource: (() -> Unit)? = null,
    retryLabel: String? = null
) {
    val actions = buildList {
        if (canNavigate) add(ErrorAction("previous", "Previous", "Previous channel", Icons.Default.SkipPrevious, onPrevious))
        add(ErrorAction("back", "Back", "Go back", Icons.AutoMirrored.Filled.ArrowBack, onBack))
        add(ErrorAction("retry", retryLabel ?: "Retry", retryLabel ?: "Retry with fresh link", Icons.Default.Refresh,
            onRetry, retryModifier, primary = true))
        if (canNavigate) add(ErrorAction("next", "Next", "Next channel", Icons.Default.SkipNext, onNext))
        onReauthenticate?.let { add(ErrorAction("authenticate", if (reauthenticating) "Signing in…" else "Reauthenticate",
            if (reauthenticating) "Signing in…" else "Reauthenticate", Icons.Default.VpnKey, { if (!reauthenticating) it() })) }
        if (showAlternatePlayer) add(ErrorAction("player", "Choose player", "Choose player", Icons.Default.SwapHoriz,
            onSwitchPlayer, switchPlayerModifier))
        onChooseSource?.let { add(ErrorAction("source", "Sources", "Choose source and quality", Icons.Default.VideoLibrary, it)) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        val minimumWidth = (136 * fontScale).dp
        val availableColumns = ((maxWidth + 8.dp) / (minimumWidth + 8.dp)).toInt().coerceIn(1, 3)
        val columns = if (actions.size == 4 && availableColumns == 3) 2 else availableColumns
        val cellWidth = (maxWidth - 8.dp * (columns - 1)) / columns
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    row.forEach { action -> key(action.id) {
                        NikTvActionButton(action.label, action.click, primary = action.primary, icon = action.icon,
                            enabled = action.enabled,
                            modifier = action.modifier.width(cellWidth).height(44.dp)
                                .semantics { contentDescription = action.accessibleLabel })
                    } }
                }
            }
        }
    }
}
