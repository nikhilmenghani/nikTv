package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.model.PlaybackSidecarSubtitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Separate transport metadata: direct video URLs are never interpreted as .torrent downloads. */
internal data class StremioPlayback(val id: String, val fileIndex: Int? = null, val url: String? = null,
    val headers: Map<String, String> = emptyMap(), val subtitles: List<PlaybackSidecarSubtitle> = emptyList(),
    val fileName: String? = null, val releaseOrigin: String? = null) {
    override fun toString() = "StremioPlayback($id, fileIndex=$fileIndex, http=${url != null})"
}

internal class StremioAddonClient(private val http: OkHttpClient) {
    private val manifests = ConcurrentHashMap<String, Pair<Long, JsonObject>>()
    private suspend fun manifest(addon: StremioAddon): JsonObject {
        val value = manifests[addon.manifestUrl]?.takeIf { System.currentTimeMillis() - it.first < 900_000 }?.second
            ?: json(addon.manifestUrl).also { manifests[addon.manifestUrl] = System.currentTimeMillis() to it }
        if (((value["behaviorHints"] as? JsonObject)?.get("configurationRequired") as? JsonPrimitive)?.booleanOrNull == true)
            throw IOException("Configure this add-on and save its installation URL in Torrent sources settings.")
        return value
    }

    /** Setup checks only the manifest; it never searches for or starts media. */
    suspend fun validate(addon: StremioAddon) = withContext(Dispatchers.Default) {
        val value = manifest(addon)
        if (!supportsStreams(value, "movie", "tt0000000") && !supportsStreams(value, "series", "tt0000000"))
            throw IOException("This add-on does not provide IMDb movie or episode streams.")
    }

    suspend fun streams(addon: StremioAddon, imdb: String, card: DiscoveryCard, episode: TmdbEpisode?): List<TorrentSource> = withContext(Dispatchers.Default) {
        val manifest = manifest(addon)
        val type = if (card.series) "series" else "movie"
        if (!supportsStreams(manifest, type, imdb)) return@withContext emptyList()
        val video = if (card.series) "$imdb:${requireNotNull(episode).seasonNumber}:${episode.episodeNumber}" else imdb
        val address = addon.manifestUrl.toHttpUrl().newBuilder().removePathSegment(addon.manifestUrl.toHttpUrl().pathSegments.lastIndex)
            .addPathSegment("stream").addPathSegment(type).addPathSegment("$video.json").build().toString()
        val body = json(address)
        val rows = body["streams"] as? JsonArray ?: throw IOException("Add-on returned an invalid stream response.")
        val parsed = rows.take(200).mapNotNull { (it as? JsonObject)?.let { row -> parseStremioStream(row, addon, card) } }
        if (rows.isNotEmpty() && parsed.isEmpty()) throw IOException("This add-on returned no supported torrent or HTTP video links.")
        parsed
    }

    private fun supportsStreams(manifest: JsonObject, type: String, id: String): Boolean {
        val resources = manifest["resources"] as? JsonArray ?: throw IOException("Invalid add-on manifest.")
        return supports(manifest, type, id) && resources.any { resource ->
            if (resource is JsonPrimitive) resource.contentOrNull == "stream"
            else (resource as? JsonObject)?.let { it.text("name") == "stream" && supports(it, type, id) } == true
        }
    }

    private fun supports(value: JsonObject, type: String, id: String): Boolean =
        ((value["types"] as? JsonArray)?.any { (it as? JsonPrimitive)?.contentOrNull == type } != false) &&
            ((value["idPrefixes"] as? JsonArray)?.any { (it as? JsonPrimitive)?.contentOrNull?.let(id::startsWith) == true } != false)

    private suspend fun json(address: String): JsonObject {
        val body = suspendCancellableCoroutine<String> { continuation ->
            val call = http.newCall(Request.Builder().url(address).header("Accept", "application/json").header("User-Agent", "NikTV/1.0").build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(IOException("Add-on request failed or timed out."))
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val text = response.use {
                            if (!it.isSuccessful) throw IOException(when (it.code) {
                                401, 403 -> "Add-on access denied. Check its configuration or account."
                                429 -> "Add-on is rate limiting requests. Try again later."
                                else -> "Add-on returned HTTP ${it.code}."
                            })
                            val bytes = it.body.byteStream().use { input ->
                                val output = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val n = input.read(buffer); if (n < 0) break
                                    if (output.size() + n > 4 * 1024 * 1024) throw IOException("Add-on response too large.")
                                    output.write(buffer, 0, n)
                                }
                                output.toByteArray()
                            }
                            String(bytes, Charsets.UTF_8)
                        }
                        if (continuation.isActive) continuation.resume(text)
                    } catch (_: Exception) {
                        // Never surface a configured URL or token from parser/transport exceptions.
                        if (continuation.isActive) continuation.resumeWithException(IOException("Add-on did not return a usable response. Check its configuration."))
                    }
                }
            })
        }
        return try { torrentSourceJson.parseToJsonElement(body).jsonObject }
        catch (_: Exception) { throw IOException("Add-on returned invalid JSON.") }
    }
}

// Torrentio often supplies these only in a human-readable line below the filename.
private val listedSize = Regex("""(?i)(?<![\d,])(\d{1,6}(?:[.,]\d{1,3})?)\s*([KMGT])i?B\b""")
private val listedSeeds = Regex("""(?i)(?:👤\uFE0F?|(?:seeds?|seeders?)\s*[:=])\s*(\d{1,8})\b""")
private fun listedBytes(text: String): Long? {
    val marker = text.lastIndexOf("💾")
    val size = if (marker >= 0) listedSize.find(text, marker) else listedSize.findAll(text).lastOrNull()
    size ?: return null
    val quantity = size.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    val exponent = "KMGT".indexOf(size.groupValues[2].uppercase()) + 1
    return (quantity * (1L shl (10 * exponent))).toLong().takeIf { it > 0 }
}

internal fun parseStremioStream(row: JsonObject, addon: StremioAddon, card: DiscoveryCard): TorrentSource? {
    val url = row.text("url")?.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }?.toString()
    // A debrid/direct URL takes precedence; never start P2P when the add-on supplied HTTP playback.
    val hash = if (url == null) validatedTorrentHash(row.text("infoHash")) else null
    // Other transports (external websites, YouTube, archives and Usenet) need their own players.
    if (hash == null && url == null) return null
    val index = if (hash != null && row.containsKey("fileIdx")) row.int("fileIdx")?.takeIf { it >= 0 } ?: return null else null
    val hint = row["behaviorHints"] as? JsonObject
    val headers = ((hint?.get("proxyHeaders") as? JsonObject)?.get("request") as? JsonObject)?.mapNotNull { (key, value) ->
        (value as? JsonPrimitive)?.contentOrNull?.takeIf { '\r' !in it && '\n' !in it && it.length <= 8192 }
            ?.takeIf { key.matches(Regex("[A-Za-z0-9-]+")) && key.lowercase() !in setOf("host", "connection", "content-length") }?.let { key to it }
    }?.toMap().orEmpty()
    val subtitles = (row["subtitles"] as? JsonArray).orEmpty().take(40).mapNotNull { entry ->
        val sub = entry as? JsonObject ?: return@mapNotNull null
        val link = sub.text("url")?.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() } ?: return@mapNotNull null
        val language = sub.text("lang") ?: "und"
        PlaybackSidecarSubtitle("stremio:${sub.text("id") ?: link.hashCode()}", language, language, link.toString(),
            fileName = link.pathSegments.lastOrNull().orEmpty().ifBlank { "subtitle.srt" })
    }
    val description = listOfNotNull(row.text("name"), row.text("description") ?: row.text("title")).joinToString(" · ")
        .replace('\n', ' ').take(400).ifBlank { card.title }
    val magnet = hash?.let { torrentMagnet(it, card.title) + (row["sources"] as? JsonArray).orEmpty().mapNotNull {
        (it as? JsonPrimitive)?.contentOrNull?.removePrefix("tracker:")?.takeIf { tracker ->
            tracker.startsWith("udp://") || tracker.startsWith("https://") || tracker.startsWith("http://")
        }
    }.distinct().take(30).joinToString("") { "&tr=" + URLEncoder.encode(it, "UTF-8") } }.orEmpty()
    val fileName = hint?.text("filename")?.takeIf { torrentMediaFile(it) }
    val fileIdentity = "$hash|$index|$url|$headers" + fileName?.takeIf { hash != null && index == null }?.let { "|$it" }.orEmpty()
    val identity = addon.id + ":" + MessageDigest.getInstance("SHA-256").digest(fileIdentity.toByteArray())
        .joinToString("") { "%02x".format(it) }
    val details = listOfNotNull(row.text("description"), row.text("title"), row.text("name")).joinToString("\n")
    val size = hint?.long("videoSize")?.takeIf { it > 0 } ?: row.long("size")?.takeIf { it > 0 }
        ?: listedBytes(details) ?: fileName?.let(::listedBytes) ?: 0L
    val seeds = row.int("seeders")?.takeIf { it >= 0 }
        ?: listedSeeds.find(details)?.groupValues?.get(1)?.toIntOrNull() ?: -1
    val origin = if (addon.id == "torrentio") details.substringAfter("⚙", "").substringBefore('\n')
        .trim(' ', '\uFE0F').take(64).ifBlank { null } else null
    val label = if (addon.id == "torrentio") {
        val name = row.text("name")?.replace('\n', ' ')
        val release = (row.text("description") ?: row.text("title"))?.lineSequence()
            ?.joinToString(" ")?.substringBefore("👤")?.substringBefore("💾")?.substringBefore("⚙")?.trim()?.ifBlank { null }
        listOfNotNull(name, release ?: fileName ?: card.title).joinToString(" · ").take(400)
    } else description
    return TorrentSource(hash.orEmpty(), label, magnet, null,
        size, seeds, torrentQuality(description), addon.label,
        kind = TorrentContentKind.VIDEO, addon = StremioPlayback(identity, index, if (hash == null) url else null, headers, subtitles, fileName, origin))
}

/** The add-on identifies a file in a pack. Never silently substitute another episode. */
internal fun selectStremioTorrentFile(files: List<TorrentVideoFile>, playback: StremioPlayback,
    episode: TmdbEpisode? = null): TorrentVideoFile? {
    if (playback.fileIndex != null) return files.singleOrNull { it.index == playback.fileIndex && it.media }
    playback.fileName?.let { name ->
        fun String.path() = replace('\\', '/')
        val hint = name.path()
        return files.singleOrNull { it.media && it.name.path() == hint }
            ?: files.singleOrNull { it.media && it.name.path().endsWith("/$hint") }
    }
    if (episode != null) return selectTorrentEpisodeFile(files.filter { it.media }, episode)
    return files.filter { it.media }.maxByOrNull { it.sizeBytes }
}
