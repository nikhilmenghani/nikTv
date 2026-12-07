package com.nikhil.niktv.data

import com.nikhil.niktv.BuildConfig
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

@kotlinx.serialization.Serializable
data class MovieBoxCatalogueItem(val id: String, val title: String, val year: Int?, val series: Boolean,
    @kotlinx.serialization.Transient val poster: String? = null)

/** MovieBox guest API. Mirror hosts are transport fallbacks, not separate sources.
 * No account session, VIP flag, member-response rewrite or DRM workaround is used.
 */
internal class MovieBoxSourceResolver(
    private val signingKey: String = movieBoxSigningKey(),
    private val now: () -> Long = System::currentTimeMillis,
    private val apiHosts: List<String> = API_HOSTS,
    private val identityYear: suspend (AlternateSourceTarget) -> Int? = { null },
    private val read: suspend (AlternateSourceHttpRequest, String) -> AlternateSourceHttpResponse,
) {
    suspend fun searchTitles(query: String, series: Boolean): List<MovieBoxCatalogueItem> {
        val host = apiHosts.firstOrNull() ?: return emptyList()
        val token = guestToken(host)
        val result = api(host, "/wefeed-mobile-bff/subject-api/search", token, body = JSONObject()
            .put("keyword", query.trim().take(200)).put("type", 0).put("page", 1).put("pageSize", 24).toString())
        val rows = result.optJSONArray("items") ?: return emptyList()
        return (0 until minOf(rows.length(), 24)).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("subjectId")
            if (!id.matches(Regex("[0-9]{1,24}")) || row.optInt("subjectType") != if (series) 2 else 1) return@mapNotNull null
            val name = row.optString("title").trim().take(300).takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val poster = row.optJSONObject("cover")?.optString("url")?.takeIf { runCatching { requirePublicHttps(it) }.isSuccess }
            MovieBoxCatalogueItem(id, name, row.optString("releaseDate").take(4).toIntOrNull(), series, poster)
        }.distinctBy { it.id }
    }

    suspend fun resolve(target: AlternateSourceTarget): List<AlternateStream> {
        if (signingKey.isBlank()) throw failure("MovieBox is not configured in this build.")
        if (target.series && (target.season == null || target.season < 0 || target.episode == null || target.episode < 1))
            throw AlternateSourceException("Choose a season and episode first.", AlternateSourceFailure.IDENTITY)
        val selected = target.movieBoxSelection
        if (selected != null && (!selected.id.matches(Regex("[0-9]{1,24}")) || selected.series != target.series))
            throw AlternateSourceException("The selected MovieBox title does not match this media type. Reset this tile to search again.", AlternateSourceFailure.IDENTITY)
        val match = selected?.let { Subject(it.id) } ?: findSubject(target) ?: return emptyList()
        val subject = match.id
        var last: AlternateSourceException? = null
        // The shared resolver owns the total time and request budgets across these mirrors.
        for (host in (listOfNotNull(match.host) + apiHosts).distinct().take(5)) {
            try {
                val token = match.token?.takeIf { host == match.host } ?: guestToken(host)
                val season = if (target.series) target.season!! else 0
                val episode = if (target.series) target.episode!! else 0
                val listing = api(host, "/wefeed-mobile-bff/subject-api/resource/v2", token, query = listOf(
                    "subjectId" to subject, "page" to "1", "perPage" to "8", "all" to "0",
                    "startPosition" to "1", "endPosition" to "1", "pagerMode" to "2", "resolution" to "1080",
                    "se" to "$season", "epFrom" to "$episode", "epTo" to "$episode"))
                if (listing.optString("subjectId") != subject || listing.optInt("subjectType") != (if (target.series) 2 else 1) ||
                    normalizedTitle(baseTitle(listing.optString("subjectTitle"), target.series)) != normalizedTitle(baseTitle(selected?.title ?: target.title, target.series)))
                    throw AlternateSourceException("MovieBox returned a different title.", AlternateSourceFailure.IDENTITY)
                val rows = listing.optJSONArray("list")
                val streams = mutableListOf<AlternateStream>()
                for (i in 0 until minOf(rows?.length() ?: 0, 4)) {
                    val row = rows!!.optJSONObject(i) ?: continue
                    if (row.optInt("se", -1) != season || row.optInt("ep", -1) != episode) continue
                    // Entitlement-gated rows belong to an authenticated integration, not guest playback.
                    if (row.optInt("requireMemberType", 0) > 0) continue
                    val url = mediaUrl(row.optString("resourceLink")) ?: continue
                    if (streams.any { it.url == url.toString() }) continue
                    val height = row.optInt("resolution").takeIf { it in 144..4320 } ?: continue
                    // The API can label the upgrade notice as a full movie/1080p. Validate bytes too.
                    try {
                        val probe = read(AlternateSourceHttpRequest(url.toString(), MEDIA_HEADERS + ("Range" to "bytes=0-1023"), 2048,
                            timeoutMillis = 4_000), "MovieBox video check")
                        if (mediaUrl(probe.url) == null || probe.body.length < 8 || probe.body.substring(4, 8) != "ftyp") continue
                        streams += AlternateStream("moviebox:$subject:$season:$episode:$height", "${height}p · MovieBox",
                            probe.url, MEDIA_HEADERS, "mp4", height)
                    } catch (cancelled: CancellationException) { throw cancelled }
                      catch (error: AlternateSourceException) { if (error.kind != AlternateSourceFailure.SOURCE) throw error }
                    if (streams.size == 4) break
                }
                if (streams.isNotEmpty()) return streams.sortedByDescending { it.height }
                val playback = api(host, "/wefeed-mobile-bff/subject-api/play-info/v2", token,
                    query = listOf("subjectId" to subject, "se" to "$season", "ep" to "$episode"))
                val values = playback.optJSONArray("streams") ?: return emptyList()
                for (i in 0 until minOf(values.length(), 8)) {
                    val value = values.optJSONObject(i) ?: continue
                    if (value.optInt("duration") in 1..30 || value.optString("format") != "DASH") continue
                    val cookie = value.optString("signCookie")
                    val manifest = movieBoxManifest(cookie) ?: continue
                    val headers = MEDIA_HEADERS + ("Cookie" to cookie)
                    val response = read(AlternateSourceHttpRequest(manifest.toString(), headers, 512 * 1024,
                        timeoutMillis = 4_000), "MovieBox manifest")
                    if (mediaUrl(response.url) == null || !Regex("<(?:\\w+:)?MPD(?:\\s|>)").containsMatchIn(response.body)) continue
                    if (Regex("ContentProtection|<!DOCTYPE|<!ENTITY", RegexOption.IGNORE_CASE).containsMatchIn(response.body))
                        throw AlternateSourceException("MovieBox returned protected media.", AlternateSourceFailure.PROTECTED_MEDIA)
                    val height = Regex("""\bheight\s*=\s*["'](\d+)["']""").findAll(response.body)
                        .mapNotNull { it.groupValues[1].toIntOrNull()?.takeIf { height -> height in 144..4320 } }.maxOrNull()
                        ?: value.optString("resolutions").toIntOrNull()
                    return listOf(AlternateStream("moviebox:$subject:$season:$episode:dash", "${height?.let { "${it}p" } ?: "Auto"} · MovieBox",
                        response.url, headers, "dash", height, vlcCompatible = false))
                }
                return emptyList()
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (error: AlternateSourceException) {
                if (error.kind != AlternateSourceFailure.SOURCE) throw error
                last = error
            }
        }
        throw last ?: failure("MovieBox is unavailable. Try again later.")
    }

    private data class Subject(val id: String, val host: String? = null, val token: String? = null)

    private suspend fun guestToken(host: String): String = api(host, "/wefeed-mobile-bff/user-api/visitor-login", body = "{}")
        .optString("token").takeIf { it.length in 1..8192 && it.none(Char::isISOControl) }
        ?: throw failure("MovieBox did not issue a guest session.")

    private suspend fun findSubject(target: AlternateSourceTarget): Subject? {
        var identified = target
        suspend fun select(rows: org.json.JSONArray?): String? = try { selectSubject(rows, identified) }
            catch (error: AlternateSourceException) {
                if (error.kind != AlternateSourceFailure.IDENTITY || identified.year != null || identified.tmdbId == null) throw error
                val year = identityYear(identified) ?: throw error
                identified = identified.copy(year = year)
                selectSubject(rows, identified)
            }
        val url = "https://h5-api.aoneroom.com/wefeed-h5api-bff/subject/search".toHttpUrl()
        val timestamp = (now() / 1000).toString()
        val response = read(AlternateSourceHttpRequest(url.toString(), mapOf("Accept" to JSON_TYPE,
            "Content-Type" to JSON_TYPE, "Referer" to "https://h5.aoneroom.com/", "X-Client-Token" to "$timestamp,${md5(timestamp.reversed())}"),
            1024 * 1024, "POST", JSONObject().put("keyword", baseTitle(target.title, target.series)).put("page", 1)
                .put("perPage", 24).put("subjectType", if (target.series) 2 else 1).toString(), 5_000), "MovieBox search")
        if (!sameAlternateOrigin(requirePublicHttps(response.url), url)) throw failure("MovieBox redirected its catalogue.")
        select(data(response).optJSONArray("items"))?.let { return Subject(it) }
        // The website catalogue omits some app entries, including The Avengers (2012).
        // Search the authenticated guest catalogue once, preserving exact identity checks.
        val host = apiHosts.firstOrNull() ?: return null
        val token = guestToken(host)
        val native = api(host, "/wefeed-mobile-bff/subject-api/search", token, body = JSONObject()
            .put("keyword", baseTitle(target.title, target.series)).put("type", 0).put("page", 1).put("pageSize", 24).toString())
        return select(native.optJSONArray("items"))?.let { Subject(it, host, token) }
    }

    private fun selectSubject(rows: org.json.JSONArray?, target: AlternateSourceTarget): String? {
        rows ?: return null
        val matches = (0 until minOf(rows.length(), 24)).mapNotNull(rows::optJSONObject).filter {
            it.optInt("subjectType") == (if (target.series) 2 else 1) &&
                normalizedTitle(baseTitle(it.optString("title"), target.series)) == normalizedTitle(baseTitle(target.title, target.series))
        }
        val dated = matches.filter { it.optString("releaseDate").take(4).toIntOrNull() == target.year }
        val candidates = when {
            target.year == null -> matches
            dated.isNotEmpty() -> dated
            target.series -> matches
            else -> emptyList()
        }.map { it.optString("subjectId") }.filter { it.matches(Regex("[0-9]{1,24}")) }.distinct()
        if (candidates.size > 1) throw AlternateSourceException("MovieBox returned ambiguous titles.", AlternateSourceFailure.IDENTITY)
        return candidates.singleOrNull()
    }

    private suspend fun api(host: String, path: String, token: String? = null, body: String? = null,
        query: List<Pair<String, String>> = emptyList()): JSONObject {
        val url = "https://$host$path".toHttpUrl().newBuilder().apply { query.forEach { (k,v) -> addQueryParameter(k,v) } }.build()
        val headers = movieBoxHeaders(url, body, token, signingKey, now(), CLIENT_ID)
        val response = read(AlternateSourceHttpRequest(url.toString(), headers, 1024 * 1024,
            if (body == null) "GET" else "POST", body, 5_000), "MovieBox API")
        if (!sameAlternateOrigin(requirePublicHttps(response.url), url)) throw AlternateSourceException("MovieBox redirected its guest session.", AlternateSourceFailure.AUTHORIZATION)
        return data(response)
    }

    private fun data(response: AlternateSourceHttpResponse): JSONObject {
        val root = try { JSONObject(response.body) } catch (_: Exception) { throw failure("MovieBox returned an unreadable response.") }
        val code = root.optInt("code", -1)
        if (code != 0) throw AlternateSourceException("MovieBox could not provide this source (code $code).",
            if (code in listOf(401,403,407)) AlternateSourceFailure.AUTHORIZATION else AlternateSourceFailure.SOURCE, "MovieBox API")
        return root.optJSONObject("data") ?: throw failure("MovieBox returned no source data.")
    }

    companion object {
        private const val JSON_TYPE = "application/json"
        private val CLIENT_ID = UUID.randomUUID().toString().replace("-", "")
        internal val API_HOSTS = listOf("api6.aoneroom.com", "api4sg.aoneroom.com", "api5.aoneroom.com", "api4.aoneroom.com", "api3.aoneroom.com")
        private val MEDIA_HEADERS = mapOf("User-Agent" to "okhttp/4.12.0")
        private val QUALITY_SUFFIX = Regex("""(?:\s*\[(?:CAM|HDCAM|HDTS|TS|TELESYNC|WEB[- ]?DL|WEBRIP|BLU[- ]?RAY|BRRIP|DVDRIP|HD|4K|(?:480|720|1080|2160)p)]\s*)+$""", RegexOption.IGNORE_CASE)
        private fun baseTitle(title: String, series: Boolean): String {
            val clean = title.replace(QUALITY_SUFFIX, "").trim()
            return if (series) clean.replace(Regex("""\s+S\d+(?:\s*[-–]\s*S?\d+)?\s*$""", RegexOption.IGNORE_CASE), "").trim() else clean
        }
        private fun failure(message: String) = AlternateSourceException(message, stage = "MovieBox")
        private fun mediaUrl(raw: String): HttpUrl? = runCatching { requirePublicHttps(raw) }.getOrNull()?.takeIf {
            (it.host.endsWith(".hakunaymatata.com") || it.host.endsWith(".aoneroom.com")) &&
                !it.encodedPath.startsWith("/other/") && !it.encodedPath.startsWith("/preview/")
        }

        internal fun movieBoxManifest(cookie: String): HttpUrl? = runCatching {
            if (cookie.length !in 1..16_384 || cookie.any(Char::isISOControl)) return null
            val raw = when {
                cookie.contains("Edge-Cache-Cookie=") -> {
                    val prefix = Regex("urlprefix=([^:;]+)").find(cookie)?.groupValues?.get(1) ?: return null
                    String(Base64.getUrlDecoder().decode(prefix), Charsets.UTF_8).trimEnd('/')
                }
                cookie.contains("CloudFront-Policy=") -> {
                    val encoded = cookie.substringAfter("CloudFront-Policy=").substringBefore(';').replace('-', '+').replace('_', '=').replace('~', '/')
                    val prefix = JSONObject(String(Base64.getDecoder().decode(encoded), Charsets.UTF_8))
                        .getJSONArray("Statement").getJSONObject(0).getString("Resource")
                    if (!prefix.endsWith("/*")) return null
                    prefix.removeSuffix("/*")
                }
                else -> return null
            }
            val prefix = mediaUrl(raw) ?: return null
            if (prefix.query != null || prefix.fragment != null) return null
            mediaUrl("${prefix.toString().trimEnd('/')}/index.mpd")
        }.getOrNull()

        internal fun movieBoxHeaders(url: HttpUrl, body: String?, token: String?, key: String, millis: Long, clientId: String): Map<String, String> {
            val timestamp = millis.toString()
            val nonce = "${millis / 1000}${((millis % 1000) * 1000).toString().padStart(6, '0')}${(0..999).random()}"
            val certificate = "03d4b741632d136bc23e2de4c6adcdb7712f1980b619c183221801730bbd0410"
            val build = "$nonce.${md5(certificate + "oneroom" + nonce)}"
            val bytes = body?.toByteArray(Charsets.UTF_8)
            val canonical = url.encodedPath + if (url.querySize == 0) "" else "?" + (0 until url.querySize)
                .map { url.queryParameterName(it) to url.queryParameterValue(it).orEmpty() }.sortedBy { it.first }.joinToString("&") { "${it.first}=${it.second}" }
            val message = listOf(if (body == null) "GET" else "POST", JSON_TYPE, JSON_TYPE,
                bytes?.size?.toString().orEmpty(), timestamp, bytes?.let(::md5).orEmpty(), canonical).joinToString("\n")
            val signature = try {
                Mac.getInstance("HmacMD5").apply { init(SecretKeySpec(Base64.getDecoder().decode(key), "HmacMD5")) }
                    .doFinal(message.toByteArray(Charsets.UTF_8))
            } catch (_: Exception) { throw failure("MovieBox client configuration is invalid.") }
            val info = JSONObject().put("package_name", "com.community.oneroom").put("version_code", 50020133)
                .put("device_id", clientId).put("gaid", clientId).put("os_version", "16").put("sp_code", "").put("X-Client-Build", build)
            return mapOf("Accept" to JSON_TYPE, "Content-Type" to JSON_TYPE,
                "X-Client-Token" to "$timestamp,${md5(timestamp.reversed())}", "X-Client-Build" to build,
                "X-Client-Info" to info.toString(), "X-Forwarded-For" to "unknown",
                "X-Tr-Signature" to "$timestamp|2|${Base64.getEncoder().encodeToString(signature)}") +
                if (token == null) emptyMap() else mapOf("Authorization" to "Bearer $token")
        }
        private fun md5(value: String) = md5(value.toByteArray(Charsets.UTF_8))
        private fun md5(value: ByteArray) = MessageDigest.getInstance("MD5").digest(value).joinToString("") { "%02x".format(it) }
    }
}

/** Account-scoped encrypted GitHub configuration takes precedence; local builds may seed a fallback. */
internal fun movieBoxSigningKey(): String = RemoteCredentials.get("NIKTV_MOVIEBOX_SIGNING_KEY").ifBlank {
    if (BuildConfig.DEBUG) BuildConfig.MOVIEBOX_SIGNING_KEY else ""
}
