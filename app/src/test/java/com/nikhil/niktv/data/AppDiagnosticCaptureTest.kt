package com.nikhil.niktv.data

import org.junit.Assert.*
import org.junit.Test

class AppDiagnosticCaptureTest {
    @Test fun sensitiveModePreservesExplicitlyRequestedRequestData() {
        val input = "url=https://fixture.invalid/video?token=fixture Authorization=Bearer fixture"
        assertEquals(input, diagnosticCaptureLine(input, true))
        assertFalse(diagnosticCaptureLine(input, false).contains("token=fixture"))
    }

    @Test fun masksUrlsAndSecretsButKeepsFailureEvidence() {
        val line = redactDiagnosticLine("HTTP 404 elapsedMs=420 url=https://example.invalid/live/user/password/10.ts?token=secret Authorization=Bearer secret mac=00:11:22:33:44:55")
        assertTrue(line.contains("HTTP 404 elapsedMs=420"))
        assertFalse(line.contains("example.invalid"))
        assertFalse(line.contains("secret"))
        assertFalse(line.contains("00:11:22:33:44:55"))
    }
    @Test fun quotedCredentialsWithSpacesAreMasked() {
        val line = redactDiagnosticLine("""{"authorization":"Bearer secret value","password":"private value","http":403}""")
        assertFalse(line.contains("secret")); assertFalse(line.contains("private value"))
        assertTrue(line.contains("403"))
    }
    @Test fun maskingEndpointDoesNotDiscardFollowingResponseMetadata() {
        val line = redactDiagnosticLine("""{"upstream":"https://example.invalid","http":429,"elapsedMs":50}""")
        assertTrue(line.contains("429")); assertTrue(line.contains("elapsedMs"))
        assertFalse(line.contains("example.invalid"))
    }
}
