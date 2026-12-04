package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import okhttp3.Request
import kotlinx.serialization.json.*

internal class TorrentsCsvSearchSource : TorrentSearchSource {
    override val provider = TorrentSearchProvider.CSV

    override fun request(query: String, card: DiscoveryCard?, scope: TorrentSearchScope): Request {
        return torrentSearchRequest("https://torrents-csv.com/service/search", mapOf("q" to query))
    }

    override fun parse(body: String, card: DiscoveryCard?): List<RawTorrentListing> {
        val root = torrentSourceJson.parseToJsonElement(body)
        val array = (root as? JsonObject)?.get("torrents") as? JsonArray ?: error("Expected torrent list")
        return array.mapNotNull { (it as? JsonObject)?.listing("infohash", "size_bytes") }
    }
}
