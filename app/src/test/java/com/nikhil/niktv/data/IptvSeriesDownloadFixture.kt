package com.nikhil.niktv.data

import android.content.Context
import com.nikhil.niktv.model.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Every response is intercepted before DNS/socket access. */
internal class IptvSeriesDownloadFixture(
    val reply: (Request) -> Pair<Int, String>
) {
    val context: Context = RuntimeEnvironment.getApplication()
    val root = "https://series-download-${sequence.incrementAndGet()}.invalid"
    val profile = PortalProfile("Fixture", root, "00:00:00:00:00:01")
    val session = PortalSession(profile, "saved-token", "$root/server/load.php", "serial", "{}", "hardware")
    val requests = CopyOnWriteArrayList<Request>()

    init { context.getSharedPreferences("portal_traffic_guard", Context.MODE_PRIVATE).edit().clear().commit() }

    fun client(allowed: () -> Unit = {}, background: Boolean = true): StalkerPortalClient {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val (code, body) = reply(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
                .header("Content-Type", "application/json").header("Retry-After", "1")
                .body(body.toResponseBody()).build()
        }.build()
        return StalkerPortalClient(context, background, allowed).also {
            StalkerPortalClient::class.java.getDeclaredField("http").apply { isAccessible = true }.set(it, http)
            StalkerPortalClient::class.java.getDeclaredField("originResolver").apply { isAccessible = true }
                .set(it, StalkerPortalOriginResolver(http))
        }
    }

    companion object { private val sequence = AtomicInteger() }
}
