package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import okhttp3.Request
import kotlinx.serialization.json.*

internal class ApiBaySearchSource : TorrentSearchSource {
    override val provider = TorrentSearchProvider.APIBAY
    override val directSearchScopes = TorrentSearchScope.entries.toSet()

    override fun request(query: String, card: DiscoveryCard?, scope: TorrentSearchScope): Request {
        return torrentSearchRequest("https://apibay.org/q.php", mapOf("q" to query,
            "cat" to if (card == null) scope.apiCategory else if (card.series) "205,208" else "200"))
    }

    override fun parse(body: String, card: DiscoveryCard?): List<RawTorrentListing> {
        val root = torrentSourceJson.parseToJsonElement(body)
        require(root is JsonArray) { "Expected source result array" }
        return root.mapNotNull { (it as? JsonObject)?.listing("info_hash", "size") }
    }
}
