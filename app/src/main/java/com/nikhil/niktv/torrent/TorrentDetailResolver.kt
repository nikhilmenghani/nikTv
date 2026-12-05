package com.nikhil.niktv.torrent

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException

internal enum class TorrentDetailLinkKind { MAGNET, TORRENT_DOWNLOAD }

internal data class TorrentResolvedLink(val value: String, val kind: TorrentDetailLinkKind) {
    val infoHash: String? get() = if (kind == TorrentDetailLinkKind.MAGNET) torrentMagnetHash(value) else null
}

/** A provider may implement HTML, JSON or another detail contract without changing playback. */
internal interface TorrentDetailResolver {
    val cacheResolvedMagnets: Boolean get() = true
    fun detailUrl(value: String?): String?
    fun request(value: String): Request? = detailUrl(value)?.let {
        Request.Builder().url(it).header("User-Agent", "NikTV/1.0").header("Accept", "text/html").build()
    }
    fun parse(body: String, detailUrl: String): TorrentResolvedLink
    /** Optional provider requests share repository cancellation, pacing and response limits. */
    suspend fun enrich(body: String, detailUrl: String, resolved: TorrentResolvedLink,
        fetch: suspend (String) -> String, followRedirects: suspend (String) -> String): TorrentResolvedLink = resolved
}

/** Rules are ordered: a provider can prefer magnets and fall back to its torrent-file endpoint. */
internal data class TorrentDetailLinkRule(
    val selector: String,
    val kind: TorrentDetailLinkKind,
    val attribute: String = "href",
    val allowedDownloadHosts: Set<String> = emptySet()
)

internal class HtmlTorrentDetailResolver(
    private val providerName: String,
    origin: String,
    private val detailPath: Regex,
    private val rules: List<TorrentDetailLinkRule>,
    private val allowDetailQuery: Boolean = false,
    allowHttpOrigin: Boolean = false
) : TorrentDetailResolver {
    private val origin = origin.toHttpUrl().also { require(allowHttpOrigin || it.scheme == "https") }

    override fun detailUrl(value: String?): String? = value?.toHttpUrlOrNull()?.takeIf {
        it.scheme == origin.scheme && it.host == origin.host && it.port == origin.port &&
            it.username.isEmpty() && it.password.isEmpty() && (allowDetailQuery || it.query == null) &&
            it.fragment == null && detailPath.matches(it.encodedPath)
    }?.toString()

    override fun parse(body: String, detailUrl: String): TorrentResolvedLink {
        val url = this.detailUrl(detailUrl) ?: throw TorrentSourceUnavailable("$providerName returned an invalid detail URL.")
        val document = torrentHtmlDocument(body, url, providerName)
        for (rule in rules) for (element in document.select(rule.selector)) {
            val value = element.attr(rule.attribute).trim()
            when (rule.kind) {
                TorrentDetailLinkKind.MAGNET -> torrentMagnetHash(value)?.let {
                    return TorrentResolvedLink(value, TorrentDetailLinkKind.MAGNET)
                }
                TorrentDetailLinkKind.TORRENT_DOWNLOAD -> {
                    // Resolve against the actual detail page; ignore any HTML <base> supplied by it.
                    val download = url.toHttpUrl().resolve(value)?.takeIf {
                        it.scheme == "https" && it.username.isEmpty() && it.password.isEmpty() &&
                            it.port == 443 && it.fragment == null &&
                            it.host in (rule.allowedDownloadHosts + origin.host)
                    }
                    if (download != null && value.isNotBlank())
                        return TorrentResolvedLink(download.toString(), TorrentDetailLinkKind.TORRENT_DOWNLOAD)
                }
            }
        }
        throw TorrentSourceUnavailable("$providerName did not return a valid magnet or torrent download link. Try another result.")
    }
}

internal fun torrentMagnetHash(value: String): String? {
    val hash = Regex("(?i)(?:[?&])xt=urn:btih:([a-f0-9]{40})(?:&|$)")
        .find(value)?.groupValues?.get(1)?.lowercase()?.let(::validatedTorrentHash) ?: return null
    return hash.takeIf { matchingTorrentMagnet(value, it) != null }
}

/** Persist a stable detail page for expiring file links, but keep resolved magnets self-contained. */
internal fun torrentDownloadInput(source: TorrentSource, resolved: String): String =
    if (torrentMagnetHash(resolved) == null) source.detailUrl ?: resolved else resolved

internal fun torrentHtmlDocument(body: String, base: String, provider: String): Document {
    val document = Jsoup.parse(body, base)
    if (Regex("(?i)just a moment|access denied|verify you are human|captcha|attention required").containsMatchIn(document.title()) ||
        document.selectFirst("#challenge-form, .cf-challenge, iframe[src*=captcha]") != null) {
        throw TorrentSourceUnavailable("$provider requires browser verification. Other sources are still available.")
    }
    return document
}

internal class TorrentSourceUnavailable(message: String) : IOException(message)
