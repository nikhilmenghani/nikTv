package com.nikhil.niktv.data

import android.content.Context
import android.os.Build
import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.model.*
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.time.Instant

internal fun portalDiagnosticIdentifier(value: String?): String? =
    value?.takeIf { it.matches(Regex("[A-Za-z0-9_.:-]{1,64}")) }

/** Bounded device-local flight recorder. Only explicitly selected metadata is stored. */
internal class PortalTrafficDiagnostics(context: Context, private val now: () -> Long = System::currentTimeMillis) {
    private val contextForCapture = context.applicationContext
    private val prefs = context.getSharedPreferences("portal_traffic_diagnostics", Context.MODE_PRIVATE)

    private fun identity(profile: PortalProfile) = MessageDigest.getInstance("SHA-256")
        .digest(profile.cacheKey().toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    private fun label(value: String?) = portalDiagnosticIdentifier(value)
    private fun events(): List<JsonObject> = runCatching {
        Json.parseToJsonElement(prefs.getString("events", "[]")!!).jsonArray.map { it.jsonObject }
    }.getOrDefault(emptyList()).filter { now() - (it["at"]?.jsonPrimitive?.longOrNull ?: 0L) in 0..86_400_000L }

    private fun record(kind: String, profile: PortalProfile? = null, fields: JsonObjectBuilder.() -> Unit) = synchronized(lock) {
        val event = buildJsonObject {
            put("at", now()); put("event", kind)
            profile?.let { put("portal", it.portalType.name); put("account", identity(it)) }
            fields()
        }
        if (AppDiagnosticCapture.enabled(contextForCapture)) android.util.Log.w("NikTvPortalTrace", event.toString())
        prefs.edit().putString("events", JsonArray((events() + event).takeLast(200)).toString()).apply()
    }

    fun request(profile: PortalProfile, params: Map<String, String>, background: Boolean,
        status: Int? = null, elapsed: Long? = null, retrySeconds: Long? = null, authDenied: Boolean = false, endpoint: String? = null) =
        record(if (status == null) "request_started" else "response", profile) {
            label(params["action"])?.let { put("action", it) }
            label(params["type"])?.let { put("type", it) }
            for (key in listOf("p", "category", "genre", "ch_id")) label(params[key])?.let { put(key, it) }
            endpoint?.let { value -> runCatching { java.net.URI(value) }.getOrNull() }?.let { uri ->
                uri.host?.let { host -> put("upstream", "${uri.scheme}://$host${if (uri.port >= 0) ":${uri.port}" else ""}") }
            }
            put("background", background)
            status?.let { put("http", it) }; elapsed?.let { put("elapsedMs", it) }
            retrySeconds?.let { put("retryAfterSeconds", it) }
            if (authDenied) put("authenticationRejected", true)
        }

    fun pagination(profile: PortalProfile, category: Category, page: Int, rows: Int, total: Int?,
        pageSize: Int?, loaded: Int?, more: Boolean) = record("pagination", profile) {
        label(category.id)?.let { put("category", it) }; put("page", page); put("rows", rows)
        total?.let { put("total", it) }; pageSize?.let { put("pageSize", it) }
        loaded?.let { put("previouslyLoaded", it) }; put("hasMore", more)
    }

    fun guidePaused(profile: PortalProfile, authDenied: Boolean, until: Long) = record("background_guide_paused", profile) {
        put("authenticationRejected", authDenied); put("retryAt", until); put("automaticAuthentication", false)
    }

    fun cooldown(seconds: Long, providerSeconds: Long?, profile: PortalProfile? = null) = record("cooldown", profile) {
        put("http", 429); put("waitSeconds", seconds)
        providerSeconds?.let { put("retryAfterSeconds", it) }
    }

    fun blocked(deadline: Long) = record("blocked_locally") { put("retryAt", deadline) }

    fun report(error: String, profile: PortalProfile?, deadline: Long?): String = synchronized(lock) {
        val account = profile?.let(::identity)
        val retained = events().filter { account == null || it["account"] == null || it["account"]?.jsonPrimitive?.content == account }
        buildString {
            appendLine("NikTV portal diagnostic report v1")
            appendLine("Captured UTC: ${Instant.ofEpochMilli(now())}")
            appendLine("App: ${BuildConfig.VERSION_NAME} (${if (BuildConfig.DEBUG) "Dev" else "Release"})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}; Android API ${Build.VERSION.SDK_INT}")
            appendLine("Portal: ${profile?.portalType ?: "unknown"}; account fingerprint: ${account ?: "unknown"}")
            appendLine(if (isPortalCooldownDiagnostic(error)) portalDiagnosticsCountdown(error, deadline, now())
                else if (error.contains("Authorization failed", true)) "Failure: provider rejected authentication."
                else "Failure: portal request could not complete; see the request timeline.")
            deadline?.let { appendLine("Local blocking deadline UTC: ${Instant.ofEpochMilli(it)}") }
            appendLine("Requests started in retained window: ${retained.count { it["event"]?.jsonPrimitive?.content == "request_started" }}")
            appendLine("Authentication requests: ${retained.count { it["event"]?.jsonPrimitive?.content == "request_started" && it["action"]?.jsonPrimitive?.content in setOf("handshake", "get_profile") }}")
            appendLine("Active local cooldown: ${deadline != null && deadline > now()}; requests are checked locally before sending.")
            appendLine("Timeline: up to 200 events from the last 24h; empty/older history is not a complete request count.")
            appendLine("Coverage: Stalker/MAG catalogue, authentication and guide requests; excludes video traffic and the profile-code service.")
            retained.forEach { event ->
                append(Instant.ofEpochMilli(event.getValue("at").jsonPrimitive.long))
                append(' '); appendLine(JsonObject(event - "at"))
            }
            appendLine("No credentials, MAC addresses, stream URLs, search text or response bodies are included. Copying sends no provider request.")
        }
    }

    private companion object { val lock = Any() }
}
