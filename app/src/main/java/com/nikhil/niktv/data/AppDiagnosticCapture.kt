package com.nikhil.niktv.data

import android.content.Context
import android.os.Build
import android.os.Process
import com.nikhil.niktv.BuildConfig
import kotlinx.coroutines.*
import java.io.File

/** Device-local, opt-in recorder. Never reads another application's logs or sends requests. */
internal object AppDiagnosticCapture {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var process: java.lang.Process? = null
    private var reader: Job? = null
    private const val LIMIT = 2 * 1024 * 1024
    fun enabled(context: Context) = context.getSharedPreferences("diagnostic_capture", 0).getBoolean("enabled", false)
    fun sensitive(context: Context) = context.getSharedPreferences("diagnostic_capture", 0).getBoolean("sensitive", false)
    fun setSensitive(context: Context, value: Boolean) { context.getSharedPreferences("diagnostic_capture", 0).edit().putBoolean("sensitive", value).apply() }
    private fun append(context: Context, line: String, raw: Boolean) = synchronized(lock) {
        if (!enabled(context)) return@synchronized
        val text = diagnosticCaptureLine(line.take(65_536), raw) + "\n"
        val file = File(folder(context), "current.log")
        if (file.length() + text.toByteArray(Charsets.UTF_8).size > LIMIT) {
            val old = File(folder(context), "previous.log"); check(!old.exists() || old.delete()); check(!file.exists() || file.renameTo(old))
        }
        if (raw) context.getSharedPreferences("diagnostic_capture", 0).edit().putBoolean("contains_sensitive", true).apply()
        file.appendText(text, Charsets.UTF_8)
    }
    fun recordSensitiveRequest(context: Context, text: String) {
        if (!enabled(context) || !sensitive(context)) return
        val app = context.applicationContext
        val event = "${java.time.Instant.now()} $text"
        scope.launch { runCatching { append(app, event, true) } }
    }
    fun initialize(context: Context) { if (enabled(context)) start(context.applicationContext) }
    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences("diagnostic_capture", 0).edit().putBoolean("enabled", enabled).apply()
        if (enabled) start(context.applicationContext) else synchronized(lock) {
            process?.destroy(); process = null; reader?.cancel(); reader = null
        }
    }
    private fun folder(context: Context) = File(context.noBackupFilesDir, "diagnostics").apply { mkdirs() }
    private fun start(context: Context) = synchronized(lock) {
        if (reader?.isActive == true) return@synchronized
        reader = scope.launch {
            var child: java.lang.Process? = null
            try {
                child = ProcessBuilder("logcat", "--pid=${Process.myPid()}", "-v", "threadtime", "-T", "1").redirectErrorStream(true).start()
                synchronized(lock) { if (!enabled(context)) { child.destroy(); return@launch }; process = child }
                child.inputStream.bufferedReader().use { lines ->
                    while (isActive) {
                        val line = lines.readLine() ?: break
                        synchronized(lock) {
                            if (!enabled(context)) return@launch
                            append(context, line, sensitive(context))
                        }
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                synchronized(lock) { File(folder(context), "status.txt").writeText("Capture unavailable: ${error.javaClass.simpleName}") }
            } finally { synchronized(lock) { child?.destroy(); if (process === child) process = null } }
        }
    }
    fun clear(context: Context) = synchronized(lock) {
        listOf("current.log", "previous.log", "status.txt").forEach { File(folder(context), it).delete() }; File(context.cacheDir, "diagnostics/NikTV-diagnostics.txt").delete(); context.getSharedPreferences("diagnostic_capture", 0).edit().remove("contains_sensitive").apply(); Unit
    }
    fun report(context: Context): String = synchronized(lock) {
        buildString {
            appendLine("NikTV diagnostic capture v1 — ${java.time.Instant.now()}")
            appendLine("App ${BuildConfig.VERSION_NAME}; ${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.SDK_INT}")
            appendLine("Capture enabled: ${enabled(context)}; app process ${Process.myPid()}")
            val containsSecrets = context.getSharedPreferences("diagnostic_capture", 0).getBoolean("contains_sensitive", false)
            if (containsSecrets) appendLine("SENSITIVE REPORT: contains unmasked URLs, cookies and credentials. Share only with people you trust.")
            appendLine("Sensitive capture: ${sensitive(context)}")
            appendLine("Device-local app logs; up to 4 MB. URL/credential masking applies only when sensitive capture is off. Does not intercept request/response bodies. Review before sharing.")
            appendLine("HTTP 404: resource missing; 401/403: access rejected; 429: provider rate limit. These alone do not prove root cause.")
            appendLine("Sensitive mode records Stalker HTTP request URLs and headers for independent reproduction. Temporary links may expire. Previously masked entries cannot be recovered.")
            for (name in listOf("previous.log", "current.log", "status.txt")) File(folder(context), name).takeIf { it.isFile }?.let { appendLine(it.readText(Charsets.UTF_8)) }
        }
    }
}

internal fun redactDiagnosticLine(line: String): String = line
    .replace(Regex("(?i)(\"(?:authorization|cookie|set-cookie|password|passwd|[a-z0-9_-]*token|pin|privatekey|api[_-]?key)\"\\s*:\\s*)\"(?:\\\\.|[^\"\\\\])*\""), "$1\"[masked]\"")
    .replace(Regex("https?://[^\\s\"<>]+", RegexOption.IGNORE_CASE), "[URL masked]")
    .replace(Regex("(?i)bearer\\s+[^\\s,;]+"), "Bearer [masked]")
    .replace(Regex("(?i)(?<![\"A-Za-z0-9_])(authorization|cookie|set-cookie|password|passwd|[a-z0-9_-]*token|pin|privatekey|api[_-]?key|mac|serial_number)([ \\t]*[:=][ \\t]*)[^\\r\\n]+"), "$1$2[masked]")
    .replace(Regex("(?i)(?:[0-9a-f]{2}:){5}[0-9a-f]{2}"), "[MAC masked]")

internal fun diagnosticCaptureLine(line: String, sensitive: Boolean) = if (sensitive) line else redactDiagnosticLine(line)
