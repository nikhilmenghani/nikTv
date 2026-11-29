package com.nikhil.niktv.data

import android.app.Application
import android.content.Context
import com.nikhil.niktv.model.PortalProfile
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class StalkerConnectionMigrationTest {
    private val profile = PortalProfile("Fixture", "https://old.invalid/stalker_portal/c/", "00:11:22:33:44:55", "serial")
    private val calls = mutableListOf<Request>()
    private data class Reply(val code: Int, val body: String = "", val location: String? = null)
    private fun client(reply: (Request) -> Reply): StalkerPortalClient {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("portal_traffic_guard", Context.MODE_PRIVATE).edit().clear().commit()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            calls += chain.request()
            val result = reply(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(result.code).message("fixture")
                .header("Retry-After", "3600").apply { result.location?.let { header("Location", it) } }
                .body(result.body.toResponseBody()).build()
        }.build()
        return StalkerPortalClient(context).also { target ->
            StalkerPortalClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(target, http)
            StalkerPortalClient::class.java.getDeclaredField("originResolver").apply { isAccessible = true }
                .set(target, StalkerPortalOriginResolver(http))
        }
    }
    private fun approved(request: Request) = Reply(200, if (request.url.queryParameter("action") == "handshake")
        """{"js":{"token":"fixture-token"}}""" else """{"js":{"id":123,"blocked":false}}""")

    @Test fun healthyConnectionMakesOnlyHandshakeAndProfileRequests() = runBlocking {
        val client = client(::approved)
        try { assertEquals("fixture-token", client.authenticate(profile).token); assertEquals(2, calls.size) }
        finally { client.close() }
    }

    @Test fun publicOriginMigrationRetriesOnlyTheSameApiWithRegisteredIdentity() = runBlocking {
        val client = client { request -> when {
            request.url.host == "old.invalid" && request.url.encodedPath == "/" -> Reply(302, location = "https://new.invalid:8080/")
            request.url.host == "old.invalid" -> Reply(403)
            request.url.encodedPath == "/" -> Reply(200)
            else -> approved(request)
        } }
        try {
            val session = client.authenticate(profile)
            assertEquals("https://new.invalid:8080/stalker_portal/server/load.php", session.endpointUrl)
            assertEquals(profile.macAddress, session.profile.macAddress)
            assertEquals(profile.portalUrl.removeSuffix("/"), session.profile.portalUrl)
            assertEquals(5, calls.size)
            assertEquals("handshake", calls[3].url.queryParameter("action"))
            assertEquals("get_profile", calls[4].url.queryParameter("action"))
            assertTrue(calls.filter { it.url.encodedPath == "/" }.all { it.header("Cookie") == null && it.header("Authorization") == null })
        } finally { client.close() }
    }

    @Test fun denialDoesNotSprayAllCandidateEndpoints() = runBlocking {
        val client = client { Reply(403) }
        try {
            try { client.authenticate(profile); fail("Expected denied connection") }
            catch (error: IllegalStateException) { assertTrue(error.message.orEmpty().contains("403")) }
            assertEquals(2, calls.size) // One API attempt, one unauthenticated redirect check.
        } finally { client.close() }
    }

    @Test fun rateLimitStopsBeforeRedirectProbeAndBlocksAnotherAttempt() = runBlocking {
        val client = client { Reply(429) }
        try {
            repeat(2) { try { client.authenticate(profile); fail("Expected cooldown") } catch (_: IllegalStateException) { } }
            assertEquals(1, calls.size)
        } finally { client.close() }
    }
}
