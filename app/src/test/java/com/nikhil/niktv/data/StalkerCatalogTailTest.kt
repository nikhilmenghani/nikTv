package com.nikhil.niktv.data

import android.app.Application
import com.nikhil.niktv.model.*
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class StalkerCatalogTailTest {
    @Test fun shortTailStopsWithoutRequestingPageEightAndIsIsolatedByCategory() = runBlocking {
        val client = StalkerPortalClient(RuntimeEnvironment.getApplication())
        val pages = mutableListOf<Int>()
        var metadata = "\"total_items\":85"
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val page = chain.request().url.queryParameter("p")!!.toInt()
            pages += page
            val rows = (1..if (page == 1) 14 else 1).joinToString(",") { """{"id":"$page-$it","name":"Channel"}""" }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("""{"js":{"data":[$rows],$metadata}}""".toResponseBody()).build()
        }.build()
        StalkerPortalClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(client, http)
        val profile = PortalProfile("Fixture", "https://fixture.invalid", "00:00:00:00:00:01")
        val session = PortalSession(profile, "fixture", profile.portalUrl, "", "", "")
        val category = Category("220", "Actors", CatalogType.LIVE_TV)
        try {
            assertTrue(client.catalogPage(session, category, 1, includeEpg = false).hasMore)
            val tail = client.catalogPage(session.copy(token = "renewed"), category, 7, includeEpg = false)
            assertFalse(tail.hasMore)
            assertEquals(14, tail.pageSize)
            assertEquals(7, tail.totalPages)
            assertEquals(listOf(1, 7), pages)
            // A cold client/category can use the caller's cached item count.
            val coldTail = client.catalogPage(session, category.copy(id = "new"), 7,
                includeEpg = false, loadedItemCount = 84)
            assertFalse(coldTail.hasMore)
            assertNull(coldTail.pageSize)
            // An explicit provider page count wins over a short intermediate page.
            metadata = "\"total_items\":85,\"max_page\":9"
            assertTrue(client.catalogPage(session, category, 7, includeEpg = false).hasMore)
        } finally { client.close() }
    }
}
