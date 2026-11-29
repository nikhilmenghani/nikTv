package com.nikhil.niktv.data

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** Only used after an endpoint fails. No MAC, cookies, Stalker token or device token is sent. */
internal class StalkerPortalOriginResolver(client: OkHttpClient = OkHttpClient()) {
    private val http = client.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS).callTimeout(3, TimeUnit.SECONDS).build()

    suspend fun resolve(portalUrl: String, checkAllowed: () -> Unit = {}): HttpUrl? {
        val original = portalUrl.toHttpUrlOrNull() ?: return null
        if (original.username.isNotEmpty() || original.password.isNotEmpty()) return null
        return try {
            withTimeoutOrNull(5_000) {
                var current = original.newBuilder().encodedPath("/").query(null).fragment(null).build()
                val visited = mutableSetOf<String>()
                repeat(5) {
                    checkAllowed()
                    if (!visited.add(current.toString())) return@withTimeoutOrNull null
                    val next = http.newCall(Request.Builder().url(current).build()).readCancellable { response ->
                        if (response.code == 429) throw PortalOriginRateLimitException(response.header("Retry-After"))
                        if (response.code in setOf(301, 302, 303, 307, 308)) {
                            response.header("Location")?.let(current::resolve)
                        } else null
                    }
                    if (next == null) return@withTimeoutOrNull current.takeUnless { samePortalOrigin(it, original) }
                    if (next.username.isNotEmpty() || next.password.isNotEmpty()) return@withTimeoutOrNull null
                    current = next
                }
                null
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (limited: PortalOriginRateLimitException) { throw limited }
        catch (_: java.io.IOException) { null }
    }
}

internal class PortalOriginRateLimitException(val retryAfter: String?) : java.io.IOException("Portal redirect lookup was rate-limited")

internal fun samePortalOrigin(a: HttpUrl, b: HttpUrl) = a.scheme == b.scheme && a.host == b.host && a.port == b.port

/** Retain the IPTV API path and query when the provider moves its public origin. */
internal fun rebasePortalEndpoint(endpoint: String, origin: HttpUrl): String? = endpoint.toHttpUrlOrNull()?.newBuilder()
    ?.scheme(origin.scheme)?.host(origin.host)?.port(origin.port)?.build()?.toString()
