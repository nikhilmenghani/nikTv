package com.nikhil.niktv.data

import com.nikhil.niktv.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ConfiguredStalkerConnectionTest {
    @Test fun oldAndNewSavedEntriesCollapseInEitherOrderWithoutCollapsingAnotherSubscription() {
        val migrated = configuredStalkerConnection(old, config())
        val current = migrated.copy(storageIdentity = "", usesConfiguredStalkerDefaults = false)
        val custom = old.copy(macAddress = "02:00:00:99:99:99")
        for (entries in listOf(listOf(old, current, custom), listOf(current, old, custom))) {
            val result = canonicalStalkerConnections(entries, config())
            assertEquals(2, result.size)
            assertEquals(old.cacheKey(), result.first().cacheKey())
            assertEquals(migrated, result.first())
            assertEquals(custom, result.last())
        }
        assertEquals(listOf(current), canonicalStalkerConnections(listOf(current), config()))
        assertEquals(2, canonicalStalkerConnections(listOf(old, current), emptyMap()).size)
    }
    private val old = PortalProfile("Saved portal", "https://portal.invalid", "02:00:00:11:22:33", "old-serial")
    private fun config(mac: String = "02:00:00:44:55:66", serial: String = "new-serial") = mapOf(
        "NIKTV_DEFAULT_PORTAL_URL" to old.portalUrl, "NIKTV_DEFAULT_MAC_ADDRESS" to mac,
        "NIKTV_DEFAULT_SERIAL_NUMBER" to serial, STALKER_PREVIOUS_IDENTITIES to """[
            {"portalUrl":"${old.portalUrl}","macAddress":"${old.macAddress}","serialNumber":"${old.serialNumber}"}]
        """.trimIndent())

    @Test fun exactOldDefaultGetsNewCredentialsWithoutChangingHistoryIdentity() {
        val migrated = configuredStalkerConnection(old, config())
        assertEquals("02:00:00:44:55:66", migrated.macAddress)
        assertEquals("new-serial", migrated.serialNumber)
        assertEquals(old.name, migrated.name)
        assertEquals(old.cacheKey(), migrated.cacheKey())
        assertTrue(migrated.usesConfiguredStalkerDefaults)
        assertEquals(old.macAddress, migrated.storageIdentity)
        assertEquals(migrated, Json.decodeFromString<PortalProfile>(Json.encodeToString(migrated)))
        assertEquals(migrated, configuredStalkerConnection(migrated, config()))
    }
    @Test fun sharedHostDoesNotAuthorizeChangingCustomMacSerialOrXtream() {
        for (custom in listOf(old.copy(macAddress = "02:00:00:99:99:99"), old.copy(serialNumber = "custom"),
            old.copy(portalUrl = "https://another.invalid"), old.copy(portalType = PortalType.XTREAM, username = "viewer"))) {
            assertEquals(custom, configuredStalkerConnection(custom, config()))
        }
    }
    @Test fun missingOrMalformedMigrationDataDoesNotChangeAConnection() {
        for (values in listOf(emptyMap(), config() - STALKER_PREVIOUS_IDENTITIES,
            config() + (STALKER_PREVIOUS_IDENTITIES to "invalid"), config(mac = "invalid"), config(serial = ""))) {
            assertEquals(old, configuredStalkerConnection(old, values))
        }
    }
    @Test fun managedFutureRotationStillKeepsTheOriginalHistoryKey() {
        val first = configuredStalkerConnection(old, config())
        val second = configuredStalkerConnection(first, config("02:00:00:77:88:99", "next-serial") - STALKER_PREVIOUS_IDENTITIES)
        assertEquals("next-serial", second.serialNumber)
        assertEquals(old.cacheKey(), second.cacheKey())
    }
    @Test fun migratedDefaultDoesNotAppearTwiceAndCustomConnectionsStayVisible() {
        val migrated = configuredStalkerConnection(old, config())
        val configured = migrated.copy(storageIdentity = "", usesConfiguredStalkerDefaults = false)
        val custom = old.copy(macAddress = "02:00:00:99:99:99")
        assertEquals(listOf(migrated, custom), connectionsWithDefaults(listOf(migrated, custom), listOf(configured)))
    }
    @Test fun refreshRemembersThePreviousDefaultForDevicesThatSkippedAnUpdate() {
        val before = mapOf("NIKTV_DEFAULT_PORTAL_URL" to old.portalUrl,
            "NIKTV_DEFAULT_MAC_ADDRESS" to old.macAddress, "NIKTV_DEFAULT_SERIAL_NUMBER" to old.serialNumber)
        val merged = rememberStalkerDefaults(before, config() - STALKER_PREVIOUS_IDENTITIES)
        assertEquals(old.cacheKey(), configuredStalkerConnection(old, merged).cacheKey())
        assertEquals("new-serial", configuredStalkerConnection(old, merged).serialNumber)
        assertEquals(merged, rememberStalkerDefaults(merged, config() - STALKER_PREVIOUS_IDENTITIES))
        assertFalse(rememberStalkerDefaults(before, emptyMap()).containsKey(STALKER_PREVIOUS_IDENTITIES))
    }
}
