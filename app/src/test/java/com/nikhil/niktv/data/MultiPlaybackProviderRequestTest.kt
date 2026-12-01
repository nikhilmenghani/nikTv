package com.nikhil.niktv.data

import android.app.Application
import android.content.Context
import com.nikhil.niktv.model.*
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.Collections
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Production portal resolver, intercepted at loopback: no external provider calls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class MultiPlaybackProviderRequestTest {
    private lateinit var server: HttpServer
    private lateinit var client: StalkerPortalClient
    private lateinit var session: PortalSession
    private var responseStatus = 200
    private val actions = Collections.synchronizedList(mutableListOf<String>())
    @Before fun setup() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("portal_traffic_guard", Context.MODE_PRIVATE).edit().clear().commit()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/portal") { exchange ->
            val parameters = exchange.requestURI.rawQuery.orEmpty().split('&').associate {
                URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
            }
            actions += parameters["action"].orEmpty()
            val body = """{"js":{"cmd":"ffmpeg http://127.0.0.1/local-test-stream.ts"}}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            if (responseStatus == 429) exchange.responseHeaders.add("Retry-After", "3600")
            exchange.sendResponseHeaders(responseStatus, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val endpoint = "http://127.0.0.1:${server.address.port}/portal"
        session = PortalSession(PortalProfile("Local fixture", endpoint, "00:00:00:00:00:01"), "fixture-token", endpoint, "", "", "")
        client = StalkerPortalClient(app)
    }
    @After fun stop() { client.close(); server.stop(0) }
    @Test fun stalkerAddsOneCreateLinkPerSelectedChannelWithoutSearchOrHandshake() = runBlocking {
        for (id in listOf("one", "two")) {
            val result = client.resolvePlayback(session, MediaItem(id = id, title = "Fixture $id", logo = null, command = "ffmpeg http://localhost/ch/$id"), CatalogType.LIVE_TV, 720)
            assertTrue(result.url.endsWith("local-test-stream.ts"))
        }
        assertEquals(listOf("create_link", "create_link"), actions.toList())
    }
    @Test fun xtreamLiveUrlNeedsNoServerRequest() = runBlocking {
        val profile = session.profile.copy(portalType = PortalType.XTREAM, username = "fixture-user", password = "fixture-pass")
        val result = client.resolvePlayback(session.copy(profile = profile), MediaItem("42", "Fixture", null, null), CatalogType.LIVE_TV, 720)
        assertTrue(result.url.contains("42"))
        assertTrue(actions.isEmpty())
    }
    @Test fun rateLimitStopsFurtherResolutionsWithoutAuthenticationRetry() = runBlocking {
        responseStatus = 429
        val item = MediaItem(id = "one", title = "Fixture", logo = null, command = "ffmpeg http://localhost/ch/one")
        assertTrue(runCatching { client.resolvePlayback(session, item, CatalogType.LIVE_TV, 720) }.isFailure)
        assertTrue(runCatching { client.resolvePlayback(session, item.copy(id = "two"), CatalogType.LIVE_TV, 720) }.isFailure)
        assertEquals(listOf("create_link"), actions.toList())
    }

}
