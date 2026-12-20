package com.nikhil.niktv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.input.InputMode
import kotlinx.coroutines.delay

internal enum class PlayerSettingKind(val title: String, val primaryOrder: Int? = null) {
    SUBTITLES("Subtitles", 0), AUDIO("Audio", 1), SPEED("Speed", 2), FIT("Video fit", 3),
    PICTURE("Picture", 4), PLAYER("Player", 5), DECODER("Decoder"), DOWNLOAD("Download", 6), SOURCE("Source", 7), REFRESH("Refresh", 0),
    INTRO("Intro timing"), TIMEOUT("Controls timeout"), SEEK_INTERVAL("Seek interval"), GESTURES("Gestures"), MULTI_VIEW("Multi-View / Split Screen"), CRICKET("Cricket scores"), INFORMATION("Stream info"), PIP("Mini player")
}

internal data class PlayerSettingAction(
    val kind: PlayerSettingKind,
    val icon: ImageVector,
    val contentDescription: String,
    val onClick: () -> Unit,
    val requester: FocusRequester,
    val modifier: Modifier = Modifier,
    val selected: Boolean = false,
    val progress: Float? = null,
    val indeterminateProgress: Boolean = false,
    val badgeText: String? = null,
    val value: String? = null
) {
    fun displayValue(): String = value ?: badgeText ?: when (kind) {
        PlayerSettingKind.PICTURE -> contentDescription.substringAfter(": ", "Standard")
        PlayerSettingKind.PLAYER -> contentDescription.substringAfter(": ", "Auto")
        PlayerSettingKind.FIT -> contentDescription.substringAfter(": ", "Fit")
        PlayerSettingKind.TIMEOUT -> contentDescription.substringAfter(": ", "3 seconds")
        PlayerSettingKind.DOWNLOAD -> if (selected) "Saved" else "Not saved"
        else -> ""
    }
}

private val LocalPlayerActionScroll = staticCompositionLocalOf<ScrollState?> { null }

/** Transport stays fixed; only the bounded settings viewport may scroll. */
@Composable
internal fun RowScope.PlayerBottomActions(scroll: ScrollState, content: @Composable RowScope.() -> Unit) {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val television = rememberPlayerTvDevice()
    val dockHeight = when {
        configuration.usesPhoneLayout(television) -> 58.dp
        configuration.usesShortWideLayout(television) -> 64.dp
        else -> 66.dp
    }
    CompositionLocalProvider(LocalPlayerActionScroll provides scroll) {
        Row(Modifier.weight(1f).heightIn(min = dockHeight).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/** Settings expand inline from the persistent bottom-row trigger. */
internal class PlayerSettingsRibbonState {
    private var target: FocusRequester? = null
    private var scroll: ScrollState? = null
    fun bindScroll(value: ScrollState) { scroll = value }
    private var actions: List<PlayerSettingAction> = emptyList()
    var revealOnOpen = false
        private set
    fun entry(actions: List<PlayerSettingAction>): FocusRequester = actions.last().requester
    fun firstOr(fallback: FocusRequester): FocusRequester = actions.firstOrNull()?.requester ?: fallback
    fun open(actions: List<PlayerSettingAction>, directional: Boolean = true) {
        this.actions = actions
        scroll?.let { it.dispatchRawDelta(-it.value.toFloat()) }
        revealOnOpen = false
        // Opening only reveals options. The persistent Settings trigger retains
        // focus until the user deliberately enters the row with Left.
        target = null
    }
    fun restore(requester: FocusRequester) {
        revealOnOpen = false
        // Retain a mounted origin before a popup leaves. Recreated engine controls
        // consume the pending request on attachment instead of a delayed correction.
        target = if (runCatching { requester.requestFocus() }.getOrDefault(false)) null else requester
    }
    fun revealed() { revealOnOpen = false }
    fun attach(requester: FocusRequester) {
        if (target == requester && runCatching { requester.requestFocus() }.getOrDefault(false)) target = null
    }
}

@Composable
internal fun RowScope.PlayerSettingsRibbon(
    visible: Boolean,
    actions: List<PlayerSettingAction>,
    state: PlayerSettingsRibbonState,
    toggle: FocusRequester,
    left: FocusRequester,
    up: FocusRequester,
    onDismiss: () -> Unit,
    onFocused: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (!visible || actions.isEmpty()) return
    fun dismiss() {
        // The trigger keeps its place in the dock and owns focus before removal.
        runCatching { toggle.requestFocus() }
        onDismiss()
    }
    BackHandler(onBack = ::dismiss)
    val fallbackScroll = androidx.compose.foundation.rememberScrollState()
    val scroll = LocalPlayerActionScroll.current ?: fallbackScroll
    SideEffect { state.bindScroll(scroll) }
    BoxWithConstraints(modifier.weight(1f)) {
    StableTileFocusViewport {
    Row(Modifier.horizontalScroll(scroll, reverseScrolling = true).widthIn(min = maxWidth).padding(horizontal = 4.dp).onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) { dismiss(); true } else false
    }, horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        // PlayerChromeIconButton already reserves its explicit 40/44dp target.
        // Material's extra 48dp touch bounds otherwise extend beyond that target
        // and are clipped when a focused edge item is brought into this scroller.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        actions.forEachIndexed { index, action -> key(action.kind) {
            val previous = actions.getOrNull(index - 1)?.requester ?: left
            val next = actions.getOrNull(index + 1)?.requester ?: toggle
            var focused by remember { mutableStateOf(false) }
            var showHint by remember { mutableStateOf(false) }
            var hintActivity by remember { mutableIntStateOf(0) }
            val inputMode = LocalInputModeManager.current.inputMode
            val television = rememberPlayerTvDevice()
            val directional = inputMode == InputMode.Keyboard || television
            val activeWindow = LocalWindowInfo.current.isWindowFocused
            LaunchedEffect(focused, directional, activeWindow, hintActivity) {
                showHint = false
                if (focused && directional && activeWindow) { delay(900); showHint = true }
            }
            Box {
            PlayerChromeIconButton(action.icon, action.contentDescription, action.onClick,
                modifier = Modifier.then(action.modifier).focusRequester(action.requester)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) { showHint = false; hintActivity++ }
                        false
                    }
                    .onGloballyPositioned { state.attach(action.requester) }
                    .semantics { stateDescription = action.displayValue() }
                    .focusProperties { this.left = previous; right = next; this.up = up }
                    .playerDpadFocusRoutes(left = previous, right = next, up = up),
                selected = action.selected, progress = action.progress,
                indeterminateProgress = action.indeterminateProgress, badgeText = action.badgeText,
                size = 40.dp, iconSize = 19.dp, scaleOnFocus = false, compact = true,
                onFocused = { focused = it; if (!it) showHint = false; onFocused(it) })
            if (showHint && focused && directional && activeWindow)
                com.nikhil.niktv.discovery.DiscoveryActionHint(action.kind.title + action.displayValue().takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty(),
                    above = true, accessibilityLabel = "Player control help")
            }
        } }
        }
    }
    }
    }
}
