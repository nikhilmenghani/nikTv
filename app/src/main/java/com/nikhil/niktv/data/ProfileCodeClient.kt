package com.nikhil.niktv.data

import com.nikhil.niktv.model.PortalProfile
import com.nikhil.niktv.model.providerSearchWaitLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class ProfileCodeResult(val code: String, val portals: List<PortalProfile>)

/** Independent protocol client. Device tokens are used only for this import, never synced or logged. */
internal class ProfileCodeClient(
    private val appVersion: String,
    private val deviceName: String,
    private val deviceId: String,
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build(),
    private val now: () -> Long = System::currentTimeMillis,
    private val readCooldown: () -> Long = { 0L },
    private val writeCooldown: (Long) -> Unit = {}
) {
    private var blockedUntil = 0L
    private var deviceToken = ""
    private var effectiveCode = ""
    private var approvedPortals = emptyList<PortalProfile>()
    private val registered = mutableSetOf<PortalProfile>()
    private val mutex = Mutex()
    // Never forward the device token to a redirected origin or retry a failed activation implicitly.
    private val http = client.newBuilder().retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false).build()

    suspend fun load(code: String, mac: String, serial: String): ProfileCodeResult = mutex.withLock { withContext(Dispatchers.IO) {
        checkCooldown()
        require(code.isNotBlank()) { "Enter the profile code supplied by your provider." }
        require(Regex("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}").matches(mac.trim())) { "Enter the registered MAC address." }
        require(serial.isNotBlank()) { "Enter the serial number registered with your provider." }
        deviceToken = ""; effectiveCode = ""; approvedPortals = emptyList(); registered.clear()
        val body = buildJsonObject {
            put("code", code.trim()); put("mac_address", mac.trim()); put("serial_number", serial.trim())
            put("app_version", appVersion); put("device_name", deviceName); put("device_type", "ANDROID")
            put("device_id", deviceId)
        }
        val activation = request("mobile/validate-code", body)
        if (activation.flag("isValid") == false || activation.flag("isExpired") == true || activation.flag("isDeviceMismatch") == true)
            throw IOException("The provider did not approve this code/device combination. Check its MAC, serial and device registration.")
        val canonical = activation.text("code").ifBlank { code.trim() }
        var portals = parsePortals(activation, mac, serial)
        if (portals.isEmpty()) {
            val token = activation.text("deviceAuthToken")
            if (token.isBlank()) throw IOException("The provider returned neither portal URLs nor a device token.")
            portals = parsePortals(request("mobile/profile-urls", token = token), mac, serial)
        }
        if (portals.isEmpty()) throw IOException("No portal URLs are assigned to this profile code.")
        val token = activation.text("deviceAuthToken")
        if (token.isBlank()) throw IOException("The profile service returned no device token. Device registration cannot continue.")
        deviceToken = token; effectiveCode = canonical; approvedPortals = portals
        ProfileCodeResult(canonical, portals)
    } }

    /** Explicit portal selection only. Repeated selection of the same approved portal is local. */
    suspend fun register(portal: PortalProfile) = mutex.withLock { withContext(Dispatchers.IO) {
        checkCooldown()
        if (portal in registered) return@withContext
        require(deviceToken.isNotBlank() && portal in approvedPortals) { "Load the profile code again before choosing this portal." }
        request("mobile/register-device", buildJsonObject {
            put("device_id", deviceId); put("portal_url", portal.portalUrl); put("profile_name", effectiveCode)
            put("is_original_device", true); put("is_shared_device", false)
            put("device_information", "$deviceName - ANDROID")
            put("mac_address", portal.macAddress); put("serial_number", portal.serialNumber); put("app_version", appVersion)
        }, token = deviceToken, requireData = false)
        registered += portal
    } }

    private suspend fun request(path: String, body: JsonObject? = null, token: String? = null, requireData: Boolean = true): JsonObject {
        checkCooldown()
        val builder = Request.Builder().url("https://cast4k.cc/api/v1/$path")
            .header("Accept", "application/json").header("X-App-Language", "en")
        if (token != null) builder.header("X-Device-Token", token)
        if (body != null) builder.post(body.toString().toRequestBody("application/json".toMediaType()))
        return http.newCall(builder.build()).readCancellable { response ->
            if (response.code == 429) {
                val instant = now()
                val seconds = providerRetryAfterSeconds(response.header("Retry-After"), instant) ?: 60L
                blockedUntil = if (seconds > (Long.MAX_VALUE - instant) / 1000) Long.MAX_VALUE else instant + seconds * 1000
                writeCooldown(blockedUntil)
                checkCooldown()
            }
            val bytes = response.peekBody(1_048_577).bytes()
            if (bytes.size > 1_048_576) throw IOException("The profile service response was too large.")
            val raw = bytes.toString(Charsets.UTF_8)
            val parsed = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            if (!response.isSuccessful) {
                val reason = parsed?.let { failureReason(it, body, token) }
                    ?: "The response was a web page or invalid JSON."
                throw IOException("Profile-code setup failed at ${path.substringAfterLast('/')} (HTTP ${response.code}). $reason")
            }
            val envelope = parsed ?: throw IOException("The profile service returned a web page or invalid response instead of JSON.")
            if (envelope.flag("successed") != true) throw IOException(when (envelope.text("errorCode")) {
                "DEVICE_MISMATCH", "DEVICE_ALREADY_BOUND", "DEVICE_ALREADY_LINKED" -> "This code is linked to a different device. Ask your provider to approve this device."
                "SHARE_REVOKED" -> "The provider has revoked access for this device."
                else -> failureReason(envelope, body, token)
            })
            envelope["data"] as? JsonObject ?: if (!requireData) JsonObject(emptyMap())
                else throw IOException("The profile service returned no setup data.")
        }
    }

    private fun failureReason(envelope: JsonObject, request: JsonObject?, token: String?): String {
        val code = envelope.text("errorCode").takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,64}")) }
        var message = envelope.text("errorMessage").ifBlank { envelope.text("message") }
            .takeIf { '<' !in it && '>' !in it }.orEmpty()
        // Keep useful validation details, never echo identity, codes, tokens or signed URLs.
        val secrets = listOf(deviceToken, effectiveCode, deviceId, token.orEmpty()) +
            listOf("code", "mac_address", "serial_number").map { request?.text(it).orEmpty() }
        secrets.filter { it.length >= 3 }.forEach { message = message.replace(it, "[redacted]", ignoreCase = true) }
        message = message.replace(Regex("https?://\\S+", RegexOption.IGNORE_CASE), "[provider URL]")
            .replace(Regex("Bearer\\s+\\S+", RegexOption.IGNORE_CASE), "Bearer [redacted]")
            .replace(Regex("\\s+"), " ").trim().take(240)
        return listOfNotNull(code, message.takeIf { it.isNotBlank() }).joinToString(": ")
            .ifBlank { "The provider rejected this setup request. Check the code and registered device details." }
    }

    private fun checkCooldown() {
        val remaining = (maxOf(blockedUntil, readCooldown()) - now()).coerceAtLeast(0)
        val seconds = remaining / 1000 + if (remaining % 1000 > 0) 1 else 0
        if (seconds > 0) throw IOException("The profile service is limiting requests. Wait ${providerSearchWaitLabel(seconds)} before trying again.")
    }

    private fun parsePortals(data: JsonObject, mac: String, serial: String): List<PortalProfile> {
        val custom = (data["customerPortalUrls"] as? JsonArray)?.takeIf { it.isNotEmpty() }
            ?: data["customProfileUrls"] as? JsonArray
        val rows = custom?.takeIf { it.isNotEmpty() } ?: data["portalUrls"] as? JsonArray ?: return emptyList()
        return rows.sortedByDescending { (it as? JsonObject)?.flag("isDefault") == true }.mapNotNull { entry ->
            val row = entry as? JsonObject ?: return@mapNotNull null
            val address = row.text("url").trim().toHttpUrlOrNull() ?: return@mapNotNull null
            if (address.username.isNotEmpty() || address.password.isNotEmpty()) return@mapNotNull null
            PortalProfile(row.text("name").ifBlank { "Stalker" }, address.toString(), mac.trim(), serial.trim())
        }.distinctBy { it.portalUrl }
    }

    private fun JsonObject.text(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.flag(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull
}

internal fun providerRetryAfterSeconds(value: String?, now: Long = System.currentTimeMillis()): Long? {
    value ?: return null
    value.trim().toLongOrNull()?.let { return it.coerceAtLeast(1) }
    return runCatching {
        val remaining = (java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            .toInstant().toEpochMilli() - now).coerceAtLeast(1)
        remaining / 1000 + if (remaining % 1000 > 0) 1 else 0
    }.getOrNull()
}
