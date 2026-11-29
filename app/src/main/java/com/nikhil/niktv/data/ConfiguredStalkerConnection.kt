package com.nikhil.niktv.data

import com.nikhil.niktv.model.PortalProfile
import com.nikhil.niktv.model.PortalType
import kotlinx.serialization.json.*

internal const val STALKER_PREVIOUS_IDENTITIES = "NIKTV_STALKER_PREVIOUS_IDENTITIES"

/** Only explicitly known previous defaults qualify. Sharing a portal URL is insufficient. */
internal fun configuredStalkerConnection(profile: PortalProfile, values: Map<String, String>): PortalProfile {
    if (profile.portalType != PortalType.STALKER) return profile
    val current = stalkerDefault(values) ?: return profile
    if (!sameStalkerUrl(profile.portalUrl, current.portalUrl)) return profile
    val previous = previousStalkerDefaults(values)
    val eligible = profile.usesConfiguredStalkerDefaults || previous.any {
        sameStalkerUrl(it.portalUrl, profile.portalUrl) &&
            it.macAddress.equals(profile.macAddress.trim(), true) && it.serialNumber == profile.serialNumber.trim()
    }
    if (!eligible) return profile
    return profile.copy(macAddress = current.macAddress, serialNumber = current.serialNumber,
        storageIdentity = profile.storageIdentity.ifBlank { profile.macAddress }, usesConfiguredStalkerDefaults = true)
}

internal fun sameStalkerCredentials(a: PortalProfile, b: PortalProfile): Boolean =
    sameStalkerUrl(a.portalUrl, b.portalUrl) && a.portalType == b.portalType &&
        a.macAddress.equals(b.macAddress, true) && a.serialNumber == b.serialNumber &&
        a.username == b.username && a.password == b.password

/** A migrated saved connection and its configured default are one editable connection. */
internal fun connectionsWithDefaults(saved: List<PortalProfile>, defaults: List<PortalProfile>): List<PortalProfile> =
    canonicalStalkerConnections(saved + defaults)

/** Collapse only proven migrations, keeping the legacy storage key and all stored records. */
internal fun canonicalStalkerConnections(profiles: List<PortalProfile>,
    values: Map<String, String> = RemoteCredentials.values): List<PortalProfile> {
    val normalized = profiles.map { configuredStalkerConnection(it, values) }
    val retained = mutableListOf<PortalProfile>()
    normalized.sortedByDescending { it.usesConfiguredStalkerDefaults && it.storageIdentity.isNotBlank() }.forEach { candidate ->
        if (retained.none { it.cacheKey() == candidate.cacheKey() || sameStalkerCredentials(it, candidate) }) retained += candidate
    }
    return retained.sortedBy { kept -> normalized.indexOfFirst { it.cacheKey() == kept.cacheKey() || sameStalkerCredentials(it, kept) } }
}

private fun sameStalkerUrl(a: String, b: String) = a.trim().trimEnd('/') == b.trim().trimEnd('/')

private fun stalkerDefault(values: Map<String, String>): PortalProfile? {
    val url = values["NIKTV_DEFAULT_PORTAL_URL"].orEmpty().trim()
    val mac = values["NIKTV_DEFAULT_MAC_ADDRESS"].orEmpty().trim()
    val serial = values["NIKTV_DEFAULT_SERIAL_NUMBER"].orEmpty().trim()
    if (!url.startsWith("http://") && !url.startsWith("https://")) return null
    if (!Regex("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}").matches(mac) || serial.isBlank()) return null
    return PortalProfile("Stalker", url, mac, serial)
}

private fun previousStalkerDefaults(values: Map<String, String>): List<PortalProfile> = runCatching {
    val rows = Json.parseToJsonElement(values[STALKER_PREVIOUS_IDENTITIES].orEmpty()).jsonArray
    rows.take(64).mapNotNull { row ->
        val item = row as? JsonObject ?: return@mapNotNull null
        fun text(key: String) = (item[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
        stalkerDefault(mapOf("NIKTV_DEFAULT_PORTAL_URL" to text("portalUrl"),
            "NIKTV_DEFAULT_MAC_ADDRESS" to text("macAddress"), "NIKTV_DEFAULT_SERIAL_NUMBER" to text("serialNumber")))
    }
}.getOrDefault(emptyList())

/** Preserve the prior configured identity before replacing encrypted cached defaults. */
internal fun rememberStalkerDefaults(before: Map<String, String>, fetched: Map<String, String>): Map<String, String> {
    val current = stalkerDefault(fetched) ?: return fetched
    val history = (previousStalkerDefaults(fetched) + previousStalkerDefaults(before) + listOfNotNull(stalkerDefault(before)))
        .filter { sameStalkerUrl(it.portalUrl, current.portalUrl) && !sameStalkerCredentials(it, current) }
        .distinctBy { listOf(it.portalUrl.trimEnd('/'), it.macAddress.lowercase(), it.serialNumber) }.take(64)
    if (history.isEmpty()) return fetched
    return fetched + (STALKER_PREVIOUS_IDENTITIES to JsonArray(history.map { entry -> buildJsonObject {
        put("portalUrl", entry.portalUrl); put("macAddress", entry.macAddress); put("serialNumber", entry.serialNumber)
    } }).toString())
}
