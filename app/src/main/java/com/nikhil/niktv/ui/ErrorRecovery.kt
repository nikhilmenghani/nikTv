package com.nikhil.niktv.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.MainActivity
import com.nikhil.niktv.data.redactDiagnosticLine
import com.nikhil.niktv.model.PlayingMedia
import java.time.Instant

internal val LocalDiagnosticCollector = staticCompositionLocalOf<NikTvViewModel?> { null }

internal fun errorSummaryForCopy(message: String, source: String, playing: PlayingMedia?): String = buildString {
    appendLine("NikTV ${BuildConfig.VERSION_NAME} · ${Instant.now()} · Android ${Build.VERSION.SDK_INT}")
    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
    appendLine("Screen / player: $source")
    playing?.let {
        appendLine("Media: ${it.catalogType}, S${it.media.seasonNumber ?: "-"} E${it.media.episodeNumber ?: "-"}")
        appendLine("Offline: ${it.offlinePlayback}, alternate: ${it.alternateSource != null}")
        it.portalQuality?.let { quality ->
            val selected = quality.variants.firstOrNull { variant -> variant.id == quality.selectedId }
            appendLine("Quality heights: ${quality.variants.map { variant -> variant.height }}; selected: ${selected?.height ?: "unknown"}; preference: ${quality.preferredHeight}")
        }
        appendLine("Resume ms: ${it.resumePositionMillis}, auth retries: ${it.authorizationRetryCount}, decoder retries: ${it.decoderRecoveryCount}")
    }
    appendLine("Error: " + redactDiagnosticLine(message.take(4096)))
}

@Composable
internal fun diagnosticCopyAction(message: String, source: String, playing: PlayingMedia? = null): () -> Unit {
    val context = LocalContext.current
    val collector = LocalDiagnosticCollector.current
    return {
        val summary = errorSummaryForCopy(message, source, playing)
        fun publish(report: String) {
            val success = runCatching {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("NikTV diagnostics", (summary + report).take(120_000)))
            }.isSuccess
            if (!success || Build.VERSION.SDK_INT < 33)
                Toast.makeText(context, if (success) "Diagnostics copied" else "Unable to copy diagnostics", Toast.LENGTH_SHORT).show()
        }
        if (collector != null && (playing != null || source == "Portal") &&
            playing?.alternateSource == null && playing?.offlinePlayback != true)
            collector.collectPortalDiagnostics(message, ::publish)
        else publish("")
    }
}

@Composable
internal fun CopyErrorDiagnostics(message: String, source: String) {
    NikTvActionButton("Copy logs", diagnosticCopyAction(message, source),
        Modifier.widthIn(max = 144.dp).fillMaxWidth().height(44.dp), icon = Icons.Default.ContentCopy)
}

internal fun copyLogsAction(copy: () -> Unit) =
    ErrorAction("copy", "Copy logs", "Copy logs", Icons.Default.ContentCopy, copy)

@Composable
internal fun appRecoveryActions(): List<ErrorAction> {
    val activity = LocalContext.current.findActivity() ?: return emptyList()
    return listOf(
        ErrorAction("restart", "Restart app", "Restart app", Icons.Default.Refresh, {
            activity.startActivity(Intent.makeRestartActivityTask(android.content.ComponentName(activity, MainActivity::class.java)))
        }),
        ErrorAction("exit", "Exit app", "Exit app", Icons.Default.ExitToApp, { activity.finishAndRemoveTask() })
    )
}

@Composable
internal fun ErrorRecovery(message: String, source: String, includeCopy: Boolean = true) {
    val app = appRecoveryActions()
    val copy = if (includeCopy) listOf(copyLogsAction(diagnosticCopyAction(message, source))) else emptyList()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val space = maxWidth.value / androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns = when {
            space >= 380 && includeCopy -> 3
            space >= 250 -> 2
            else -> 1
        }
        val rows = if (columns == 2) copy.chunked(2) + app.chunked(2) else (copy + app).chunked(columns)
        ErrorActionRows(rows, columns)
    }
}
