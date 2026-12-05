package com.nikhil.niktv.torrent

import com.nikhil.niktv.discovery.DiscoveryCard
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.Locale
import android.util.Base64
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.json.JSONObject
import java.net.URLEncoder

/** Keep search bounded to page one; resolve the selected detail page through the repository. */
internal class MyTorrentClubSearchSource : TorrentSearchSource {
    override val provider = TorrentSearchProvider.MYTORRENTCLUB
    override val detailResolver: TorrentDetailResolver get() = MyTorrentClubDetailResolver()
    override val requestIntervalMillis = 1_000L

    // The site's search URL has no category filter. TMDB searches use the shared
    // title/episode matcher; direct search participates in All files only.
    override fun request(query: String, card: DiscoveryCard?, scope: TorrentSearchScope): Request {
        val slug = query.trim().replace("%20", "-", ignoreCase = true).replace(Regex("\\s+"), "-")
        val address = BASE.toHttpUrl().newBuilder()
            .addPathSegment("s").addPathSegment(slug)
            .addPathSegment("seeders").addPathSegment("1").build()
        return Request.Builder().url(address).header("User-Agent", "NikTV/1.0")
            .header("Accept", "text/html").build()
    }

    override fun parse(body: String, card: DiscoveryCard?): List<RawTorrentListing> {
        val urls = MyTorrentClubPreferences.current
        val resolver = MyTorrentClubDetailResolver(urls)
        val base = urls.baseUrl.toHttpUrl()
        val document = torrentHtmlDocument(body, urls.baseUrl, provider.label)
        if (document.selectFirst(".torrents_list") == null &&
            !NO_RESULTS.containsMatchIn(document.text())) {
            throw TorrentSourceUnavailable("${provider.label} returned an unsupported page. Try another source.")
        }
        return document.select(".torrents_list .torrent_element").take(100).mapNotNull { row ->
            val data = row.selectFirst(".torrent_element_text_div") ?: return@mapNotNull null
            val title = data.selectFirst(".torrent_element_text_span")?.clone() ?: return@mapNotNull null
            title.select("i").remove()
            title.select("b").forEach { it.text("[${it.text()}]") }
            val name = title.text().trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
            // Resolve against the trusted origin rather than any page-supplied <base>.
            val details = data.select("a[href]:not(.uploader_tel)").firstNotNullOfOrNull { link ->
                base.resolve(link.attr("href"))?.toString()?.let(resolver::detailUrl)
            } ?: return@mapNotNull null
            val metadata = FIELD.findAll(row.selectFirst(".torrent_element_info")?.text().orEmpty())
                .associate { it.groupValues[1].trim().lowercase(Locale.ROOT) to it.groupValues[2].trim() }
            val size = parseSize(metadata["size"]) ?: return@mapNotNull null
            val seeds = metadata["seeders"]?.replace(",", "")?.replace(" ", "")?.toIntOrNull()
                ?.takeIf { it >= 0 } ?: return@mapNotNull null
            RawTorrentListing(name, null, size, seeds, detailUrl = details)
        }.distinctBy { it.detailUrl }
    }

    private fun parseSize(value: String?): Long? {
        val match = SIZE.matchEntire(value?.trim().orEmpty()) ?: return null
        val amount = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].uppercase(Locale.ROOT).replace("I", "")
        val power = listOf("B", "KB", "MB", "GB", "TB").indexOf(unit)
        if (power < 0) return null
        val bytes = amount * Math.pow(1024.0, power.toDouble())
        return bytes.takeIf { it.isFinite() && it > 0 && it < Long.MAX_VALUE.toDouble() }
            ?.toLong()?.takeIf { it > 0 }
    }

    companion object {
        val BASE: String get() = MyTorrentClubPreferences.current.baseUrl
        private val FIELD = Regex("\\[([^\\]]+)]\\s*:\\s*(.*?)(?=\\s*\\[[^\\]]+]\\s*:|$)")
        private val SIZE = Regex("(?i)(\\d+(?:[.,]\\d+)?)\\s*(B|[KMGT]I?B)")
        private val NO_RESULTS = Regex("(?i)no (?:results|torrents)|nothing found")
    }
}

/** The backup host supplies signed HTTP sources, appended as magnet ws parameters. */
internal class MyTorrentClubDetailResolver(
    private val urls: MyTorrentClubUrls = MyTorrentClubPreferences.current
) : TorrentDetailResolver {
    private val backupOrigin = urls.backupUrl.toHttpUrlOrNull()
    private val backupRegex = backupOrigin?.let { origin -> Regex(
        """(?:https?://|//)?${Regex.escape(origin.host)}(?::${origin.port})?/[^\s"'<>]*post[^\s"'<>]*\.html(?:\?[^\s"'<>]*)?""",
        RegexOption.IGNORE_CASE) }
    // Accept same-origin content pages, including search context query parameters.
    private val primary = urls.baseUrl.toHttpUrlOrNull()?.let { origin ->
        HtmlTorrentDetailResolver("MyTorrentClub", origin.toString(),
            Regex("/(?!s(?:/|$))[^/]+(?:/[^/]+)*/?"),
            listOf(TorrentDetailLinkRule("a[href]", TorrentDetailLinkKind.MAGNET)),
            allowDetailQuery = true, allowHttpOrigin = true)
    }

    // Backup tokens and redirected URLs can expire; resolve them again on selection.
    override val cacheResolvedMagnets = false
    override fun detailUrl(value: String?): String? = primary?.detailUrl(value)
    override fun parse(body: String, detailUrl: String): TorrentResolvedLink = primary?.parse(body, detailUrl)
        ?: throw TorrentSourceUnavailable("MyTorrentClub search address cannot be used for HTTP requests.")

    override suspend fun enrich(body: String, detailUrl: String, resolved: TorrentResolvedLink,
        fetch: suspend (String) -> String, followRedirects: suspend (String) -> String): TorrentResolvedLink {
        if (resolved.kind != TorrentDetailLinkKind.MAGNET) return resolved
        val origin = backupOrigin ?: return resolved
        val backupHost = origin.host
        val seeds = try {
            val backup = backupPage(body, detailUrl) ?: return resolved
            val page = Jsoup.parse(fetch(backup), backup)
            val json = page.selectFirst("[data-vnfo]")?.attr("data-vnfo") ?: return resolved
            val id = backup.toHttpUrl().pathSegments.last().substringBefore('.')
            val path = JSONObject(json).optString(id).takeIf { it.isNotBlank() } ?: return resolved
            val parts = path.split('/').toMutableList()
            if (parts.size < 8) return resolved
            fun digitSum(value: String) = value.filter { it in '0'..'9' }.sumOf { it - '0' }
            val a = digitSum(parts[6])
            val b = digitSum(parts[7])
            val number = parts[5].toLongOrNull() ?: return resolved
            val token = Base64.encodeToString("$a-$backupHost-$b".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                .replace('+', '-').replace('/', '_').replace('=', '.')
            parts[1] += "8/$token"
            parts[5] = Math.subtractExact(Math.subtractExact(number, a.toLong()), b.toLong()).toString()
            val finalUrl = origin.newBuilder()
                .encodedPath(origin.encodedPath.trimEnd('/') + "/" + parts.joinToString("/").trimStart('/'))
                .fragment(null).build().toString()
            // Retain the reconstructed source even when redirect probing fails.
            val redirected = try {
                followRedirects(finalUrl)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            listOfNotNull(finalUrl, redirected).distinct()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return resolved }

        return resolved.copy(value = resolved.value + seeds.joinToString("") {
            "&ws=" + URLEncoder.encode(it, "UTF-8")
        })
    }

    private fun backupPage(body: String, detailUrl: String): String? {
        val origin = backupOrigin ?: return null
        val backupHost = origin.host
        val normalized = body.replace("\\/", "/")
        fun validate(value: String): String? {
            val address = when {
                value.startsWith("//") -> "${origin.scheme}:$value"
                value.startsWith(backupHost, ignoreCase = true) -> "${origin.scheme}://$value"
                else -> value
            }.toHttpUrlOrNull() ?: return null
            return address.takeIf {
                it.scheme == origin.scheme && it.host == backupHost && it.port == origin.port &&
                    it.username.isEmpty() && it.password.isEmpty() && it.fragment == null &&
                    it.encodedPath.contains("post", ignoreCase = true) &&
                    it.encodedPath.endsWith(".html", ignoreCase = true)
            }?.toString()
        }
        val document = Jsoup.parse(normalized, detailUrl)
        for (link in document.select("a[href]")) {
            validate(link.attr("href"))?.let { return it }
        }
        return backupRegex?.findAll(normalized)?.firstNotNullOfOrNull { validate(it.value) }
    }

}
