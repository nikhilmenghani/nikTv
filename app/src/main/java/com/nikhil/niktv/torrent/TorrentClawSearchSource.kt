package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import okhttp3.Request
import kotlinx.serialization.json.*

internal class TorrentClawSearchSource : TorrentSearchSource {
    override val provider = TorrentSearchProvider.TORRENTCLAW
    override val supportsSeries = false
    override val directSearchScopes = emptySet<TorrentSearchScope>()

    override fun request(query: String, card: DiscoveryCard?, scope: TorrentSearchScope): Request {
        return torrentSearchRequest("https://torrentclaw.com/api/v1/search", mapOf(
            "q" to requireNotNull(card).title, "contentType" to "movie"))
    }

    override fun parse(body: String, card: DiscoveryCard?): List<RawTorrentListing> {
        val root = torrentSourceJson.parseToJsonElement(body)
        val selected = requireNotNull(card)
        val response = root as? JsonObject ?: error("Expected torrent results")
        val array = response["results"] as? JsonArray ?: error("Expected torrent results")
        if (response.text("_notice")?.contains("API key", ignoreCase = true) == true &&
            array.none { movie -> ((movie as? JsonObject)?.get("torrents") as? JsonArray).orEmpty().any {
                (it as? JsonObject)?.text("infoHash") != null
            } }) throw TorrentSourceAccessRequired()
        return array.flatMap { item ->
            val movie = item as? JsonObject ?: return@flatMap emptyList()
            if (movie.int("tmdbId") != selected.id || movie.text("year") != selected.date?.take(4) ||
                torrentTitleKey(movie.text("title").orEmpty()) != torrentTitleKey(selected.title)) return@flatMap emptyList()
            (movie["torrents"] as? JsonArray).orEmpty().mapNotNull { row ->
                val torrent = row as? JsonObject ?: return@mapNotNull null
                RawTorrentListing(torrent.text("rawTitle") ?: "${selected.title} ${selected.date?.take(4)} ${torrent.text("quality").orEmpty()}",
                    torrent.text("infoHash"), torrent.long("sizeBytes"), torrent.int("seeders"), torrent.text("magnetUrl"), torrent.text("torrentUrl"))
            }
        }
    }
}
