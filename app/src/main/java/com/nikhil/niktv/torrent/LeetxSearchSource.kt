package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** Search rows contain detail links, not hashes. Resolve only the selected row. */
internal class LeetxSearchSource : TorrentSearchSource {
    override val provider = TorrentSearchProvider.LEETX
    override val detailResolver: TorrentDetailResolver get() = RESOLVER
    override val requestIntervalMillis = 3_000L
    override val directSearchScopes = TorrentSearchScope.entries.toSet()

    override fun request(query: String, card: DiscoveryCard?, scope: TorrentSearchScope): Request {
        val category = when {
            card != null -> if (card.series) "TV" else "Movies"
            scope == TorrentSearchScope.SERIES -> "TV"
            scope == TorrentSearchScope.MOVIES -> "Movies"
            else -> null
        }
        val url = BASE.toHttpUrl().newBuilder().apply {
            addPathSegment(if (category == null) "search" else "category-search")
            addPathSegment(query)
            if (category != null) addPathSegment(category)
            addPathSegment("1"); addPathSegment("")
        }.build()
        return Request.Builder().url(url).header("User-Agent", "NikTV/1.0")
            .header("Accept", "text/html").build()
    }

    override fun parse(body: String, card: DiscoveryCard?): List<RawTorrentListing> {
        val document = document(body)
        return document.select("tr:has(a[href^=/torrent/])").mapNotNull { row ->
            val link = row.selectFirst("a[href^=/torrent/]") ?: return@mapNotNull null
            val details = detailUrl(link.absUrl("href")) ?: return@mapNotNull null
            val title = link.text().trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
            val categoryId = row.selectFirst("a[href^=/sub/]")?.attr("href")?.split('/')?.getOrNull(2)?.toIntOrNull()
            val category = when (categoryId) {
                in MOVIES -> "Movies"
                in TV -> "TV"
                in AUDIO -> "Music"
                in ADULT -> return@mapNotNull null
                else -> row.selectFirst("a[href^=/sub/]")?.attr("title").orEmpty().ifBlank { "Other" }
            }
            val sizeCell = row.selectFirst("td[class^=coll-4]")?.clone()?.apply { select("span").remove() }?.text().orEmpty()
            val sizeMatch = SIZE.find(sizeCell) ?: return@mapNotNull null
            val power = listOf("B", "KB", "MB", "GB", "TB").indexOf(sizeMatch.groupValues[2].uppercase().replace("I", ""))
            val size = (sizeMatch.groupValues[1].toDouble() * Math.pow(1024.0, power.toDouble())).toLong().takeIf { it > 0 }
                ?: return@mapNotNull null
            val seeds = row.selectFirst("td[class^=coll-2]")?.text()?.replace(",", "")?.trim()?.toIntOrNull()
                ?.takeIf { it >= 0 } ?: return@mapNotNull null
            RawTorrentListing(title, null, size, seeds, category = category, detailUrl = details)
        }.distinctBy { it.detailUrl }
    }

    fun magnet(body: String): String {
        return detailResolver.parse(body, "${BASE}torrent/1/detail/").value
    }

    private fun document(body: String): org.jsoup.nodes.Document {
        val doc = torrentHtmlDocument(body, BASE, provider.label)
        if (doc.selectFirst("table, .torrent-detail-page, .torrent-detail, a[href^=magnet:]") == null &&
            !Regex("(?i)no (?:results|torrents)|nothing found").containsMatchIn(doc.text())) {
            throw TorrentSourceUnavailable("1337x returned an unsupported page. Try again later or use another source.")
        }
        return doc
    }

    companion object {
        const val BASE = "https://1337x.to/"
        private val RESOLVER = HtmlTorrentDetailResolver("1337x", BASE,
            Regex("/torrent/[0-9]+/[^/]+/"),
            listOf(TorrentDetailLinkRule("a[href^=magnet:]", TorrentDetailLinkKind.MAGNET)))
        private val SIZE = Regex("(?i)(\\d+(?:\\.\\d+)?)\\s*(B|K(?:I)?B|M(?:I)?B|G(?:I)?B|T(?:I)?B)\\b")
        private val MOVIES = setOf(1, 2, 3, 4, 42, 54, 55, 66, 70, 73, 76)
        private val TV = setOf(5, 6, 7, 9, 28, 41, 71, 74, 75, 78, 79, 80, 81)
        private val AUDIO = setOf(22, 23, 24, 25, 26, 27, 53, 58, 59, 60, 68, 69, 52)
        private val ADULT = setOf(48, 49, 50, 51, 67)
        fun detailUrl(value: String?): String? = RESOLVER.detailUrl(value)
    }
}
