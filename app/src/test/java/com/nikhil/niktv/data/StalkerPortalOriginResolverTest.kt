package com.nikhil.niktv.data

import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class StalkerPortalOriginResolverTest {
    private val calls = mutableListOf<Request>()
    private fun resolver(reply: (Request) -> Pair<Int, String?>) = StalkerPortalOriginResolver(
        OkHttpClient.Builder().addInterceptor { chain ->
            calls += chain.request()
            val (status, location) = reply(chain.request())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("fixture")
                .apply { if (location != null) header("Location", location) }
                .body("".toResponseBody()).build()
        }.build())

    @Test fun migrationPreservesApiPathAndQueryWithoutSendingIdentity() = runBlocking {
        val service = resolver { request ->
            if (request.url.host == "old.invalid") 302 to "https://new.invalid:8080/welcome" else 200 to null
        }
        val target = service.resolve("http://old.invalid/stalker_portal/c/")!!
        assertEquals("https://new.invalid:8080/stalker_portal/server/load.php?type=stb&action=handshake",
            rebasePortalEndpoint("http://old.invalid/stalker_portal/server/load.php?type=stb&action=handshake", target))
        assertEquals("/", calls.first().url.encodedPath)
        assertTrue(calls.all { it.header("Cookie") == null && it.header("Authorization") == null && it.header("X-Device-Token") == null })
    }

    @Test fun regularPortalOrSameOriginRedirectDoesNotChangeTheEndpoint() = runBlocking {
        assertNull(resolver { 200 to null }.resolve("https://same.invalid/c/"))
        calls.clear()
        assertNull(resolver { request -> if (request.url.encodedPath == "/") 302 to "/landing" else 200 to null }
            .resolve("https://same.invalid/c/"))
        assertEquals(2, calls.size)
    }

    @Test fun redirectLoopsAndRateLimitsStopWithoutBlindRetries() = runBlocking {
        assertNull(resolver { 302 to "/" }.resolve("https://loop.invalid/c/"))
        assertEquals(1, calls.size)
        calls.clear()
        try { resolver { 429 to null }.resolve("https://limited.invalid/c/"); fail("Must propagate cooldown") }
        catch (_: PortalOriginRateLimitException) { }
        assertEquals(1, calls.size)
    }

    @Test fun refusingOriginCredentialsAndTransportFailureCannotRewriteApi() = runBlocking {
        assertNull(resolver { 302 to "https://user:secret@other.invalid/" }.resolve("https://old.invalid/"))
        assertEquals(1, calls.size)
        assertNull(StalkerPortalOriginResolver(OkHttpClient.Builder().addInterceptor { throw IOException("offline") }.build())
            .resolve("https://offline.invalid/"))
        assertFalse(samePortalOrigin("http://a.invalid".toHttpUrl(), "https://a.invalid".toHttpUrl()))
    }
}
