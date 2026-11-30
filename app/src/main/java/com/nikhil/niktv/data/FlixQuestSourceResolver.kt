package com.nikhil.niktv.data

import com.nikhil.niktv.model.PlaybackSidecarSubtitle
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import org.json.JSONObject

/** Backend identity and display metadata, never a signed playback URL. */
data class FlixQuestProvider(val id: String, val name: String, val content: String? = null)

/** Resolves exact TMDB identities through the configured FlixQuest scraper API. */
internal class FlixQuestSourceResolver(
    private val read: suspend (AlternateSourceHttpRequest, String) -> AlternateSourceHttpResponse,
    private val baseUrl: String = DEFAULT_BASE_URL,
) {
    private data class Link(val json: JSONObject, val url: HttpUrl, val headers: Map<String, String>, val index: Int)
    private data class Attempt(val streams: List<AlternateStream> = emptyList(), val failure: AlternateSourceException? = null)

    private fun apiRoot(): HttpUrl {
        val base = requirePublicHttps(baseUrl.trim().trimEnd('/') + "/")
        return if (base.encodedPath.trimEnd('/').endsWith("/api/v2")) base else base.resolve("api/v2/")!!
    }

    suspend fun providers(): List<FlixQuestProvider> {
        val catalog = json(request(apiRoot().resolve("providers")!!, API_HEADERS, API_BYTES, "FlixQuest providers").body)
        if (!catalog.optBoolean("success")) throw unavailable("FlixQuest providers")
        val rows = catalog.optJSONArray("providers") ?: return emptyList()
        return (0 until minOf(rows.length(), 256)).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optString("id")
            if (!row.optBoolean("enabled") || !PROVIDER_ID.matches(id)) return@mapNotNull null
            FlixQuestProvider(id, text(string(row, "alias").ifBlank { string(row, "name") }).ifBlank { id },
                text(string(row, "content")).takeIf(String::isNotBlank))
        }.distinctBy { it.id }.sortedBy { PREFERRED.indexOf(it.id).let { rank -> if (rank < 0) PREFERRED.size else rank } }
            .take(MAX_PROVIDERS)
    }

    suspend fun resolve(target: AlternateSourceTarget): List<AlternateStream> {
        if (target.tmdbId?.let { it > 0 } != true ||
            (target.series && (target.season == null || target.season < 0 || target.episode == null || target.episode < 1)) ||
            target.flixQuestProviderId?.let { !PROVIDER_ID.matches(it) } == true) {
            throw AlternateSourceException("Choose a matching title and, for a series, a season and episode.", AlternateSourceFailure.IDENTITY)
        }
        val root = apiRoot()
        val catalog = providers()
        val providers = target.flixQuestProviderId?.let { selected ->
            listOf(catalog.firstOrNull { it.id == selected }
                ?: throw AlternateSourceException("This FlixQuest server is unavailable. Choose another server.", stage = "FlixQuest providers"))
        } ?: catalog
        if (providers.isEmpty()) return emptyList()

        // Refill three slots as failures settle. A ready provider never waits for a slow sibling.
        return coroutineScope {
            val completed = Channel<Attempt>(Channel.UNLIMITED)
            val jobs = mutableListOf<Job>()
            var next = 0
            var active = 0
            fun startNext() {
                if (next >= providers.size) return
                val provider = providers[next++]
                active++
                jobs += launch {
                    val result = try { Attempt(loadProvider(root, provider, target)) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: AlternateSourceException) { Attempt(failure = failure) }
                    catch (_: Exception) { Attempt(failure = unavailable("FlixQuest source")) }
                    completed.send(result)
                }
            }
            repeat(minOf(3, providers.size)) { startNext() }
            var issue: AlternateSourceException? = null
            try {
                while (active > 0) {
                    val result = completed.receive()
                    active--
                    result.failure?.let { failure ->
                        // An explicit selection reports that server's failure. In All servers,
                        // a mismatched/protected/blocked media result is discarded, never played;
                        // unrelated backends can still supply the requested public title.
                        val providerSpecific = failure.kind in setOf(AlternateSourceFailure.IDENTITY, AlternateSourceFailure.PROTECTED_MEDIA) ||
                            failure.stage == "FlixQuest playlist"
                        if (failure.kind != AlternateSourceFailure.SOURCE &&
                            (target.flixQuestProviderId != null || !providerSpecific)) throw failure
                        issue = failure
                    }
                    if (result.streams.isNotEmpty()) return@coroutineScope result.streams
                    startNext()
                }
                issue?.let { throw it }
                emptyList()
            } finally {
                jobs.forEach { it.cancel() }
                completed.cancel()
            }
        }
    }

    private suspend fun loadProvider(root: HttpUrl, provider: FlixQuestProvider, target: AlternateSourceTarget): List<AlternateStream> {
        val api = root.resolve(if (target.series) "stream-tv" else "stream-movie")!!.newBuilder()
            .addQueryParameter("tmdbId", target.tmdbId.toString())
            .apply { if (target.series) { addQueryParameter("season", target.season.toString()); addQueryParameter("episode", target.episode.toString()) } }
            .addQueryParameter("provider", provider.id).build()
        val response = request(api, API_HEADERS, API_BYTES, "FlixQuest source", timeoutMillis = 60_000L)
        val data = json(response.body)
        if (!data.optBoolean("success")) return emptyList()
        verifyIdentity(data, provider, target)
        val rawLinks = data.optJSONArray("links") ?: return emptyList()
        val links = (0 until minOf(rawLinks.length(), 24)).mapNotNull { index ->
            val link = rawLinks.optJSONObject(index) ?: return@mapNotNull null
            val raw = link.optString("url").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val url = try { requirePublicHttps(raw) } catch (_: AlternateSourceException) { return@mapNotNull null }
            Link(link, url, headers(link.optJSONObject("headers")), index)
        }
        val subtitles = subtitles(links, provider)
        val preferredHeight = target.preferredHeight ?: 720
        val ordered = links.distinctBy { it.url.toString() }.sortedBy { link ->
            val quality = link.json.optString("quality")
            when {
                quality.equals("Auto", true) || quality.equals("Adaptive", true) -> 0
                qualityHeight(quality) == preferredHeight -> 1
                else -> 2
            }
        }.take(MAX_PROBES)
        val streams = mutableListOf<AlternateStream>()
        var issue: AlternateSourceException? = null
        for (link in ordered) {
            try {
                val label = "FlixQuest · ${provider.name}"
                val key = "flixquest:${provider.id}:${digest("${link.json.optString("server")}|${link.json.optString("quality")}|${link.index}")}"
                val format = when {
                    link.json.optBoolean("isM3U8") || link.url.encodedPath.endsWith(".m3u8", true) -> "hls"
                    link.json.optBoolean("isDASH") || link.url.encodedPath.endsWith(".mpd", true) -> "dash"
                    link.url.encodedPath.endsWith(".mp4", true) -> "mp4"
                    // The API can return an extensionless /proxy URL for a direct MP4.
                    // A bounded ISO-BMFF header probe distinguishes it from an embed page.
                    else -> "mp4"
                }
                val probe = request(link.url, link.headers + if (format == "mp4") mapOf("Range" to "bytes=0-4095") else emptyMap(),
                    if (format == "mp4") 16_384 else MANIFEST_BYTES, "FlixQuest playlist")
                val finalUrl = requirePublicHttps(probe.url)
                val parsed = when (format) {
                    "hls" -> {
                        rejectDrm(probe.body)
                        if (!probe.body.contains("#EXT-X-STREAM-INF:") && !probe.body.contains("#EXTINF:") && !probe.body.contains("#EXT-X-PART:"))
                            throw unavailable("FlixQuest playlist")
                        val parsed = alternateHlsStreams(finalUrl, probe.body, link.headers, key, label)
                        val hasMaster = probe.body.contains("#EXT-X-STREAM-INF:")
                        val reused = links.count { it.url == link.url } > 1
                        val height = qualityHeight(link.json.optString("quality"))
                        if (!hasMaster && !reused && !link.json.has("hlsVariant") && height != null)
                            listOf(parsed.single().copy(label = "${height}p · $label", height = height))
                        else parsed
                    }
                    "dash" -> {
                        if (!Regex("<(?:[A-Za-z0-9_]+:)?MPD(?:\\s|>)").containsMatchIn(probe.body.take(4096))) throw unavailable("FlixQuest playlist")
                        if (Regex("<(?:[A-Za-z0-9_]+:)?ContentProtection\\b", RegexOption.IGNORE_CASE).containsMatchIn(probe.body))
                            throw AlternateSourceException("FlixQuest returned protected media.", AlternateSourceFailure.PROTECTED_MEDIA, "FlixQuest playlist")
                        val heights = Regex("\\bheight=[\"'](\\d+)[\"']").findAll(probe.body).mapNotNull { it.groupValues[1].toIntOrNull() }.distinct().toList()
                        val height = heights.singleOrNull()
                        listOf(AlternateStream(key, "${height?.let { "${it}p" } ?: "Auto"} · $label", finalUrl.toString(), link.headers, "dash", height))
                    }
                    else -> {
                        if (probe.body.length < 8 || probe.body.substring(4, 8) != "ftyp") throw unavailable("FlixQuest playlist")
                        listOf(AlternateStream(key, "MP4 · $label", finalUrl.toString(), link.headers, "mp4"))
                    }
                }
                streams += parsed.map { it.copy(sourceVariant = provider.name, sidecarSubtitles = subtitles) }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (failure: AlternateSourceException) {
                if (failure.kind != AlternateSourceFailure.SOURCE) throw failure
                issue = failure
            }
        }
        if (streams.isEmpty()) issue?.let { throw it }
        return streams.distinctBy { it.url to it.headers }.take(18)
    }

    private fun verifyIdentity(data: JSONObject, provider: FlixQuestProvider, target: AlternateSourceTarget) {
        fun mismatch(): Nothing = throw AlternateSourceException("FlixQuest returned a different title or episode.", AlternateSourceFailure.IDENTITY, "FlixQuest source")
        if (data.optString("provider") != provider.id) mismatch()
        val media = data.optJSONObject("media") ?: mismatch()
        if (media.optString("tmdbId").toIntOrNull() != target.tmdbId) mismatch()
        val types = if (target.series) setOf("show", "tv") else setOf("movie")
        if (media.optString("type") !in types) mismatch()
        if (target.series) {
            for ((field, expected) in listOf("season" to target.season, "episode" to target.episode)) {
                if (media.has(field) && media.optString(field).toIntOrNull() != expected) mismatch()
                if (data.has(field) && data.optString(field).toIntOrNull() != expected) mismatch()
            }
        }
    }

    private fun subtitles(links: List<Link>, provider: FlixQuestProvider): List<PlaybackSidecarSubtitle> {
        val seen = mutableSetOf<Pair<String, String>>()
        val result = mutableListOf<PlaybackSidecarSubtitle>()
        for (link in links) {
            val entries = link.json.optJSONArray("subtitles") ?: continue
            for (index in 0 until minOf(entries.length(), 256)) {
                if (result.size >= 256) return result
                val entry = entries.optJSONObject(index) ?: continue
                val raw = entry.optString("file").ifBlank { entry.optString("url") }
                val url = try { requirePublicHttps(raw) } catch (_: AlternateSourceException) { continue }
                val label = text(string(entry, "label").ifBlank { string(entry, "lang") }).ifBlank { "Subtitle" }
                if (!seen.add(url.toString() to label)) continue
                val extension = url.encodedPath.substringAfterLast('.', "").lowercase(Locale.ROOT).takeIf { it in setOf("vtt", "srt", "ass", "ssa") } ?: "vtt"
                val language = string(entry, "language").ifBlank { string(entry, "lang").ifBlank { string(entry, "srclang") } }
                    .takeIf { it.matches(Regex("[A-Za-z]{2,3}(?:[-_][A-Za-z0-9]{2,8})?")) }
                val id = "flixquest:${provider.id}:${digest("${url.host}${url.encodedPath}|$label")}"
                result += PlaybackSidecarSubtitle(id, label, language, url.toString(), "subtitle.$extension",
                    headers = if (entry.has("headers")) headers(entry.optJSONObject("headers")) else link.headers)
            }
        }
        return result
    }

    private suspend fun request(url: HttpUrl, headers: Map<String, String>, maxBytes: Int, phase: String, timeoutMillis: Long? = null): AlternateSourceHttpResponse {
        requirePublicHttps(url.toString())
        val response = try { read(AlternateSourceHttpRequest(url.toString(), headers, maxBytes, timeoutMillis = timeoutMillis), phase) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: AlternateSourceException) {
            // A transport implementation can include a signed URL in its exception text.
            // Preserve the failure classification, never its externally supplied message.
            throw AlternateSourceException(when (failure.kind) {
                AlternateSourceFailure.AUTHORIZATION -> "FlixQuest requires authorization or blocked this request."
                AlternateSourceFailure.CHALLENGE -> "FlixQuest requires browser verification."
                AlternateSourceFailure.RATE_LIMIT -> "FlixQuest is busy. Try again later."
                AlternateSourceFailure.PROTECTED_MEDIA -> "FlixQuest returned protected media."
                AlternateSourceFailure.IDENTITY -> "FlixQuest returned a different title or episode."
                AlternateSourceFailure.SOURCE -> "FlixQuest could not provide a playable source. Try again later."
            }, failure.kind, phase, failure.httpCode)
        }
        catch (_: Exception) { throw unavailable(phase) }
        requirePublicHttps(response.url)
        if (response.body.toByteArray(Charsets.UTF_8).size > maxBytes) throw unavailable(phase)
        when (response.code) {
            401, 403 -> throw AlternateSourceException("FlixQuest requires authorization or blocked this request.", AlternateSourceFailure.AUTHORIZATION, phase, response.code)
            429 -> throw AlternateSourceException("FlixQuest is busy. Try again later.", AlternateSourceFailure.RATE_LIMIT, phase, response.code)
        }
        if (response.code !in 200..299) throw unavailable(phase, response.code)
        val lower = response.body.take(16_384).lowercase(Locale.ROOT)
        if (listOf("<title>just a moment", "cf-chl-", "/cdn-cgi/challenge-platform", "verify you are human", "captcha-container").any(lower::contains))
            throw AlternateSourceException("FlixQuest requires browser verification.", AlternateSourceFailure.CHALLENGE, phase, response.code)
        return response
    }

    private fun json(body: String): JSONObject = try { JSONObject(body) } catch (_: Exception) { throw unavailable("FlixQuest source") }
    private fun headers(source: JSONObject?): Map<String, String> = buildMap {
        source?.keys()?.asSequence()?.take(24)?.forEach { key ->
            val name = HEADER_NAMES[key.lowercase(Locale.ROOT)] ?: return@forEach
            val value = source.opt(key) as? String ?: return@forEach
            if (value.length !in 1..4096 || value.any { it.code < 32 || it.code == 127 }) return@forEach
            if (name in setOf("Origin", "Referer")) try { requirePublicHttps(value) } catch (_: AlternateSourceException) { return@forEach }
            put(name, value)
        }
    }
    private fun text(raw: String): String = raw.filter { it.code >= 32 && it.code != 127 }.trim().take(80)
    private fun string(value: JSONObject, key: String): String = value.opt(key) as? String ?: ""
    private fun qualityHeight(quality: String): Int? = Regex("^(\\d{3,4})p$", RegexOption.IGNORE_CASE).matchEntire(quality.trim())?.groupValues?.get(1)?.toIntOrNull()
    private fun digest(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(10).joinToString("") { "%02x".format(it) }
    private fun unavailable(phase: String, code: Int? = null) = AlternateSourceException("FlixQuest could not provide a playable source. Try again later.", stage = phase, httpCode = code)

    companion object {
        const val DEFAULT_BASE_URL = "https://scraper.flix.quest"
        private const val MAX_PROVIDERS = 64
        private const val MAX_PROBES = 2
        private const val API_BYTES = 2 * 1024 * 1024
        private const val MANIFEST_BYTES = 2 * 1024 * 1024
        private val PREFERRED = listOf("movy", "cinejoy", "aethoflix")
        private val PROVIDER_ID = Regex("[A-Za-z0-9_-]{1,64}")
        private val API_HEADERS = mapOf("User-Agent" to "FlixQuest/android", "Accept" to "application/json")
        private val HEADER_NAMES = listOf("User-Agent", "Accept", "Accept-Language", "Origin", "Referer", "Authorization", "Cookie", "X-Requested-With")
            .associateBy { it.lowercase(Locale.ROOT) }
    }
}
