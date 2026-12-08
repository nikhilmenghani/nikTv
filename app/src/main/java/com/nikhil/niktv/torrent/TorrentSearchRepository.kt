package com.nikhil.niktv.torrent

import com.nikhil.niktv.data.TmdbClient
import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.discovery.DiscoveryCard
import com.nikhil.niktv.discovery.discovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Metadata comes from TMDB; source discovery is independent of IPTV sessions and user-sync state. */
internal class TorrentSearchRepository(
    private val tmdb: TmdbClient = TmdbClient(),
    private val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build(),
    private val requestSpacingOverrideMillis: Long? = null,
    adapters: List<TorrentSearchSource> = defaultTorrentSearchSources,
    private val addonConfigurations: () -> List<StremioAddon> = {
        if (adapters === defaultTorrentSearchSources) StremioAddonPreferences.current else emptyList()
    }
) {
    private val sources = adapters.associateBy { it.provider }.also { require(it.size == adapters.size) { "Duplicate torrent provider" } }
    private val detailHttp = http.newBuilder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private val detailMutex = Mutex()
    private val resolvedDetails = LinkedHashMap<String, TorrentResolvedLink>()
    private val addons = StremioAddonClient(http)
    private val imdbIds = mutableMapOf<String, String>()
    private val imdbMutex = Mutex()

    private suspend fun imdbId(card: DiscoveryCard): String = imdbMutex.withLock {
        imdbIds[card.key]?.let { return@withLock it }
        val id = tmdb.discoveryJson("/${if (card.series) "tv" else "movie"}/${card.id}/external_ids")
            .text("imdb_id")?.takeIf { it.matches(Regex("tt[0-9]{5,12}")) }
            ?: throw IOException("This title has no IMDb ID for Stremio add-ons.")
        imdbIds[card.key] = id
        id
    }

    suspend fun titles(query: String, series: Boolean): List<DiscoveryCard> {
        check(tmdb.configured) { "TMDB is not configured. Connect your account and try again." }
        val term = query.trim().take(120)
        if (term.isEmpty()) {
            val titles = if (series) tmdb.trendingSeries(20).map { it.discovery() }
                else tmdb.trendingMovies(20).map { it.discovery() }
            val today = torrentCurrentDate()
            return titles.filter { it.torrentPublished(today) }
        }
        return withContext(Dispatchers.Default) {
            val root = tmdb.discoveryJson(if (series) "/search/tv" else "/search/movie",
                mapOf("query" to term, "include_adult" to "false"))
            root["results"]?.jsonArray.orEmpty().mapNotNull { entry ->
                val row = entry as? JsonObject ?: return@mapNotNull null
                val id = row.int("id") ?: return@mapNotNull null
                if (row["adult"]?.jsonPrimitive?.booleanOrNull == true) return@mapNotNull null
                val title = row.text(if (series) "name" else "title") ?: return@mapNotNull null
                DiscoveryCard(id, series, title, row.text("overview"), artwork(row.text("poster_path")),
                    artwork(row.text("backdrop_path"), "w1280"), row.text(if (series) "first_air_date" else "release_date"),
                    row["vote_average"]?.jsonPrimitive?.doubleOrNull, originalLanguage = row.text("original_language"))
            }.filter { it.torrentPublished() }
        }
    }

    suspend fun seasons(card: DiscoveryCard): List<Int> = tmdb.episodeSeasons(card.id).filter { it > 0 }.sorted()
    suspend fun episodes(card: DiscoveryCard, season: Int): List<TmdbEpisode> {
        val today = torrentCurrentDate()
        return tmdb.seasonEpisodes(card.id, season).filter {
            it.airDate.isNullOrBlank() || torrentPublicationDateAvailable(it.airDate, today)
        }
    }

    suspend fun episodeMetadata(card: DiscoveryCard, episode: TmdbEpisode): TmdbEpisode? =
        tmdb.episodeMetadata(card.id, episode.seasonNumber, episode.episodeNumber)

    suspend fun searchSources(card: DiscoveryCard, episode: TmdbEpisode? = null,
        onUpdate: (TorrentSearchSnapshot) -> Unit = {}): TorrentSearchSnapshot = coroutineScope {
        require(!card.series || episode != null) { "Choose an episode before searching for streams." }
        require(!card.adult) { "This title is not available in this portal." }
        val providers = sources.values.filter { !card.series || it.supportsSeries }.map { it.provider }
        val configuredAddons = addonConfigurations().filter { it.enabled }
        val labels = providers.map { it.label }.toSet() + configuredAddons.map { it.label }
        var snapshot = TorrentSearchSnapshot(pending = labels, searchedProviders = labels)
        val updates = Mutex()
        onUpdate(snapshot)
        val queries = if (card.series) listOf(
            card.title + " S%02dE%02d".format(episode!!.seasonNumber, episode.episodeNumber),
            card.title + " S%02d".format(episode.seasonNumber)
        ) else listOf(card.title + card.date?.take(4)?.let { " $it" }.orEmpty())
        val jobs = providers.map { provider -> launch {
            var failure: String? = null
            val results = try {
                // Episode-specific and season-pack searches run together. A
                // popular season cannot push the selected episode off page one.
                val fetched = coroutineScope { queries.map { query -> async {
                    try { Result.success(fetch(provider, query, card)) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { Result.failure<String>(error) }
                } }.awaitAll() }
                if (fetched.all { it.isFailure }) throw requireNotNull(fetched.first().exceptionOrNull())
                if (fetched.any { it.isFailure }) failure = "Some queries did not complete"
                withContext(Dispatchers.Default) {
                    val listings = fetched.mapNotNull { it.getOrNull() }.flatMap { body -> sources.getValue(provider).parse(body, card) }
                    listings.mapNotNull { sourceFromListing(it, card, episode, provider.label, sources.getValue(provider).detailResolver) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                failure = when (error) {
                    is TorrentSourceAccessRequired -> error.message
                    is TorrentSourceUnavailable -> error.message
                    is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "Timed out"
                    is IOException -> "Could not reach this source"
                    else -> "Source returned an unsupported response"
                }
                emptyList()
            }
            updates.withLock {
                snapshot = snapshot.copy(results = mergeTorrentSources(snapshot.results + results),
                    pending = snapshot.pending - provider.label,
                    errors = if (failure == null) snapshot.errors else snapshot.errors + (provider.label to failure!!))
                onUpdate(snapshot)
            }
        } }
        val addonJobs = configuredAddons.map { addon -> launch {
            var failure: String? = null
            val results = try { addons.streams(addon, imdbId(card), card, episode) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failure = "Could not load add-on streams. Check the manifest URL, account and network in Torrent sources settings."; emptyList() }
            updates.withLock {
                snapshot = snapshot.copy(results = mergeTorrentSources(snapshot.results + results), pending = snapshot.pending - addon.label,
                    errors = if (failure == null) snapshot.errors else snapshot.errors + (addon.label to failure!!))
                onUpdate(snapshot)
            }
        } }
        (jobs + addonJobs).forEach { it.join() }
        snapshot
    }

    suspend fun searchDirect(query: String, scope: TorrentSearchScope,
        onUpdate: (TorrentSearchSnapshot) -> Unit = {}): TorrentSearchSnapshot = coroutineScope {
        val term = query.trim().take(200)
        require(term.isNotEmpty()) { "Enter a torrent search." }
        val providers = sources.values.filter { scope in it.directSearchScopes }.map { it.provider }
        var snapshot = TorrentSearchSnapshot(pending = providers.map { it.label }.toSet(), searchedProviders = providers.map { it.label }.toSet())
        val updates = Mutex()
        onUpdate(snapshot)
        providers.map { provider -> launch {
            var failure: String? = null
            val results = try {
                val body = fetch(provider, term, scope = scope)
                withContext(Dispatchers.Default) {
                    val rows = sources.getValue(provider).parse(body)
                    rows.mapNotNull { rawTorrentSource(it, provider.label, sources.getValue(provider).detailResolver) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                failure = when (error) {
                    is TorrentSourceUnavailable -> error.message
                    is java.io.InterruptedIOException -> "Timed out"
                    else -> "Could not reach this source"
                }
                emptyList()
            }
            updates.withLock {
                snapshot = snapshot.copy(results = mergeTorrentSources(snapshot.results + results, requireSeeders = false),
                    pending = snapshot.pending - provider.label,
                    errors = if (failure == null) snapshot.errors else snapshot.errors + (provider.label to failure!!))
                onUpdate(snapshot)
            }
        } }.forEach { it.join() }
        snapshot
    }

    private suspend fun fetch(provider: TorrentSearchProvider, query: String, card: DiscoveryCard? = null,
        scope: TorrentSearchScope = TorrentSearchScope.ALL): String {
        val source = sources.getValue(provider)
        val request = source.request(query, card, scope)
        paceRequest(source)
        return fetchRequest(request, source)
    }

    fun detailProvider(value: String): String? = detailHandler(value)?.first?.provider?.label

    private fun detailHandler(value: String): Pair<TorrentSearchSource, Request>? = sources.values.firstNotNullOfOrNull { source ->
        source.detailResolver?.request(value)?.let { source to it }
    }

    /** Only a selected row resolves details. Magnets cache safely; signed file links are fetched fresh. */
    private suspend fun resolveDetail(value: String): TorrentResolvedLink? {
        val (source, request) = detailHandler(value) ?: return null
        val url = request.url.toString()
        return detailMutex.withLock {
            resolvedDetails[url]?.let { return@withLock it }
            paceRequest(source)
            val body = fetchRequest(request, source)
            val resolver = requireNotNull(source.detailResolver)
            val resolved = withContext(Dispatchers.Default) {
                val parsed = resolver.parse(body, url)
                resolver.enrich(body, url, parsed, fetch = { address ->
                    paceRequest(source)
                    fetchRequest(Request.Builder().url(address).header("User-Agent", "NikTV/1.0")
                        .header("Accept", "text/html").build(), source)
                }, followRedirects = { address -> followWebSeedRedirects(address, source) })
            }
            when (resolved.kind) {
                TorrentDetailLinkKind.MAGNET -> {
                    if (resolved.infoHash == null) throw TorrentSourceUnavailable("${source.provider.label} returned an invalid magnet.")
                    if (resolver.cacheResolvedMagnets) {
                        if (resolvedDetails.size >= 100) resolvedDetails.remove(resolvedDetails.keys.first())
                        resolvedDetails[url] = resolved
                    }
                }
                TorrentDetailLinkKind.TORRENT_DOWNLOAD -> {
                    val download = resolved.value.toHttpUrlOrNull()
                    if (download == null || download.scheme != "https" || download.username.isNotEmpty() || download.password.isNotEmpty())
                        throw TorrentSourceUnavailable("${source.provider.label} returned an invalid torrent download URL.")
                }
            }
            resolved
        }
    }

    suspend fun resolveInput(value: String): String = resolveDetail(value)?.value ?: value

    suspend fun resolveSource(source: TorrentSource): TorrentSource {
        if (source.detailUrl == null || source.magnetUri.isNotBlank() || !source.torrentUrl.isNullOrBlank()) return source
        val resolved = resolveDetail(source.detailUrl)
            ?: throw TorrentSourceUnavailable("No provider can resolve this detail page.")
        return when (resolved.kind) {
            TorrentDetailLinkKind.MAGNET -> source.copy(infoHash = requireNotNull(resolved.infoHash), magnetUri = resolved.value)
            TorrentDetailLinkKind.TORRENT_DOWNLOAD -> source.copy(torrentUrl = resolved.value)
        }
    }

    private suspend fun paceRequest(source: TorrentSearchSource) {
        val interval = requestSpacingOverrideMillis ?: source.requestIntervalMillis
        if (interval <= 0) return
        val gate = requestGates.computeIfAbsent(source.provider) { RequestGate() }
        gate.mutex.withLock {
            if (gate.lastRequestNanos != 0L) {
                val remaining = interval - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - gate.lastRequestNanos)
                if (remaining > 0) delay(remaining)
            }
            gate.lastRequestNanos = System.nanoTime()
        }
    }

    private suspend fun fetchRequest(request: Request, source: TorrentSearchSource): String {
        return suspendCancellableCoroutine { continuation ->
            val call = (if (source.detailResolver != null) detailHttp else http).newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val result = response.use {
                            if (!it.isSuccessful) {
                                if (source.detailResolver != null) throw TorrentSourceUnavailable(when (it.code) {
                                    429 -> "${source.provider.label} is rate limiting requests. Wait before searching again."
                                    403 -> "${source.provider.label} blocked this request (HTTP 403). Browser verification may be required."
                                    503 -> "${source.provider.label} is temporarily unavailable (HTTP 503). The site may require browser verification. Try again later."
                                    in 300..399 -> "${source.provider.label} redirected this request. Try another source."
                                    else -> "${source.provider.label} returned HTTP ${it.code}. Try again later."
                                })
                                throw IOException("Source HTTP ${it.code}")
                            }
                            val body = it.body
                            if (body.contentLength() > MAX_RESPONSE) throw IOException("Source response too large")
                            body.byteStream().use { input ->
                                val output = ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    if (output.size() + count > MAX_RESPONSE) throw IOException("Source response too large")
                                    output.write(buffer, 0, count)
                                }
                                output.toString(Charsets.UTF_8.name())
                            }
                        }
                        if (continuation.isActive) continuation.resume(result)
                    } catch (error: Exception) { if (continuation.isActive) continuation.resumeWithException(error) }
                }
            })
        }
    }

    /** Inspect redirect headers without downloading a web seed's potentially large file body. */
    private suspend fun followWebSeedRedirects(address: String, source: TorrentSearchSource): String {
        var current = address.toHttpUrlOrNull() ?: throw IOException("Invalid web seed URL")
        val visited = mutableSetOf<String>()
        repeat(6) {
            if (current.scheme != "https" || current.username.isNotEmpty() || current.password.isNotEmpty() ||
                current.port != 443 || !visited.add(current.toString())) throw IOException("Invalid web seed redirect")
            paceRequest(source)
            val request = Request.Builder().url(current).header("User-Agent", "NikTV/1.0").build()
            val location: String? = suspendCancellableCoroutine { continuation ->
                val call = detailHttp.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, error: IOException) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                    override fun onResponse(call: Call, response: Response) {
                        try {
                            val next = response.use {
                                when {
                                    it.isSuccessful -> null
                                    it.code in setOf(301, 302, 303, 307, 308) ->
                                        it.header("Location") ?: throw IOException("Missing web seed redirect")
                                    else -> throw IOException("Web seed HTTP ${it.code}")
                                }
                            }
                            if (continuation.isActive) continuation.resume(next)
                        } catch (error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    }
                })
            }
            if (location == null) return current.toString()
            current = current.resolve(location) ?: throw IOException("Invalid web seed redirect")
        }
        throw IOException("Too many web seed redirects")
    }

    private fun artwork(path: String?, size: String = "w500") = path?.takeIf { it.startsWith('/') }?.let { "https://image.tmdb.org/t/p/$size$it" }
    companion object {
        private const val MAX_RESPONSE = 4 * 1024 * 1024
        private class RequestGate { val mutex = Mutex(); var lastRequestNanos = 0L }
        private val requestGates = java.util.concurrent.ConcurrentHashMap<TorrentSearchProvider, RequestGate>()
    }
}

internal fun sourceFromListing(row: RawTorrentListing, card: DiscoveryCard, episode: TmdbEpisode?, provider: String,
    detailResolver: TorrentDetailResolver? = defaultTorrentSearchSources.firstOrNull { it.provider.label == provider }?.detailResolver): TorrentSource? {
    if (!torrentListingMatches(row.title, card, episode)) return null
    return validatedListingSource(row, provider, requireSeeders = true,
        seasonPack = episode != null && torrentSeasonPack(row.title, episode.seasonNumber), detailResolver = detailResolver)
}

internal fun rawTorrentSource(row: RawTorrentListing, provider: String,
    detailResolver: TorrentDetailResolver? = defaultTorrentSearchSources.firstOrNull { it.provider.label == provider }?.detailResolver): TorrentSource? {
    val category = row.category?.toIntOrNull()
    if (category != null && category in 500..599) return null
    if (com.nikhil.niktv.data.adultContentLabel(row.category.orEmpty()) ||
        com.nikhil.niktv.data.adultContentLabel(row.title) ||
        Regex("(?i)\\b(?:nude clips|nudist|sex videos)\\b").containsMatchIn(row.title)) return null
    return validatedListingSource(row, provider, requireSeeders = false,
        kind = torrentContentKind(row.title, row.category), detailResolver = detailResolver)
}

private fun validatedListingSource(row: RawTorrentListing, provider: String, requireSeeders: Boolean,
    seasonPack: Boolean = false, kind: TorrentContentKind = TorrentContentKind.VIDEO,
    detailResolver: TorrentDetailResolver? = null): TorrentSource? {
    val details = detailResolver?.detailUrl(row.detailUrl)
    val descriptor = row.torrent?.toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.password.isEmpty() }?.toString()
    val hash = validatedTorrentHash(row.hash) ?: row.magnet?.let(::torrentMagnetHash) ?: if (details != null || descriptor != null) "" else return null
    val size = row.size?.takeIf { it > 0 } ?: return null
    val seeds = row.seeds?.takeIf { if (requireSeeders) it > 0 else it >= 0 } ?: return null
    val magnet = if (hash.isBlank()) "" else if (row.magnet.isNullOrBlank()) torrentMagnet(hash, row.title) else matchingTorrentMagnet(row.magnet, hash) ?: return null
    return TorrentSource(hash, row.title.take(400), magnet, descriptor, size, seeds, torrentQuality(row.title), provider, seasonPack, kind, details)
}
