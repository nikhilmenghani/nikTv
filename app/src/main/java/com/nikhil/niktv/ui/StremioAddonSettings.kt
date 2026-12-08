package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.torrent.StremioAddon
import com.nikhil.niktv.torrent.StremioAddonClient
import com.nikhil.niktv.torrent.StremioAddonPreferences
import com.nikhil.niktv.torrent.defaultTorrentioAddon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

@Composable
internal fun StremioAddonSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember { StremioAddonClient(OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS).build()) }
    val entries by StremioAddonPreferences.addons.collectAsState()
    val entry = entries.singleOrNull()
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editedUrl by rememberSaveable(entry?.manifestUrl) { mutableStateOf(entry?.manifestUrl.orEmpty()) }
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false,
        capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done, showKeyboardOnFocus = false)
    LaunchedEffect(context) { StremioAddonPreferences.load(context); ready = true }
    fun save(value: StremioAddon, validate: Boolean = false) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val normalized = value.copy(manifestUrl = StremioAddonPreferences.manifestUrl(value.manifestUrl))
                if (validate) client.validate(normalized)
                StremioAddonPreferences.save(context, listOf(normalized))
                message = "Saved. Search for sources again to use these settings."
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { message = error.message ?: "Could not save Torrentio." }
            finally { busy = false }
        }
    }
    SettingsSection("Stremio add-ons", page = SettingsPage.TORRENT_SOURCES) {
        SettingsGroupHeading("Torrentio", "Movie and episode sources in the Torrent portal. The default installation uses direct torrents. Your configured link is encrypted on this device.")
        if (ready && entry != null) {
            SettingsControlRow("Torrentio", description = "Include Torrentio when searching for playback sources.",
                checked = entry.enabled, enabled = !busy, onToggle = { save(entry.copy(enabled = it)) })
            SettingsTextEditRow("Torrentio manifest URL", editedUrl, { editedUrl = it; message = null },
                "Use the default link or paste your configured Torrentio HTTPS or stremio:// installation link.",
                password = true, keyboardOptions = keyboard)
            NikTvSecondaryActionButton({ save(entry.copy(manifestUrl = editedUrl), validate = editedUrl != entry.manifestUrl) },
                modifier = Modifier.padding(12.dp), enabled = !busy && editedUrl.isNotBlank()) {
                Text(if (busy) "Saving…" else "Save Torrentio", style = MaterialTheme.typography.labelLarge)
            }
        } else if (ready) {
            NikTvSecondaryActionButton({ save(defaultTorrentioAddon) }, Modifier.padding(12.dp), enabled = !busy) {
                Text("Enable Torrentio", style = MaterialTheme.typography.labelLarge)
            }
        }
        message?.let { Text(it, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
    }
}
