package com.nikhil.niktv.data

import android.app.Application
import android.content.Context
import com.nikhil.niktv.model.*
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Loopback fixtures only. These exercise production HTTP parsing, not provider endpoints. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class StalkerSearchReadReuseTest {
    private lateinit var server: HttpServer
    private lateinit var client: StalkerPortalClient
    private lateinit var session: PortalSession
    private val requests = AtomicInteger()
    private var respond: (Map<String, String>) -> Pair<Int, String> = { 200 to """{"js":{"data":[],"max_page":1}}""" }

    @Before fun setup() {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("portal_traffic_guard", Context.MODE_PRIVATE).edit().clear().commit()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/portal") { exchange ->
            requests.incrementAndGet()
            val params = exchange.requestURI.rawQuery.orEmpty().split('&').associate {
                URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
            }
            val (status, text) = respond(params)
            val body = text.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val url = "http://127.0.0.1:${server.address.port}/portal"
        session = PortalSession(PortalProfile("Fixture", url, "00:00:00:00:00:01"), "token-a", url, "", "", "")
        client = StalkerPortalClient(app)
    }
    @After fun stop() { client.close(); server.stop(0) }

    @Test fun concurrentMovieAndSeriesProjectionsShareRawResponseAndPagination() = runBlocking {
        respond = { 200 to """{"js":{"data":[
            {"id":"same","name":"Old title movie","is_series":0},
            {"id":"same","name":"Old title series","is_series":1},
            {"id":"episode","name":"Old title episode","is_episode":1}],"max_page":3}}""" }
        val movies = async { client.search(session, SearchContentType.MOVIES, "Old title", 1) }
        val series = async { client.search(session, SearchContentType.SERIES, "Old title", 1) }
        assertEquals(listOf("Old title movie"), movies.await().items.map { it.title })
        assertEquals(listOf("Old title series"), series.await().items.map { it.title })
        assertEquals(3, movies.await().providerItemIds.size)
        assertTrue(movies.await().hasMore)
        assertTrue(series.await().hasMore)
        assertEquals(1, requests.get())
    }

    @Test fun categoriesShareWireResponseButKeepTheirOwnTypeFiltering() = runBlocking {
        respond = { 200 to """{"js":[{"id":"m","title":"English Movies"},{"id":"s","title":"English Series"}]}""" }
        assertTrue(client.categories(session, CatalogType.MOVIES).any { it.id == "m" })
        assertFalse(client.categories(session, CatalogType.MOVIES).any { it.id == "s" })
        assertTrue(client.categories(session, CatalogType.SERIES).any { it.id == "s" })
        assertEquals(1, requests.get())
    }

    @Test fun tokenCategoryPageQueryAndCredentialsDoNotShareCachedSearchReads() = runBlocking {
        client.search(session, SearchContentType.MOVIES, "Old", 1)
        client.search(session, SearchContentType.SERIES, "Old", 1)
        assertEquals(1, requests.get())
        client.search(session.copy(token = "token-b"), SearchContentType.MOVIES, "Old", 1)
        client.search(session, SearchContentType.MOVIES, "Old", 2)
        client.search(session, SearchContentType.MOVIES, "Old", 1, "other")
        client.search(session, SearchContentType.MOVIES, "Different", 1)
        client.search(session.copy(profile = session.profile.copy(macAddress = "00:00:00:00:00:02")), SearchContentType.MOVIES, "Old", 1)
        assertEquals(6, requests.get())
    }

    @Test fun invalidAndDeniedResponsesAreNeverCachedAsEmptySearches() = runBlocking {
        respond = { 200 to """{"js":"Authorization failed"}""" }
        assertTrue(runCatching { client.search(session, SearchContentType.MOVIES, "Old", 1) }.isFailure)
        respond = { 200 to """{"js":false}""" }
        assertTrue(runCatching { client.search(session, SearchContentType.MOVIES, "Old", 1) }.isFailure)
        respond = { 200 to """{"js":{"data":[],"max_page":1}}""" }
        assertTrue(client.search(session, SearchContentType.MOVIES, "Old", 1).items.isEmpty())
        client.search(session, SearchContentType.MOVIES, "Old", 1)
        assertEquals(3, requests.get())
        client.invalidateSearch(session.profile)
        client.search(session, SearchContentType.MOVIES, "Old", 1)
        assertEquals(4, requests.get())
    }

    @Test fun anErrorEnvelopeCannotFinishSearchOrHideTheNextSuccessfulRead() = runBlocking {
        for (error in listOf("""{"error":{"message":"busy"}}""", """{"warnings":[]}""",
                """{"error":{"id":42,"message":"busy"}}""", """{"data":{"error":{"message":"busy"}}}""")) {
            respond = { 200 to """{"js":$error}""" }
            assertTrue(runCatching { client.search(session, SearchContentType.MOVIES, "Old", 1) }.isFailure)
        }
        respond = { 200 to """{"js":{"data":{"items":[{"id":"1","name":"Old movie","category_id":"*"}]},"total_items":1}}""" }
        val page = client.search(session, SearchContentType.MOVIES, "Old", 1, "enabled")
        assertEquals("enabled", page.items.single().portalCategoryId)
        assertFalse("All raw rows fit on this page; no empty tail request is needed", page.hasMore)
        respond = { 200 to """{"js":{"data":[]}}""" }
        val empty = client.search(session, SearchContentType.MOVIES, "Old", 1)
        assertFalse(empty.hasMore)
        assertTrue(empty.items.isEmpty())
        assertEquals(6, requests.get())
    }

    @Test fun reusedVodIdsAcrossKindsDoNotHideLaterSearchPages() = runBlocking {
        respond = { params ->
            val row = when (params["p"]) {
                "1" -> """{"id":"7","name":"Old movie"}"""
                "2" -> """{"id":"7","name":"Old show","is_series":1}"""
                else -> """{"id":"9","name":"Old movie 2"}"""
            }
            200 to """{"js":{"data":[$row],"max_page":3}}"""
        }
        val progress = SearchPageProgress()
        assertTrue(progress.hasNext(client.search(session, SearchContentType.MOVIES, "Old", 1)))
        val middle = client.search(session, SearchContentType.MOVIES, "Old", 2)
        assertTrue(middle.items.isEmpty())
        assertTrue(progress.hasNext(middle))
        val last = client.search(session, SearchContentType.MOVIES, "Old", 3)
        assertEquals("Old movie 2", last.items.single().title)
        assertFalse(progress.hasNext(last))
    }

    @Test fun unknownSizeAndZeroPageHintsDoNotHideMatches() = runBlocking {
        respond = { 200 to """{"js":{"data":[{"id":"1","name":"Old movie"}],"max_page":0,"total_items":3,"items_per_page":0}}""" }
        assertTrue(client.search(session, SearchContentType.MOVIES, "Old", 1).hasMore)
        respond = { 200 to """{"js":{"data":[],"max_page":15}}""" }
        assertFalse(client.search(session, SearchContentType.MOVIES, "Old", 2).hasMore)
    }

    @Test fun aWildcardPageKeepsDistinctMembershipsUntilTheProfileFilterRuns() = runBlocking {
        respond = { 200 to """{"js":{"entries":[
            {"id":"42","name":"Old film"},{"id":"42","name":"Old film","category_id":"disabled"},
            {"id":"42","name":"Old film","category_id":"enabled"},{"id":"42","name":"Old film","category_id":"enabled"}]}}""" }
        val result = client.search(session, SearchContentType.MOVIES, "Old", 1)
        assertEquals(listOf("*", "disabled", "enabled"), result.items.map { it.portalCategoryId })
        assertEquals(1, requests.get())
    }

    @Test fun lateSuccessCannotEraseAnotherClientsActiveServerCooldown() {
        val app = RuntimeEnvironment.getApplication()
        val other = StalkerPortalClient(app)
        try {
            val record = StalkerPortalClient::class.java.getDeclaredMethod("recordRateLimit", java.lang.Long::class.java, PortalProfile::class.java).apply { isAccessible = true }
            val clear = StalkerPortalClient::class.java.getDeclaredMethod("clearRateLimitStrikes").apply { isAccessible = true }
            record.invoke(client, 3600L, session.profile)
            val deadline = client.cooldownDeadlineMillis()
            clear.invoke(other)
            assertEquals(deadline, other.cooldownDeadlineMillis())
            record.invoke(other, 30L, session.profile)
            assertTrue(other.cooldownDeadlineMillis()!! >= deadline!!)
            app.getSharedPreferences("portal_traffic_guard", Context.MODE_PRIVATE).edit().putLong("blocked_until", 1L).commit()
            clear.invoke(client)
            assertNull(client.cooldownDeadlineMillis())
        } finally {
            app.getSharedPreferences("portal_traffic_guard", Context.MODE_PRIVATE).edit().clear().commit()
            other.close()
        }
    }
}
