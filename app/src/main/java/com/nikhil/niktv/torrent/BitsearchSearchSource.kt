package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import okhttp3.Request
import org.jsoup.Jsoup

internal class BitsearchSearchSource : TorrentSearchSource {
    override val provider = TorrentSearchProvider.BITSEARCH

    override fun request(query: String, card: DiscoveryCard?, scope: TorrentSearchScope): Request {
        return torrentSearchRequest("https://bitsearch.eu/search", mapOf("q" to query), html = true)
    }

    override fun parse(body: String, card: DiscoveryCard?): List<RawTorrentListing> {
        val document = Jsoup.parse(body, "https://bitsearch.eu")
        check(!Regex("(?i)(just a moment|access denied|verify you are human|captcha)").containsMatchIn(document.title())) {
            "Source requires an interactive browser"
        }
        return document.select(".torrent-result-card").mapNotNull { card ->
            val title = card.selectFirst("a[href^=/torrent/]")?.text()?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val magnet = card.selectFirst("a[href^=magnet:]")?.attr("href")
            val descriptor = card.selectFirst("a[href^=/download/torrent/]")?.absUrl("href")
            val hash = Regex("(?i)urn:btih:([a-f0-9]{40})(?:&|$)").find(magnet.orEmpty())?.groupValues?.get(1)
                ?: Regex("(?i)/download/torrent/([a-f0-9]{40})").find(descriptor.orEmpty())?.groupValues?.get(1)
            val sizePattern = Regex("(?i)(\\d+(?:\\.\\d+)?)\\s*(B|KB|MB|GB|TB)")
            // Inline spans need not insert whitespace in Element.text(); parse the
            // actual size span so a neighbouring title/count cannot eat its boundary.
            val sizeMatch = card.select("span").firstNotNullOfOrNull { sizePattern.matchEntire(it.text().trim()) }
                ?: Regex("(?i)\\b(\\d+(?:\\.\\d+)?)\\s*(B|KB|MB|GB|TB)\\b").find(card.text())
            val size = sizeMatch?.let {
                val power = listOf("B", "KB", "MB", "GB", "TB").indexOf(it.groupValues[2].uppercase())
                (it.groupValues[1].toDouble() * Math.pow(1024.0, power.toDouble())).toLong()
            }
            val seeds = card.select("span").firstOrNull { it.text().equals("seeders", true) }
                ?.previousElementSibling()?.text()?.replace(",", "")?.toIntOrNull()
            RawTorrentListing(title, hash, size, seeds, magnet, descriptor,
                card.selectFirst("a[href*=/category/], a[href*=/browse/], .category")?.text())
        }
    }
}
