package com.nikhil.niktv.sports

import com.nikhil.niktv.BuildConfig
import java.time.Instant
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl

/** FliXtended's Live TV protocols, adapted to NikTV's existing live browser/player. */
internal class FlixQuestLiveRepository(
    override val transport: SportsTransport = SportsHttpTransport(),
    private val playlist: suspend () -> String,
    private val baseUrl: String = BuildConfig.FLIXQUEST_API_URL,
    private val kaveriHost: String = "https://hsueuekaiwhhe.shop/",
    private val now: () -> Long = System::currentTimeMillis,
) : SportsCatalogueRepository {
    override val servers = MutableStateFlow(SportsServersState())
    private val json = Json { ignoreUnknownKeys = true }
    private data class Catalog(val at: Long, val rows: List<SportsChannel>)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Catalog>()
    private val identities = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()
    private val bundled = java.util.concurrent.ConcurrentHashMap<String, SportsStream>()
    private val apiHeaders = mapOf("User-Agent" to "FlixQuest/android", "Accept" to "application/json")
    private val sources = listOf(SportsCategory("awash", "Awash"), SportsCategory("abay", "Abay"),
        SportsCategory("ganga", "Ganga"), SportsCategory("kaveri", "Kaveri"))

    private fun api(path: String) = (baseUrl.trimEnd('/') + "/").toHttpUrl().let {
        val root = if (it.encodedPath.trimEnd('/').endsWith("/api/v2")) it else it.resolve("api/v2/")!!
        root.resolve(path)!!.toString()
    }
    private suspend fun document(url: String, kaveri: Boolean = false): JsonElement {
        val response = transport.get(url, apiHeaders).body
        val value = try { json.parseToJsonElement(if (kaveri) decodeFlixQuestKaveri(response) else response) }
            catch (_: Exception) { throw SportsException("Live TV returned an unreadable response. Try refreshing.") }
        if ((value as? JsonObject)?.get("success") == JsonPrimitive(false))
            throw SportsException("This Live TV source is temporarily unavailable.")
        return value
    }
    override suspend fun categories(refresh: Boolean) = sources
    override suspend fun channels(category: SportsCategory, refresh: Boolean): List<SportsChannel> {
        if (category.id !in sources.map { it.id }) return coroutineScope {
            val results = sources.map { source -> async {
                try { channels(source, refresh) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { emptyList() }
            } }.map { it.await() }.flatten()
            if (results.isEmpty()) throw SportsException("Live TV is unavailable. Choose a source in Categories and retry.")
            results
        }
        cache[category.id]?.takeIf { !refresh && now() - it.at in 0 until 300_000 }?.let { return it.rows }
        val rows = when (category.id) {
            "ganga" -> flixQuestGangaChannels(playlist()).map { (channel, stream) ->
                bundled[channel.slug] = stream; channel
            }
            "kaveri" -> {
                val config = document(kaveriHost + "app.txt", true).let {
                    (it as? JsonObject) ?: (it as? JsonArray)?.firstOrNull() as? JsonObject
                } ?: throw SportsException("Kaveri is temporarily unavailable.")
                val slug = config.text("sports_slug")
                val rows = document(kaveriUrl(slug), true) as? JsonArray ?: JsonArray(emptyList())
                rows.mapNotNull { row ->
                    val inner = (row as? JsonObject)?.text("channel").orEmpty()
                    val item = runCatching { json.parseToJsonElement(inner) as? JsonObject }.getOrNull() ?: return@mapNotNull null
                    if (item["visible"] == JsonPrimitive(false)) return@mapNotNull null
                    channel("kaveri", item.text("links"), item.text("name"), item.text("logo"))
                }
            }
            else -> {
                val backend = if (category.id == "awash") "dlhd" else "ntv"
                val root = document(api("$backend/channels" + if (refresh) "?refresh=true" else "")) as? JsonObject
                (root?.get("channels") as? JsonArray).orEmpty().mapNotNull { row ->
                    val item = row as? JsonObject ?: return@mapNotNull null
                    if (category.id == "abay" && item.text("server") == "phoenix") return@mapNotNull null
                    channel(category.id, item.text("id"), item.text("name"), item.text("logo"))
                }
            }
        }.distinctBy { it.slug }
        if (rows.isEmpty()) throw SportsException("${category.title} has no channels available. Refresh to retry.")
        cache[category.id] = Catalog(now(), rows)
        return rows
    }
    private fun channel(source: String, id: String, name: String, logo: String): SportsChannel? {
        if (id.isBlank() || name.isBlank() || id.length > 1500) return null
        val key = "fql-$source-" + Base64.getUrlEncoder().withoutPadding().encodeToString(id.toByteArray())
        identities[key] = source to id
        return SportsChannel(key, name, key, sources.firstOrNull { it.id == source }?.title ?: source,
            image = logo.takeIf(::sportsNetworkUrl).orEmpty())
    }
    private fun identity(slug: String): Pair<String, String> {
        identities[slug]?.let { return it }
        val source = sources.firstOrNull { slug.startsWith("fql-${it.id}-") }?.id
            ?: throw SportsException("This channel address is invalid.")
        val decoded = runCatching { String(Base64.getUrlDecoder().decode(slug.removePrefix("fql-$source-")), Charsets.UTF_8) }
            .getOrNull() ?: throw SportsException("This channel address is invalid.")
        // Event routes carry their own occurrence identity and retain the upstream channel
        // inside the route, so a saved event resolves even before its guide is loaded.
        val id = if (decoded.startsWith('{')) runCatching { json.parseToJsonElement(decoded).jsonObject.text("channel") }.getOrNull() else decoded
        if (id.isNullOrBlank() || id.length > 1500) throw SportsException("This channel address is invalid.")
        return source to id
    }
    private fun eventKey(channel: SportsChannel, vararg occurrence: String): String {
        val (source, id) = identity(channel.slug)
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(occurrence.joinToString("\u0000").toByteArray()).take(16).joinToString("") { "%02x".format(it) }
        val route = buildJsonObject { put("channel", JsonPrimitive(id)); put("event", JsonPrimitive(digest)) }
        return "fql-$source-" + Base64.getUrlEncoder().withoutPadding().encodeToString(route.toString().toByteArray())
    }
    private fun kaveriUrl(path: String): String {
        val root = kaveriHost.toHttpUrl()
        val url = root.resolve(path) ?: throw SportsException("Kaveri returned an invalid channel.")
        if (path.isBlank() || url.host != root.host || url.scheme != root.scheme || !url.encodedPath.startsWith(root.encodedPath))
            throw SportsException("Kaveri returned an invalid channel.")
        return url.toString()
    }
    override suspend fun detail(slug: String, refresh: Boolean): SportsChannelDetail {
        if (slug.startsWith("fql-ganga-")) {
            if (bundled[slug] == null) channels(SportsCategory("ganga", "Ganga"), false)
            return SportsChannelDetail(listOf(bundled[slug] ?: throw SportsException("This channel is no longer listed.")))
        }
        val (source, id) = identity(slug)
        val streams = when (source) {
            "kaveri" -> (document(kaveriUrl(id), true) as? JsonArray).orEmpty().mapNotNull { row ->
                val item = row as? JsonObject ?: return@mapNotNull null
                val link = item.text("link").takeIf { sportsNetworkUrl(it.substringBefore('|')) } ?: return@mapNotNull null
                val key = item.text("api").takeIf { item.text("scheme") == "0" }.orEmpty()
                splitSportsHeaders(SportsStream(link, item.text("name").ifBlank { "Kaveri" },
                    drmType = if (key.isNotBlank()) "clearkey" else "", drmLicense = key))
            }
            "awash" -> {
                // Resolve on this device: a scraper-signed playlist belongs to the scraper's IP.
                val query = "https://dlhd.st/watch.php".toHttpUrl().newBuilder().addQueryParameter("id", id).build()
                val embeds = try {
                    val root = document(api("dlhd/channels/" + id.toHttpUrlPathSegment() + "/embeds")) as? JsonObject
                    (root?.get("embeds") as? JsonArray).orEmpty().mapNotNull { row ->
                        val item = row as? JsonObject ?: return@mapNotNull null
                        val url = item.text("embedUrl").takeIf(::sportsNetworkUrl) ?: return@mapNotNull null
                        SportsStream(url, "Awash player", type = 4, contentId = "flixquest-dlhd",
                            headers = mapOf("Referer" to item.text("referer").ifBlank { query.toString() }))
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                  catch (_: Exception) { emptyList() }
                (embeds + SportsStream(query.toString(), "Awash watch player", type = 4, contentId = "flixquest-dlhd",
                    headers = mapOf("Referer" to "https://dlhd.st/"))).distinctBy { it.link }
            }
            "abay" -> {
                val path = "ntv/channels/" + id.toHttpUrlPathSegment() + "/stream"
                flixQuestLiveStreams(document(api(path)) as? JsonObject ?: JsonObject(emptyMap()), "Abay")
            }
            else -> emptyList()
        }
        if (streams.isEmpty()) throw SportsException("This channel returned no playable streams. Try another source.")
        return SportsChannelDetail(streams)
    }
    override suspend fun events(refresh: Boolean): List<SportsEvent> = coroutineScope {
        listOf(async { optionalGuide { awashEvents(refresh) } }, async { optionalGuide { kaveriEvents() } })
            .flatMap { it.await() }.distinctBy { it.slug }.sortedBy { it.start }
    }
    private suspend fun optionalGuide(load: suspend () -> List<SportsEvent>): List<SportsEvent> = try { load() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { emptyList() }

    private suspend fun kaveriEvents(): List<SportsEvent> {
        val rows = document(kaveriUrl("events.txt"), true) as? JsonArray ?: return emptyList()
        val format = java.time.format.DateTimeFormatter.ofPattern("d/M/uuuu H:m:s")
        fun instant(date: String, time: String): Instant? = runCatching {
            java.time.LocalDateTime.parse("$date $time", format).toInstant(java.time.ZoneOffset.UTC)
        }.getOrNull()
        val today = Instant.ofEpochMilli(now()).atOffset(java.time.ZoneOffset.UTC).toLocalDate()
        return rows.mapNotNull { row ->
            val inner = (row as? JsonObject)?.text("event").orEmpty()
            val item = runCatching { json.parseToJsonElement(inner) as? JsonObject }.getOrNull() ?: return@mapNotNull null
            if (item["visible"] == JsonPrimitive(false)) return@mapNotNull null
            val start = instant(item.text("date"), item.text("time")) ?: return@mapNotNull null
            val day = start.atOffset(java.time.ZoneOffset.UTC).toLocalDate()
            if (day < today || day > today.plusDays(2)) return@mapNotNull null
            val title = if (item.text("teamAName").isNotBlank() && item.text("teamBName").isNotBlank())
                "${item.text("teamAName")} vs ${item.text("teamBName")}" else item.text("eventName")
            val ch = channel("kaveri", item.text("links"), title, item.text("eventLogo")) ?: return@mapNotNull null
            val key = eventKey(ch, item.text("id"), item.text("date"), item.text("time"), title, item.text("category"), item.text("eventName"))
            SportsEvent(key, title, key, item.text("category").ifBlank { "Sports" }, item.text("eventName"),
                ch.image, item.text("teamAName"), item.text("teamBName"), start,
                instant(item.text("end_date"), item.text("end_time")) ?: start.plusSeconds(10800), listOf("Kaveri"))
        }
    }
    private suspend fun awashEvents(refresh: Boolean): List<SportsEvent> {
        // The guide is optional: a schedule failure never prevents channel browsing.
        val root = document(api("dlhd/epg" + if (refresh) "?refresh=true" else "")) as? JsonObject ?: return emptyList()
        return (root["days"] as? JsonArray).orEmpty().flatMap { day ->
            ((day as? JsonObject)?.get("categories") as? JsonArray).orEmpty().flatMap { group ->
                val category = group as? JsonObject ?: return@flatMap emptyList()
                (category["events"] as? JsonArray).orEmpty().mapNotNull { row ->
                    val item = row as? JsonObject ?: return@mapNotNull null
                    val listed = (item["channels"] as? JsonArray).orEmpty().mapNotNull { c ->
                        val ch = c as? JsonObject ?: return@mapNotNull null
                        channel("awash", ch.text("id"), ch.text("name").ifBlank { item.text("title") }, "")
                    }
                    val ch = listed.firstOrNull() ?: return@mapNotNull null
                    val start = runCatching { Instant.parse(item.text("startsAt")) }.getOrNull()
                    val key = eventKey(ch, (day as? JsonObject)?.text("date").orEmpty(), category.text("name"),
                        item.text("id"), item.text("title"), item.text("startsAt"), item.text("time"))
                    SportsEvent(key, item.text("title"), key, category.text("name"), "Awash", "", "", "",
                        start, start?.plusSeconds(10800), listOf("Awash"))
                }
            }
        }
    }
    override suspend fun eventFilters(refresh: Boolean) = emptyList<SportsEventFilter>()
    override suspend fun checkServers() { /* Each feed reports its own load error, independently. */ }
    override suspend fun selectServer(base: String?) { }
}

private fun String.toHttpUrlPathSegment(): String = "https://example.test/".toHttpUrl().newBuilder().addPathSegment(this).build().encodedPath.removePrefix("/")

internal fun flixQuestLiveStreams(root: JsonObject, label: String): List<SportsStream> {
    val rows = (root["streams"] as? JsonArray)?.takeIf { it.isNotEmpty() }
        ?: JsonArray(listOfNotNull(root["stream"]).ifEmpty { listOf(root) })
    return rows.mapNotNull { row ->
        val item = row as? JsonObject ?: return@mapNotNull null
        val url = item.text("url").takeIf(::sportsNetworkUrl) ?: return@mapNotNull null
        val headers = (item["headers"] as? JsonObject).orEmpty().mapNotNull { (key, value) ->
            val text = (value as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            if (key.lowercase() in setOf("user-agent", "referer", "origin", "cookie", "authorization") &&
                '\r' !in text && '\n' !in text) key to text else null
        }.toMap()
        val key = item.text("clearKey")
        SportsStream(url, item.text("title").ifBlank { label }, headers = headers,
            drmType = if (key.isNotBlank()) "clearkey" else "", drmLicense = key,
            playbackFormat = when (item.text("mediaType")) { "ts" -> "ts"; "dash" -> "dash"; else -> if (item["isM3U8"] == JsonPrimitive(false)) "dash" else "hls" })
    }.distinctBy { it.link }
}

internal fun flixQuestGangaChannels(body: String): List<Pair<SportsChannel, SportsStream>> {
    val result = linkedMapOf<String, Pair<SportsChannel, SportsStream>>()
    var info: String? = null
    for (line in body.lineSequence().map { it.trim() }) {
        if (line.startsWith("#EXTINF:")) { info = line; continue }
        if (line.isBlank() || line.startsWith('#')) continue
        val entry = info ?: continue
        info = null
        if (!sportsNetworkUrl(line)) continue
        val fields = Regex("""([\w-]+)\s*=\s*"([^"]*)"""").findAll(entry).associate { it.groupValues[1] to it.groupValues[2] }
        val id = fields["tvg-id"]?.takeIf { it.isNotBlank() } ?: continue
        val name = entry.substringAfterLast(',').trim().takeIf { it.isNotBlank() } ?: continue
        val slug = "fql-ganga-" + Base64.getUrlEncoder().withoutPadding().encodeToString(id.toByteArray())
        val headers = fields["http-user-agent"]?.let { mapOf("User-Agent" to it) }.orEmpty()
        result.putIfAbsent(slug, SportsChannel(slug, name, slug, "Ganga", image = fields["tvg-logo"].orEmpty(),
            group = fields["group-title"].orEmpty()) to SportsStream(line, "Ganga", headers = headers,
            playbackFormat = if (line.contains(".m3u8", true)) "hls" else "ts"))
    }
    return result.values.toList()
}

/** File envelope published by Kaveri's client; media DRM remains with the existing player. */
internal fun decodeFlixQuestKaveri(body: String): String {
    val text = body.trim()
    if (text.startsWith('{') || text.startsWith('[')) return text
    val from = "fFgGjJkKaApPbBmMoOzZeEnNcCdDrRqQtTvVuUxXhHiIwWyYlLsS"
    val to = "aAbBcCdDeEfFgGhHiIjJkKlLmMnNoOpPqQrRsStTuUvVwWxXyYzZ"
    val bytes = Base64.getDecoder().decode(text.map { ch -> from.indexOf(ch).let { if (it < 0) ch else to[it] } }.joinToString(""))
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(byteArrayOf(77,56,109,107,75,108,78,76,55,53,75,52,110,108,49,53), "AES"),
        IvParameterSpec(byteArrayOf(107,78,55,109,53,75,108,49,112,78,53,110,107,52,120,75)))
    return String(cipher.doFinal(bytes), Charsets.UTF_8)
}
