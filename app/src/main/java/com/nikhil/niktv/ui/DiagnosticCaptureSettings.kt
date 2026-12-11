package com.nikhil.niktv.ui

import android.content.Intent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.nikhil.niktv.data.AppDiagnosticCapture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Uses the same section cards and row targets as the rest of Settings. */
@Composable
internal fun DiagnosticCaptureSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewRequester = remember { FocusRequester() }
    val closeRequester = remember { FocusRequester() }
    var restoreViewer by remember { mutableStateOf(false) }
    val windowActive = LocalWindowInfo.current.isWindowFocused
    var enabled by remember { mutableStateOf(AppDiagnosticCapture.enabled(context)) }
    var sensitive by remember { mutableStateOf(AppDiagnosticCapture.sensitive(context)) }
    var report by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(restoreViewer, windowActive, report) {
        if (restoreViewer && windowActive && report == null &&
            runCatching { viewRequester.requestFocus() }.getOrDefault(false)) restoreViewer = false
    }
    val closeReport = { restoreViewer = true; report = null }
    SettingsSection("Capture", page = SettingsPage.DIAGNOSTICS) {
        SettingsControlRow("Capture logs", checked = enabled,
            description = "Playback and request activity",
            onToggle = { enabled = it; AppDiagnosticCapture.setEnabled(context, it) })
        SettingsDivider()
        SettingsControlRow("Include URLs & credentials", checked = sensitive,
            description = "Unmasked links and authentication",
            onToggle = { sensitive = it; AppDiagnosticCapture.setSensitive(context, it) })
    }
    SettingsSection("Reports", page = SettingsPage.DIAGNOSTICS) {
        SettingsControlRow("View logs", modifier = Modifier.focusRequester(viewRequester),
            description = if (busy) "Preparing report…" else message ?: "Inspect, share or clear captured logs",
            onClick = {
                if (!busy) scope.launch {
                    busy = true
                    try { report = withContext(Dispatchers.IO) { AppDiagnosticCapture.report(context) } }
                    finally { busy = false }
                }
            })
    }
    Text(if (sensitive) "Reports contain credentials. Share privately." else "Up to 4 MB · This device only",
        Modifier.padding(horizontal = 8.dp), color = SettingsMuted, style = MaterialTheme.typography.bodySmall)

    report?.let { text ->
        NikChoiceSheet(onDismissRequest = closeReport,
            modifier = Modifier.initialFocusEntry(closeRequester),
            title = { Text("Diagnostic logs") }, sheetMaxWidth = 900.dp,
            text = {
                Surface(Modifier.fillMaxWidth(), shape = NikDesign.fieldShape, color = Color(0xFF10151E)) {
                    SelectionContainer {
                        Text(text.takeLast(20_000), Modifier.padding(12.dp).focusable(),
                            color = Color(0xFFCFD7E3), fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp, lineHeight = 18.sp)
                    }
                }
            },
            dismissButton = {
                NikTvTextActionButton(onClick = closeReport, modifier = Modifier.focusRequester(closeRequester)) { Text("Close") }
            },
            confirmButton = {
                NikTvTextActionButton(onClick = {
                    scope.launch {
                        report = withContext(Dispatchers.IO) {
                            AppDiagnosticCapture.clear(context)
                            AppDiagnosticCapture.report(context)
                        }
                        message = "Logs cleared"
                    }
                }) { Text("Clear logs") }
                NikTvTextActionButton(onClick = {
                    scope.launch {
                        runCatching {
                            val file = withContext(Dispatchers.IO) {
                                File(context.cacheDir, "diagnostics").apply { mkdirs() }
                                    .let { File(it, "NikTV-diagnostics.txt") }
                                    .apply { writeText(text, Charsets.UTF_8) }
                            }
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share diagnostics"))
                        }.onFailure { message = "Could not share report" }
                    }
                }) { Text("Share report") }
            })
    }
}
