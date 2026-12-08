package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.*
import com.nikhil.niktv.torrent.StremioAddon
import com.nikhil.niktv.torrent.StremioAddonPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun StremioAddonSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by StremioAddonPreferences.addons.collectAsState()
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false,
        capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done, showKeyboardOnFocus = false)
    LaunchedEffect(context) { StremioAddonPreferences.load(context); ready = true }
    fun save(values: List<StremioAddon>) {
        if (busy) return
        busy = true
        scope.launch {
            try { StremioAddonPreferences.save(context, values); message = "Saved. Search for sources again to use these settings." }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { message = error.message ?: "Could not save add-ons." }
            finally { busy = false }
        }
    }
    SettingsSection("Stremio add-ons", page = SettingsPage.TORRENT_SOURCES) {
        SettingsGroupHeading("Stremio add-ons", "Movie and episode sources in the Torrent portal. Torrentio is included. Configured URLs are encrypted on this device for all profiles.")
        if (ready) entries.forEach { entry -> key(entry.id) {
            var editedName by rememberSaveable(entry.name) { mutableStateOf(entry.name) }
            var editedUrl by rememberSaveable(entry.manifestUrl) { mutableStateOf(entry.manifestUrl) }
            SettingsControlRow(entry.name, description = "Include this add-on when searching movie and episode sources.",
                checked = entry.enabled, enabled = !busy, onToggle = { enabled -> save(entries.map { if (it.id == entry.id) it.copy(enabled = enabled) else it }) })
            SettingsTextEditRow("Add-on name", editedName, { editedName = it }, "Name shown in the source list.")
            SettingsTextEditRow("Manifest URL", editedUrl, { editedUrl = it },
                "Paste the complete configured HTTPS manifest.json installation URL. It may contain private account keys.",
                password = true, keyboardOptions = keyboard)
            FlowRow(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NikTvSecondaryActionButton({ save(entries.map { if (it.id == entry.id) it.copy(name = editedName, manifestUrl = editedUrl) else it }) }, enabled = !busy) { Text("Save ${entry.name}") }
                NikTvSecondaryActionButton({ save(entries.filterNot { it.id == entry.id }) }, enabled = !busy) { Text("Remove") }
            }
            HorizontalDivider(color = SettingsOutline)
        } }
        SettingsGroupHeading("Add another add-on", "Supports standard IMDb movie/episode stream add-ons. Catalog-only, external-app, archive and Usenet results are not playable here.")
        SettingsTextEditRow("New add-on name", name, { name = it }, "For example, Comet or Orion.")
        SettingsTextEditRow("New manifest URL", url, { url = it }, "Paste the configured manifest.json URL from the add-on's installation page.",
            password = true, keyboardOptions = keyboard)
        NikTvSecondaryActionButton({ save(entries + StremioAddon(java.util.UUID.randomUUID().toString(), name, url)) },
            modifier = Modifier.padding(12.dp), enabled = ready && !busy && name.isNotBlank() && url.isNotBlank() && entries.size < 12) { Text("Add add-on") }
        message?.let { Text(it, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall) }
    }
}
