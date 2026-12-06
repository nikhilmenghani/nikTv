package com.nikhil.niktv.data

import android.app.Application
import android.content.Context
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class PortalTrafficDiagnosticsTest {
    @Test fun reportSurvivesNewRecorderAndExplainsRequestsWithoutExportingCredentials() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("portal_traffic_diagnostics", Context.MODE_PRIVATE).edit().clear().commit()
        val profile = PortalProfile("Private name", "https://private.invalid/secret-path", "00:11:22:33:44:55",
            username = "secret-user", password = "secret-password")
        val recorder = PortalTrafficDiagnostics(context) { 1000 }
        val params = mapOf("type" to "itv", "action" to "get_short_epg", "ch_id" to "42",
            "token" to "secret-token", "cmd" to "https://private.invalid/signed-secret", "search" to "private-title")
        recorder.request(profile, params, true, endpoint = "https://secret-user:secret-password@provider.invalid:443/load.php?token=secret-token")
        recorder.request(profile, params, true, 200, 40, authDenied = true)
        recorder.request(profile, mapOf("type" to "stb", "action" to "handshake"), false)
        recorder.cooldown(3600, 3600)
        recorder.blocked(3_601_000)
        recorder.pagination(profile, Category("220", "Actors", CatalogType.LIVE_TV), 7, 1, 85, 14, 84, false)
        val report = PortalTrafficDiagnostics(context) { 2000 }.report(portalCooldownMessage(3600), profile, 3_601_000)
        listOf("https://provider.invalid:443", "HTTP 429", "get_short_epg", "authenticationRejected", "retryAfterSeconds", "blocked_locally",
            "previouslyLoaded", "hasMore", "Authentication requests: 1").forEach { assertTrue(it, report.contains(it)) }
        listOf("00:11", "secret-user", "secret-password", "secret-token", "signed-secret", "private-title",
            "Private name", "secret-path", "private.invalid").forEach { assertFalse(it, report.contains(it)) }
    }
    @Test fun recorderIsBoundedAndExpiresOldEvents() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("portal_traffic_diagnostics", Context.MODE_PRIVATE).edit().clear().commit()
        var now = 1000L
        val recorder = PortalTrafficDiagnostics(context) { now }
        repeat(230) { recorder.blocked(it.toLong()) }
        assertEquals(200, recorder.report("Failure", null, null).lineSequence().count { it.contains("blocked_locally") })
        now += 86_400_001
        assertFalse(recorder.report("Failure", null, null).contains("blocked_locally"))
    }
    @Test fun appendedCategoryIdentifiersCannotContainPrivateUrlsOrQueries() {
        assertEquals("220", portalDiagnosticIdentifier("220"))
        assertNull(portalDiagnosticIdentifier("https://private.invalid?token=secret"))
        assertNull(portalDiagnosticIdentifier("category\nsecret"))
    }
}
