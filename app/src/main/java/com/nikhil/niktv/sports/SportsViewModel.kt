package com.nikhil.niktv.sports

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SportsState(
    val unified: Boolean = false,
    val allowedSources: Set<SportsCatalogueSource> = emptySet(),
    val selectedSources: Set<SportsCatalogueSource> = emptySet(),
    val highlightsEnabled: Boolean = true,
    val events: List<SportsEvent> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val event: SportsEvent? = null,
    val streams: List<SportsStream> = emptyList(),
    val loadingStreams: Boolean = false,
    val autoPlay: Boolean = false,
    val streamError: String? = null,
    val resolving: Int? = null,
    val playing: SportsStream? = null,
    val playingIndex: Int? = null,
    val playback: SportsPlaybackSession = SportsPlaybackSession(),
    val lastCheckedAt: Long? = null,
    val tab: SportsTab = SportsTab.EVENTS,
    val filters: List<SportsEventFilter> = emptyList(),
    val channels: List<SportsChannel> = emptyList(),
    val categories: List<SportsCategory> = emptyList(),
    val collection: SportsCategory? = null,
    val collectionChannels: List<SportsChannel> = emptyList(),
    val channel: SportsChannel? = null,
    val detail: SportsChannelDetail = SportsChannelDetail(),
    val favourites: List<SportsChannel> = emptyList(),
    val favouritesOnly: Boolean = false,
    val customPlaylists: List<SportsCategory> = emptyList(),
    val libraryError: String? = null,
    val importing: Boolean = false,
    val restoreBrowseFocus: Boolean = false,
    val channelFlags: Map<String, SportsChannelFlag> = emptyMap(),
    val availabilityFilter: SportsAvailabilityFilter = SportsAvailabilityFilter.ALL,
    val source: SportsCatalogueSource = SportsCatalogueSource.CRICFY,
) {
    val navigationIndex: Int? get() = resolving ?: playingIndex
    val selected: SportsChannel? get() = channel ?: event?.asChannel()
    val route: String get() = selected?.let { "detail:${it.key}" } ?: browseRoute
    val browseRoute: String get() = if (favouritesOnly) "favourites:${tab.name}" else collection?.let { "collection:${it.id}" } ?: "tab:${tab.name}"
}

internal class SportsViewModel @JvmOverloads constructor(
    application: Application,
    val source: SportsCatalogueSource = SportsCatalogueSource.CRICFY,
    val unified: Boolean = false,
    private val catalogue: SportsCatalogueRepository? = null,
) : AndroidViewModel(application) {
    private val users = com.nikhil.niktv.data.UserSyncStore.get(application)
    private val owner = users.selectedScope.value
    private fun permittedSources() = SportsHubPreferences.allowed(com.nikhil.niktv.data.ProfilePortalAccess.hidden(getApplication(), owner))
    private var sourceFilter = if (unified) SportsHubPreferences.choose(permittedSources(), SportsHubPreferences.selected(application, owner)) else emptySet()
    private fun activeSources(): Set<SportsCatalogueSource> = permittedSources().let { allowed -> SportsHubPreferences.choose(allowed, sourceFilter) }
    private val sourceRepositories: Map<SportsCatalogueSource, SportsCatalogueRepository> = mapOf(
        SportsCatalogueSource.CRICFY to SportsRepository(country = { sportsDeviceCountry(application) }, endpointStore = SportsEndpointPreferences(application)),
        SportsCatalogueSource.PLAYFY to PlayfyRepository(country = { sportsDeviceCountry(application) }, endpointStore = SportsEndpointPreferences(application, "playfy_catalogue_endpoints_v1")),
        SportsCatalogueSource.FLIXQUEST_LIVE to FlixQuestLiveRepository(playlist = { withContext(Dispatchers.IO) { application.assets.open("flixquest-live/ganga.m3u").bufferedReader().use { it.readText() } } }))
    private val repository: SportsCatalogueRepository = catalogue ?: if (unified) SportsUnifiedRepository(sourceRepositories,
        SportsTileCache.forViewer(owner, sportsDeviceCountry(application)), ::activeSources) else sourceRepositories.getValue(source)
    val servers = repository.servers
    private var serverCheckJob: Job? = null
    private val webResolver = SportsWebResolver(application, source.storagePrefix)
    private val resolver = SportsStreamResolver(repository.transport, webResolver::resolve)
    private val library = SportsLibraryStore(application, source.storagePrefix)
    private val availability = SportsAvailabilityStore(application, source.storagePrefix)
    private val libraries = if (unified) SportsCatalogueSource.entries.associateWith { SportsLibraryStore(application, it.storagePrefix) } else mapOf(source to library)
    private val availabilityStores = if (unified) SportsCatalogueSource.entries.associateWith { SportsAvailabilityStore(application, it.storagePrefix) } else mapOf(source to availability)
    private fun libraryFor(channel: SportsChannel) = libraries[sportsOrigin(channel)] ?: library
    private fun libraryFor(category: SportsCategory) = libraries[sportsOrigin(category)] ?: library
    private fun availabilityFor(channel: SportsChannel) = availabilityStores[sportsOrigin(channel)] ?: availability
    private fun favourites() = if (!unified) library.favourites() else activeSources().flatMap { provider -> libraries.getValue(provider).favourites().map { it.copy(catalogue = provider.name, playlist = it.playlist?.copy(catalogue = provider.name)) } }
    private fun playlists() = if (!unified) library.playlists() else activeSources().flatMap { provider -> libraries.getValue(provider).playlists().map { it.copy(catalogue = provider.name) } }
    private fun flags() = if (!unified) availability.flags() else activeSources().flatMap { availabilityStores.getValue(it).flags().entries }.associate { it.key to it.value }
    private fun visibleTabs(): List<SportsTab> {
        val access = com.nikhil.niktv.data.ProfilePortalAccess
        val hidden = access.hidden(getApplication(), owner)
        return visibleSportsTabs(access.blocked(hidden, access.HUB),
            hasCatalogue = SportsHubPreferences.allowed(hidden).isNotEmpty(),
            highlights = access.CRICBUZZ !in hidden)
    }
    private fun highlightsEnabled() = com.nikhil.niktv.data.ProfilePortalAccess.CRICBUZZ !in com.nikhil.niktv.data.ProfilePortalAccess.hidden(getApplication(), owner)
    private val mutable = MutableStateFlow(SportsState(source = source, unified = unified,
        allowedSources = if (unified) permittedSources() else setOf(source), selectedSources = sourceFilter, highlightsEnabled = !unified || highlightsEnabled(),
        tab = if (unified) visibleTabs().firstOrNull() ?: SportsTab.EVENTS else if (source == SportsCatalogueSource.FLIXQUEST_LIVE) SportsTab.CATEGORIES else SportsTab.EVENTS,
        favourites = favourites(), customPlaylists = playlists(), channelFlags = flags(), availabilityFilter = availability.filter()))
    val state = mutable.asStateFlow()

    fun selectSources(selected: Set<SportsCatalogueSource>) {
        if (!unified) return
        if (selected.size != 1 || selected == sourceFilter || !permittedSources().containsAll(selected)) return
        sourceFilter = selected
        SportsHubPreferences.save(getApplication(), owner, sourceFilter)
        cancelSelection(); catalogueJob?.cancel(); catalogueGeneration++
        checked.clear()
        mutable.update { it.copy(selectedSources = sourceFilter, favouritesOnly = false, filters = emptyList(), lastCheckedAt = null, restoreBrowseFocus = false, events = emptyList(), categories = emptyList(), channels = emptyList(),
            collection = null, collectionChannels = emptyList(), event = null, channel = null, streams = emptyList(), playing = null,
            favourites = favourites(), customPlaylists = playlists(), channelFlags = flags(), error = null) }
        refresh(false)
    }

    fun checkServers() {
        if (serverCheckJob?.isActive == true) return
        serverCheckJob = viewModelScope.launch {
            try { repository.checkServers() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Keep the last check results; normal catalogue errors remain actionable. */ }
        }
    }

    fun closeServerChecks() { serverCheckJob?.cancel() }

    fun selectServer(base: String?) {
        serverCheckJob?.cancel()
        catalogueJob?.cancel()
        viewModelScope.launch {
            try { repository.selectServer(base); refresh() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.update { it.copy(error = error.message ?: "Could not select the sports server.") } }
        }
    }
    private var catalogueJob: Job? = null
    private var selectionJob: Job? = null
    private var catalogueGeneration = 0L
    private var selectionGeneration = 0L
    private val playback = SportsPlaybackController(viewModelScope, { key ->
        val channel = mutable.value.selected?.takeIf { it.key == key } ?: throw SportsException("This channel is no longer selected.")
        loadDetail(channel, fresh = true).streams
    }, resolver::resolve)
    private val checked = mutableMapOf<String, Long>()

    init {
        owner?.let { viewer -> viewModelScope.launch {
            users.dao.observePreferences(viewer.accountId, viewer.profileId).collect {
                val allowed = if (unified) permittedSources() else setOf(source)
                val selected = if (unified) SportsHubPreferences.choose(allowed, SportsHubPreferences.selected(application, owner)) else emptySet()
                val highlights = !unified || highlightsEnabled()
                val tabs = visibleTabs()
                val changed = unified && (mutable.value.tab !in tabs || allowed != mutable.value.allowedSources || selected != sourceFilter || highlights != mutable.value.highlightsEnabled)
                sourceFilter = selected
                if (changed) {
                    cancelSelection(); catalogueJob?.cancel(); catalogueGeneration++
                    checked.clear()
                }
                mutable.update { current ->
                    val updated = current.copy(favourites = favourites(), customPlaylists = playlists(), channelFlags = flags(),
                        availabilityFilter = availability.filter(), allowedSources = allowed, selectedSources = selected, highlightsEnabled = highlights)
                    if (!changed) updated else updated.copy(
                        tab = current.tab.takeIf { it in tabs } ?: tabs.firstOrNull() ?: SportsTab.EVENTS,
                        events = emptyList(), categories = emptyList(), channels = emptyList(), collection = null,
                        collectionChannels = emptyList(), event = null, channel = null, streams = emptyList(),
                        playing = null, playingIndex = null, error = null, streamError = null)
                }
                if (changed) refresh(false)
            }
        } }
        viewModelScope.launch {
            playback.state.collect(::applyPlayback)
        }
        refresh(false)
    }

    fun refreshIfStale() {
        val value = mutable.value
        if (value.selected == null && !value.favouritesOnly && catalogueJob?.isActive != true &&
            sportsCatalogueNeedsRefresh(checked[value.route], System.currentTimeMillis())) refresh(force = false)
    }

    fun selectTab(tab: SportsTab) {
        if (unified && tab !in visibleTabs()) return
        if (mutable.value.tab == tab && mutable.value.collection == null && !mutable.value.favouritesOnly) return
        cancelSelection()
        mutable.update { it.copy(tab = tab, collection = null, collectionChannels = emptyList(), event = null, channel = null,
            detail = SportsChannelDetail(), streams = emptyList(), favouritesOnly = false, lastCheckedAt = null, error = null, restoreBrowseFocus = false) }
        refresh(false)
    }

    fun openCategory(category: SportsCategory) {
        if (unified && SportsTab.CHANNELS !in visibleTabs()) return
        cancelSelection()
        mutable.update { it.copy(tab = if (unified) SportsTab.CHANNELS else SportsTab.CATEGORIES, collection = category, collectionChannels = emptyList(),
            channel = null, event = null, favouritesOnly = false, lastCheckedAt = null, restoreBrowseFocus = false) }
        refresh(false)
    }

    fun toggleFavourites() {
        if (mutable.value.selected != null) return
        catalogueJob?.cancel(); catalogueGeneration++
        mutable.update { it.copy(favouritesOnly = !it.favouritesOnly, loading = false, error = null) }
        if (!mutable.value.favouritesOnly) refresh(false)
    }

    fun toggleFavourite(item: SportsChannel) { libraryFor(item).toggle(item); mutable.update { it.copy(favourites = favourites()) } }

    fun toggleChannelFlag(item: SportsChannel) {
        val saved = if (item.key in mutable.value.channelFlags) availabilityFor(item).clear(item.key)
            else availabilityFor(item).flag(item.key, SportsFlagReason.MANUAL)
        mutable.update { it.copy(channelFlags = flags()) }
    }

    fun setAvailabilityFilter(filter: SportsAvailabilityFilter) {
        availability.setFilter(filter)
        mutable.update { it.copy(availabilityFilter = filter) }
    }

    fun playbackRendered(attemptId: Long) {
        val session = playback.state.value
        if (!session.active || session.resolving || session.current == null || session.attemptId != attemptId || session.error != null) return
        val selected = mutable.value.selected?.takeIf { it.key == session.slug } ?: return
        if (mutable.value.channelFlags[selected.key]?.reason == SportsFlagReason.PLAYBACK_FAILED) {
            val saved = availabilityFor(selected).clear(selected.key, automaticOnly = true)
            mutable.update { it.copy(channelFlags = flags()) }
        }
    }

    fun addPlaylist(title: String, url: String) {
        try {
            val added = (sourceFilter.singleOrNull()?.let(libraries::getValue) ?: library).addUrl(title, url)
            mutable.update { it.copy(customPlaylists = playlists(), libraryError = null) }
            openCategory(sourceFilter.singleOrNull()?.let { added.copy(catalogue = it.name) } ?: added)
        } catch (failure: Exception) { mutable.update { it.copy(libraryError = message(failure)) } }
    }

    fun importPlaylist(uri: android.net.Uri, title: String) {
        mutable.update { it.copy(importing = true, libraryError = null) }
        viewModelScope.launch {
            try {
                val provider = sourceFilter.singleOrNull()
                val targetLibrary = provider?.let(libraries::getValue) ?: library
                val category = withContext(Dispatchers.IO) { targetLibrary.importFile(uri, title) }
                mutable.update { it.copy(customPlaylists = playlists(), importing = false) }
                if (provider == sourceFilter.singleOrNull()) openCategory(provider?.let { category.copy(catalogue = it.name) } ?: category)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { mutable.update { it.copy(importing = false, libraryError = message(failure)) } }
        }
    }

    fun removePlaylist(category: SportsCategory) {
        if (!category.custom) return
        libraryFor(category).remove(category)
        mutable.update { it.copy(customPlaylists = playlists()) }
        if (mutable.value.collection?.id == category.id) { mutable.update { it.copy(collection = null, collectionChannels = emptyList()) }; refresh(false) }
    }
    fun dismissLibraryError() { mutable.update { it.copy(libraryError = null) } }

    fun refresh(force: Boolean = true) {
        if (unified && mutable.value.tab !in visibleTabs()) return
        if (mutable.value.tab == SportsTab.HIGHLIGHTS && source == SportsCatalogueSource.CRICFY) {
            catalogueJob?.cancel(); catalogueGeneration++
            mutable.update { it.copy(loading = false, error = null) }
            return
        }
        val selected = mutable.value.selected
        if (selected != null) { openChannel(selected, mutable.value.event, fresh = force); return }
        if (mutable.value.favouritesOnly) { mutable.update { it.copy(favourites = favourites(), error = null, loading = false) }; return }
        catalogueJob?.cancel()
        val generation = ++catalogueGeneration
        val origin = mutable.value
        catalogueJob = viewModelScope.launch {
            mutable.update { it.copy(loading = true, error = null) }
            try {
                // Await any first-run/schema-upgrade sync before decoding encrypted catalogues.
                // Existing configurations retain the shared daily request throttle.
                val tiles = repository as? SportsUnifiedRepository
                val cached = if (origin.collection == null) tiles?.lastFetch(origin.tab) else null
                if (catalogue == null && (force || sportsCatalogueNeedsRefresh(cached, System.currentTimeMillis()))) {
                    try { com.nikhil.niktv.data.RemoteCredentials.refresh(getApplication()) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* Cached credentials may still be usable offline. */ }
                }
                val result = when {
                    origin.collection != null -> origin.copy(collectionChannels = collectionChannels(origin.collection, force))
                    origin.tab == SportsTab.EVENTS -> {
                        val events = repository.events(refresh = force)
                        val filters = try { repository.eventFilters(refresh = force) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { origin.filters }
                        origin.copy(events = events, filters = filters)
                    }
                    origin.tab == SportsTab.CHANNELS -> if (unified) origin.copy(categories = repository.categories(refresh = force)) else origin.copy(channels = repository.channels(refresh = force))
                    origin.tab == SportsTab.HIGHLIGHTS -> origin.copy(channels = repository.highlights(refresh = force))
                    else -> origin.copy(categories = repository.categories(refresh = force))
                }
                if (generation == catalogueGeneration) {
                    val time = if (origin.collection == null) tiles?.lastFetch(origin.tab) else null
                    val checkedAt = time ?: System.currentTimeMillis()
                    // Revisiting a cached route must not postpone the next live refresh.
                    val failures = tiles?.failures?.value?.filterKeys { it in activeSources() }.orEmpty()
                    checked[origin.route] = if (failures.isEmpty()) checkedAt else System.currentTimeMillis() - 90_000
                    mutable.update { it.copy(events = result.events, filters = result.filters, channels = result.channels,
                        categories = result.categories, collectionChannels = result.collectionChannels, loading = false, lastCheckedAt = checkedAt,
                        error = failures.values.takeIf { it.isNotEmpty() }?.joinToString(" ")) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (generation == catalogueGeneration) {
                    val expired = repository is SportsUnifiedRepository && origin.collection == null
                    mutable.update { it.copy(loading = false, error = message(failure),
                        events = if (expired && origin.tab == SportsTab.EVENTS) emptyList() else it.events,
                        categories = if (expired && origin.tab == SportsTab.CHANNELS) emptyList() else it.categories) }
                }
            }
        }
    }

    fun open(event: SportsEvent) = openChannel(event.asChannel(), event, autoPlay = true)

    private fun eventFor(channel: SportsChannel) = mutable.value.events.firstOrNull {
        it.slug == channel.slug && sportsOrigin(it.catalogue, it.slug) == sportsOrigin(channel)
    }

    fun openChannel(channel: SportsChannel) = openChannel(channel, eventFor(channel), autoPlay = true)

    fun chooseStreams(channel: SportsChannel) = openChannel(channel, eventFor(channel))

    private fun openChannel(channel: SportsChannel, event: SportsEvent?, fresh: Boolean = false, autoPlay: Boolean = false) {
        if (unified && (if (event == null) SportsTab.CHANNELS else SportsTab.EVENTS) !in visibleTabs()) return
        val generation = ++selectionGeneration
        selectionJob?.cancel()
        catalogueJob?.cancel(); catalogueGeneration++
        playback.stop()
        mutable.update { it.copy(event = event, channel = channel, autoPlay = autoPlay, detail = SportsChannelDetail(), streams = emptyList(), loadingStreams = true,
            loading = false, streamError = null, resolving = null, playing = null, playingIndex = null, playback = playback.state.value) }
        selectionJob = viewModelScope.launch {
            try {
                val detail = loadDetail(channel, fresh)
                if (generation == selectionGeneration && mutable.value.selected?.key == channel.key) {
                    mutable.update { it.copy(streams = detail.streams, detail = detail, loadingStreams = false) }
                    // The playback controller owns expiry, resolution and bounded failover.
                    if (autoPlay && detail.streams.isNotEmpty()) play(0)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (generation == selectionGeneration && mutable.value.selected?.key == channel.key)
                    mutable.update { it.copy(loadingStreams = false, streamError = message(failure)) }
            }
        }
    }

    private suspend fun collectionChannels(category: SportsCategory, refresh: Boolean): List<SportsChannel> =
        if (category.link.startsWith("local:")) withContext(Dispatchers.IO) { SportsPlaylist.parse(libraryFor(category).localBody(category), category).map { it.copy(catalogue = category.catalogue) } }
        else repository.channels(category, refresh)

    private suspend fun loadDetail(channel: SportsChannel, fresh: Boolean = false): SportsChannelDetail {
        val category = channel.playlist ?: return repository.detail(channel.slug, refresh = fresh).let { detail ->
            if (sportsOrigin(channel) == SportsCatalogueSource.PLAYFY && channel.category == "Highlights")
                detail.copy(streams = detail.streams.map { it.copy(isLive = false) }) else detail
        }
        val item = if (fresh || mutable.value.collection?.id != category.id) {
            val currentCategory = if (category.custom || unified) category else repository.categories(refresh = fresh).firstOrNull { it.id == category.id } ?: category
            collectionChannels(currentCategory, fresh).firstOrNull { it.key == channel.key }
                ?: throw SportsException("This channel is no longer in the playlist. Refresh the category.")
        } else channel
        if (!sportsGeoAvailable(item.geo, sportsDeviceCountry(getApplication()))) throw SportsException("This channel is not available in your region.")
        return SportsChannelDetail(listOfNotNull(item.direct))
    }

    fun adjacentChannel(direction: Int) {
        val current = mutable.value
        val slug = if (direction < 0) current.detail.previous else current.detail.next
        if (slug == null) return
        val known = (current.detail.related + current.channels + current.collectionChannels).firstOrNull { it.slug == slug }
        openChannel(known ?: SportsChannel(slug, slug.replace('-', ' '), slug))
    }

    fun play(index: Int) {
        val current = mutable.value
        val channel = current.selected ?: return
        val session = playback.state.value
        val sources = session.sources.takeIf { session.active && session.slug == channel.key } ?: current.streams
        if (index !in sources.indices) return
        if (session.current != null && session.currentIndex == index && !session.resolving) return
        playback.start(channel.key, sources, index)
        applyPlayback(playback.state.value)
    }

    fun playbackFailed(attemptId: Long) { playback.failed(attemptId); applyPlayback(playback.state.value) }
    fun playbackAuthorizationFailed(attemptId: Long) { playback.authorizationFailed(attemptId); applyPlayback(playback.state.value) }
    fun retryPlayback() { playback.retry(); applyPlayback(playback.state.value) }
    fun cancelPendingFallback() { playback.cancelPendingFallback(); applyPlayback(playback.state.value) }
    /** A hidden source must not keep polling, resolving or checking servers. */
    fun suspendBrowse() {
        catalogueGeneration++; catalogueJob?.cancel()
        selectionGeneration++; selectionJob?.cancel()
        serverCheckJob?.cancel()
        playback.stop()
        mutable.update { it.copy(loading = false, loadingStreams = false, resolving = null) }
    }
    fun resumeBrowse() {
        val current = mutable.value
        val selected = current.selected
        if (selected != null && current.streams.isEmpty() && !current.loadingStreams && current.playing == null)
            openChannel(selected, current.event, fresh = false)
        else refreshIfStale()
    }
    fun dismissStreamError() {
        playback.dismissError()
        mutable.update { it.copy(streamError = null) }
    }

    fun showStreamChoices() {
        mutable.update { it.copy(autoPlay = false) }
        back()
    }

    fun back(): Boolean {
        val current = mutable.value
        if (current.selected != null) {
            val returningToSources = !current.autoPlay && current.playing != null
            cancelSelection()
            mutable.update { it.copy(autoPlay = false, event = current.event.takeIf { returningToSources }, channel = current.channel.takeIf { returningToSources },
                streams = if (returningToSources) current.streams else emptyList(), loadingStreams = false,
                streamError = null, resolving = null, playing = null, playingIndex = null, playback = playback.state.value, restoreBrowseFocus = !returningToSources) }
            return true
        }
        if (current.favouritesOnly) { toggleFavourites(); return true }
        if (current.collection != null) {
            catalogueJob?.cancel(); catalogueGeneration++
            mutable.update { it.copy(collection = null, collectionChannels = emptyList(), error = null, restoreBrowseFocus = true) }; refresh(false); return true
        }
        return false
    }

    private fun cancelSelection() { selectionGeneration++; selectionJob?.cancel(); playback.stop(); webResolver.closeLiveRelays() }

    override fun onCleared() { webResolver.closeLiveRelays(); super.onCleared() }

    private fun message(failure: Exception) = (failure as? SportsException)?.message
        ?: "The sports service is unavailable. Please retry."

    private fun applyPlayback(session: SportsPlaybackSession) {
        val current = mutable.value
        if (session.active && session.slug == current.selected?.key && session.error != null && current.playback.error != session.error) {
            val selected = current.selected ?: return
            val saved = availabilityFor(selected).flag(session.slug, SportsFlagReason.PLAYBACK_FAILED)
            mutable.update { it.copy(channelFlags = flags()) }
        }
        mutable.update { current ->
            if (session.active && session.slug != current.selected?.key) current else current.copy(
                playback = session, playing = session.current, playingIndex = session.currentIndex,
                resolving = session.selectedIndex.takeIf { session.resolving },
                streams = if (session.active) session.sources else current.streams,
                streamError = if (session.active) session.error else current.streamError)
        }
    }
}
