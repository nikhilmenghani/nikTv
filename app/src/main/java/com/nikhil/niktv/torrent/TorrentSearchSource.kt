package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException

internal enum class TorrentSearchProvider(val label: String) {
    TORRENTCLAW("TorrentClaw"), APIBAY("The Pirate Bay"), BITSEARCH("Bitsearch"), CSV("Torrents.csv"), LEETX("1337x"),
    MYTORRENTCLUB("MyTorrentClub")
}

internal data class RawTorrentListing(val title: String, val hash: String?, val size: Long?, val seeds: Int?,
    val magnet: String? = null, val torrent: String? = null, val category: String? = null,
    val detailUrl: String? = null)

internal class TorrentSourceAccessRequired : IOException("This source requires an API key for playback links")

/** A source owns its request contract and parser, not search scheduling or playback. */
internal interface TorrentSearchSource {
    val provider: TorrentSearchProvider
    val detailResolver: TorrentDetailResolver? get() = null
    val requestIntervalMillis: Long get() = 0
    val supportsSeries: Boolean get() = true
    val directSearchScopes: Set<TorrentSearchScope> get() = setOf(TorrentSearchScope.ALL)
    fun request(query: String, card: DiscoveryCard? = null, scope: TorrentSearchScope = TorrentSearchScope.ALL): Request
    fun parse(body: String, card: DiscoveryCard? = null): List<RawTorrentListing>
}

/** Add adapters here; search scheduling and playback use their declared capabilities. */
internal val defaultTorrentSearchSources: List<TorrentSearchSource> by lazy {
    // TorrentClaw withholds playback links without an API key; no key setup is implemented.
    // 1337x requires browser verification that this HTTP-only adapter cannot complete.
    // Keep their adapter definitions for isolated fixtures, but do not offer or query them.
    listOf(ApiBaySearchSource(), BitsearchSearchSource(), TorrentsCsvSearchSource(),
        MyTorrentClubSearchSource())
}

internal val torrentSourceJson = Json { ignoreUnknownKeys = true }

internal fun torrentSearchRequest(base: String, params: Map<String, String>, html: Boolean = false): Request {
    val url = base.toHttpUrl().newBuilder().apply {
        params.forEach { (key, value) -> addQueryParameter(key, value) }
    }.build()
    return Request.Builder().url(url).header("User-Agent", "NikTV/1.0")
        .header("Accept", if (html) "text/html" else "application/json").build()
}

internal fun JsonObject.listing(hashKey: String, sizeKey: String) = text("name")?.let {
    RawTorrentListing(it, text(hashKey), long(sizeKey), int("seeders"), category = text("category"))
}
internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
internal fun JsonObject.int(key: String): Int? = (get(key) as? JsonPrimitive)?.intOrNull
internal fun JsonObject.long(key: String): Long? = (get(key) as? JsonPrimitive)?.longOrNull
