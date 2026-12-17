package com.nikhil.niktv.sports

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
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

/** A browse adapter only. Each source retains its resolver, transport contracts and cache. */
internal class SportsUnifiedRepository(
    private val sources: Map<SportsCatalogueSource, SportsCatalogueRepository>,
    private val enabled: () -> Set<SportsCatalogueSource>,
) : SportsCatalogueRepository {
    override val transport: SportsTransport = SportsHttpTransport()
    override val servers = sources[SportsCatalogueSource.CRICFY]?.servers ?: MutableStateFlow(SportsServersState())
    val failures = MutableStateFlow<Map<SportsCatalogueSource, String>>(emptyMap())
    private val retained = ConcurrentHashMap<String, List<Any>>()
    private val loadedAt = ConcurrentHashMap<String, Long>()
    private var lastEvents = emptyList<SportsEvent>()
    private var flixChannels = emptyList<SportsChannel>()
    private val flixGroups = ConcurrentHashMap<String, String>()
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> collect(kind: String, refresh: Boolean, fetch: suspend (SportsCatalogueSource, SportsCatalogueRepository) -> List<T>): List<T> = supervisorScope {
        val rows = enabled().mapNotNull { source -> sources[source]?.let { source to it } }.map { (source, repository) -> async {
            val key = "${source.name}:$kind"
            try {
                if (!refresh && !sportsCatalogueNeedsRefresh(loadedAt[key], System.currentTimeMillis())) {
                    retained[key]?.let { return@async it as List<T> }
                }
                val found = fetch(source, repository)
                ensureActive()
                retained[key] = found
                loadedAt[key] = System.currentTimeMillis()
                synchronized(failures) { failures.value = failures.value - source }
                found
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                loadedAt.remove(key)
                synchronized(failures) { failures.value = failures.value + (source to "${source.label()} is unavailable; other sources remain available.") }
                retained[key].orEmpty() as List<T>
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
            if (refresh || flixChannels.isEmpty()) flixCategories(repository, refresh)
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
    override suspend fun selectServer(base: String?) { sources[SportsCatalogueSource.CRICFY]?.takeIf { SportsCatalogueSource.CRICFY in enabled() }?.selectServer(base) }
}
