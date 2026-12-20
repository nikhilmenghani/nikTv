package com.nikhil.niktv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.nikhil.niktv.data.PlayerGesturePreferences
import com.nikhil.niktv.data.PlayerSwipeGesture
import com.nikhil.niktv.data.UserScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The player's switches use the same portable viewer preferences as Profile settings. */
@Composable
internal fun PlayerGestureControlsDialog(owner: UserScope, onDismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val configuration = LocalConfiguration.current
    val controls by rememberPlayerSwipeControls(owner)
    val scope = rememberCoroutineScope()
    val seek = remember(owner) { FocusRequester() }
    val requesters = remember(owner) { PlayerSwipeGesture.entries.associateWith { FocusRequester() } }
    val close = remember(owner) { FocusRequester() }
    var saving by remember(owner) { mutableStateOf<PlayerSwipeGesture?>(null) }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    NikContentSheet(onDismissRequest = onDismiss, sheetMaxWidth = 440.dp) {
            Column(Modifier.fillMaxWidth().heightIn(max = (configuration.screenHeightDp * .84f).dp).padding(12.dp)
                .playerChoiceFocusEntry(requesters.getValue(PlayerSwipeGesture.CHANNELS)),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Gestures", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    TileSheetCloseButton(onDismiss,
                        Modifier.focusRequester(close).focusProperties {
                            down = requesters.getValue(PlayerSwipeGesture.CHANNELS)
                            left = requesters.getValue(PlayerSwipeGesture.CHANNELS)
                        }, label = "Close gestures", size = 44.dp)
                }
                Text("Touch controls for this profile", style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = .65f))
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CompositionLocalProvider(LocalCompactSettingsRows provides false) {
                PlayerSwipeGesture.entries.forEachIndexed { index, gesture ->
                    val (title, description) = when (gesture) {
                        PlayerSwipeGesture.CHANNELS -> "Channels and episodes" to "Swipe up from the center, above the bottom 35%"
                        PlayerSwipeGesture.BRIGHTNESS -> "Brightness" to "Swipe vertically on the left side"
                        PlayerSwipeGesture.VOLUME -> "Volume" to "Swipe vertically on the right side"
                    }
                    SettingsControlRow(title, description = description, checked = controls.enabled(gesture),
                        modifier = Modifier.focusRequester(requesters.getValue(gesture)).focusProperties {
                            up = PlayerSwipeGesture.entries.getOrNull(index - 1)?.let(requesters::getValue) ?: close
                            down = PlayerSwipeGesture.entries.getOrNull(index + 1)?.let(requesters::getValue) ?: seek
                        }, onToggle = change@{ enabled ->
                            // A pending disk write must not detach the focused row.
                            if (saving != null) return@change
                            saving = gesture; error = null
                            scope.launch {
                                try { PlayerGesturePreferences.setSwipe(context, owner, gesture, enabled) }
                                catch (cancel: CancellationException) { throw cancel }
                                catch (_: Exception) { error = "Could not save this change. Please try again." }
                                finally { saving = null }
                            }
                        })
                }
                SettingsControlRow("Seek interval", value = "${controls.seekSeconds} seconds",
                    description = "Press to cycle through 3, 5, 10, 15, 20 or 30 seconds",
                    modifier = Modifier.focusRequester(seek).focusProperties {
                        up = requesters.getValue(PlayerSwipeGesture.VOLUME)
                        down = close
                    }, onClick = {
                        error = null
                        scope.launch {
                            try { PlayerGesturePreferences.cycleSeek(context, owner) }
                            catch (cancel: CancellationException) { throw cancel }
                            catch (_: Exception) { error = "Could not save the seek interval." }
                        }
                    })
                Text("Offline playback: tap the center to pause or resume. Double-tap either side or swipe horizontally to seek.",
                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .7f))
                }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
    }
}

@Composable
internal fun rememberSeekIntervalAction(owner: UserScope?, seconds: Int): PlayerSettingAction {
    val context = LocalContext.current.applicationContext
    val requester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    return PlayerSettingAction(
        kind = PlayerSettingKind.SEEK_INTERVAL, requester = requester,
        icon = Icons.Default.FastForward, badgeText = "${seconds}s",
        contentDescription = "Seek interval: $seconds seconds",
        onClick = {
            scope.launch {
                try { PlayerGesturePreferences.cycleSeek(context, owner) }
                catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) {
                    android.widget.Toast.makeText(context, "Could not save the seek interval.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    )
}
