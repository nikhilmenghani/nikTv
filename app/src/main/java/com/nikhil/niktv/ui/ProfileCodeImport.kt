package com.nikhil.niktv.ui

import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.data.ProfileCodeClient
import com.nikhil.niktv.data.ProfileCodeResult
import com.nikhil.niktv.model.PortalProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** An explicit setup operation; browsing and playback never call the code service. */
@Composable
internal fun ProfileCodeImport(
    mac: String,
    serial: String,
    enabled: Boolean,
    onSelect: (PortalProfile) -> Unit,
    loadOverride: (suspend (String, String, String) -> ProfileCodeResult)? = null,
    registerOverride: (suspend (PortalProfile) -> Unit)? = null
) {
    val context = LocalContext.current
    val client = remember(context) {
        val cooldown = context.getSharedPreferences("profile_code_traffic", android.content.Context.MODE_PRIVATE)
        ProfileCodeClient(BuildConfig.VERSION_NAME, "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty(),
            readCooldown = { cooldown.getLong("blocked_until", 0L) },
            writeCooldown = { cooldown.edit().putLong("blocked_until", it).apply() })
    }
    // Changing identity or leaving the Stalker editor cancels an outstanding import.
    key(mac, serial) {
        val scope = rememberCoroutineScope()
        var expanded by remember { mutableStateOf(false) }
        var code by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var result by remember { mutableStateOf<ProfileCodeResult?>(null) }
        var selected by remember { mutableStateOf<String?>(null) }
        var registering by remember { mutableStateOf<String?>(null) }
        NikTvTextActionButton(onClick = { expanded = !expanded }, enabled = !busy) {
            Text(if (expanded) "Hide profile-code setup" else "Use a Cast4k profile code")
        }
        if (expanded) {
            SettingsTextEditRow("Provider profile code", code, {
                code = it; error = null; result = null; selected = null
            }, "Enter the code supplied by your provider. This device's registered MAC and serial will be sent to Cast4k's profile service.")
            NikTvSecondaryActionButton(onClick = {
                if (busy) return@NikTvSecondaryActionButton
                busy = true; error = null; result = null; selected = null
                val requestedCode = code
                scope.launch {
                    try {
                        val loaded = loadOverride?.invoke(requestedCode, mac, serial) ?: client.load(requestedCode, mac, serial)
                        if (code == requestedCode) result = loaded
                    }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { if (code == requestedCode) error = failure.message ?: "Could not load provider portals." }
                    finally { busy = false }
                }
            }, enabled = enabled && code.isNotBlank() && mac.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                if (busy && registering == null) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (busy && registering == null) "Loading portals…" else "Load provider portals")
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            result?.let { loaded ->
                Text("Choose a portal to register this device, then save the connection.", style = MaterialTheme.typography.bodySmall)
                loaded.portals.forEach { portal ->
                    key(portal.portalUrl) {
                        NikTvSecondaryActionButton(onClick = {
                            if (busy) return@NikTvSecondaryActionButton
                            busy = true; registering = portal.portalUrl; error = null
                            val requestedCode = code
                            scope.launch {
                                try {
                                    if (registerOverride != null) registerOverride(portal) else client.register(portal)
                                    if (code == requestedCode && result == loaded) {
                                        selected = portal.portalUrl
                                        onSelect(portal)
                                    }
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (failure: Exception) { if (code == requestedCode) error = failure.message ?: "Could not register this portal." }
                                finally { busy = false; registering = null }
                            }
                        },
                            modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text(portal.name + if (selected == portal.portalUrl) " · Selected" else "")
                                Text(portal.portalUrl, style = MaterialTheme.typography.bodySmall)
                            }
                            if (registering == portal.portalUrl) {
                                Spacer(Modifier.width(8.dp))
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
