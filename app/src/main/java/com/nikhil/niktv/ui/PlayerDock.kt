package com.nikhil.niktv.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

internal enum class PlayerDockStyle(val label: String) {
    FLOATING("Floating icons"), UNIFIED("Unified dock"), MINIMAL("Minimal")
}

internal val LocalDockStyle = staticCompositionLocalOf<PlayerDockStyle?> { null }
private val DockSurface = Color(0xDB12141A)
private val DockEdge = BorderStroke(1.dp, Color.White.copy(alpha = .17f))

@Composable
internal fun PlayerDock(
    modifier: Modifier,
    compact: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("player_controls", Context.MODE_PRIVATE) }
    var style by remember(prefs) {
        val saved = prefs.getString("layout", null)
        mutableStateOf(PlayerDockStyle.entries.find { it.name == saved } ?: PlayerDockStyle.FLOATING)
    }
    val unified = style == PlayerDockStyle.UNIFIED
    val shape = RoundedCornerShape(22.dp)
    val scrim = remember { Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .43f))) }
    CompositionLocalProvider(LocalDockStyle provides style, LocalContentColor provides Color.White,
        LocalDockChange provides { chosen ->
            style = chosen
            prefs.edit().putString("layout", chosen.name).apply()
        }) {
        Box(modifier.then(if (unified) Modifier else Modifier.background(scrim))
            .padding(horizontal = if (compact) 12.dp else 24.dp, vertical = if (compact) 8.dp else 14.dp),
            contentAlignment = Alignment.BottomCenter) {
            Column(Modifier.widthIn(max = when (style) {
                PlayerDockStyle.UNIFIED -> 620.dp
                PlayerDockStyle.MINIMAL -> 920.dp
                PlayerDockStyle.FLOATING -> 1400.dp
            }).fillMaxWidth().then(
                if (unified) Modifier.background(DockSurface, shape).border(DockEdge, shape)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
                else Modifier
            ), horizontalAlignment = Alignment.CenterHorizontally, content = content)
        }
    }
}

private val LocalDockChange = compositionLocalOf<(PlayerDockStyle) -> Unit> { {} }

@Composable
internal fun PlayerDockButtons(
    modifier: Modifier,
    settings: List<PlayerSettingAction>,
    ribbon: PlayerSettingsRibbonState,
    expanded: Boolean,
    hideTransport: Boolean,
    onExpand: (Boolean) -> Unit,
    toggle: FocusRequester,
    previous: FocusRequester,
    up: FocusRequester,
    onFocused: (Boolean) -> Unit,
    openQueue: (() -> Unit)?,
    transport: @Composable RowScope.(FocusRequester) -> Unit
) {
    val style = requireNotNull(LocalDockStyle.current)
    val change = LocalDockChange.current
    val layoutButton = remember { FocusRequester() }
    val queueButton = remember { FocusRequester() }
    var choosing by remember { mutableStateOf(false) }
    val actions = settings + PlayerSettingAction(PlayerSettingKind.LAYOUT, Icons.Default.DashboardCustomize,
        "Control layout", { choosing = true }, layoutButton, value = style.label)
    val directional = playerUsesDirectionalInput()
    val shortWide = LocalConfiguration.current.usesShortWideLayout(rememberPlayerTvDevice())
    val buttonSize = com.nikhil.niktv.discovery.iconActionSize(shortWide)
    val gap = 8.dp
    // The player already fades on first reveal. Animate subsequent row swaps
    // in the draw layer so the old actions never remain focusable during exit.
    val lastMode = remember { mutableStateOf(expanded) }
    val reveal = remember(expanded) { Animatable(if (lastMode.value == expanded) 1f else 0f) }
    LaunchedEffect(reveal) {
        lastMode.value = expanded
        reveal.animateTo(1f, tween(180, easing = LinearOutSlowInEasing))
    }
    BoxWithConstraints(modifier) {
        val minimal = style == PlayerDockStyle.MINIMAL
        val wide = maxWidth >= 540.dp
        val shortcuts = buildList {
            if (!expanded && wide) {
                if (!minimal && openQueue != null) add(PlayerSettingAction(PlayerSettingKind.QUEUE,
                    Icons.AutoMirrored.Filled.List, "Playback list", openQueue, queueButton))
                settings.firstOrNull { it.kind == PlayerSettingKind.SUBTITLES }?.let(::add)
                if (!minimal) settings.firstOrNull { it.kind == PlayerSettingKind.FIT }?.let(::add)
            }
        }
        val left = if (expanded) ribbon.entry(actions) else shortcuts.lastOrNull()?.requester ?: previous
        val side = minimal && wide && !expanded
        // Balance the right-hand actions when there is room. The transport can
        // scroll on small windows, but the settings toggle is always reachable.
        Row(Modifier.fillMaxWidth().heightIn(min = buttonSize + 12.dp).graphicsLayer {
            alpha = reveal.value
            translationX = (1f - reveal.value) * (if (expanded) 22.dp else (-16).dp).toPx()
        },
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            if (!hideTransport) {
                if (side) Spacer(Modifier.width(buttonSize + (buttonSize + gap) * shortcuts.size))
                val bounds = if (expanded) Modifier.widthIn(max = this@BoxWithConstraints.maxWidth * .6f)
                    else Modifier.weight(1f, fill = side)
                Box(bounds, contentAlignment = Alignment.Center) {
                    val pill = if (minimal) Modifier.background(DockSurface, CircleShape)
                        .border(DockEdge, CircleShape).padding(horizontal = 7.dp, vertical = 3.dp) else Modifier
                    Row(pill.horizontalScroll(rememberScrollState()).padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalAlignment = Alignment.CenterVertically) {
                        transport(if (expanded) actions.first().requester else shortcuts.firstOrNull()?.requester ?: toggle)
                    }
                }
                if (!minimal && shortcuts.isNotEmpty())
                    Spacer(Modifier.size(1.dp, 23.dp).background(Color.White.copy(alpha = .35f)))
            }
            if (expanded) {
                PlayerBottomActions(rememberScrollState()) {
                    PlayerSettingsRibbon(true, actions, ribbon, toggle,
                        if (hideTransport) FocusRequester.Cancel else previous, up,
                        onDismiss = { onExpand(false) }, onFocused = onFocused)
                }
            }
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp,
                LocalDockStyle provides if (minimal) null else style) {
                shortcuts.forEachIndexed { index, action ->
                    PlayerChromeIconButton(action.icon, action.contentDescription, action.onClick,
                        Modifier.focusRequester(action.requester).playerDpadFocusRoutes(
                            left = shortcuts.getOrNull(index - 1)?.requester ?: previous,
                            right = shortcuts.getOrNull(index + 1)?.requester ?: toggle, up = up),
                        scaleOnFocus = false, onFocused = onFocused, round = minimal)
                }
                PlayerChromeIconButton(Icons.Default.Tune,
                    if (expanded) "Hide extra controls" else "More controls",
                    onClick = {
                        if (directional) toggle.requestFocus()
                        if (!expanded) ribbon.open(actions, directional)
                        onExpand(!expanded)
                    },
                    modifier = Modifier.focusRequester(toggle)
                        .playerDpadFocusRoutes(left = left, right = FocusRequester.Cancel, up = up),
                    selected = expanded, scaleOnFocus = false, onFocused = onFocused, round = minimal)
            }
        }
    }
    if (choosing && expanded) {
        val entry = remember { FocusRequester() }
        NikMenuSheet(true, onDismissRequest = {
            choosing = false
            if (directional) ribbon.restore(layoutButton)
        }, title = "Control layout", initialFocus = entry) {
            PlayerDockStyle.entries.forEach { option ->
                val selected = style == option
                TileSheetAction(option.label, if (selected) Icons.Default.Check else Icons.Default.DashboardCustomize,
                    if (selected) Modifier.focusRequester(entry) else Modifier) {
                    if (directional) toggle.requestFocus()
                    choosing = false
                    change(option)
                    onExpand(false)
                }
            }
        }
    }
}
