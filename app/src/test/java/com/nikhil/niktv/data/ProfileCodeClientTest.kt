package com.nikhil.niktv.data

import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ProfileCodeClientTest {
    private val calls = mutableListOf<Request>()
    private fun client(reply: (Request) -> Pair<Int, String>): ProfileCodeClient {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls += chain.request()
            val (status, body) = reply(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
                .header("Retry-After", "3600").body(body.toResponseBody()).build()
        }.build()
        return ProfileCodeClient("1.2.3-dev", "NikTV fixture", "own-device-id", http)
    }
    private fun success(data: String) = 200 to """{"successed":true,"data":$data}"""
    private fun failed(block: suspend () -> Unit): IOException = runBlocking {
        try { block(); error("Expected failure") } catch (error: IOException) { error }
    }

    @Test fun activationUsesRegisteredIdentityAndCustomPortalsWithoutAnotherRequest() = runBlocking {
        val importer = client { success("""{"isValid":true,"code":"canonical","deviceAuthToken":"fixture-token","customerPortalUrls":[
            {"name":"Other","url":"https://other.invalid/c/"},
            {"name":"Default","url":"https://new.invalid:8080/stalker_portal/","isDefault":true}],
            "portalUrls":[{"name":"Ignored","url":"https://ignored.invalid/"}]}""") }
        val loaded = importer.load(" ENT ", "02:00:00:11:22:33", "registered-serial")
        assertEquals("canonical", loaded.code)
        assertEquals(listOf("Default", "Other"), loaded.portals.map { it.name })
        assertEquals("registered-serial", loaded.portals.first().serialNumber)
        assertEquals("02:00:00:11:22:33", loaded.portals.first().macAddress)
        assertEquals(1, calls.size)
        val request = calls.single()
        assertEquals("/api/v1/mobile/validate-code", request.url.encodedPath)
        assertEquals("POST", request.method)
        val buffer = okio.Buffer(); request.body!!.writeTo(buffer)
        val json = Json.parseToJsonElement(buffer.readUtf8()).jsonObject
        assertEquals("ENT", json["code"]!!.jsonPrimitive.content)
        assertEquals("own-device-id", json["device_id"]!!.jsonPrimitive.content)
        assertEquals("1.2.3-dev", json["app_version"]!!.jsonPrimitive.content)
        assertEquals("ANDROID", json["device_type"]!!.jsonPrimitive.content)
        assertNull(request.header("X-Device-Token"))
    }

    @Test fun selectedPortalIsRegisteredOnceUsingIssuedTokenAndCanonicalCode() = runBlocking {
        val importer = client { request ->
            if (request.url.encodedPath.endsWith("register-device")) 200 to """{"successed":true,"data":null}"""
            else success("""{"isValid":true,"code":"canonical","deviceAuthToken":"fixture-token","portalUrls":[{"name":"One","url":"https://provider.invalid/c/"}]}""")
        }
        val portal = importer.load("ENT", "00:11:22:33:44:55", "serial").portals.single()
        assertEquals(1, calls.size)
        importer.register(portal); importer.register(portal)
        assertEquals(2, calls.size)
        val registration = calls.last()
        assertEquals("POST", registration.method)
        assertEquals("fixture-token", registration.header("X-Device-Token"))
        val buffer = okio.Buffer(); registration.body!!.writeTo(buffer)
        val data = Json.parseToJsonElement(buffer.readUtf8()).jsonObject
        assertEquals("canonical", data["profile_name"]!!.jsonPrimitive.content)
        assertEquals(portal.portalUrl, data["portal_url"]!!.jsonPrimitive.content)
        assertEquals("own-device-id", data["device_id"]!!.jsonPrimitive.content)
        assertEquals(true, data["is_original_device"]!!.jsonPrimitive.boolean)
        assertEquals(false, data["is_shared_device"]!!.jsonPrimitive.boolean)
        assertEquals("00:11:22:33:44:55", data["mac_address"]!!.jsonPrimitive.content)
        assertEquals("serial", data["serial_number"]!!.jsonPrimitive.content)
    }

    @Test fun issuedTokenIsOnlyUsedForThePortalListAndUnsafeRowsAreDiscarded() = runBlocking {
        val importer = client { request ->
            if (request.method == "POST") success("""{"isValid":true,"deviceAuthToken":"test-token"}""")
            else success("""{"portalUrls":[{"name":"One","url":"http://provider.invalid/c/"},
                {"name":"Duplicate","url":"http://provider.invalid/c/"},
                {"name":"Bad","url":"file:///secret"},{"url":"https://user:pass@wrong.invalid/"}]}""")
        }
        val loaded = importer.load("ENT", "00:11:22:33:44:55", "serial")
        assertEquals(1, loaded.portals.size)
        assertEquals("ENT", loaded.code)
        assertEquals(2, calls.size)
        assertEquals("GET", calls[1].method)
        assertEquals("test-token", calls[1].header("X-Device-Token"))
        assertEquals("/api/v1/mobile/profile-urls", calls[1].url.encodedPath)
        assertNull(calls[1].header("Authorization"))
    }

    @Test fun rejectedDeviceDoesNotFetchOrSelectAnotherPortal() {
        val importer = client { success("""{"isValid":false,"isDeviceMismatch":true,"deviceAuthToken":"unused"}""") }
        assertTrue(failed { importer.load("ENT", "00:11:22:33:44:55", "serial") }.message!!.contains("approve"))
        assertEquals(1, calls.size)
    }

    @Test fun rateLimitIsReadableAndPreventsRepeatedRequests() {
        val importer = client { 429 to "blocked" }
        assertTrue(failed { importer.load("ENT", "00:11:22:33:44:55", "serial") }.message!!.contains("1h"))
        failed { importer.load("ENT", "00:11:22:33:44:55", "serial") }
        assertEquals(1, calls.size)
    }

    @Test fun persistedCooldownAndHttpDateAreRespectedAfterReopeningEditor() = runBlocking {
        val fixedNow = java.time.Instant.parse("2026-11-28T12:00:00Z").toEpochMilli()
        assertEquals(3600L, providerRetryAfterSeconds("Sat, 28 Nov 2026 13:00:00 GMT", fixedNow))
        assertEquals(172800L, providerRetryAfterSeconds("172800", fixedNow))
        var deadline = 0L
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls += chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(429).message("limited")
                .header("Retry-After", "Sat, 28 Nov 2026 13:00:00 GMT").body("".toResponseBody()).build()
        }.build()
        fun reopened() = ProfileCodeClient("1", "fixture", "own-id", http, { fixedNow }, { deadline }, { deadline = it })
        failed { reopened().load("ENT", "00:11:22:33:44:55", "serial") }
        assertEquals(fixedNow + 3_600_000, deadline)
        failed { reopened().load("ENT", "00:11:22:33:44:55", "serial") }
        assertEquals(1, calls.size)
    }

    @Test fun rateLimitedPortalListDoesNotRepeatActivationOrTryOtherPaths() {
        val importer = client { request ->
            if (request.method == "POST") success("""{"isValid":true,"deviceAuthToken":"fixture-token"}""")
            else 429 to "limited"
        }
        failed { importer.load("ENT", "00:11:22:33:44:55", "serial") }
        failed { importer.load("ENT", "00:11:22:33:44:55", "serial") }
        assertEquals(2, calls.size)
        assertEquals(listOf("POST", "GET"), calls.map { it.method })
    }

    @Test fun cloudflarePageIsNotReportedAsAnExpiredStalkerSession() {
        val importer = client { 403 to "<html>Attention required</html>" }
        val message = failed { importer.load("ENT", "00:11:22:33:44:55", "serial") }.message!!
        assertTrue(message.contains("HTTP 403"))
        assertFalse(message.contains("expired", ignoreCase = true))
        assertEquals(1, calls.size)
    }

    @Test fun badRequestExposesTheServerReasonWithoutEchoingCredentialsOrRetrying() {
        val importer = client { 400 to """{"successed":false,"errorCode":"INVALID_DEVICE","errorMessage":"Serial serial was not accepted for code ENT or device own-device-id"}""" }
        val message = failed { importer.load("ENT", "00:11:22:33:44:55", "serial") }.message!!
        assertTrue(message.contains("validate-code (HTTP 400)"))
        assertTrue(message.contains("INVALID_DEVICE"))
        assertTrue(message.contains("was not accepted"))
        assertFalse(message.contains("ENT"))
        assertFalse(message.contains("own-device-id"))
        assertEquals(1, calls.size)
    }

    @Test fun invalidResponsesAndRevokedAccessNeverProduceAPortal() {
        for (body in listOf("<html>OK</html>", """{"successed":false,"errorCode":"SHARE_REVOKED"}""",
            """{"successed":true,"data":{"isValid":true}}""")) {
            val importer = client { 200 to body }
            failed { importer.load("ENT", "00:11:22:33:44:55", "serial") }
        }
        assertEquals(3, calls.size)
    }
}
