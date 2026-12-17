package com.nikhil.niktv.sports

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.nikhil.niktv.data.UserScope
import java.util.concurrent.ConcurrentHashMap
import java.util.Base64

internal fun SportsCatalogueSource.label() = when (this) {
    SportsCatalogueSource.CRICFY -> "Cricfy"
    SportsCatalogueSource.PLAYFY -> "Playfy"
    SportsCatalogueSource.FLIXQUEST_LIVE -> "FlixQuest Live"
}
internal fun sportsOrigin(catalogue: String, slug: String = ""): SportsCatalogueSource =
    SportsCatalogueSource.entries.firstOrNull { it.name == catalogue } ?: when {
        slug.startsWith("playfy-") -> SportsCatalogueSource.PLAYFY
        slug.startsWith("fql-") -> SportsCatalogueSource.FLIXQUEST_LIVE
        else -> SportsCatalogueSource.CRICFY
    }
internal fun sportsOrigin(channel: SportsChannel) = sportsOrigin(channel.catalogue.ifBlank { channel.playlist?.catalogue.orEmpty() }, channel.slug)
internal fun sportsOrigin(category: SportsCategory) = sportsOrigin(category.catalogue,
    if (category.id.startsWith("playfy-")) "playfy-" else if (category.id in setOf("awash", "abay", "ganga", "kaveri") || category.id.startsWith("hub-flix-")) "fql-" else "")

/** Only listing metadata survives Sports activity recreation. Never cache resolved streams here.
 * Keep one viewer/region and at most one snapshot per source and listing kind. */
internal class SportsTileCache(val now: () -> Long = System::currentTimeMillis) {
    data class Snapshot(val fetchedAt: Long, val rows: List<Any>)
    val snapshots = ConcurrentHashMap<String, Snapshot>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    fun lock(key: String) = locks.getOrPut(key) { Mutex() }
    companion object {
        private var scope: Pair<UserScope?, String>? = null
        private var current = SportsTileCache()
        @Synchronized fun forViewer(owner: UserScope?, region: String): SportsTileCache {
            val next = owner to region
            if (next != scope) {
                scope = next
                current = SportsTileCache()
            }
            return current
        }
    }
}

/** A browse adapter only. Each source retains its resolver, transport contracts and cache. */
internal class SportsUnifiedRepository(
    private val sources: Map<SportsCatalogueSource, SportsCatalogueRepository>,
    private val cache: SportsTileCache = SportsTileCache(),
    private val enabled: () -> Set<SportsCatalogueSource>,
) : SportsCatalogueRepository {
    override val transport: SportsTransport = SportsHttpTransport()
    override val servers = sources[SportsCatalogueSource.CRICFY]?.servers ?: MutableStateFlow(SportsServersState())
    val failures = MutableStateFlow<Map<SportsCatalogueSource, String>>(emptyMap())
    fun lastFetch(tab: SportsTab): Long? {
        val kind = if (tab == SportsTab.EVENTS) "events" else "categories"
        return enabled().mapNotNull { cache.snapshots["${it.name}:$kind"]?.fetchedAt }.minOrNull()
    }
    private var lastEvents = emptyList<SportsEvent>()
    private var flixCheckedAt: Long? = null
    private var flixChannels = emptyList<SportsChannel>()
    private val flixGroups = ConcurrentHashMap<String, String>()
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> collect(kind: String, refresh: Boolean, fetch: suspend (SportsCatalogueSource, SportsCatalogueRepository) -> List<T>): List<T> = supervisorScope {
        val rows = enabled().mapNotNull { source -> sources[source]?.let { source to it } }.map { (source, repository) -> async {
            val key = "${source.name}:$kind"
            cache.lock(key).withLock {
                val previous = cache.snapshots[key]
                try {
                    val result = if (!refresh && previous != null &&
                        !sportsCatalogueNeedsRefresh(previous.fetchedAt, cache.now())) previous.rows as List<T>
                    else {
                        val found = fetch(source, repository)
                        ensureActive()
                        cache.snapshots[key] = SportsTileCache.Snapshot(cache.now(), found)
                        found
                    }
                    synchronized(failures) { failures.value = failures.value - source }
                    result
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    // Never silently present old listings as a successful refresh.
                    synchronized(failures) { failures.value = failures.value + (source to "${source.label()} could not refresh. Listings may be out of date.") }
                    previous?.takeIf { cache.now() - it.fetchedAt in 0 until 600_000 }?.rows.orEmpty() as List<T>
                }
            }
        } }.awaitAll().flatten()
        if (rows.isEmpty() && enabled().isNotEmpty() && failures.value.keys.containsAll(enabled()))
            throw SportsException("Sources could not be updated. Existing data is retained; use Refresh to retry.")
        rows
    }
    override suspend fun events(refresh: Boolean): List<SportsEvent> = collect("events", refresh) { source, repository ->
        repository.events(refresh).map { it.copy(catalogue = source.name) }
    }.distinctBy { it.catalogue to it.slug }.also { lastEvents = it }
    // Event categories come from the events already fetched, avoiding another provider request.
    override suspend fun eventFilters(refresh: Boolean) = lastEvents.map { SportsEventFilter(it.sport, it.sport) }.filter { it.title.isNotBlank() }.distinctBy { it.title }
    override suspend fun categories(refresh: Boolean): List<SportsCategory> = collect("categories", refresh) { source, repository ->
        if (source != SportsCatalogueSource.FLIXQUEST_LIVE) repository.categories(refresh).map { it.copy(catalogue = source.name) }
        else flixCategories(repository, refresh)
    }.distinctBy { it.catalogue to it.id }
    private suspend fun flixCategories(repository: SportsCatalogueRepository, refresh: Boolean): List<SportsCategory> {
        val source = SportsCatalogueSource.FLIXQUEST_LIVE
        val channels = repository.channels(refresh = refresh).map { it.copy(catalogue = source.name, playlist = it.playlist?.copy(catalogue = source.name)) }
        flixChannels = channels
        flixCheckedAt = cache.now()
        return channels.groupBy { it.group.ifBlank { it.category }.ifBlank { "Live TV" } }.map { (group, rows) ->
            val id = "hub-flix-" + Base64.getUrlEncoder().withoutPadding().encodeToString(group.toByteArray(Charsets.UTF_8))
            flixGroups[id] = group
            SportsCategory(id, group, rows.firstOrNull { it.image.isNotBlank() }?.image.orEmpty(), catalogue = source.name)
        }
    }
    override suspend fun channels(category: SportsCategory, refresh: Boolean): List<SportsChannel> {
        val source = sportsOrigin(category)
        requireEnabled(source)
        val repository = sources.getValue(source)
        if (category.id.startsWith("hub-flix-")) {
            if (refresh || sportsCatalogueNeedsRefresh(flixCheckedAt, cache.now())) flixCategories(repository, refresh)
            val group = flixGroups[category.id] ?: runCatching { String(Base64.getUrlDecoder().decode(category.id.removePrefix("hub-flix-"))) }.getOrNull()
                ?: throw SportsException("This channel category is unavailable. Refresh Channels.")
            return flixChannels.filter { it.group.ifBlank { it.category }.ifBlank { "Live TV" } == group }
        }
        return repository.channels(category, refresh).map { it.copy(catalogue = source.name, playlist = it.playlist?.copy(catalogue = source.name)) }
    }
    override suspend fun detail(slug: String, refresh: Boolean): SportsChannelDetail {
        val source = sportsOrigin("", slug)
        requireEnabled(source)
        return sources.getValue(source).detail(slug, refresh).let { detail ->
            detail.copy(related = detail.related.map { it.copy(catalogue = source.name) })
        }
    }
    private fun requireEnabled(source: SportsCatalogueSource) {
        if (source !in enabled()) throw SportsException("${source.label()} is disabled for this profile or excluded by the source filter.")
    }
    override suspend fun checkServers() { sources[SportsCatalogueSource.CRICFY]?.takeIf { SportsCatalogueSource.CRICFY in enabled() }?.checkServers() }
    override suspend fun selectServer(base: String?) {
        val source = SportsCatalogueSource.CRICFY
        requireEnabled(source)
        sources.getValue(source).selectServer(base)
        for (kind in listOf("events", "categories")) {
            val key = "${source.name}:$kind"
            cache.lock(key).withLock { cache.snapshots.remove(key) }
        }
    }
}
