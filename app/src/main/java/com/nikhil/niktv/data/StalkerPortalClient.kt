package com.nikhil.niktv.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.nikhil.niktv.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import kotlinx.serialization.ExperimentalSerializationApi
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.decodeBase64
import java.net.URLEncoder
import java.math.BigInteger
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Xtream supplies a complete category. Copy only the requested rows, so keeping a single
 * page alive doesn't also retain the backing catalogue after eviction from the cache. */
internal fun xtreamCatalogPage(catalog: List<MediaItem>, page: Int, pageSize: Int?): PortalCatalogPage {
    if (pageSize == null) return PortalCatalogPage(catalog, 1, false, totalPages = 1,
        totalItems = catalog.size, pageSize = catalog.size)
    require(pageSize > 0)
    val requested = page.coerceAtLeast(1)
    val start = ((requested - 1L) * pageSize).coerceAtMost(catalog.size.toLong()).toInt()
    val end = start + minOf(pageSize, catalog.size - start)
    val rows = if (start == 0 && end == catalog.size) catalog else catalog.subList(start, end).toList()
    return PortalCatalogPage(rows, requested, end < catalog.size,
        totalPages = (catalog.size - 1).coerceAtLeast(0) / pageSize + 1,
        totalItems = catalog.size, pageSize = pageSize)
}

/** Clean-room Stalker/MAG portal client. The user must have permission to access the configured portal. */
class StalkerPortalClient(private val context: Context,
    private val backgroundRequests: Boolean = false,
    private val checkRequestAllowed: () -> Unit = {}) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val cookies = PortalCookieJar()
    private val http = OkHttpClient.Builder()
        .cookieJar(cookies)
        .addNetworkInterceptor(DiagnosticHttpInterceptor(context))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .build()
    @Volatile private var authenticationTrace: String = ""
    private val authMutex = Mutex()
    private val originResolver = StalkerPortalOriginResolver()
    private val vodRoots = LinkedHashMap<String, Pair<Long, JsonElement>>()
    private val catalogPageSizes = LinkedHashMap<String, Int>()
    private fun vodRootKey(session: PortalSession, item: MediaItem) =
        sha1("${session.profile}|${session.endpointUrl}|${session.token}|${item.id}|${item.portalCategoryId}")

    private suspend fun vodRoot(session: PortalSession, item: MediaItem): JsonElement {
        val key = vodRootKey(session, item)
        val now = System.currentTimeMillis()
        synchronized(vodRoots) { vodRoots[key]?.takeIf { now - it.first in 0 until 300_000L }?.let { return it.second } }
        val result = request(session.profile, session.endpointUrl, session, authorizedParams(session, mapOf(
            "type" to "vod", "action" to "get_ordered_list", "movie_id" to item.id,
            "season_id" to "", "episode_id" to "", "category" to item.portalCategoryId.orEmpty(),
            "fav" to "0", "sortby" to "added", "hd" to "0", "ended" to "0", "p" to "1"
        ))).payload()
        // Metadata only, never resolved streams/decoders. At most eight small root responses.
        if (result.arrayFromData().isNotEmpty() && result.toString().length <= 256 * 1024) synchronized(vodRoots) {
            vodRoots.entries.removeAll { now - it.value.first !in 0 until 300_000L }
            vodRoots.remove(key)
            while (vodRoots.size >= 8) vodRoots.remove(vodRoots.keys.first())
            vodRoots[key] = System.currentTimeMillis() to result
        }
        return result
    }

    suspend fun movieHasEpisodes(session: PortalSession, item: MediaItem): Boolean = withContext(Dispatchers.IO) {
        session.profile.portalType == PortalType.STALKER && portalVodHasEpisodes(vodRoot(session, item))
    }
    private data class ReadKey(val profile: PortalProfile, val endpoint: String, val token: String,
        val metrics: String, val hardware: String, val params: Map<String, String>)
    private data class CatalogueRead(val rows: JsonArray, val metadata: JsonObject?)
    // Movies and Series are local projections of the same VOD response. Keep raw rows,
    // including rows filtered out of either projection, and never cache auth or links.
    private val searchReads = CatalogResponseCache<ReadKey, CatalogueRead>(maxEntries = 128,
        maxRecords = 2 * 1024 * 1024, recordCount = { reads -> reads.sumOf { (it.metadata ?: it.rows).toString().length } })
    private val networkMutex = Mutex()
    private suspend fun <T> gatedRequest(endpoint: String, background: Boolean, minimumSpacingMillis: Long,
        checkAllowed: () -> Unit = {}, onWait: (Long) -> Unit = {}, block: suspend () -> T): T =
        // Preserve per-client serialization, with a shared upstream start budget.
        REQUEST_GATES.forEndpoint(endpoint).run(background, minimumSpacingMillis, checkAllowed, onWait,
            requestMutex = networkMutex, block = block)

    private suspend fun searchRead(session: PortalSession, params: Map<String, String>, background: Boolean): CatalogueRead {
        val key = ReadKey(session.profile, session.endpointUrl, session.token, session.metrics, session.hardwareVersion2, params)
        return searchReads.get(key) {
            val response = request(session.profile, session.endpointUrl, session, authorizedParams(session, params), background = background)
            val payload = response.payload()
            if (portalAuthorizationRejected(response)) error("Authorization failed")
            val rows = payload.catalogueRows()
            check(rows != null && (rows.isEmpty() || rows.any { it.catalogueId() != null })) {
                "The provider returned an invalid catalogue response. Search coverage remains incomplete."
            }
            // Bound retained JSON to two million characters (roughly 4 MiB of text).
            listOf(CatalogueRead(rows, payload as? JsonObject))
        }.single()
    }
    private fun JsonElement.catalogueId(): String? = (this as? JsonObject)?.let {
        (it.string("id") ?: it.string("movie_id") ?: it.string("category_id"))?.takeIf(String::isNotBlank)
    }

    private fun JsonElement.catalogueRows(): JsonArray? {
        val container = (this as? JsonObject)?.get("data") ?: this
        if (container is JsonArray) return container
        if (container !is JsonObject) return null
        // A provider can wrap its array, or key actual rows by ID. Do not
        // mistake an error/metadata object or empty warning list for no results.
        return listOf("items", "categories", "genres", "channels", "list", "rows").firstNotNullOfOrNull { container[it] as? JsonArray }
            ?: container.values.filterIsInstance<JsonArray>().firstOrNull { rows -> rows.any { row ->
                row.catalogueId() != null && (row.string("title") ?: row.string("name")) != null
            } }
            ?: if (container.isNotEmpty() && container.all { (key, value) ->
                    val id = value.catalogueId()
                    id != null && (key == id || key.toIntOrNull() != null)
                }) JsonArray(container.values.toList()) else null
    }
    // Xtream search downloads a complete media type in one response. Retain it
    // for the session so subsequent searches filter memory instead of
    // repeatedly downloading thousands of records; explicit catalogue refresh
    // still invalidates the affected key.
    private val xtreamCatalogCache = CatalogResponseCache<Triple<PortalProfile, CatalogType, String?>, MediaItem>(
        ttlMillis = 30 * 60_000L
    )

    fun invalidateFullCatalog(profile: PortalProfile, type: CatalogType) {
        searchReads.invalidateWhere { it.profile == profile }
        synchronized(vodRoots) { vodRoots.clear() }
        xtreamCatalogCache.invalidate(Triple(profile, type, null))
    }

    fun invalidateTile(session: PortalSession, item: MediaItem) {
        synchronized(vodRoots) { vodRoots.remove(vodRootKey(session, item)) }
        searchReads.invalidateWhere { it.profile == session.profile &&
            (it.params["movie_id"] == item.id || it.params["series_id"] == item.id) }
    }

    fun invalidateSearch(profile: PortalProfile) { searchReads.invalidateWhere { it.profile == profile } }

    fun invalidateCatalog(profile: PortalProfile, category: Category) {
        searchReads.invalidateWhere { it.profile == profile }
        synchronized(vodRoots) { vodRoots.clear() }
        xtreamCatalogCache.invalidate(Triple(profile, category.type, category.id))
    }
    private val trafficPrefs = context.getSharedPreferences("portal_traffic_guard", Context.MODE_PRIVATE)
    private val trafficDiagnostics = PortalTrafficDiagnostics(context)
    private val guideScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val guideDisk = PortalGuideDiskCache(context)
    private val guideCache = SharedPortalGuideCache(guideScope, read = guideDisk::read, write = guideDisk::write,
        propagate = { error ->
            (error is PortalHttpException && error.statusCode in setOf(401, 403)) ||
                error.message.orEmpty().contains("Authorization failed", ignoreCase = true)
        })
    // Programme metadata survives token renewal, but never crosses account/credential identities.
    private fun PortalSession.guideCacheKey(): String = sha1("${profile}|$endpointUrl")

    fun prioritizePlayback() = guideCache.cancelPending()
    fun close() = guideScope.cancel()

    private suspend fun sharedChannelGuide(session: PortalSession, force: Boolean = false,
        userSelected: Boolean = false, onProviderWait: (Long) -> Unit = {}, onRequestStarted: () -> Unit = {}
    ): PortalGuideCache? {
        val consumer = currentCoroutineContext()
        return guideCache.get(session.guideCacheKey(), force) {
            val memory = android.app.ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.getMemoryInfo(memory)
            val runtime = Runtime.getRuntime()
            if (memory.lowMemory || runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory() < 24L * 1024 * 1024)
                throw java.io.IOException("Guide download deferred under memory pressure")
            requestSharedGuide(session, background = !userSelected,
                onProviderWait = { if (consumer.isActive) onProviderWait(it) },
                onRequestStarted = { if (consumer.isActive) onRequestStarted() })
        }
    }

    suspend fun authenticate(profile: PortalProfile): PortalSession = authMutex.withLock { withContext(Dispatchers.IO) {
        checkRequestAllowed()
        if (profile.portalType == PortalType.XTREAM) return@withContext authenticateXtream(profile)
        val configuredProfile = RemoteCredentials.currentStalkerConnection(context, profile)
        checkRequestAllowed()
        val normalized = normalizePortal(configuredProfile.portalUrl)
        val generatedIdentity = cast4kLegacyDeviceIdentity(context)
        val clean = configuredProfile.copy(
            portalUrl = normalized,
            macAddress = normalizeMac(configuredProfile.macAddress.ifBlank { generatedIdentity.macAddress }),
            serialNumber = configuredProfile.serialNumber.ifBlank { generatedIdentity.serialNumber }
        )
        val handshakeParams = mapOf("type" to "stb", "action" to "handshake", "token" to "", "JsHttpRequest" to "1")
        val attempts = mutableListOf<String>()
        val preferredEndpoint = trafficPrefs.getString(endpointKey(clean), null)
        var redirectChecked = false
        var redirectedOrigin: HttpUrl? = null
        val discovered = endpointCandidates(normalized, preferredEndpoint).firstNotNullOfOrNull { endpoint ->
            runCatching {
                var effectiveEndpoint = redirectedOrigin?.let { rebasePortalEndpoint(endpoint, it) } ?: endpoint
                val response = try {
                    request(clean, effectiveEndpoint, null, handshakeParams)
                } catch (failure: PortalHttpException) {
                    // A moved portal can redirect its public root while its old API path returns
                    // 403/404. Healthy logins make no extra requests. Never probe after HTTP 429.
                    if (!redirectChecked && failure.statusCode in setOf(401, 403, 404)) {
                        redirectChecked = true
                        checkTrafficCooldown()
                        redirectedOrigin = try { originResolver.resolve(normalized, ::checkTrafficCooldown) }
                        catch (limited: PortalOriginRateLimitException) {
                            val retry = providerRetryAfterSeconds(limited.retryAfter)
                            recordRateLimit(retry, clean)
                            throw PortalHttpException(429, retry, "The portal is limiting connection attempts.")
                        }
                        val migrated = redirectedOrigin?.let { rebasePortalEndpoint(effectiveEndpoint, it) }
                        if (migrated != null && migrated != effectiveEndpoint) {
                            effectiveEndpoint = migrated
                            request(clean, effectiveEndpoint, null, handshakeParams)
                        } else throw failure
                    } else throw failure
                }
                if (response.payload().string("token").isNullOrBlank()) {
                    attempts += "${effectiveEndpoint.pathForMessage()}: no token"
                    null
                } else effectiveEndpoint to response
            }.getOrElse {
                if (it is kotlinx.coroutines.CancellationException) throw it
                if (it is java.net.UnknownHostException) {
                    // All candidate paths share a host; probing others cannot fix DNS.
                    throw java.io.IOException("Could not resolve the provider hostname. Check your internet connection or DNS, then retry. (${it.message})", it)
                }
                if (it is PortalRateLimitCooldownException) {
                    error(it.message.orEmpty())
                }
                if (it is PortalHttpException && it.statusCode == 429) {
                    error(portalCooldownMessage(it.retryAfterSeconds ?: 30))
                }
                // Denial applies to the connection, not another candidate PHP spelling.
                if (it is PortalHttpException && it.statusCode in setOf(401, 403)) throw it
                attempts += "${endpoint.pathForMessage()}: ${it.message}"
                null
            }
        } ?: error("No compatible Stalker API endpoint was found. Tried: ${attempts.joinToString()}")
        val (endpointUrl, handshake) = discovered
        trafficPrefs.edit().putString(endpointKey(clean), endpointUrl).apply()
        val token = requireNotNull(handshake.payload().string("token"))
        val random = handshake.payload().string("random")
        val identity = createDeviceIdentity(clean)
        val session = PortalSession(clean, token, endpointUrl, identity.serial, identity.metrics, identity.hardwareVersion2, random)
        val profileResponse = request(clean, endpointUrl, session, mapOf(
            "type" to "stb", "action" to "get_profile", "sn" to identity.serial,
            "hd" to "1", "ver" to MAG_VER, "num_banks" to "2",
            "stb_type" to identity.stbType, "client_type" to identity.clientType,
            "image_version" to "220", "video_out" to "hdmi", "device_id" to "",
            "device_id2" to "", "signature" to "", "auth_second_step" to "1",
            "hw_version" to HW_VERSION, "not_valid_token" to "0", "metrics" to identity.metrics,
            "hw_version_2" to identity.hardwareVersion2, "timestamp" to epochSeconds(),
            "api_signature" to API_SIGNATURE, "JsHttpRequest" to "1-xml"
        ))
        val payload = profileResponse.payload()
        authenticationTrace = buildString {
            appendLine("Device serial sent: ${identity.serial}")
            appendLine("Authentication context (successful get_profile response):")
            appendLine(redact(profileResponse.toString(), clean, session))
        }
        // Ministra versions differ widely here: valid profiles may omit both id and name.
        // Only reject an explicit server-side denial; later catalog calls are the real authorization check.
        if (payload is JsonNull || payload is JsonPrimitive && payload.booleanOrNull == false) {
            error("The portal returned an empty profile for this MAC address")
        }
        if (payload is JsonObject) {
            val message = payload.string("block_msg") ?: payload.string("msg")
            val explicitlyBlocked = (payload["blocked"] as? JsonPrimitive)?.contentOrNull in setOf("1", "true")
            if (explicitlyBlocked) error(message?.takeIf(String::isNotBlank) ?: "The portal reports that this profile is blocked")
        }
        session
    } }

    suspend fun categories(session: PortalSession, type: CatalogType, background: Boolean = false): List<Category> = withContext(Dispatchers.IO) {
        if (session.profile.portalType == PortalType.XTREAM) return@withContext xtreamCategories(session, type)
        val action = when (type) {
            CatalogType.LIVE_TV -> "get_genres"; CatalogType.MOVIES, CatalogType.SERIES -> "get_categories"; CatalogType.RADIO -> "get_genres"
        }
        val requestType = if (type == CatalogType.MOVIES || type == CatalogType.SERIES) "vod" else type.apiType
        val categoryNodes = searchRead(session, mapOf("type" to requestType, "action" to action), background)
            .rows
        val portalCategories = categoryNodes.mapNotNull { node ->
                val o = node as? JsonObject ?: return@mapNotNull null
                val id = o.string("id") ?: o.string("category_id") ?: return@mapNotNull null
                val title = o.string("title") ?: o.string("name") ?: "Untitled"
                val seriesCategory = isSeriesCategory("$title ${o.string("alias").orEmpty()}")
                if (type == CatalogType.SERIES && id != "*" && !seriesCategory) return@mapNotNull null
                if (type == CatalogType.MOVIES && id != "*" && seriesCategory) return@mapNotNull null
                Category(id, title, type, o.boolish("is_adult") || o.boolish("adult"))
            }
        // This portal shares one VOD category endpoint but uses different listing
        // request shapes. Keep the wildcard only for the Movies request; Series
        // must start from a concrete Series category.
        if (type == CatalogType.MOVIES) {
            listOf(Category("*", "All movies", type)) +
                portalCategories.filterNot { it.id == "*" }
        } else portalCategories
    }

    suspend fun catalog(session: PortalSession, category: Category): List<MediaItem> =
        catalogPage(session, category, 1).items

    suspend fun catalogPage(
        session: PortalSession,
        category: Category,
        page: Int,
        pageSize: Int? = null,
        includeEpg: Boolean = true,
        background: Boolean = false,
        loadedItemCount: Int? = null
    ): PortalCatalogPage = withContext(Dispatchers.IO) {
        if (session.profile.portalType == PortalType.XTREAM) {
            return@withContext xtreamCatalogPage(xtreamCatalog(session, category), page, pageSize)
        }
        val action = "get_ordered_list"
        val categoryKey = if (category.type == CatalogType.LIVE_TV || category.type == CatalogType.RADIO) "genre" else "category"
        val requestType = if (category.type == CatalogType.MOVIES || category.type == CatalogType.SERIES) "vod" else category.type.apiType
        val requestedPage = page.coerceAtLeast(1)
        val listingParams = mutableMapOf("type" to requestType, "action" to action, categoryKey to category.id, "p" to requestedPage.toString())
        if (category.type == CatalogType.MOVIES || category.type == CatalogType.SERIES) listingParams += mapOf(
            "movie_id" to "0", "season_id" to "0", "episode_id" to "0", "fav" to "0",
            "sortby" to "added", "hd" to "0", "ended" to "0", "search" to ""
        )
        val payload = request(session.profile, session.endpointUrl, session, authorizedParams(session, listingParams), background = background).payload()
        val listingNodes = payload.arrayFromData()
        val rawItems = listingNodes.mapNotNull { node ->
                val o = node as? JsonObject ?: return@mapNotNull null
                // A category page must contain top-level VOD containers. Some
                // Ministra portals return episode rows when the hierarchy is
                // ambiguous; never promote those rows into Series tiles.
                val episodeRow = isPortalEpisodeRow(o.boolish("is_episode"), o.string("episode_id"))
                if (category.type == CatalogType.SERIES && episodeRow) return@mapNotNull null
                // Category selection and request shape are authoritative. This
                // provider reports both is_movie=true and is_series=1 for Series,
                // making row-level flags unsuitable for separating the two tabs.
                val id = o.string("id") ?: o.string("movie_id") ?: return@mapNotNull null
                MediaItem(
                    id,
                    o.string("name") ?: o.string("title") ?: "Untitled",
                    portalAssetUrl(session, o.string("logo") ?: o.string("screenshot_uri") ?: o.string("pic")),
                    o.string("cmd"),
                    o.string("description") ?: o.string("descr") ?: o.string("genres_str"),
                    isAdult = category.isAdult || adultContentLabel(category.title) || o.boolish("is_adult") || o.boolish("adult"),
                    portalCategoryId = category.id,
                    liveProgramme = if (category.type == CatalogType.LIVE_TV) o.liveProgramme() else null,
                    channelNumber = o.string("number")?.toIntOrNull()
                        ?: o.string("num")?.toIntOrNull(),
                    epgChannelId = o.string("xmltv_id") ?: o.string("epg_channel_id"),
                    streamType = o.string("stream_type") ?: o.string("type"),
                    catchupAvailable = if (category.type == CatalogType.LIVE_TV) {
                        o.boolish("tv_archive") ||
                            (o.string("tv_archive_duration")?.toIntOrNull() ?: 0) > 0
                    } else null
                )
            }
        val items = if (includeEpg && category.type == CatalogType.LIVE_TV) enrichWithPortalEpg(session, rawItems) else rawItems
        val metadata = payload as? JsonObject
        val maxPage = metadata?.string("max_page")?.toIntOrNull()
            ?: metadata?.string("total_pages")?.toIntOrNull()
        val total = metadata?.string("total_items")?.toIntOrNull()
            ?: metadata?.string("total")?.toIntOrNull()
        val declaredPageSize = (metadata?.string("items_per_page")?.toIntOrNull()
            ?: metadata?.string("per_page")?.toIntOrNull())?.takeIf { it > 0 }
        val pageKey = sha1("${session.profile}|${session.endpointUrl}|${category.type}|${category.id}")
        val pageSize = synchronized(catalogPageSizes) {
            // A one-row tail is not a new page size. Retain the first page's
            // capacity across token renewals, scoped to the portal/account/category.
            if (requestedPage == 1) catalogPageSizes.remove(pageKey)
            (declaredPageSize ?: catalogPageSizes[pageKey]
                ?: listingNodes.size.takeIf { requestedPage == 1 && it > 0 })?.also {
                if (catalogPageSizes.size >= 256 && pageKey !in catalogPageSizes)
                    catalogPageSizes.remove(catalogPageSizes.keys.first())
                catalogPageSizes[pageKey] = it
            }
        }
        val hasMore = when {
            listingNodes.isEmpty() -> false
            maxPage != null -> requestedPage < maxPage
            total != null && loadedItemCount != null -> loadedItemCount.toLong() + listingNodes.size < total
            total != null && pageSize != null -> requestedPage.toLong() * pageSize < total
            else -> listingNodes.isNotEmpty()
        }
        val totalPages = maxPage?.takeIf { it > 0 }
            ?: if (total != null && pageSize != null && pageSize > 0) {
                ((total + pageSize - 1) / pageSize).coerceAtLeast(requestedPage)
            } else null
        Log.i("NikTvCatalogPage", "category=${category.id} page=$requestedPage rows=${listingNodes.size} total=$total perPage=$pageSize maxPage=$maxPage more=$hasMore")
        trafficDiagnostics.pagination(session.profile, category, requestedPage, listingNodes.size, total,
            pageSize, loadedItemCount, hasMore)
        PortalCatalogPage(items, requestedPage, hasMore, totalPages, total, pageSize)
    }

    /** Enrich a whole channel page with the separate Ministra guide in one request. */
    private suspend fun enrichWithPortalEpg(session: PortalSession, items: List<MediaItem>): List<MediaItem> {
        if (items.isEmpty()) return items
        val schedules = try { sharedChannelGuide(session)?.schedules.orEmpty() }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { return items }
        return items.map { item ->
            val schedule = (schedules[item.id] ?: schedules[item.epgChannelId]).orEmpty()
            // The channel listing can itself supply valid now-playing text even
            // when the separate shared guide is unavailable. Keep that bounded
            // fallback here; an explicit channel lookup below is authoritative.
            if (schedule.isEmpty()) item else item.withFreshLiveSchedule(schedule, System.currentTimeMillis())
        }
    }

    /** Use the shared guide once before falling back to individual channel lookups. */
    suspend fun categoryChannelSchedules(session: PortalSession, items: List<MediaItem>): List<MediaItem> =
        withContext(Dispatchers.IO) {
            if (session.profile.portalType == PortalType.STALKER) enrichWithPortalEpg(session, items)
            else items
        }

    suspend fun fullCatalog(session: PortalSession, type: CatalogType, categories: List<Category>): List<MediaItem> = withContext(Dispatchers.IO) {
        if (session.profile.portalType == PortalType.XTREAM) return@withContext xtreamCatalog(session, type, null)
        categories.flatMap { category -> catalog(session, category) }.distinctBy { it.id }
    }

    /** One bounded server operation used by the dedicated search screen. */
    suspend fun search(session: PortalSession, type: SearchContentType, query: String, page: Int, categoryId: String = "*", background: Boolean = false, movieLookup: Boolean = false): PortalSearchPage = withContext(Dispatchers.IO) {
        val score = titleKeywordScorer(query)
        if (session.profile.portalType == PortalType.XTREAM) {
            val catalogType = when (type) {
                SearchContentType.LIVE_TV -> CatalogType.LIVE_TV
                SearchContentType.SERIES -> CatalogType.SERIES
                else -> CatalogType.MOVIES
            }
            val matches = xtreamCatalog(session, catalogType, null).mapNotNull { item ->
                val rank = score(item.title)
                if (rank == Int.MIN_VALUE) null else item to rank
            }.sortedByDescending { it.second }.map { it.first }
            return@withContext PortalSearchPage(matches, 1, false)
        }
        val live = type == SearchContentType.LIVE_TV
        val requestedPage = page.coerceAtLeast(1)
        val response = searchRead(session, mapOf(
            "type" to if (live) "itv" else "vod", "action" to "get_ordered_list",
            (if (live) "genre" else "category") to categoryId,
            "search" to query.trim(), "p" to requestedPage.toString(), "fav" to "0", "sortby" to "added",
            "hd" to "0", "ended" to "0",
            "movie_id" to "0", "season_id" to "0", "episode_id" to "0"
        ), background)
        val data = response.rows
        val movieReviewCandidates = mutableListOf<MediaItem>()
        val providerIds = ArrayList<String>(data.size)
        val items = data.mapNotNull { node ->
            val item = node as? JsonObject
            val id = item?.string("id") ?: item?.string("movie_id")
            if (item == null || id == null) {
                providerIds += "row:${node.hashCode()}"
                return@mapNotNull null
            }
            val series = item.boolish("is_series") || item.string("series") == "1" ||
                item.string("type").equals("series", ignoreCase = true)
            val episode = isPortalEpisodeRow(item.boolish("is_episode"), item.string("episode_id"))
            // Page progress follows the unfiltered wire response. Movie and
            // series IDs are separate namespaces, even on the shared VOD route.
            providerIds += when {
                live -> "live:$id"
                episode -> "episode:$id:${item.string("season_id").orEmpty()}:${item.string("episode_id").orEmpty()}"
                series -> "series:$id"
                else -> "movie:$id"
            }
            val matchesType = when (type) {
                SearchContentType.ALL -> error("Search each provider media type separately")
                SearchContentType.LIVE_TV -> true
                SearchContentType.SERIES -> series && !episode
                SearchContentType.MOVIES -> !series && !episode
                SearchContentType.EPISODES -> episode
            }
            val review = type == SearchContentType.MOVIES && !episode && series && item.boolish("is_movie")
            if (!matchesType && !review) return@mapNotNull null
            val title = item.string("name") ?: item.string("title") ?: "Untitled"
            val rank = score(title)
            if (rank == Int.MIN_VALUE && !(movieLookup && type == SearchContentType.MOVIES)) return@mapNotNull null
            val category = item.string("category_id")?.takeUnless { it.isBlank() || it == "*" }
                ?: item.string("genre_id")?.takeUnless { it.isBlank() || it == "*" } ?: categoryId
            val media = MediaItem(id, title,
                portalAssetUrl(session, item.string("logo") ?: item.string("screenshot_uri") ?: item.string("pic")),
                item.string("cmd"), item.string("description") ?: item.string("genres_str"),
                item.string("season_number")?.toIntOrNull(), item.string("episode")?.toIntOrNull(),
                item.string("season_id"), category, item.string("episode_id"),
                isAdult = item.boolish("is_adult") || item.boolish("adult"),
                externalTmdbId = item.string("tmdb_id")?.toIntOrNull()?.takeIf { it > 0 })
            if (!matchesType) {
                // Ministra can mark the same container as both movie and series. Keep it
                // available for explicit review instead of treating the contradictory row as absent.
                movieReviewCandidates += media
                return@mapNotNull null
            }
            media to rank
        }.distinctBy { it.first.id to it.first.portalCategoryId }.sortedByDescending { it.second }.map { it.first }
        val metadata = response.metadata
        val maxPage = metadata?.string("max_page")?.toIntOrNull()?.takeIf { it > 0 }
            ?: metadata?.string("total_pages")?.toIntOrNull()?.takeIf { it > 0 }
        val total = metadata?.string("total_items")?.toLongOrNull()?.takeIf { it > 0 }
            ?: metadata?.string("total")?.toLongOrNull()?.takeIf { it > 0 }
        val pageSize = metadata?.string("items_per_page")?.toIntOrNull()?.takeIf { it > 0 }
            ?: metadata?.string("per_page")?.toIntOrNull()?.takeIf { it > 0 }
        val hasMore = when {
            data.isEmpty() -> false
            maxPage != null -> requestedPage < maxPage
            total != null && pageSize != null -> requestedPage.toLong() * pageSize < total
            // Some Stalker servers supply only the total. A complete first
            // page already proves coverage even when rows of this type are absent.
            else -> !(requestedPage == 1 && total != null && total == data.size.toLong())
        }
        PortalSearchPage(items, requestedPage, hasMore, providerItemIds = providerIds, movieReviewCandidates = movieReviewCandidates.distinctBy { it.id })
    }

    suspend fun refreshPlaybackItem(session: PortalSession, item: MediaItem, type: CatalogType, series: MediaItem? = null): MediaItem {
        if (type == CatalogType.MOVIES) synchronized(vodRoots) { vodRoots.remove(vodRootKey(session, item)) }
        if (type == CatalogType.SERIES && series != null && session.profile.portalType == PortalType.STALKER) {
            var page = 1
            var seasonId = item.portalSeasonId
            val seen = mutableSetOf<String>()
            while (true) {
                val result = episodeSeason(session, series, SeriesStartSeason.FIRST,
                    requestedSeason = item.seasonNumber, page = page, requestedSeasonId = seasonId)
                val candidates = result.episodes.filter { candidate ->
                    item.seasonNumber == null || candidate.seasonNumber == null || candidate.seasonNumber == item.seasonNumber
                }
                val match = candidates.firstOrNull { it.id == item.id }
                    ?: candidates.firstOrNull { candidate ->
                        candidate.portalEpisodeId != null && candidate.portalEpisodeId == item.portalEpisodeId &&
                            candidate.episodeNumber == item.episodeNumber
                    }
                    ?: candidates.singleOrNull { candidate ->
                        item.seasonNumber != null && candidate.seasonNumber == item.seasonNumber &&
                            item.episodeNumber != null && candidate.episodeNumber == item.episodeNumber
                    }
                if (match != null) return match
                // Providers sometimes advertise more pages but repeat the same records.
                // Do not loop forever, or interpret the first partial page as the complete season.
                val advanced = result.episodes.map { "${it.id}:${it.portalEpisodeId}:${it.seasonNumber}:${it.episodeNumber}" }
                    .map { seen.add(it) }.any { it }
                if (!result.hasMore || !advanced) break
                seasonId = result.episodes.firstNotNullOfOrNull { it.portalSeasonId } ?: seasonId
                page++
            }
            error("This episode is no longer listed by the provider. Refresh the series.")
        }
        if (type == CatalogType.SERIES && series != null) {
            val episodes = xtreamEpisodes(session, series)
            return episodes.firstOrNull { it.id == item.id &&
                (item.seasonNumber == null || it.seasonNumber == null || it.seasonNumber == item.seasonNumber) &&
                (item.episodeNumber == null || it.episodeNumber == null || it.episodeNumber == item.episodeNumber) }
                ?: episodes.singleOrNull { item.seasonNumber != null && item.episodeNumber != null &&
                    it.seasonNumber == item.seasonNumber && it.episodeNumber == item.episodeNumber }
                ?: error("This episode is no longer listed by the provider. Refresh the series.")
        }
        val searchType = when (type) {
            CatalogType.LIVE_TV, CatalogType.RADIO -> SearchContentType.LIVE_TV
            CatalogType.SERIES -> SearchContentType.SERIES
            CatalogType.MOVIES -> SearchContentType.MOVIES
        }
        for (page in 1..10) {
            val result = search(session, searchType, item.title, page, item.portalCategoryId ?: "*")
            result.items.firstOrNull { it.id == item.id }?.let { return it }
            if (!result.hasMore) break
        }
        // Existing Stalker commands can still be validated through create_link when search is incomplete.
        return item.takeIf { !it.command.isNullOrBlank() } ?: error("Item is not available locally or in provider search.")
    }

    suspend fun playableUrl(session: PortalSession, item: MediaItem, type: CatalogType, parentSeriesId: String? = null): String =
        resolvePlayback(session, item, type, parentSeriesId = parentSeriesId).url

    suspend fun resolvePlayback(session: PortalSession, item: MediaItem, type: CatalogType,
        preferredHeight: Int = 0, preferredId: String? = null,
        availableVariants: List<PortalPlaybackVariant>? = null, parentSeriesId: String? = null): PortalPlaybackResolution = withContext(Dispatchers.IO) {
        if (session.profile.portalType == PortalType.XTREAM) {
            return@withContext PortalPlaybackResolution(xtreamPlaybackUrl(session.profile, item, type))
        }
        // Synced movies retain their provider ID/category while private commands are stripped.
        // Their file command comes from the VOD detail response, so title search is unnecessary.
        val cmd = item.command ?: if (type == CatalogType.MOVIES) "" else error("This item has no playback command")
        var variants = availableVariants.orEmpty()
        val playbackCommands = if (!availableVariants.isNullOrEmpty()) {
            availableVariants.map { it.command }
        } else if (type == CatalogType.SERIES) {
            val movieId = parentSeriesId ?: item.id.substringBefore(':')
            val details = request(session.profile, session.endpointUrl, session, authorizedParams(session, mapOf(
                "type" to "vod", "action" to "get_ordered_list", "movie_id" to movieId,
                "season_id" to item.portalSeasonId.orEmpty(), "episode_id" to item.portalEpisodeId.orEmpty(),
                "category" to (item.portalCategoryId ?: movieId), "fav" to "0", "sortby" to "added",
                "hd" to "0", "ended" to "0", "p" to "1"
            ))).payload().arrayFromData().mapNotNull { it as? JsonObject }
            val commands = episodePlaybackCommands(movieId, item.portalEpisodeId, cmd, details)
            variants = portalPlaybackVariants(details).filter { it.command in commands }
            commands
        } else if (type == CatalogType.MOVIES) {
            val root = vodRoot(session, item)
            if (portalVodHasEpisodes(root)) throw PortalVodSeriesContainerException()
            val details = root.arrayFromData().mapNotNull { node ->
                val detail = node as? JsonObject ?: return@mapNotNull null
                val id = detail.string("id") ?: return@mapNotNull null
                VodDetailCandidate(
                    id = id,
                    movieId = detail.string("movie_id"),
                    title = detail.string("name") ?: detail.string("title"),
                    command = detail.string("cmd")
                )
            }
            val detail = details.firstOrNull()
                ?: error("Wio returned no playback detail for IPTV ID ${item.id} in category ${item.portalCategoryId ?: "unknown"}.")
            variants = portalPlaybackVariants(root.arrayFromData().mapNotNull { it as? JsonObject }.filter { row ->
                row.boolish("is_file") && row.string("video_id") == item.id
            })
            variants.map { it.command }.ifEmpty { listOf("/media/file_${detail.id}.mpg") }
        } else listOf(cmd)

        var lastPortalError: String? = null
        val ranked = rankedPortalVariants(variants, preferredHeight, preferredId)
        val language = ranked.firstOrNull()?.language
        val commands = (if (ranked.isNotEmpty()) ranked.filter { it.language == language }.map { it.command }
            else playbackCommands).distinct()
        commands.forEach { playbackCommand ->
            val payload = request(session.profile, session.endpointUrl, session, authorizedParams(session, mapOf(
                "type" to if (type == CatalogType.SERIES) "vod" else type.apiType,
                "action" to "create_link", "cmd" to playbackCommand,
                "series" to (item.episodeNumber?.toString() ?: "0"), "download" to "0",
                "disable_ad" to "0", "force_ch_link_check" to "0"
            ))).payload()
            val playbackUrl = payload.string("cmd")
                ?.removePrefix("ffmpeg ")?.removePrefix("ffrt ")?.trim()
            if (!playbackUrl.isNullOrBlank()) return@withContext PortalPlaybackResolution(playbackUrl, ranked,
                variants.firstOrNull { it.command == playbackCommand }?.id, preferredHeight)
            lastPortalError = payload.string("error")?.takeIf { it.isNotBlank() && it != "0" }
        }
        when (lastPortalError) {
            "nothing_to_play" -> throw PortalPlaybackCommandRejectedException("Wio rejected ${playbackCommands.distinct().size} playback command variant(s) for IPTV ID ${item.id}. Please try another matching result.")
            null -> throw PortalPlaybackCommandRejectedException("The IPTV portal returned an empty playback link")
            else -> error("The IPTV portal could not create a playback link: $lastPortalError")
        }
    }

    suspend fun episodes(session: PortalSession, series: MediaItem): List<MediaItem> =
        episodeSeason(session, series, SeriesStartSeason.FIRST).episodes

    /** A download manifest is complete only after every root and season page has finished.
     * Keep raw root rows: selecting a season before pagination loses later mixed-season rows. */
    internal suspend fun allSeriesEpisodes(session: PortalSession, series: MediaItem,
        onPage: suspend () -> Unit = {}): List<MediaItem> = withContext(Dispatchers.IO) {
        checkRequestAllowed()
        if (session.profile.portalType == PortalType.XTREAM) {
            onPage()
            return@withContext xtreamEpisodes(session, series).also {
                check(it.isNotEmpty()) { "This series has no downloadable episodes." }
            }
        }
        val episodes = linkedMapOf<String, MediaItem>()
        val seasons = linkedMapOf<String, Int?>()
        suspend fun collectPages(seasonId: String?, seasonNumber: Int?) {
            val seenRows = mutableSetOf<String>()
            var page = 1
            var advertisedPages = 0
            var advertisedRows = 0
            var receivedRows = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                checkRequestAllowed()
                onPage()
                val root = seasonId == null
                val payload = if (root && page == 1 && series.vodSeriesContainer) vodRoot(session, series)
                    else request(session.profile, session.endpointUrl, session, authorizedParams(session, mapOf(
                        "type" to "vod", "action" to "get_ordered_list", "movie_id" to series.id,
                        "category" to if (root && series.vodSeriesContainer) series.portalCategoryId.orEmpty() else series.id,
                        "season_id" to (seasonId ?: if (series.vodSeriesContainer) "" else "0"),
                        "episode_id" to if (root && series.vodSeriesContainer) "" else "0", "p" to page.toString()
                    ))).payload()
                check(!portalAuthorizationRejected(payload)) { "Authorization failed" }
                check(payload is JsonArray || payload is JsonObject &&
                    payload.values.any { it is JsonArray || it is JsonObject }) {
                    "The provider returned invalid episode information. The series download was not started."
                }
                val rows = payload.arrayFromData()
                val implicitSeasonList = root && stalkerEpisodeItems(rows, series).isEmpty()
                val seasonRows = if (root) rows.filter { node ->
                    val row = node as? JsonObject ?: return@filter false
                    // Some season-list responses omit is_season, but identify season_id.
                    val isSeason = row.boolish("is_season") ||
                        (!row.boolish("is_episode") && row["series"] !is JsonArray && row.string("cmd").isNullOrBlank() &&
                            listOf("episode_number", "series_number", "episode", "episode_id").none { row.string(it) != null } &&
                            (listOf("season_id", "season_number", "season").any { row.string(it) != null } ||
                                implicitSeasonList && row.string("id") != null))
                    if (isSeason) {
                        val id = row.string("season_id") ?: row.string("id")
                            ?: error("The provider returned a season without an identity.")
                        if (id !in seasons) seasons[id] = row.string("season_number")?.toIntOrNull()
                            ?: row.string("season")?.toIntOrNull()
                    }
                    isSeason
                }.toSet() else emptySet()
                stalkerEpisodeItems(rows.filterNot { it in seasonRows }, series, seasonNumber, seasonId).forEach { episode ->
                    episodes.putIfAbsent(episode.id, episode)
                }
                check(episodes.size <= 100_000 && seasons.size <= 1_000) {
                    "The provider's episode list is too large to download safely."
                }
                // Providers can put totals only on page one, and return a shorter final page.
                val metadata = payload as? JsonObject
                val pageCount = metadata?.string("max_page") ?: metadata?.string("total_pages")
                val rowCount = metadata?.string("total_items") ?: metadata?.string("total")
                advertisedPages = maxOf(advertisedPages, pageCount?.toIntOrNull() ?: 0)
                advertisedRows = maxOf(advertisedRows, rowCount?.toIntOrNull() ?: 0)
                if (rows.isEmpty()) {
                    check((page > advertisedPages || page == 1 && advertisedPages <= 1) && receivedRows >= advertisedRows) {
                        "The provider returned an incomplete episode page. Retry the series download."
                    }
                    break
                }
                val advanced = rows.map { seenRows.add(it.toString()) }.any { it }
                check(advanced) { "The provider repeated an episode page. Retry the series download." }
                receivedRows += rows.size
                if ((advertisedPages > 0 || advertisedRows > 0) && page >= advertisedPages && receivedRows >= advertisedRows) break
                check(page < 2_000) { "The provider's episode pagination did not finish. Retry the series download." }
                page++
            }
        }
        collectPages(null, null)
        seasons.entries.toList().forEachIndexed { index, (id, number) -> collectPages(id, number ?: index + 1) }
        check(episodes.isNotEmpty()) { "This series has no downloadable episodes." }
        episodes.values.sortedWith(compareBy<MediaItem>({ it.seasonNumber ?: 0 }, { it.episodeNumber ?: Int.MAX_VALUE }, { it.id }))
    }

    suspend fun episodeSeason(
        session: PortalSession,
        series: MediaItem,
        preference: SeriesStartSeason,
        requestedSeason: Int? = null,
        page: Int = 1,
        requestedSeasonId: String? = null
    ): EpisodeSeasonResult = withContext(Dispatchers.IO) {
        if (session.profile.portalType == PortalType.XTREAM) {
            val all = xtreamEpisodes(session, series)
            return@withContext selectEpisodeSeason(all, preference, requestedSeason)
        }
        val requestedPage = page.coerceAtLeast(1)
        val baseParams = mapOf(
            "type" to "vod", "action" to "get_ordered_list", "movie_id" to series.id,
            "category" to series.id, "season_id" to "0", "episode_id" to "0", "p" to requestedPage.toString()
        )
        if (requestedPage > 1 && !requestedSeasonId.isNullOrBlank()) {
            val pagePayload = request(session.profile, session.endpointUrl, session, authorizedParams(
                session, baseParams + ("season_id" to requestedSeasonId)
            )).payload()
            val episodes = stalkerEpisodeItems(pagePayload.arrayFromData(), series, requestedSeason, requestedSeasonId)
                .distinctBy { it.id }.sortedWith(compareBy({ it.episodeNumber ?: 0 }, { it.title }))
            return@withContext EpisodeSeasonResult(
                episodes, listOfNotNull(requestedSeason), requestedSeason, requestedPage,
                episodePayloadHasMore(pagePayload, requestedPage), episodePayloadTotal(pagePayload, episodes.size)
            )
        }
        val initialPayload = if (series.vodSeriesContainer && requestedPage == 1) vodRoot(session, series)
            else request(session.profile, session.endpointUrl, session, authorizedParams(session, baseParams)).payload()
        val initial = initialPayload.arrayFromData()
        val direct = stalkerEpisodeItems(initial, series)
        if (direct.isNotEmpty()) {
            val selected = selectEpisodeSeason(direct, preference, requestedSeason)
            return@withContext selected.copy(page = requestedPage, hasMore = episodePayloadHasMore(initialPayload, requestedPage))
        }

        val seasons = initial.mapNotNull { node ->
            val season = node as? JsonObject ?: return@mapNotNull null
            val seasonId = season.string("season_id") ?: season.string("id") ?: return@mapNotNull null
            seasonId to (season.string("season_number")?.toIntOrNull() ?: season.string("season")?.toIntOrNull())
        }.distinctBy { it.first }.mapIndexed { index, pair -> pair.first to (pair.second ?: index + 1) }
        if (seasons.isEmpty()) return@withContext EpisodeSeasonResult(emptyList(), emptyList(), null)
        val available = seasons.map { it.second }.distinct().sorted()
        val selected = seasons.firstOrNull { it.first == requestedSeasonId }?.second
            ?: requestedSeason?.takeIf { it in available }
            ?: if (preference == SeriesStartSeason.LAST) available.last() else available.first()
        val (seasonId, seasonNumber) = seasons.first { it.second == selected }
        val response = request(session.profile, session.endpointUrl, session, authorizedParams(session, baseParams + ("season_id" to seasonId)))
        val seasonPayload = response.payload()
        val episodes = stalkerEpisodeItems(seasonPayload.arrayFromData(), series, seasonNumber, seasonId)
            .distinctBy { it.id }.sortedWith(compareBy({ it.episodeNumber ?: 0 }, { it.title }))
        EpisodeSeasonResult(episodes, available, selected, requestedPage, episodePayloadHasMore(seasonPayload, requestedPage),
            episodePayloadTotal(seasonPayload, episodes.size))
    }

    private fun episodePayloadTotal(payload: JsonElement, episodes: Int): Int? {
        // Only a season-scoped response with one playable episode per row gives a usable episode total.
        val metadata = payload as? JsonObject ?: return null
        if (episodes == 0 || episodes != payload.arrayFromData().size) return null
        return (metadata.string("total_items")?.toIntOrNull() ?: metadata.string("total")?.toIntOrNull())
            ?.takeIf { it >= episodes }
    }

    private fun episodePayloadHasMore(payload: JsonElement, page: Int): Boolean {
        val nodes = payload.arrayFromData()
        val metadata = payload as? JsonObject
        val maxPage = metadata?.string("max_page")?.toIntOrNull() ?: metadata?.string("total_pages")?.toIntOrNull()
        val total = metadata?.string("total_items")?.toIntOrNull() ?: metadata?.string("total")?.toIntOrNull()
        val pageSize = metadata?.string("items_per_page")?.toIntOrNull()
            ?: metadata?.string("per_page")?.toIntOrNull() ?: nodes.size.takeIf { it > 0 }
        return when {
            maxPage != null -> page < maxPage
            total != null && pageSize != null -> page * pageSize < total
            else -> nodes.isNotEmpty()
        }
    }

    private fun selectEpisodeSeason(all: List<MediaItem>, preference: SeriesStartSeason, requestedSeason: Int?): EpisodeSeasonResult {
        val available = all.mapNotNull { it.seasonNumber }.distinct().sorted()
        if (available.isEmpty()) return EpisodeSeasonResult(all, emptyList(), null)
        val selected = requestedSeason?.takeIf { it in available }
            ?: if (preference == SeriesStartSeason.LAST) available.last() else available.first()
        return EpisodeSeasonResult(all.filter { it.seasonNumber == selected }, available, selected)
    }

    private fun stalkerEpisodeItems(nodes: List<JsonElement>, series: MediaItem, fallbackSeason: Int? = null, portalSeasonId: String? = null): List<MediaItem> =
        nodes.flatMap { node ->
            val item = node as? JsonObject ?: return@flatMap emptyList()
            if (item.boolish("is_season")) return@flatMap emptyList()
            val season = item.string("season_number")?.toIntOrNull() ?: item.string("season")?.toIntOrNull() ?: fallbackSeason
            val numbered = (item["series"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.toIntOrNull() }.orEmpty()
            val command = item.string("cmd") ?: series.command ?: if (item.boolish("is_episode") || numbered.isNotEmpty()) {
                (item.string("id") ?: item.string("episode_id"))?.let { "/media/file_$it.mpg" }
            } else null
            // episode_id identifies the provider's playable media record on many
            // Stalker portals; it is not the episode's ordinal number. Mixing the
            // two caused unrelated TMDB titles/artwork to be attached by number.
            val providerTitle = item.string("name") ?: item.string("title")
            val explicitEpisode = item.string("series_number")?.toIntOrNull()
                ?: item.string("episode_number")?.toIntOrNull()
                ?: item.string("episode")?.toIntOrNull()
                ?: providerTitle?.episodeNumberFromProviderTitle()
            if (item.boolish("is_episode") && command != null && explicitEpisode != null) {
                listOf(MediaItem(
                    "${series.id}:$season:$explicitEpisode", item.string("name") ?: episodeTitle(season, explicitEpisode),
                    series.logo, command, item.string("description"), season, explicitEpisode, portalSeasonId ?: item.string("season_id"),
                    series.portalCategoryId, item.string("id") ?: item.string("episode_id"),
                    episodeAirDate = item.providerEpisodeAirDate(), episodeAddedAtMillis = item.providerEpisodeAddedTime()
                ))
            } else if (numbered.isNotEmpty() && command != null) numbered.map { episode ->
                // This response shape contains only episode numbers. The parent description
                // describes the whole series, so leave episode synopsis empty instead of
                // repeating it on every card.
                MediaItem("${series.id}:$season:$episode", episodeTitle(season, episode), series.logo, command, null, season, episode,
                    portalSeasonId ?: item.string("season_id"), series.portalCategoryId, item.string("id") ?: item.string("episode_id"))
            } else {
                val episode = explicitEpisode
                val id = item.string("id") ?: item.string("episode_id")
                if (id != null && command != null && (episode != null || season != null || item.boolish("is_episode"))) listOf(
                    MediaItem(id, item.string("name") ?: item.string("title") ?: episodeTitle(season, episode), item.string("screenshot_uri") ?: series.logo, command, item.string("description"), season, episode,
                        portalSeasonId ?: item.string("season_id"), series.portalCategoryId, id,
                        episodeAirDate = item.providerEpisodeAirDate(), episodeAddedAtMillis = item.providerEpisodeAddedTime())
                ) else emptyList()
            }
        }
            .map { it.correctKnownProviderEpisodeMapping(series) }
            .distinctBy { it.id }

    /*
     * The provider currently has these two playable records crossed. Keep this
     * repair keyed by series, season, ordinal, and both observed immutable IDs;
     * any catalog replacement automatically falls back to untouched IPTV data.
     */
    private fun MediaItem.correctKnownProviderEpisodeMapping(series: MediaItem): MediaItem {
        val normalizedSeriesTitle = series.title
            .replace(Regex("(?i)\\blatest\\b"), "Latent")
            .substringBefore(" - ")
            .trim()
        if (!normalizedSeriesTitle.equals("India's Got Latent (Hindi)", ignoreCase = true) || seasonNumber != 1) {
            return this
        }
        return when {
            episodeNumber == 5 && portalEpisodeId == "2931155" -> copy(portalEpisodeId = "2931153")
            episodeNumber == 7 && portalEpisodeId == "2931153" -> copy(portalEpisodeId = "2931155")
            else -> this
        }
    }

    /** Fetch only the guide for the channel being played. This mirrors the
     * lightweight Cast4K get_short_epg flow and avoids refreshing a category. */
    suspend fun playingChannelSchedule(
        session: PortalSession,
        item: MediaItem,
        userSelected: Boolean = false,
        forceRefresh: Boolean = false,
        onProviderWait: (Long) -> Unit = {},
        onRequestStarted: () -> Unit = {}
    ): MediaItem = withContext(Dispatchers.IO) {
        if (item.id.isBlank()) return@withContext item
        if (session.profile.portalType == PortalType.XTREAM) {
            val response = xtreamRequest(session.profile, "get_short_epg", streamId = item.id,
                background = !userSelected,
                minimumSpacingMillis = GUIDE_REQUEST_SPACING_MS,
                onProviderWait = onProviderWait, onRequestStarted = onRequestStarted)
            val now = System.currentTimeMillis()
            val entries = response.xtreamEpgEntries()
            if (entries.isEmpty()) {
                val shape = when (response) {
                    is JsonObject -> "object keys=${response.keys.sorted().joinToString()}"
                    is JsonArray -> "array size=${response.size}"
                    else -> response::class.simpleName.orEmpty()
                }
                Log.i("NikTvLiveGuide", "Xtream channel ${item.id}: empty short EPG ($shape)")
            }
            val schedule = entries
                .mapNotNull { node ->
                    val entry = node as? JsonObject ?: return@mapNotNull null
                    val encoded = entry.string("title") ?: return@mapNotNull null
                    val title = encoded.decodeBase64()?.utf8() ?: encoded
                    if (isMissingLiveProgrammeTitle(title)) return@mapNotNull null
                    LiveProgramme(title,
                        entry.programmeTimestamp("start_timestamp", "start_ts", "start_time"),
                        entry.programmeTimestamp("stop_timestamp", "end_timestamp", "stop_ts", "end_ts", "end_time"), now)
                }.filter { it.endTimeMillis == null || it.endTimeMillis > now }
            return@withContext item.withFreshLiveSchedule(schedule, now)
        }
        val warmGuide = guideCache.cached(session.guideCacheKey())
        val warmSchedule = warmGuide?.schedules
            ?.let { it[item.id] ?: it[item.epgChannelId] }.orEmpty()
        if (!forceRefresh && item.withFreshLiveSchedule(warmSchedule, System.currentTimeMillis())
                .currentLiveProgramme(System.currentTimeMillis()) != null) {
            return@withContext item.withFreshLiveSchedule(warmSchedule, System.currentTimeMillis())
        }
        val response = request(
            session.profile,
            session.endpointUrl,
            session,
            authorizedParams(
                session,
                mapOf(
                    "type" to "itv",
                    "action" to "get_short_epg",
                    "ch_id" to item.id,
                    // Match Cast4K's known-good short EPG request. Some
                    // Ministra portals return an empty payload for larger
                    // values even though the channel has programme data.
                    "size" to "5"
                )
            ),
            background = !userSelected,
            onProviderWait = onProviderWait,
            onRequestStarted = onRequestStarted
        )
        val now = System.currentTimeMillis()
        var schedules = response.epgSchedulesByChannel(item.id)
        var schedule = (schedules[item.id] ?: schedules[item.epgChannelId]).orEmpty()
            .filter { it.endTimeMillis == null || it.endTimeMillis > now }
            .sortedBy { it.startTimeMillis ?: Long.MAX_VALUE }

        // Empty per-channel endpoints are common even when the shared guide works.
        // Download it once per profile/interval, then advance cached schedules locally.
        if (item.withFreshLiveSchedule(schedule, now).currentLiveProgramme(now) == null) {
            val refreshExhaustedWindow = warmGuide?.channelWindowExpired(item.id, item.epgChannelId, now) == true
            val cachedSchedule = sharedChannelGuide(session, forceRefresh || refreshExhaustedWindow, userSelected, onProviderWait, onRequestStarted)
                ?.schedules?.let { it[item.id] ?: it[item.epgChannelId] }.orEmpty()
                .filter { it.endTimeMillis == null || it.endTimeMillis > now }
            val fallback = if (item.withFreshLiveSchedule(cachedSchedule, now).currentLiveProgramme(now) != null) cachedSchedule else {
                val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(now))
                val response = try {
                    request(session.profile, session.endpointUrl, session,
                        authorizedParams(session, mapOf("type" to "epg", "action" to "get_simple_data_table",
                            "ch_id" to item.id, "date" to date, "p" to "0")),
                        background = !userSelected, onProviderWait = onProviderWait,
                        onRequestStarted = onRequestStarted)
                } catch (oversized: PortalResponseTooLargeException) {
                    Log.w("NikTvLiveGuide", "Provider returned oversized channel EPG; no full-guide retry")
                    return@withContext item.withFreshLiveSchedule(schedule, now)
                }
                response.epgSchedulesByChannel(item.id)[item.id].orEmpty()
                    .filter { it.endTimeMillis == null || it.endTimeMillis > now }
                    .sortedBy { it.startTimeMillis ?: Long.MAX_VALUE }
            }
            // A short guide can contain tomorrow's rows while the channel table
            // has the current programme. Keep both, but never label a future row as current.
            schedule = (fallback + schedule).distinctBy { Triple(it.title, it.startTimeMillis, it.endTimeMillis) }
                .sortedBy { it.startTimeMillis ?: Long.MAX_VALUE }
            Log.i("NikTvLiveGuide", "Channel ${item.id}: scoped EPG entries=${schedule.size}")
        }
        item.withFreshLiveSchedule(schedule, System.currentTimeMillis())
    }

    private fun JsonObject.providerEpisodeAirDate(): String? =
        listOf("air_date", "release_date", "releasedate")
            .firstNotNullOfOrNull { key ->
                string(key)?.trim()?.takeIf { value ->
                    value.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))
                }
            }

    private fun episodeTitle(season: Int?, episode: Int?): String = when {
        season != null && episode != null -> "Season $season · Episode $episode"
        episode != null -> "Episode $episode"
        else -> "Episode"
    }

    private fun String.episodeNumberFromProviderTitle(): Int? = listOf(
        Regex("(?i)S\\d+[ ._:-]*E(?:P(?:ISODE)?)?[ ._:-]*(\\d+)"),
        Regex("(?i)\\b(?:EPISODE|EP|BONUS)[ ._:#-]*(?:EP)?[ ._:#-]*(\\d+)\\b")
    ).firstNotNullOfOrNull { pattern ->
        pattern.find(this)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private suspend fun authenticateXtream(profile: PortalProfile): PortalSession {
        require(profile.username.isNotBlank()) { "Xtream username is required" }
        require(profile.password.isNotBlank()) { "Xtream password is required" }
        val clean = profile.copy(portalUrl = normalizeXtreamUrl(profile.portalUrl))
        val response = xtreamRequest(clean)
        val user = (response as? JsonObject)?.get("user_info") as? JsonObject
            ?: error("Xtream server did not return user information")
        val authenticated = (user["auth"] as? JsonPrimitive)?.contentOrNull in setOf("1", "true")
        if (!authenticated) error(user.string("message") ?: "Xtream username or password was rejected")
        val status = user.string("status")
        if (status != null && status !in setOf("Active", "active")) error("Xtream account status: $status")
        return PortalSession(clean, "xtream", "${clean.portalUrl}/player_api.php", "", "", "")
    }

    private suspend fun xtreamCategories(session: PortalSession, type: CatalogType): List<Category> {
        val action = when (type) {
            CatalogType.LIVE_TV -> "get_live_categories"
            CatalogType.MOVIES -> "get_vod_categories"
            CatalogType.SERIES -> "get_series_categories"
            CatalogType.RADIO -> return emptyList()
        }
        return xtreamRequest(session.profile, action).array().mapNotNull { node ->
            val o = node as? JsonObject ?: return@mapNotNull null
            val id = o.string("category_id") ?: return@mapNotNull null
            Category(id, o.string("category_name") ?: "Untitled", type, o.boolish("is_adult") || o.boolish("adult"))
        }
    }

    private suspend fun xtreamCatalog(session: PortalSession, category: Category): List<MediaItem> =
        xtreamCatalog(session, category.type, category.id)

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun xtreamCatalog(session: PortalSession, type: CatalogType, categoryId: String?): List<MediaItem> {
        val action = when (type) {
            CatalogType.LIVE_TV -> "get_live_streams"
            CatalogType.MOVIES -> "get_vod_streams"
            CatalogType.SERIES -> "get_series"
            CatalogType.RADIO -> return emptyList()
        }
        val profile = session.profile
        val url = "${profile.portalUrl}/player_api.php".toHttpUrl().newBuilder()
            .addQueryParameter("username", profile.username)
            .addQueryParameter("password", profile.password)
            .addQueryParameter("action", action)
            .apply { categoryId?.let { addQueryParameter("category_id", it) } }
            .build()
        val request = Request.Builder().url(url).header("User-Agent", "NikTV/0.1 Android").header("Accept", "application/json").build()
        return xtreamCatalogCache.get(Triple(profile, type, categoryId)) {
        val requestContext = currentCoroutineContext()
        http.newCall(request).readCancellable { response ->
            if (!response.isSuccessful) error("Xtream server returned HTTP ${response.code}")
            val body = response.body ?: error("Xtream server returned an empty response")
            // Xtream returns the selected category as one response rather than
            // exposing provider-side catalogue pages. Decode the complete
            // sequence so valid media is not silently hidden after item 120.
            json.decodeToSequence<JsonElement>(body.byteStream()).mapNotNull { node ->
            requestContext.ensureActive()
            val o = node as? JsonObject ?: return@mapNotNull null
            val id = o.string("stream_id") ?: o.string("series_id") ?: return@mapNotNull null
            val extension = o.string("container_extension") ?: "mp4"
            val url = when (type) {
                CatalogType.LIVE_TV -> "${profile.portalUrl}/live/${encode(profile.username)}/${encode(profile.password)}/$id.ts"
                CatalogType.MOVIES -> "${profile.portalUrl}/movie/${encode(profile.username)}/${encode(profile.password)}/$id.$extension"
                else -> null
            }
            MediaItem(
                id,
                o.string("name") ?: o.string("title") ?: "Untitled",
                o.string("stream_icon") ?: o.string("cover"),
                url,
                o.string("plot") ?: o.string("description"),
                isAdult = o.boolish("is_adult") || o.boolish("adult"),
                portalCategoryId = o.string("category_id") ?: categoryId,
                liveProgramme = if (type == CatalogType.LIVE_TV) o.liveProgramme() else null,
                channelNumber = o.string("num")?.toIntOrNull(),
                epgChannelId = o.string("epg_channel_id"),
                streamType = o.string("stream_type")
                    ?: o.string("container_extension"),
                catchupAvailable = if (type == CatalogType.LIVE_TV) {
                    o.boolish("tv_archive") ||
                        (o.string("tv_archive_duration")?.toIntOrNull() ?: 0) > 0
                } else null,
                contentLanguage = o.string("language"),
                contentGenres = o.string("genre")?.split(',', '/')?.map(String::trim).orEmpty(),
                externalTmdbId = listOf("tmdb", "tmdb_id", "tmdbid")
                    .firstNotNullOfOrNull { key -> o.string(key)?.toIntOrNull() }
            )
            }.toList()
        }
        }
    }

    private suspend fun xtreamEpisodes(session: PortalSession, series: MediaItem): List<MediaItem> {
        val profile = session.profile
        val response = xtreamRequest(profile, action = "get_series_info", seriesId = series.id) as? JsonObject
            ?: error("Xtream server returned invalid series information")
        val episodes = response["episodes"] ?: error("This series has no episode information")
        return flattenXtreamEpisodes(episodes).mapNotNull { (seasonHint, node) ->
            val id = node.string("id") ?: node.string("episode_id") ?: return@mapNotNull null
            val season = node.string("season")?.toIntOrNull() ?: node.string("season_number")?.toIntOrNull() ?: seasonHint
            val episode = node.string("episode_num")?.toIntOrNull() ?: node.string("episode_number")?.toIntOrNull()
            val extension = node.string("container_extension") ?: "mp4"
            val info = node["info"] as? JsonObject
            MediaItem(
                id = id,
                title = node.string("title") ?: episodeTitle(season, episode),
                logo = info?.string("movie_image") ?: series.logo,
                command = "${profile.portalUrl}/series/${encode(profile.username)}/${encode(profile.password)}/$id.$extension",
                description = info?.string("plot") ?: info?.string("releasedate"),
                seasonNumber = season,
                episodeNumber = episode,
                streamType = extension,
                episodeAirDate = info?.providerEpisodeAirDate() ?: node.providerEpisodeAirDate(),
                episodeAddedAtMillis = node.providerEpisodeAddedTime() ?: info?.providerEpisodeAddedTime()
            )
        }.distinctBy { it.id }.sortedWith(compareBy({ it.seasonNumber ?: 0 }, { it.episodeNumber ?: 0 }, { it.title }))
    }

    private fun flattenXtreamEpisodes(element: JsonElement, seasonHint: Int? = null): List<Pair<Int?, JsonObject>> = when (element) {
        is JsonArray -> element.flatMap { flattenXtreamEpisodes(it, seasonHint) }
        is JsonObject -> {
            if (element.string("id") != null || element.string("episode_id") != null) listOf(seasonHint to element)
            // Sparse episode arrays may be encoded as objects with numeric row indexes.
            // Once a season key is known, those indexes no longer identify a season.
            else element.flatMap { (key, value) -> flattenXtreamEpisodes(value, seasonHint ?: key.toIntOrNull()) }
        }
        else -> emptyList()
    }

    private suspend fun xtreamRequest(profile: PortalProfile, action: String? = null, categoryId: String? = null,
        seriesId: String? = null, streamId: String? = null, background: Boolean = backgroundRequests,
        minimumSpacingMillis: Long = MIN_REQUEST_SPACING_MS, onProviderWait: (Long) -> Unit = {},
        onRequestStarted: () -> Unit = {}): JsonElement {
        val url = "${profile.portalUrl}/player_api.php".toHttpUrl().newBuilder()
            .addQueryParameter("username", profile.username)
            .addQueryParameter("password", profile.password)
            .apply { streamId?.let { addQueryParameter("stream_id", it); addQueryParameter("limit", "24") } }
            .apply { action?.let { addQueryParameter("action", it) }; categoryId?.let { addQueryParameter("category_id", it) }; seriesId?.let { addQueryParameter("series_id", it) } }
            .build()
        val request = Request.Builder().url(url).header("User-Agent", "NikTV/0.1 Android").header("Accept", "application/json").build()
        suspend fun execute(target: Request, allowCompatibility: Boolean): Pair<JsonElement?, HttpUrl?> =
            gatedRequest(target.url.toString(), background, minimumSpacingMillis,
                checkAllowed = { checkRequestAllowed(); checkTrafficCooldown() }, onWait = onProviderWait) {
                checkRequestAllowed()
                onRequestStarted()
                http.newCall(target).readCancellable { response ->
                    val fallback = if (allowCompatibility && response.priorResponse != null)
                        xtreamInfoPortFallback(url, response.request.url, response.code) else null
                    if (fallback != null) null to fallback else {
                        val payload = response.body
                        check((payload?.contentLength() ?: 0L) <= MAX_PORTAL_JSON_BYTES) { "Xtream episode information is too large" }
                        val body = payload?.source()?.let { source ->
                            source.request(MAX_PORTAL_JSON_BYTES + 1L)
                            check(source.buffer.size <= MAX_PORTAL_JSON_BYTES) { "Xtream episode information is too large" }
                            source.buffer.readUtf8()
                        }.orEmpty()
                        if (!response.isSuccessful) {
                            val retry = providerRetryAfterSeconds(response.header("Retry-After"))
                            if (response.code == 429) recordRateLimit(retry, profile)
                            throw PortalHttpException(response.code, retry, "Xtream server returned HTTP ${response.code}",
                                authorizationRejected = portalAuthorizationRejected(body))
                        }
                        check(body.isNotBlank()) { "Xtream server returned an empty response" }
                        check(!portalAuthorizationRejected(body)) { "Authorization failed" }
                        clearRateLimitStrikes()
                        parsePortalResponse(body) to null
                    }
                }
            }
        val (result, compatibilityUrl) = execute(request, true)
        if (result != null) return result
        return requireNotNull(execute(request.newBuilder().url(requireNotNull(compatibilityUrl)).build(), false).first)
    }

    private fun normalizeXtreamUrl(value: String): String = value.trim().trimEnd('/').let {
        (if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it")
            .removeSuffix("/player_api.php")
    }
    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun portalHttpRequest(profile: PortalProfile, endpointUrl: String, session: PortalSession?, params: Map<String, String>): Request {
        val endpoint = endpointUrl.toHttpUrl().newBuilder().apply {
            params.forEach { (key, value) ->
                if (key == "cmd") addEncodedQueryParameter(key, value) else addQueryParameter(key, value)
            }
        }.build()
        cookies.seedPortalCookies(endpoint, profile.macAddress)
        return Request.Builder().url(endpoint)
            .addHeader("User-Agent", "Mozilla/5.0 (QtEmbedded; U; Linux armv7l; en-US)")
            .addHeader("User-Agent", USER_AGENT)
            .header("X-User-Agent", "Model: MAG424; Link: WiFi")
            .header("Language", "en-US")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Referer", portalReferer(endpoint))
            .header("Connection", "keep-alive")
            .apply { session?.let { header("Authorization", "Bearer ${it.token}"); header("X-Token", it.token) } }
            .build()
    }

    private suspend fun requestSharedGuide(session: PortalSession, background: Boolean,
        onProviderWait: (Long) -> Unit, onRequestStarted: () -> Unit
    ): Map<String, List<LiveProgramme>> = gatedRequest(session.endpointUrl, background, MIN_REQUEST_SPACING_MS,
        checkAllowed = ::checkTrafficCooldown, onWait = onProviderWait) {
        onRequestStarted()
        val params = authorizedParams(session, mapOf("type" to "itv", "action" to "get_epg_info", "period" to "1"))
        val maximum = 8L * 1024 * 1024
        val started = System.nanoTime()
        trafficDiagnostics.request(session.profile, params, background, endpoint = session.endpointUrl)
        http.newCall(portalHttpRequest(session.profile, session.endpointUrl, session, params)).readCancellable { response ->
            trafficDiagnostics.request(session.profile, params, background, response.code,
                (System.nanoTime() - started) / 1_000_000L, providerRetryAfterSeconds(response.header("Retry-After")), endpoint = session.endpointUrl)
            val body = response.body ?: error("The provider returned no guide response body")
            if (response.isSuccessful && body.contentLength() > maximum)
                throw PortalResponseTooLargeException("The shared programme guide exceeds the download limit")
            val source = body.source()
            val peek = source.peek()
            peek.request(256)
            val preview = peek.readUtf8(minOf(256L, peek.buffer.size))
            if (!response.isSuccessful || preview.contains("Authorization failed", ignoreCase = true)) {
                val retryAfter = providerRetryAfterSeconds(response.header("Retry-After"))
                    ?: runCatching { parsePortalResponse(preview).payload().string("retry_after")?.toLongOrNull() }.getOrNull()
                if (response.code == 429) recordRateLimit(retryAfter, session.profile)
                throw PortalHttpException(response.code, retryAfter, buildDiagnostic(session.endpointUrl, params,
                    response.code, response.header("Content-Type"), preview, session.profile, session),
                    authorizationRejected = portalAuthorizationRejected(preview))
            }
            if (body.contentLength() > maximum) throw PortalResponseTooLargeException("The shared programme guide exceeds the download limit")
            val bounded = object : java.io.FilterInputStream(source.inputStream()) {
                var count = 0L
                private fun account(size: Int) {
                    if (size > 0) count += size
                    if (count > maximum) throw PortalResponseTooLargeException("The shared programme guide exceeds the download limit")
                }
                override fun read(): Int = super.read().also { if (it >= 0) account(1) }
                override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
                    super.read(bytes, offset, minOf(length.toLong(), maximum - count + 1).toInt()).also(::account)
            }
            bounded.reader(Charsets.UTF_8).use { readStreamingPortalGuide(it, System.currentTimeMillis()) }
                .also { clearRateLimitStrikes() }
        }
    }

    private suspend fun request(
        profile: PortalProfile,
        endpointUrl: String,
        session: PortalSession?,
        params: Map<String, String>,
        background: Boolean = backgroundRequests || params["action"] in setOf("get_short_epg", "get_epg_info"),
        onProviderWait: (Long) -> Unit = {},
        onRequestStarted: () -> Unit = {},
        maximumResponseBytes: Long = MAX_PORTAL_JSON_BYTES
    ): JsonElement = gatedRequest(endpointUrl,
        background = background,
        minimumSpacingMillis = when (params["action"]) {
            "create_link" -> PLAYBACK_LINK_REQUEST_SPACING_MS
            "get_short_epg" -> GUIDE_REQUEST_SPACING_MS
            else -> if (!params["search"].isNullOrBlank()) SEARCH_REQUEST_SPACING_MS else MIN_REQUEST_SPACING_MS
        },
        checkAllowed = { checkRequestAllowed(); checkTrafficCooldown() },
        onWait = onProviderWait
    ) {
        checkRequestAllowed()
        onRequestStarted()
        if (com.nikhil.niktv.BuildConfig.DEBUG && params["action"] in setOf("get_ordered_list", "create_link")) {
            android.util.Log.i("NikTvTransition", "portal_request action=${params["action"]} " +
                "episodeDetail=${params["episode_id"]?.let { it.isNotBlank() && it != "0" } == true}")
        }
        // create_link is the immediate continuation of a user-selected playback
        // lookup. Keep the rolling request budget, but do not add a full second
        // of artificial latency after the preceding episode/movie detail call.
        val started = System.nanoTime()
        trafficDiagnostics.request(profile, params, background, endpoint = endpointUrl)
        http.newCall(portalHttpRequest(profile, endpointUrl, session, params)).readCancellable { response ->
            val responseBody = response.body
            val declaredLength = responseBody?.contentLength() ?: 0L
            if (declaredLength > maximumResponseBytes) {
                throw PortalResponseTooLargeException(
                    "NikTV rejected an unexpectedly large portal response " +
                        "(${declaredLength} bytes) for ${params["action"] ?: "unknown action"}."
                )
            }
            val body = responseBody?.let { payload ->
                val source = payload.source()
                source.request(maximumResponseBytes + 1L)
                if (source.buffer.size > maximumResponseBytes) {
                    throw PortalResponseTooLargeException(
                        "NikTV rejected an unexpectedly large portal response " +
                            "(more than $maximumResponseBytes bytes) for ${params["action"] ?: "unknown action"}."
                    )
                }
                source.buffer.readUtf8()
            }.orEmpty()
            trafficDiagnostics.request(profile, params, background, response.code,
                (System.nanoTime() - started) / 1_000_000L,
                providerRetryAfterSeconds(response.header("Retry-After")), portalAuthorizationRejected(body), endpoint = endpointUrl)
            if (!response.isSuccessful) {
                val retryAfter = providerRetryAfterSeconds(response.header("Retry-After"))
                    ?: runCatching { parsePortalResponse(body).payload().string("retry_after")?.toLongOrNull() }.getOrNull()
                if (response.code == 429) recordRateLimit(retryAfter, profile)
                throw PortalHttpException(
                    response.code,
                    retryAfter,
                    buildDiagnostic(endpointUrl, params, response.code, response.header("Content-Type"), body, profile, session),
                    authorizationRejected = portalAuthorizationRejected(body)
                )
            }
            if (body.isBlank()) {
                error(buildDiagnostic(endpointUrl, params, response.code, response.header("Content-Type"), body, profile, session))
            }
            if (portalAuthorizationRejected(body)) error("Authorization failed")
            try {
                parsePortalResponse(body).also { clearRateLimitStrikes() }
            } catch (error: Exception) {
                throw IllegalStateException(
                    buildDiagnostic(endpointUrl, params, response.code, response.header("Content-Type"), body, profile, session),
                    error
                )
            }
        }
    }

    private fun buildDiagnostic(
        endpointUrl: String,
        params: Map<String, String>,
        status: Int,
        contentType: String?,
        body: String,
        profile: PortalProfile,
        session: PortalSession?
    ): String {
        // Diagnostics must never duplicate an arbitrarily large provider
        // response. In particular, redacting a full catalogue creates several
        // temporary strings and can exhaust the Android heap before parsing
        // even begins.
        val bodyPreview = body.take(MAX_DIAGNOSTIC_BODY_CHARS)
        val safeBody = redact(bodyPreview, profile, session)
        return buildString {
            appendLine("NikTV portal diagnostics")
            appendLine("Endpoint: $endpointUrl")
            appendLine("Request: type=${params["type"] ?: "?"}, action=${params["action"] ?: "?"}")
            appendLine("HTTP status: $status")
            appendLine("Content-Type: ${contentType ?: "not supplied"}")
            appendLine("Response length: ${body.length}")
            appendLine("Response body:")
            append(if (safeBody.isBlank()) "<empty>" else safeBody)
            if (body.length > bodyPreview.length) {
                appendLine()
                append("<truncated ${body.length - bodyPreview.length} characters>")
            }
            if (params["action"] != "handshake" && params["action"] != "get_profile" && authenticationTrace.isNotBlank()) {
                appendLine()
                appendLine()
                append(redact(authenticationTrace, profile, session))
            }
        }
    }

    private fun redact(value: String, profile: PortalProfile, session: PortalSession?): String {
        var safe = value.replace(profile.macAddress, "<redacted-mac>", ignoreCase = true)
            .replace(URLEncoder.encode(profile.macAddress, "UTF-8"), "<redacted-mac>", ignoreCase = true)
        session?.token?.takeIf(String::isNotBlank)?.let { safe = safe.replace(it, "<redacted-token>") }
        safe = safe.replace(
            Regex("\"(password|login|token)\"\\s*:\\s*\"[^\"]*\"", RegexOption.IGNORE_CASE)
        ) { match ->
            val key = match.groupValues[1]
            "\"$key\":\"<redacted>\""
        }
        return safe
    }

    /** Older portals sometimes append debug output or wrap JSON in a JavaScript callback. */
    private fun parsePortalResponse(raw: String): JsonElement {
        val cleaned = raw.trim().removePrefix("\uFEFF")
        runCatching { return json.parseToJsonElement(cleaned) }

        val objectStart = cleaned.indexOf('{')
        val arrayStart = cleaned.indexOf('[')
        val start = listOf(objectStart, arrayStart).filter { it >= 0 }.minOrNull()
        if (start != null) {
            val candidate = extractBalancedJson(cleaned, start)
            if (candidate != null) runCatching { return json.parseToJsonElement(candidate) }
        }

        val preview = cleaned.replace(Regex("[\\r\\n\\t]+"), " ").take(160)
        error("Portal returned an unsupported response: $preview")
    }

    private fun extractBalancedJson(text: String, start: Int): String? {
        val opening = text[start]
        val closing = if (opening == '{') '}' else ']'
        var depth = 0
        var quoted = false
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
            if (quoted) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> quoted = false
                }
            } else {
                when (char) {
                    '"' -> quoted = true
                    opening -> depth++
                    closing -> if (--depth == 0) return text.substring(start, index + 1)
                }
            }
        }
        return null
    }

    private fun normalizePortal(value: String): String {
        val url = value.trim().trimEnd('/').let { if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it" }
        // Keep the path supplied by the user. Discovery handles /c, /stalker_portal and direct PHP URLs.
        return url
    }
    private fun endpointCandidates(portalUrl: String, preferred: String? = null): List<String> {
        val direct = portalUrl.takeIf { it.endsWith(".php", ignoreCase = true) }
        val withoutC = portalUrl.removeSuffix("/c")
        val root = withoutC.removeSuffix("/stalker_portal")
        return buildList {
            preferred?.let(::add)
            direct?.let(::add)
            // Most modern Stalker portals use this endpoint. Probe it first so a
            // normal login does not generate multiple avoidable Cloudflare hits.
            add("$root/stalker_portal/server/load.php")
            add("$root/stalker_portal/portal.php")
            add("$root/server/load.php")
            add("$root/portal.php")
        }.distinct()
    }

    internal fun cooldownDeadlineMillis(): Long? = trafficPrefs.getLong("blocked_until", 0L).takeIf { it > 0L }

    private fun checkTrafficCooldown() {
        val now = System.currentTimeMillis()
        val blockedUntil = trafficPrefs.getLong("blocked_until", 0L)
        if (blockedUntil > now) {
            trafficDiagnostics.blocked(blockedUntil)
            val seconds = ((blockedUntil - now + 999L) / 1000L).coerceAtLeast(1L)
            throw PortalRateLimitCooldownException(seconds, trafficPrefs.getString("cooldown_source", null))
        }
    }

    private fun recordRateLimit(retryAfter: Long?, profile: PortalProfile) = synchronized(TRAFFIC_LOCK) {
        val strikes = (trafficPrefs.getInt("rate_limit_strikes", 0) + 1).coerceAtMost(5)
        val exponential = 30L * (1L shl (strikes - 1))
        val seconds = providerCooldownSeconds(retryAfter, strikes)
        val source = if (retryAfter != null && retryAfter >= exponential) "provider retry delay" else "NikTV retry backoff"
        trafficDiagnostics.cooldown(seconds, retryAfter, profile)
        Log.w("NikTvPortalTraffic", "HTTP 429: cooldownSeconds=$seconds source=$source providerRetrySeconds=$retryAfter")
        trafficPrefs.edit().putInt("rate_limit_strikes", strikes).putString("cooldown_source", source)
            .putLong("blocked_until", maxOf(trafficPrefs.getLong("blocked_until", 0L), System.currentTimeMillis() + seconds * 1000L)).apply()
    }

    private fun clearRateLimitStrikes() = synchronized(TRAFFIC_LOCK) {
        // A successful request clears an expired block, but retain a decreasing strike
        // count so repeated bursts do not immediately return to the shortest cooldown.
        if (trafficPrefs.getLong("blocked_until", 0L) > System.currentTimeMillis()) return@synchronized
        val strikes = trafficPrefs.getInt("rate_limit_strikes", 0)
        trafficPrefs.edit().putLong("blocked_until", 0L).putInt("rate_limit_strikes", (strikes - 1).coerceAtLeast(0)).apply()
    }

    private fun endpointKey(profile: PortalProfile): String = "endpoint_" + sha1(profile.portalUrl + "|" + profile.macAddress).take(20)
    private fun String.pathForMessage(): String = runCatching { toHttpUrl().encodedPath }.getOrDefault(this)
    private fun portalReferer(endpoint: HttpUrl): String = endpoint.newBuilder()
        .encodedPath(endpoint.encodedPath.substringBefore("server/load.php") + "c/")
        .query(null)
        .build()
        .toString()
    private fun normalizeMac(value: String): String {
        val hex = value.filter(Char::isLetterOrDigit).uppercase()
        require(hex.length == 12) { "MAC address must contain 12 hexadecimal characters" }
        return hex.chunked(2).joinToString(":")
    }
    private fun isSeriesCategory(title: String): Boolean {
        val normalized = title.uppercase()
        return listOf("SERIES", "TV SHOW", "TV SERIAL", "WEB SERIES", "NATOK").any(normalized::contains)
    }
    private fun portalAssetUrl(session: PortalSession, value: String?): String? {
        val asset = value?.trim()?.takeIf(String::isNotBlank) ?: return null
        if (asset.startsWith("http://") || asset.startsWith("https://")) return asset
        return runCatching { session.profile.portalUrl.toHttpUrl().resolve(asset)?.toString() }.getOrNull() ?: asset
    }
    private fun authorizedParams(session: PortalSession, specific: Map<String, String>) = specific + mapOf(
        "auth_second_step" to "1", "not_valid_token" to "0", "metrics" to session.metrics,
        "hw_version" to HW_VERSION, "hw_version_2" to session.hardwareVersion2,
        "timestamp" to epochSeconds(), "api_signature" to API_SIGNATURE, "JsHttpRequest" to "1-xml"
    )

    private fun createDeviceIdentity(profile: PortalProfile): DeviceIdentity {
        val mac = profile.macAddress
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        val serialPrefix = when (Build.VERSION.SDK_INT) {
            24 -> "032016J0"; 25 -> "022017J0"; 26 -> "012018J0"; 27 -> "022018J0"
            28 -> "032019J0"; 29 -> "042020J0"; 30 -> "052021J0"; 31 -> "062021J0"
            32 -> "072022J0"; 33 -> "082023J0"; 34 -> "092024J0"; 35 -> "102025J0"
            else -> "999999J0"
        }
        val decimalId = runCatching { BigInteger(androidId, 16).toString(10).take(5) }.getOrDefault("00000")
        val serial = profile.serialNumber.trim().takeIf(String::isNotBlank) ?: (serialPrefix + decimalId)
        val isTv = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        val stbType = if (isTv) "MAG424" else "ANDROID"
        val clientType = if (isTv) "STB" else "ANDROID"
        val metrics = buildJsonObject {
            put("mac", mac); put("sn", serial); put("model", if (isTv) "MAG424" else Build.MODEL)
            put("type", clientType); put("uid", ""); put("random", sha1(UUID.randomUUID().toString()))
        }.toString()
        return DeviceIdentity(serial, stbType, clientType, metrics, sha1(Build.MANUFACTURER + Build.MODEL + Build.DEVICE))
    }
    private fun sha1(value: String): String = MessageDigest.getInstance("SHA-1").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun epochSeconds() = (System.currentTimeMillis() / 1000).toString()
    private fun JsonElement.payload(): JsonElement = (this as? JsonObject)?.get("js") ?: this
    private fun JsonElement.array(): List<JsonElement> = when (this) { is JsonArray -> this; is JsonObject -> values.firstOrNull { it is JsonArray } as? JsonArray ?: emptyList(); else -> emptyList() }
    private fun JsonElement.arrayFromData(): List<JsonElement> = ((this as? JsonObject)?.get("data") ?: this).array()
    private fun JsonElement.xtreamEpgEntries(): List<JsonElement> = when (this) {
        is JsonArray -> this
        is JsonObject -> {
            val container = listOf("epg_listings", "listings", "data", "epg")
                .firstNotNullOfOrNull { key -> this[key] }
            when (container) {
                is JsonArray -> container
                is JsonObject -> container.values.firstOrNull { it is JsonArray } as? JsonArray ?: emptyList()
                else -> emptyList()
            }
        }
        else -> emptyList()
    }
    private fun JsonElement.string(key: String): String? = (this as? JsonObject)?.string(key)
    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.programmeTimestamp(vararg keys: String): Long? = keys.firstNotNullOfOrNull { key ->
        string(key)?.toLongOrNull()?.takeIf { it > 0 }?.let { raw ->
            if (raw < 10_000_000_000L) raw * 1_000L else raw
        }
    }
    private fun JsonObject.boolish(key: String): Boolean = string(key)?.lowercase() in setOf("1", "true", "yes")
    private fun JsonObject.liveProgramme(allowGenericTitle: Boolean = false): LiveProgramme? {
        val nested = listOf("now_playing", "current_program", "current_programme", "epg")
            .asSequence()
            .mapNotNull { key -> this[key] }
            .mapNotNull { value -> when (value) {
                is JsonObject -> value
                is JsonArray -> value.firstOrNull() as? JsonObject
                else -> null
            } }
            .firstOrNull()
        val source = nested ?: this
        // Channel rows also have `name`/`title`; those are not programme names.
        val titleKeys = if (source !== this || allowGenericTitle) {
            listOf("program_name", "programme_name", "title", "name", "cur_playing", "playing")
        } else {
            listOf("program_name", "programme_name", "cur_playing", "playing")
        }
        val title: String = (titleKeys
            .firstNotNullOfOrNull { key -> source.string(key)?.takeIf(String::isNotBlank) }
            ?: if (source !== this) string("cur_playing")?.takeIf(String::isNotBlank) else null)
            ?: return null
        if (isMissingLiveProgrammeTitle(title)) return null
        return LiveProgramme(
            title = title,
            startTimeMillis = source.programmeTimestamp("start_timestamp", "start_ts", "start_time"),
            endTimeMillis = source.programmeTimestamp("stop_timestamp", "end_timestamp", "stop_ts", "end_ts", "end_time"),
            observedAtMillis = System.currentTimeMillis()
        )
    }

    private fun JsonElement.epgSchedulesByChannel(defaultChannelId: String? = null): Map<String, List<LiveProgramme>> {
        val root = payload()
        val data = (root as? JsonObject)?.get("data") ?: root
        val result = linkedMapOf<String, MutableList<LiveProgramme>>()
        fun add(channelId: String?, node: JsonElement) {
            val objectNode = node as? JsonObject ?: return
            val id = (objectNode.string("ch_id") ?: objectNode.string("channel_id") ?: channelId)?.takeIf(String::isNotBlank)
                ?: defaultChannelId?.takeIf(String::isNotBlank)
                ?: return
            val programme = objectNode.liveProgramme(allowGenericTitle = true) ?: return
            result.getOrPut(id) { mutableListOf() }.add(programme)
        }
        when (data) {
            is JsonObject -> {
                val directEntries = data["programs"] as? JsonArray ?: data["epg"] as? JsonArray
                if (directEntries != null) {
                    directEntries.forEach { add(data.string("ch_id") ?: data.string("channel_id"), it) }
                } else if (data.liveProgramme(allowGenericTitle = true) != null) {
                    add(data.string("ch_id") ?: data.string("channel_id"), data)
                } else data.forEach { (channelKey, value) ->
                    when (value) {
                        is JsonArray -> value.forEach { node ->
                            val o = node as? JsonObject
                            add(o?.string("ch_id") ?: o?.string("channel_id") ?: channelKey, node)
                        }
                        is JsonObject -> {
                            val entries = value["data"] as? JsonArray
                                ?: value["programs"] as? JsonArray
                                ?: value["epg"] as? JsonArray
                            if (entries != null) entries.forEach {
                                add(value.string("ch_id") ?: value.string("channel_id") ?: channelKey, it)
                            }
                            else add(value.string("ch_id") ?: value.string("channel_id") ?: channelKey, value)
                        }
                        else -> Unit
                    }
                }
            }
            is JsonArray -> data.forEach { node ->
                val o = node as? JsonObject ?: return@forEach
                val channelId = o.string("ch_id") ?: o.string("channel_id") ?: defaultChannelId
                // Ministra/Cast4K-style get_epg_info responses commonly return
                // one channel object containing an `epg`/`programs` array.
                // Previously we tried to parse that wrapper as one programme,
                // which discarded the complete upcoming schedule.
                val entries = o["data"] as? JsonArray
                    ?: o["programs"] as? JsonArray
                    ?: o["epg"] as? JsonArray
                if (entries != null) entries.forEach { add(channelId, it) }
                else add(channelId, o)
            }
            else -> Unit
        }
        return result.mapValues { (_, values) -> values.distinct().sortedBy { it.startTimeMillis } }
    }
    companion object {
        private val TRAFFIC_LOCK = Any()
        private val REQUEST_GATES = PortalRequestGatePool()
        private const val MAX_DIAGNOSTIC_BODY_CHARS = 16_384
        private const val MAX_PORTAL_JSON_BYTES = 32L * 1024L * 1024L
        internal fun rankMovieDetailCommands(
            selectedId: String,
            selectedTitle: String,
            details: List<VodDetailCandidate>
        ): List<String> {
            val targetTokens = selectedTitle.vodIdentityTokens()
            val targetYear = selectedTitle.vodYear()
            val targetLanguages = targetTokens.intersect(VOD_LANGUAGE_TOKENS)
            return details.mapNotNull { detail ->
                val title = detail.title ?: return@mapNotNull null
                val tokens = title.vodIdentityTokens()
                if (tokens.isEmpty() || targetTokens.isEmpty()) return@mapNotNull null
                val overlap = targetTokens.intersect(tokens).size.toDouble() / targetTokens.union(tokens).size
                val detailYear = title.vodYear()
                val detailLanguages = tokens.intersect(VOD_LANGUAGE_TOKENS)
                val score = (overlap * 1000).toInt() +
                    (if (detail.id == selectedId || detail.movieId == selectedId) 120 else 0) +
                    (if (targetYear != null && detailYear == targetYear) 260 else if (targetYear != null && detailYear != null) -400 else 0) +
                    (if (targetLanguages.isNotEmpty() && detailLanguages == targetLanguages) 300 else if (targetLanguages.isNotEmpty()) -300 else 0)
                if (score >= 600) detail to score else null
            }.sortedByDescending { it.second }
                .flatMap { (detail, _) ->
                    listOfNotNull(detail.command?.takeIf(String::isNotBlank), "/media/file_${detail.id}.mpg")
                }
                .distinct()
                .take(5)
        }

        internal fun episodePlaybackCommands(
            movieId: String,
            episodeId: String?,
            originalCommand: String,
            details: List<JsonObject>
        ): List<String> {
            fun JsonObject.value(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
            // An episode can contain multiple quality/language files. Their
            // series_id identifies the episode, while video_id identifies the
            // show. Require both before using several returned file rows.
            val scopedFiles = details.filter { row ->
                !episodeId.isNullOrBlank() && row.value("is_file")?.lowercase() in setOf("1", "true", "yes") &&
                    row.value("series_id") == episodeId && row.value("video_id") == movieId
            }
            // A provider can ignore the episode filter and return just one file
            // from another episode. Only unscoped legacy rows can stand in for it.
            val legacy = details.filter { row ->
                val video = row.value("video_id")?.takeUnless { it.isBlank() || it == "0" }
                val episode = row.value("series_id")?.takeUnless { it.isBlank() || it == "0" }
                (video == null || video == movieId) && (episode == null || episode == episodeId)
            }
            val legacyDetail = legacy.firstOrNull { it.value("id") == episodeId } ?: legacy.singleOrNull()
            val selected = scopedFiles.ifEmpty { listOfNotNull(legacyDetail) }
            return selected.mapNotNull { row -> row.value("id")?.let { "/media/file_$it.mpg" } }
                .distinct().ifEmpty { listOf(originalCommand) }
        }

        internal fun moviePlaybackCommands(
            itemId: String,
            originalCommand: String,
            detailCommands: List<String>
        ): List<String> {
            val fileCommand = "/media/file_$itemId.mpg"
            return (detailCommands + listOf(
                fileCommand,
                "ffmpeg $fileCommand",
                originalCommand,
                "ffmpeg $originalCommand"
            )).filter(String::isNotBlank).distinct()
        }

        private val VOD_LANGUAGE_TOKENS = setOf("hindi", "english", "tamil", "telugu", "kannada", "malayalam", "punjabi", "bengali")

        private const val USER_AGENT = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Mobile Safari/533.3"
        private const val MAG_VER = "ImageDescription: 2.20.02-pub-424; ImageDate: Fri May 8 15:39:55 UTC 2020; PORTAL version: 5.6.2; API Version: JS API version: 343; STB API version: 146; Player Engine version: 0x588"
        private const val HW_VERSION = "1.7-BD-00"
        private const val API_SIGNATURE = "262"
        private const val MIN_REQUEST_SPACING_MS = 1_000L
        private const val SEARCH_REQUEST_SPACING_MS = 3_000L
        private const val GUIDE_REQUEST_SPACING_MS = 250L
        private const val PLAYBACK_LINK_REQUEST_SPACING_MS = 150L
    }

    private data class DeviceIdentity(val serial: String, val stbType: String, val clientType: String, val metrics: String, val hardwareVersion2: String)

    private class PortalCookieJar : CookieJar {
        private val stored = mutableMapOf<String, Cookie>()

        @Synchronized
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            cookies.forEach { cookie -> stored[cookieKey(cookie)] = cookie }
        }

        @Synchronized
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            stored.entries.removeAll { it.value.expiresAt < now }
            return stored.values.filter { it.matches(url) }
        }

        @Synchronized
        fun seedPortalCookies(url: HttpUrl, mac: String) {
            put(url, "mac", mac)
            put(url, "stb_lang", "en")
            put(url, "timezone", "America/Toronto")
        }

        private fun put(url: HttpUrl, name: String, value: String) {
            val cookie = Cookie.Builder().name(name).value(value).domain(url.host).path("/").build()
            stored[cookieKey(cookie)] = cookie
        }

        private fun cookieKey(cookie: Cookie) = "${cookie.domain}|${cookie.path}|${cookie.name}"
    }
}

internal data class VodDetailCandidate(
    val id: String,
    val movieId: String?,
    val title: String?,
    val command: String? = null
)

private fun String.vodYear(): Int? = Regex("\\b(?:19|20)\\d{2}\\b").find(this)?.value?.toIntOrNull()

private fun String.vodSearchTitle(): String = substringBefore(" - ")
    .replace(Regex("\\([^)]*\\)"), " ")
    .replace(Regex("\\b(?:4k|uhd|hdr|2160p|1080p|720p)\\b", RegexOption.IGNORE_CASE), " ")
    .trim().replace(Regex("\\s+"), " ")

private fun String.vodIdentityTokens(): Set<String> = lowercase()
    .substringBefore(" - ")
    .replace(Regex("\\b(?:4k|uhd|hdr|2160p|1080p|720p|bluray|webrip|web.?dl|x26[45]|h26[45]|hevc|aac|atmos)\\b"), " ")
    .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
    .trim().split(Regex("\\s+")).filter(String::isNotBlank).toSet()

internal class PortalPlaybackCommandRejectedException(message: String) : IllegalStateException(message)

internal class PortalHttpException(
    val statusCode: Int,
    val retryAfterSeconds: Long?,
    message: String,
    val authorizationRejected: Boolean = false
) : IllegalStateException(message)

/** A gateway's generic forbidden HTML is not evidence of an expired portal token. */
internal fun portalAuthorizationRejected(body: String): Boolean {
    if (rejectedAuthorizationMessage(body)) return true
    val root = runCatching { Json.parseToJsonElement(body) }.getOrNull() ?: return false
    return portalAuthorizationRejected(root)
}

private fun rejectedAuthorizationMessage(value: String) = value.trim().trimEnd('.', '!').lowercase(java.util.Locale.ROOT) in
    setOf("authorization failed", "token expired", "invalid token")

private fun portalAuthorizationRejected(root: JsonElement): Boolean {
    val payload = (root as? JsonObject)?.get("js") ?: root
    return when (payload) {
        is JsonPrimitive -> rejectedAuthorizationMessage(payload.contentOrNull.orEmpty())
        is JsonObject -> listOf("error", "message").any { rejectedAuthorizationMessage((payload[it] as? JsonPrimitive)?.contentOrNull.orEmpty()) }
        else -> false
    }
}

private class PortalRateLimitCooldownException(val remainingSeconds: Long, source: String? = null) :
    IllegalStateException(portalCooldownMessage(remainingSeconds, source != "NikTV retry backoff"))

internal fun portalSearchRetryAfterSeconds(error: Exception): Long? = when (error) {
    is PortalRateLimitCooldownException -> error.remainingSeconds
    is PortalHttpException -> error.retryAfterSeconds?.takeIf { error.statusCode == 429 || error.statusCode == 503 }
        ?: 30L.takeIf { error.statusCode == 429 }
    else -> null
}

internal fun isTransientPortalSearchFailure(error: Exception): Boolean =
    error is java.io.IOException || error is PortalHttpException && error.statusCode in 500..599

/** Top-level VOD containers often include an episode_id sentinel of zero. */
internal fun isPortalEpisodeRow(isEpisode: Boolean, episodeId: String?): Boolean =
    isEpisode || (episodeId?.toLongOrNull()?.let { it > 0L } == true)

private class PortalResponseTooLargeException(message: String) : IllegalStateException(message)
