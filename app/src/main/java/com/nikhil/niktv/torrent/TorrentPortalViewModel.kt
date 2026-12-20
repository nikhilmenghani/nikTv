package com.nikhil.niktv.torrent

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nikhil.niktv.data.ProfileStore
import com.nikhil.niktv.data.TmdbEpisode
import com.nikhil.niktv.data.UserSyncStore
import com.nikhil.niktv.data.AccountSyncManager
import com.nikhil.niktv.data.UserScope
import com.nikhil.niktv.data.OfflineDownloadInfo
import com.nikhil.niktv.data.OfflineDownloadStatus
import com.nikhil.niktv.data.OfflineMediaDownloads
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.model.*
import com.nikhil.niktv.ui.PlaybackDownloadedData
import com.nikhil.niktv.ui.OfflineDownloadSnapshots
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal enum class TorrentLibraryPage { CONTINUE_WATCHING, MY_LIST }
internal enum class TorrentTransferPurpose { STREAM, DOWNLOAD }

internal data class TorrentPortalState(
    val query: String = "", val series: Boolean = false,
    val rootSurface: DashboardSurface = DashboardSurface.HOME,
    val home: Boolean = true, val homeData: TorrentHomeState = TorrentHomeState(),
    val homeCollection: TorrentHomeCollection? = null,
    val collectionOptions: TmdbBrowseOptions = TmdbBrowseOptions(),
    val collectionPage: Int = 0, val collectionHasMore: Boolean = false,
    val library: TorrentLibraryState = TorrentLibraryState(), val libraryPage: TorrentLibraryPage? = null,
    val discoveryConfiguration: TorrentDiscoveryConfiguration = TorrentDiscoveryPreferences.defaults(DashboardSurface.HOME),
    val downloadsOpen: Boolean = false, val downloads: List<OfflineMediaDownload> = emptyList(),
    val downloadInfo: Map<String, OfflineDownloadInfo> = emptyMap(), val notice: String? = null,
    val transferPurpose: TorrentTransferPurpose = TorrentTransferPurpose.STREAM,
    val titles: List<DiscoveryCard> = emptyList(), val title: DiscoveryCard? = null,
    val seasons: List<Int> = emptyList(), val season: Int? = null,
    val episodes: List<TmdbEpisode> = emptyList(), val episode: TmdbEpisode? = null,
    val episodeMetadataLoading: Boolean = false,
    val sources: TorrentSearchSnapshot? = null, val selectedSource: TorrentSource? = null,
    val sourcesOpen: Boolean = false,
    val sourceSearchStopped: Boolean = false,
    val awaitingSubmit: Boolean = true, val advancedSearch: Boolean = false, val directSources: TorrentSearchSnapshot? = null,
    val directSearchRevision: Long = 0,
    val fileDownloads: List<TorrentDownloadJob> = emptyList(),
    val files: List<TorrentVideoFile> = emptyList(), val transfer: TorrentStreamStatus? = null,
    val loading: String? = null, val error: String? = null, val playing: PlayingMedia? = null,
    val playbackEngine: PlaybackEngine = PlaybackEngine.AUTO,
    val returnFocus: String? = null,
    val prefetchEnabled: Boolean = false, val nextTarget: TorrentEpisodeTarget? = null,
    val nextStatus: String? = null, val nextReady: Boolean = false, val nextFailed: Boolean = false,
    val nextStorageWarning: String? = null,
    val nextDownloadPaused: Boolean = false, val nextDownloadCancelled: Boolean = false,
    val advanceRequested: Boolean = false
) {
    val surface: DashboardSurface get() = rootSurface
    val browsingFeeds: Boolean get() = query.isBlank() && directSources == null && homeCollection == null && libraryPage == null && !downloadsOpen
}

internal fun TorrentPortalState.visibleFor(blocked: Set<String>): TorrentPortalState {
    if (blocked.isEmpty()) return this
    fun allowed(series: Boolean) = (if (series) "Series" else "Movies") !in blocked
    return copy(
        homeData = homeData.copy(shelves = homeData.shelves.filter { allowed(it.section.series) }),
        titles = titles.filter { allowed(it.series) },
        library = library.copy(continueWatching = library.continueWatching.filter { allowed(it.series) },
            saved = library.saved.filter { allowed(it.series) }),
        downloads = downloads.filter { it.catalogType.title !in blocked },
        title = title?.takeIf { allowed(it.series) }
    )
}

private data class TorrentDownloadTarget(val card: DiscoveryCard?, val episode: TmdbEpisode?, val source: TorrentSource?)

/** Torrent URLs live only in this playback owner; IPTV mappings and sync stay untouched. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class TorrentPortalViewModel @JvmOverloads constructor(app: Application,
    private val collectionSource: (suspend (TorrentHomeCollection, TmdbBrowseOptions, Int, (WatchProviderPage) -> Unit) -> WatchProviderPage)? = null
) : AndroidViewModel(app) {
    private val repository = TorrentSearchRepository()
    private val homeRepository = TorrentHomeRepository(app)
    private val mutable = MutableStateFlow(TorrentPortalState())
    val state = mutable.asStateFlow()
    private val downloaded = MutableStateFlow<PlaybackDownloadedData?>(null)
    val downloadProgress = downloaded.asStateFlow()
    private var job: Job? = null
    private var transferJob: Job? = null
    private var engine: TorrentStreamEngine? = null
    private var lastClosingEngine: TorrentStreamEngine? = null
    private var streamTracking: Job? = null
    private var lastSource: String? = null
    private var retrySource: String? = null
    private var lastFile: TorrentVideoFile? = null
    private var generation = 0L
    private val homeJobs = mutableMapOf<String, Job>()
    private var titleOrigin: String? = null
    private val detailParents = ArrayDeque<Pair<TorrentPortalState, String?>>()
    private var collectionOrigin: String? = null
    private var collectionOriginSurface = DashboardSurface.HOME
    private var downloadsOriginSurface = DashboardSurface.HOME
    private var libraryOrigin: String? = null
    private var pendingResume: TorrentLibraryEntry? = null
    private var libraryPlayback = false
    private var downloadTarget: TorrentDownloadTarget? = null
    private var offlineMetadata: TorrentLibraryEntry? = null
    private val shelfCache = java.util.concurrent.ConcurrentHashMap<TmdbHomeSection, TorrentHomeShelf>()
    private var offlineEpisodeReturn = false
    private var alternateProgressEntry: TorrentLibraryEntry? = null
    private var alternateProgressSavedAt = 0L
    private var explicitSourceChoice = false
    internal var alternateStarter: ((com.nikhil.niktv.ui.AlternateSourceRequest, (com.nikhil.niktv.ui.AlternateAutoplayOutcome) -> Unit) -> Unit)? = null
    internal var torrentSourcesLookup: suspend (DiscoveryCard, TmdbEpisode?, (TorrentSearchSnapshot) -> Unit) -> TorrentSearchSnapshot = repository::searchSources
    internal var reopenTorrent: (String) -> Unit = ::prepare
    internal var detailSeasonsLookup: suspend (DiscoveryCard) -> List<Int> = repository::seasons
    internal var detailEpisodesLookup: suspend (DiscoveryCard, Int) -> List<TmdbEpisode> = repository::episodes
    internal var alternateDownloadStarter: ((com.nikhil.niktv.ui.AlternateSourceRequest,
        (com.nikhil.niktv.data.AlternateSourceTarget, com.nikhil.niktv.data.AlternateStream) -> Unit) -> Unit)? = null
    private var pendingServerDownload: Pair<DiscoveryCard, TmdbEpisode?>? = null
    private val serverDownloads = kotlinx.coroutines.sync.Mutex()
    private var homeCatalogSeries = false
    private val discoveryConfigurations = listOf(DashboardSurface.HOME, DashboardSurface.MOVIES, DashboardSurface.SERIES)
        .associateWith { TorrentDiscoveryPreferences.defaults(it) }.toMutableMap()
    private var progressIdentity: String? = null
    private var progressPosition = 0L
    private var progressDuration = 0L
    private var progressSavedAt = 0L
    private var libraryMetadataJob: Job? = null
    private var fileDownloadsJob: Job? = null
    private val owner = UserSyncStore.get(app).selectedScope.value
    private var nextPlanJob: Job? = null
    private var nextPrepareJob: Job? = null
    private var preparedNext: PreparedTorrentEpisode? = null
    private var nextPrefetchSourceKey: String? = null
    private val nextForeground = MutableStateFlow(false)
    private val nextDownloadPolicy = NextEpisodeDownloadPolicy()
    private var videoStarted = false
    private val episodeCache = mutableMapOf<Pair<Int, Int>, List<TmdbEpisode>>()
    private val episodeMetadataCache = TorrentEpisodeMetadataCache(java.io.File(app.cacheDir, "torrent_episode_metadata"))
    private var episodeMetadataJob: Job? = null
    private var visibleEpisodeRows: List<TmdbEpisode> = emptyList()
    private val metadataProbes = mutableMapOf<Int, Int>()
    private val forcedMetadata = linkedMapOf<Triple<Int, Int, Int>, TmdbEpisode>()
    private suspend fun episodesFor(card: DiscoveryCard, season: Int): List<TmdbEpisode> =
        try { episodeMetadataCache.season(card.id, season) { detailEpisodesLookup(card, season) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) {
            // Older installations already saved a complete offline sequence. Reuse it
            // when the season endpoint fails, rather than hiding known episodes.
            val saved = owner?.let { TorrentOfflineLibrary.sequence(getApplication(), it, card.id) }
            saved?.takeIf { season in it.completeSeasons }?.episodes
                ?.filter { it.season == season }?.map { it.episode() }?.takeIf { it.isNotEmpty() } ?: throw error
        }.also { rows ->
            episodeCache[card.id to season] = rows
            owner?.let { captured ->
                val seasons = mutable.value.seasons.takeIf { mutable.value.title?.key == card.key } ?: listOf(season)
                persistenceScope.launch { runCatching { TorrentOfflineLibrary.rememberSequence(getApplication(), captured, card.id, seasons, mapOf(season to rows)) } }
            }
        }

    /** Viewport order wins over episode-number order. Never walk a huge season in the background. */
    fun visibleEpisodes(rows: List<TmdbEpisode>) {
        val current = mutable.value
        visibleEpisodeRows = rows.filter { it.seasonNumber == current.season }.distinctBy { it.episodeNumber }.take(12)
        startEpisodeMetadata()
    }

    fun refreshEpisodeMetadata() {
        val current = mutable.value
        if (current.episodeMetadataLoading) return
        val card = current.title?.takeIf { it.series } ?: return
        val rows = visibleEpisodeRows
        if (rows.isEmpty()) return
        rows.forEach { forcedMetadata[Triple(card.id, it.seasonNumber, it.episodeNumber)] = it }
        mutable.update { it.copy(notice = "Refreshing visible episode details from TMDB") }
        startEpisodeMetadata()
    }

    fun refreshEpisodeMetadata(episode: TmdbEpisode) {
        val current = mutable.value
        val card = current.title?.takeIf { it.series } ?: return
        val row = current.episodes.firstOrNull {
            it.seasonNumber == episode.seasonNumber && it.episodeNumber == episode.episodeNumber
        } ?: return
        forcedMetadata[Triple(card.id, row.seasonNumber, row.episodeNumber)] = row
        mutable.update { it.copy(notice = "Refreshing TMDB info for S${row.seasonNumber}:E${row.episodeNumber}") }
        startEpisodeMetadata()
    }

    private fun startEpisodeMetadata() {
        if (episodeMetadataJob?.isActive == true || (visibleEpisodeRows.isEmpty() && forcedMetadata.isEmpty())) return
        episodeMetadataJob = viewModelScope.launch {
            // Avoid starting lookups for rows merely passing through during a fling.
            delay(350)
            try {
                while (isActive) {
                    val current = mutable.value
                    val card = current.title?.takeIf { it.series } ?: break
                    if (current.sources != null || current.playing != null || current.transfer != null) break
                    val requested = forcedMetadata.filterKeys { it.first == card.id && it.second == current.season }.values
                    val candidates = (requested + visibleEpisodeRows.filter { it.seasonNumber == current.season })
                        .distinctBy { it.seasonNumber to it.episodeNumber }
                    val row = candidates.firstOrNull { candidate ->
                        val forced = Triple(card.id, candidate.seasonNumber, candidate.episodeNumber) in forcedMetadata
                        (forced || (torrentEpisodeNeedsMetadata(candidate) && metadataProbes.getOrDefault(card.id, 0) < 12)) &&
                            episodeMetadataCache.canProbe(card.id, candidate, forced)
                    } ?: break
                    val forced = forcedMetadata.remove(Triple(card.id, row.seasonNumber, row.episodeNumber)) != null
                    if (!forced) metadataProbes[card.id] = metadataProbes.getOrDefault(card.id, 0) + 1
                    mutable.update { it.copy(episodeMetadataLoading = true) }
                    val refreshed = episodeMetadataCache.episode(card.id, row, forced) { repository.episodeMetadata(card, row) }
                    if (refreshed != null) {
                        val cacheKey = card.id to row.seasonNumber
                        val merged = episodeCache[cacheKey]?.map {
                            if (it.episodeNumber == row.episodeNumber) mergeTorrentEpisodeMetadata(it, refreshed) else it
                        }
                        if (merged != null) episodeCache[cacheKey] = merged
                        mutable.update { state ->
                            if (state.title?.key == card.key && state.season == row.seasonNumber)
                                state.copy(episodes = state.episodes.map {
                                    if (it.episodeNumber == row.episodeNumber) mergeTorrentEpisodeMetadata(it, refreshed) else it
                                }) else state
                        }
                    }
                    delay(500)
                }
            } finally { mutable.update { it.copy(episodeMetadataLoading = false) } }
        }
    }

    private fun streamOptions() = TorrentEngineOptions(interactiveBuffer = true, streamCacheOwner = owner?.let { "${it.accountId}|${it.profileId}" })

    private fun observeTransfer(selected: TorrentStreamEngine) {
        var tracking = false
        fun publish(transfer: TorrentStreamStatus) {
            if (engine !== selected) return
            mutable.update { it.copy(transfer = transfer) }
            if (transfer.stage.startsWith("Checking")) return
            val current = mutable.value
            if (!tracking && current.transferPurpose == TorrentTransferPurpose.STREAM &&
                transfer.startupTargetBytes > 0 && transfer.downloadedBytes > 0 && selected.cacheKey != null) {
                tracking = true
                trackStream(selected, current)
            }
            // The live overlay is provisional. Only the journal can report a
            // completed download after verification and a successful disk flush.
            val card = current.title
            if (card != null && current.transferPurpose == TorrentTransferPurpose.STREAM &&
                transfer.totalBytes > 0 && transfer.downloadedBytes > 0) {
                val media = current.episode?.let { episodeMedia(TorrentEpisodeTarget(card, it)) } ?: card.media
                com.nikhil.niktv.ui.MediaDownloadBadges.publish(owner, media,
                    com.nikhil.niktv.ui.mediaDownloadBadgeState(transfer.downloadedBytes, transfer.totalBytes,
                        warning = transfer.storageWarning).copy(cached = true, complete = false),
                    source = current.selectedSource?.key?.takeIf { it.isNotBlank() } ?: selected.sourceInfoHash)
            }
            downloaded.value = transfer.takeIf { it.totalBytes > 0 }?.let {
                PlaybackDownloadedData(it.totalBytes, it.downloadedBytes,
                    it.verifiedRanges.filter { range -> range.endExclusiveBytes > range.startBytes }
                        .map { range -> range.startBytes until range.endExclusiveBytes }, it.storageWarning)
            }
        }
        publish(selected.status.value)
        transferJob = viewModelScope.launch { selected.status.collect(::publish) }
    }

    init {
        for (surface in discoveryConfigurations.keys.toList()) viewModelScope.launch {
            TorrentDiscoveryPreferences.observe(app, owner, surface).collect { configuration ->
                // Defaults are already loading while preferences warm. Reapplying
                // an identical first emission would cancel and restart those reads.
                val previous = discoveryConfigurations.put(surface, configuration)
                if (mutable.value.surface == surface && previous != configuration) applyDiscoveryConfiguration(surface)
            }
        }
        if (owner != null) viewModelScope.launch(Dispatchers.Default) {
            val downloads = ProfileStore(app).scoped(owner).offlineDownloads
                .map { rows -> rows.filter { it.profileKey == TORRENT_OFFLINE_PROFILE } }.distinctUntilChanged()
            // The shared player model already checks each physical download for this viewer.
            downloads.combine(OfflineDownloadSnapshots.state) { rows, snapshot -> rows to snapshot.forViewer(owner) }
                .collect { (rows, infos) ->
                    mutable.update { it.copy(downloads = rows, downloadInfo = infos) }
                }
        }
        viewModelScope.launch { TorrentLibraryStore.observe(app, owner).collect { library ->
            mutable.update { it.copy(library = library) }
        } }
        viewModelScope.launch { ProfileStore(app).playbackEngine.collect { value -> mutable.update { it.copy(playbackEngine = value) } } }
        viewModelScope.launch {
            TorrentPlaybackPreferences.observe(app, owner).collect { enabled ->
                mutable.update { it.copy(prefetchEnabled = enabled) }
                if (enabled && videoStarted) startNextPreparation(background = true)
                else if (!enabled && !mutable.value.advanceRequested) stopNextPreparation()
            }
        }
        homeShelf(TmdbHomeSection.TRENDING_MOVIES)
        homeShelf(TmdbHomeSection.TRENDING_SERIES)
    }

    fun query(value: String) {
        val current = mutable.value
        if (value == current.query) return
        if (current.homeCollection != null || current.libraryPage != null || current.downloadsOpen) {
            mutable.update { it.copy(query = value) }
            return
        }
        job?.cancel(); generation++
        mutable.update { it.copy(query = value, awaitingSubmit = true, titles = emptyList(),
            directSources = null, loading = null, error = null) }
    }

    fun searchScope(surface: DashboardSurface, direct: Boolean = false) {
        if (surface == DashboardSurface.MOVIES && !permitted(false) ||
            surface == DashboardSurface.SERIES && !permitted(true)) return
        job?.cancel(); generation++
        mutable.update { it.copy(rootSurface = surface, series = surface == DashboardSurface.SERIES,
            awaitingSubmit = true, advancedSearch = direct, directSources = null,
            titles = emptyList(), loading = null, error = null) }
    }
    /** Enter the search page without starting a provider or metadata request. */
    fun beginSearchPage() {
        cancelLibraryMetadata(); job?.cancel(); generation++; pauseHomeLoading()
        mutable.update { it.copy(home = false, homeCollection = null, libraryPage = null, downloadsOpen = false,
            title = null, sources = null, directSources = null, titles = emptyList(), loading = null,
            error = null, returnFocus = null) }
    }
    private fun permitted(series: Boolean): Boolean {
        val access = com.nikhil.niktv.data.ProfilePortalAccess
        val hidden = access.hidden(getApplication(), owner)
        return access.TORRENTS !in hidden && access.tab(access.TORRENTS, if (series) "Series" else "Movies") !in hidden
    }

    fun type(series: Boolean) {
        if (!permitted(series)) return
        if (mutable.value.surface == (if (series) DashboardSurface.SERIES else DashboardSurface.MOVIES) &&
            mutable.value.browsingFeeds && mutable.value.title == null) return
        cancelLibraryMetadata()
        job?.cancel(); generation++
        pauseHomeLoading()
        pendingResume = null; libraryPlayback = false
        mutable.update { it.copy(awaitingSubmit = true, advancedSearch = false, home = false, rootSurface = if (series) DashboardSurface.SERIES else DashboardSurface.MOVIES,
            homeCollection = null, libraryPage = null, downloadsOpen = false, series = series, title = null,
            sources = null, directSources = null, query = "", error = null, titles = emptyList(), loading = null, returnFocus = null) }
        applyDiscoveryConfiguration(mutable.value.surface)
    }

    fun home() {
        cancelLibraryMetadata()
        job?.cancel(); generation++
        pendingResume = null; libraryPlayback = false
        mutable.update { it.copy(awaitingSubmit = true, advancedSearch = false, home = true, rootSurface = DashboardSurface.HOME, series = false,
            homeCollection = null, libraryPage = null, downloadsOpen = false, title = null, sources = null,
            titles = emptyList(), directSources = null, query = "", loading = null, error = null, returnFocus = null) }
        applyDiscoveryConfiguration(DashboardSurface.HOME)
    }

    fun cancelSearch(surface: DashboardSurface) {
        require(surface in discoveryConfigurations)
        cancelLibraryMetadata(); job?.cancel(); generation++; pauseHomeLoading()
        pendingResume = null; libraryPlayback = false
        mutable.update { it.copy(awaitingSubmit = true, advancedSearch = false, rootSurface = surface, home = surface == DashboardSurface.HOME,
            series = surface == DashboardSurface.SERIES, query = "", titles = emptyList(), title = null,
            homeCollection = null, libraryPage = null, downloadsOpen = false, sources = null, directSources = null,
            loading = null, error = null, returnFocus = "search") }
        applyDiscoveryConfiguration(surface)
    }

    fun configureDiscovery(configuration: TorrentDiscoveryConfiguration) {
        val captured = owner ?: return
        val surface = mutable.value.surface
        viewModelScope.launch {
            runCatching { TorrentDiscoveryPreferences.save(getApplication(), captured, surface, configuration) }
                .onFailure { mutable.update { it.copy(error = "Could not save these categories. Please try again.") } }
        }
    }

    fun dismissNotice() { mutable.update { it.copy(notice = null) } }

    fun openDownloads() {
        downloadsOriginSurface = mutable.value.surface
        cancelLibraryMetadata(); job?.cancel(); generation++; pauseHomeLoading()
        pendingResume = null; libraryPlayback = false
        mutable.update { it.copy(downloadsOpen = true, title = null, sources = null, loading = null, error = null, returnFocus = "downloads-back") }
        owner?.let { captured -> viewModelScope.launch {
            withContext(Dispatchers.IO) { TorrentOfflineDownloads.migrateCompleted(getApplication(), captured) }
            refreshFileDownloads()
        } }
    }
    fun refreshTransfers() {
        refreshFileDownloads()
        OfflineDownloadSnapshots.requestRefresh()
    }
    private fun refreshFileDownloads() {
        val captured = owner ?: return
        fileDownloadsJob?.cancel()
        fileDownloadsJob = viewModelScope.launch {
            do {
                val files = withContext(Dispatchers.IO) { TorrentOfflineDownloads.files(getApplication(), captured) }
                mutable.update { it.copy(fileDownloads = files) }
                if (files.none { it.state in setOf("queued", "downloading", "publishing") }) break
                delay(1_000)
            } while (isActive)
        }
    }
    fun removeFileDownload(file: TorrentDownloadJob) {
        if (file.owner != owner || mutable.value.fileDownloads.none { it.id == file.id }) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val request = TorrentOfflineDownloads.PREFIX + file.id
            try {
                if (ProfileStore(app).deleteUnreferencedTransfer(request, -1, file.owner)) refreshFileDownloads()
                else mutable.update { it.copy(notice = "An offline library still uses this file.") }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.update { it.copy(error = "Could not remove this file. Please try again.") } }
        }
    }
    fun openFileDownload(file: TorrentDownloadJob) {
        if (file.owner != owner || mutable.value.fileDownloads.none { it.id == file.id }) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val uri = withContext(Dispatchers.IO) { TorrentOfflineDownloads.fileUri(app, file) }
            if (uri == null) {
                mutable.update { it.copy(notice = "This file has not finished downloading.") }
                return@launch
            }
            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "application/octet-stream"
            runCatching {
                app.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, mime)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }.onFailure { mutable.update { it.copy(notice = "Install an app that can open ${file.extension.uppercase()} files.") } }
        }
    }

    fun shareDownload(entry: OfflineMediaDownload) {
        if (mutable.value.downloads.none { it.key == entry.key }) return
        if (!entry.requestId.startsWith(TorrentOfflineDownloads.PREFIX)) {
            viewModelScope.launch {
                val app = getApplication<Application>()
                val uri = withContext(Dispatchers.IO) { OfflineMediaDownloads.shareableUri(app, entry.requestId, entry.downloadId) }
                if (uri == null) { mutable.update { it.copy(notice = "The completed file is not available to share.") }; return@launch }
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "video/*"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    clipData = android.content.ClipData.newUri(app.contentResolver, entry.media.title, uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { app.startActivity(android.content.Intent.createChooser(send, "Share video")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { mutable.update { it.copy(notice = "No app is available to share this file.") } }
            }
            return
        }
        shareTorrentDownload(entry.requestId.removePrefix(TorrentOfflineDownloads.PREFIX))
    }

    fun shareFileDownload(file: TorrentDownloadJob) {
        if (file.owner != owner || mutable.value.fileDownloads.none { it.id == file.id }) return
        shareTorrentDownload(file.id)
    }

    private fun shareTorrentDownload(id: String) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val captured = owner ?: return@launch
            val result = withContext(Dispatchers.IO) {
                val job = TorrentOfflineDownloads.load(app, id)?.takeIf { it.owner == captured }
                job?.let { TorrentOfflineDownloads.fileUri(app, it)?.let { uri -> it to uri } }
            }
            if (result == null) { mutable.update { it.copy(notice = "The completed file is not available to share.") }; return@launch }
            val (file, uri) = result
            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "application/octet-stream"
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = mime
                putExtra(android.content.Intent.EXTRA_STREAM, uri)
                putExtra(android.content.Intent.EXTRA_TITLE, file.title)
                clipData = android.content.ClipData.newUri(app.contentResolver, file.title, uri)
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { app.startActivity(android.content.Intent.createChooser(send, "Share ${file.title}")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { mutable.update { it.copy(notice = "No app is available to share this file.") } }
        }
    }

    fun controlTransfer(request: String, resume: Boolean) {
        val captured = owner ?: return
        if (request.startsWith(com.nikhil.niktv.data.ManagedDownloads.PREFIX)) {
            viewModelScope.launch {
                try {
                    com.nikhil.niktv.data.ManagedDownloads.control(getApplication(), request, captured, resume)
                    OfflineDownloadSnapshots.requestRefresh()
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { mutable.update { it.copy(notice = "Could not change download") } }
            }
            return
        }
        if (!request.startsWith(TorrentOfflineDownloads.PREFIX)) return
        viewModelScope.launch {
            try {
                val job = withContext(Dispatchers.IO) {
                    TorrentOfflineDownloads.load(getApplication(), request.removePrefix(TorrentOfflineDownloads.PREFIX))
                } ?: return@launch
                if (job.owner != captured) return@launch
                if (job.parentJobId != null) {
                    mutable.update { it.copy(notice = "Use Manage queue to control this series download.") }
                    return@launch
                }
                if (resume) {
                    TorrentOfflineDownloads.resume(getApplication(), request, captured)
                    mutable.update { it.copy(notice = "Resuming download · Checking saved parts") }
                }
                else TorrentOfflineDownloads.pause(getApplication(), request, captured)
                if (job.genericFile) refreshFileDownloads() else OfflineDownloadSnapshots.requestRefresh()
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutable.update { it.copy(notice = "Could not update download. Please try again.") } }
        }
    }

    fun removeDownload(entry: OfflineMediaDownload) {
        val captured = owner ?: return
        if (mutable.value.downloads.none { it.key == entry.key && it.requestId == entry.requestId }) return
        viewModelScope.launch {
            try {
                ProfileStore(getApplication()).deleteOfflineFiles(listOf(entry), captured)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutable.update { it.copy(error = "Could not remove this download. Please try again.") } }
        }
    }

    fun playDownload(entry: OfflineMediaDownload) {
        if (!permitted(entry.catalogType == CatalogType.SERIES)) return
        if (mutable.value.downloads.none { it.key == entry.key && it.requestId == entry.requestId }) return
        cancelLibraryMetadata(); pauseHomeLoading()
        libraryPlayback = true
        titleOrigin = "download:${entry.key}"
        launch("Opening offline video…") { token ->
            val uri = withContext(Dispatchers.IO) { OfflineMediaDownloads.playableUri(getApplication(), entry.requestId, entry.sourceUrl, entry.downloadId) }
            if (token != generation) return@launch
            if (uri == null) { mutable.update { it.copy(error = "This download is not available yet.") }; return@launch }
            playDownloadInternal(entry, uri, token)
        }
    }

    fun openDownload(key: String) {
        val captured = owner ?: run { mutable.update { it.copy(error = "Open your profile to access this download.") }; return }
        viewModelScope.launch {
            val entries = ProfileStore(getApplication()).scoped(captured).offlineDownloads.first()
                .filter { it.profileKey == TORRENT_OFFLINE_PROFILE }
            mutable.update { it.copy(downloads = entries) }
            val entry = entries.firstOrNull { it.key == key }
            if (entry == null || !permitted(entry.catalogType == CatalogType.SERIES)) mutable.update { it.copy(error = "This download is not available for this profile.") }
            else playDownload(entry)
        }
    }

    /** Lookup and file validation precede any TMDB/provider network request. */
    private suspend fun completedDownload(card: DiscoveryCard, episode: TmdbEpisode?, chosen: TorrentSource? = null): Pair<OfflineMediaDownload, String>? {
        val captured = owner ?: return null
        val entries = ProfileStore(getApplication()).scoped(captured).offlineDownloads.first()
            .filter { torrentOfflineMatches(it, card, episode) }
            .filter { entry ->
                if (chosen == null) true
                else if (!entry.requestId.startsWith(TorrentOfflineDownloads.PREFIX)) false
                else {
                    val hash = validatedTorrentHash(chosen.infoHash) ?: torrentMagnetHash(chosen.source) ?: return@filter false
                    val variant = entry.torrentVariant ?: TorrentOfflineLibrary.legacyVariant(getApplication(), captured, entry)
                    variant?.substringBefore(':') == hash && (chosen.addon?.fileIndex == null ||
                        variant.substringAfter(':').toIntOrNull() == chosen.addon.fileIndex)
                }
            }
        return withContext(Dispatchers.IO) {
            entries.firstNotNullOfOrNull { entry -> OfflineMediaDownloads.playableUri(getApplication(), entry.requestId, entry.sourceUrl, entry.downloadId)?.let { entry to it } }
        }
    }

    private suspend fun playDownloadInternal(entry: OfflineMediaDownload, uri: String, token: Long, requestedPosition: Long = 0) {
        if (!permitted(entry.catalogType == CatalogType.SERIES)) return
        val captured = owner ?: return
        val metadata = TorrentOfflineLibrary.metadata(getApplication(), captured, entry)
            ?: entry.media.externalTmdbId?.let { id -> TorrentLibraryEntry(
                torrentLibraryKey(id, entry.catalogType == CatalogType.SERIES), id,
                entry.series?.title ?: entry.media.title, series = entry.catalogType == CatalogType.SERIES,
                poster = entry.series?.logo ?: entry.media.logo, overview = entry.series?.description ?: entry.media.description,
                season = entry.media.seasonNumber, episode = entry.media.episodeNumber,
                episodeName = entry.media.title, episodeAirDate = entry.media.episodeAirDate, episodeStill = entry.media.logo) }
            ?: throw IllegalStateException("This download has no movie or episode identity.")
        if (token != generation) return
        saveProgress(force = true)
        nextPlanJob?.cancel(); stopNextPreparation(); stopTransfer()
        offlineMetadata = metadata
        lastSource = null; retrySource = null
        lastFile = TorrentVideoFile(-1, metadata.fileName ?: entry.media.title + "." + entry.fileType.lowercase(), metadata.sizeBytes ?: 0L)
        val card = metadata.card
        if (card == null) {
            val known = mutable.value.library.continueWatching.firstOrNull { it.key == metadata.key }
            val resume = requestedPosition.takeIf { it > 0 } ?: known?.takeIf {
                metadata.infoHash == null || it.infoHash == metadata.infoHash && it.fileName == metadata.fileName && it.sizeBytes == metadata.sizeBytes
            }?.positionMillis ?: 0L
            pendingResume = null
            mutable.update { it.copy(title = null, episode = null, sources = null, files = emptyList(), transfer = null,
                playing = makePlaying(entry.media, uri, lastFile!!, resume, null, null).copy(offlinePlayback = true),
                error = null, nextTarget = null, nextStatus = null, nextReady = false, advanceRequested = false) }
            downloaded.value = null
            videoStarted = false
            return
        }
        val episode = metadata.tmdbEpisode
        val existing = mutable.value
        if (!libraryPlayback) {
            if (episode == null) libraryPlayback = true else offlineEpisodeReturn = true
        }
        val sequence = if (card.series) TorrentOfflineLibrary.sequence(getApplication(), captured, card.id) else TorrentOfflineSequence()
        if (token != generation) return
        val localEpisodes = if (episode != null && episode.seasonNumber in sequence.completeSeasons)
            sequence.episodes.map(TorrentOfflineEpisode::episode) else listOfNotNull(episode)
        val known = mutable.value.library.continueWatching.firstOrNull { it.key == metadata.key &&
            (!metadata.series || it.season == metadata.season && it.episode == metadata.episode) }
        val resume = requestedPosition.takeIf { it > 0 } ?: known?.takeIf {
            metadata.infoHash == null || it.infoHash == metadata.infoHash && it.fileName == metadata.fileName && it.sizeBytes == metadata.sizeBytes
        }?.positionMillis ?: 0L
        pendingResume = null
        val keepEpisodes = existing.title?.key == card.key && episode != null && episodeCache.containsKey(card.id to episode.seasonNumber)
        mutable.update { it.copy(title = card, episode = episode, season = episode?.seasonNumber,
            seasons = if (keepEpisodes) it.seasons else sequence.seasons.ifEmpty { localEpisodes.map { ep -> ep.seasonNumber }.distinct() },
            episodes = if (keepEpisodes) it.episodes else localEpisodes,
            sources = null, selectedSource = null, files = emptyList(), transfer = null, returnFocus = null,
            playing = makePlaying(entry.media, uri, lastFile!!, resume, card, episode).copy(offlinePlayback = true,
                episodeQueue = (if (keepEpisodes) it.episodes else localEpisodes).map { ep -> episodeMedia(TorrentEpisodeTarget(card, ep)) }),
            nextTarget = null, nextReady = false, nextStatus = null, advanceRequested = false, error = null) }
        videoStarted = false
        downloaded.value = null
        if (keepEpisodes || episode?.seasonNumber in sequence.completeSeasons) planNextEpisode()
        if (card.series && episode != null) {
            // Refresh the actual sequence beside local playback. A sparse set of
            // downloaded files must never make Next silently skip missing episodes.
            val active = mutable.value.playing?.progressKey
            libraryMetadataJob = viewModelScope.launch {
                try {
                    val seasons = detailSeasonsLookup(card)
                    val episodes = episodesFor(card, episode.seasonNumber)
                    if (mutable.value.playing?.progressKey != active) return@launch
                    mutable.update { it.copy(seasons = seasons, episodes = episodes,
                        playing = it.playing?.copy(episodeQueue = episodes.map { ep -> episodeMedia(TorrentEpisodeTarget(card, ep)) })) }
                    planNextEpisode()
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Completed local playback remains fully usable offline. */ }
            }
        }
    }

    private fun applyDiscoveryConfiguration(surface: DashboardSurface) {
        val configuration = discoveryConfigurations.getValue(surface)
        // Loading belongs to the outgoing jobs, never the cached rows.
        mutable.value.homeData.shelves.forEach { shelfCache[it.section] = if (it.loading) it.copy(loading = false) else it }
        pauseHomeLoading()
        val differentCatalog = homeCatalogSeries != (surface == DashboardSurface.SERIES)
        homeCatalogSeries = surface == DashboardSurface.SERIES
        mutable.update { it.copy(discoveryConfiguration = configuration,
            homeData = it.homeData.copy(shelves = configuration.sections.map { section -> shelfCache[section] ?: TorrentHomeShelf(section) }, heroIndex = 0,
                genres = if (differentCatalog) emptyList() else it.homeData.genres,
                genresLoaded = !differentCatalog && it.homeData.genresLoaded,
                providers = if (differentCatalog) emptyList() else it.homeData.providers,
                providersLoaded = !differentCatalog && it.homeData.providersLoaded,
                genreArtwork = if (differentCatalog) emptyMap() else it.homeData.genreArtwork)) }
        if (mutable.value.browsingFeeds && mutable.value.title == null) configuration.sections.take(2).forEach(::homeShelf)
    }

    private fun updateHome(change: (TorrentHomeState) -> TorrentHomeState) {
        // applyDiscoveryConfiguration snapshots the current shelves before
        // replacing them. Hero rotation and artwork updates need no cache writes.
        mutable.update { it.copy(homeData = change(it.homeData)) }
    }

    private fun pauseHomeLoading() {
        homeJobs.values.toList().forEach { it.cancel() }
        homeJobs.clear()
    }

    private fun cancelLibraryMetadata() {
        libraryMetadataJob?.cancel()
        libraryMetadataJob = null
        explicitSourceChoice = false
    }

    fun homeHero(index: Int) = updateHome { home ->
        home.copy(heroIndex = index.coerceIn(0, (home.heroes.size - 1).coerceAtLeast(0)))
    }

    fun homeShelf(section: TmdbHomeSection) {
        if (!permitted(section.series)) return
        // Injected collection fixtures must not race the real Home metadata loader.
        if (collectionSource != null) return
        if (section !in mutable.value.discoveryConfiguration.sections) return
        val key = "feed:${section.name}"
        val shelf = mutable.value.homeData.shelves.firstOrNull { it.section == section } ?: return
        if (homeJobs[key]?.isActive == true || (shelf.loaded && shelf.error == null)) return
        fun publish(page: DiscoveryFeedPage) = updateHome { home -> home.copy(shelves = home.shelves.map {
            if (it.section == section) it.copy(cards = page.cards, hasMore = page.hasMore, loaded = true) else it
        }) }
        updateHome { home -> home.copy(shelves = home.shelves.map {
            if (it.section == section) it.copy(loading = true, error = null) else it
        }) }
        homeJobs[key] = viewModelScope.launch {
            try { publish(homeRepository.feed(section, ::publish)) }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { updateHome { home -> home.copy(shelves = home.shelves.map {
                if (it.section == section) it.copy(error = error.message ?: "Could not load these titles.") else it
            }) } }
            finally { updateHome { home -> home.copy(shelves = home.shelves.map {
                if (it.section == section) it.copy(loading = false) else it
            }) } }
        }
    }

    fun homeGenres() {
        // Injected collection fixtures must not race the real Home metadata loader.
        if (collectionSource != null) return
        val current = mutable.value.homeData
        if (homeJobs["genres"]?.isActive == true || (current.genresLoaded && current.genresError == null)) return
        updateHome { it.copy(genresLoading = true, genresError = null) }
        homeJobs["genres"] = viewModelScope.launch {
            try { val genres = homeRepository.genres(mutable.value.surface == DashboardSurface.SERIES); updateHome { it.copy(genres = genres, genresLoaded = true) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { updateHome { it.copy(genresError = error.message ?: "Could not load genres.") } }
            finally { updateHome { it.copy(genresLoading = false) } }
        }
    }

    fun homeProviders() {
        // Injected collection fixtures must not race the real Home metadata loader.
        if (collectionSource != null) return
        val current = mutable.value.homeData
        if (homeJobs["providers"]?.isActive == true || (current.providersLoaded && current.providersError == null)) return
        updateHome { it.copy(providersLoading = true, providersError = null) }
        homeJobs["providers"] = viewModelScope.launch {
            try { val providers = homeRepository.providers(mutable.value.surface == DashboardSurface.SERIES); updateHome { it.copy(providers = providers, providersLoaded = true) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { updateHome { it.copy(providersError = error.message ?: "Could not load providers.") } }
            finally { updateHome { it.copy(providersLoading = false) } }
        }
    }

    fun homeGenreArtwork(key: GenreArtworkKey) {
        // Injected collection fixtures must not race the real Home metadata loader.
        if (collectionSource != null) return
        if (key in mutable.value.homeData.genreArtwork || homeJobs["art:$key"]?.isActive == true) return
        homeJobs["art:$key"] = viewModelScope.launch {
            try { val artwork = homeRepository.genreArtwork(key); updateHome { it.copy(genreArtwork = it.genreArtwork + (key to artwork)) } }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { updateHome { it.copy(genreArtwork = it.genreArtwork + (key to null)) } }
        }
    }

    fun homeCollection(target: TorrentHomeCollection, originKey: String) {
        if (!permitted(target.series)) return
        runCatching { target.validate() }.getOrElse { error ->
            mutable.update { it.copy(error = error.message ?: "Choose another collection.") }; return
        }
        cancelLibraryMetadata()
        collectionRetry = null
        pendingResume = null; libraryPlayback = false
        collectionOrigin = originKey
        collectionOriginSurface = mutable.value.surface
        pauseHomeLoading()
        mutable.update { it.copy(directSources = null, home = false, homeCollection = target, libraryPage = null, downloadsOpen = false, series = target.series, title = null,
            titles = emptyList(), sources = null, query = "", collectionOptions = TmdbBrowseOptions(), collectionPage = 0, collectionHasMore = false,
            returnFocus = null, error = null) }
        loadHomeCollection(target, 1)
    }

    fun loadMoreHome() {
        val current = mutable.value
        val target = current.homeCollection ?: return
        if (current.loading != null || (!current.collectionHasMore && collectionRetry == null)) return
        loadHomeCollection(target, collectionRetry?.first ?: (current.collectionPage + 1))
    }

    private var collectionRetry: Pair<Int, List<DiscoveryCard>>? = null

    fun configureCollection(options: TmdbBrowseOptions) {
        val current = mutable.value
        val target = current.homeCollection ?: return
        if (current.collectionOptions == options) return
        job?.cancel(); generation++; collectionRetry = null
        mutable.update { it.copy(collectionOptions = options, titles = emptyList(), collectionPage = 0,
            collectionHasMore = true, loading = null, error = null, returnFocus = null) }
        loadHomeCollection(target, 1)
    }

    fun retryHomeCollection() {
        val target = mutable.value.homeCollection ?: return
        loadHomeCollection(target, collectionRetry?.first ?: 1)
    }

    private fun loadHomeCollection(target: TorrentHomeCollection, page: Int) {
        val previous = collectionRetry?.takeIf { it.first == page }?.second
            ?: if (page == 1) emptyList() else mutable.value.titles
        val options = mutable.value.collectionOptions
        launch(if (page == 1) "Loading ${target.title}…" else "Loading more titles…") { token ->
            fun publish(result: WatchProviderPage) {
                if (token == generation && mutable.value.homeCollection == target && mutable.value.collectionOptions == options) mutable.update {
                    it.copy(titles = (previous + result.cards).distinctBy(DiscoveryCard::key), collectionPage = page,
                        collectionHasMore = page < result.totalPages && page < 500)
                }
            }
            try {
                publish(collectionSource?.invoke(target, options, page, ::publish)
                    ?: homeRepository.collection(target, page, ::publish, options = options))
                if (token == generation) collectionRetry = null
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { if (token == generation) collectionRetry = page to previous; throw error }
        }
    }

    fun toggleSaved(card: DiscoveryCard) {
        toggleSaved(torrentLibraryEntry(card = card))
    }

    fun toggleSaved(entry: TorrentLibraryEntry) = changeLibrary { app, captured ->
        TorrentLibraryStore.toggleSaved(app, captured, entry)
    }

    fun removeContinueWatching(entry: TorrentLibraryEntry) {
        val closing = lastClosingEngine
        val tracking = streamTracking.takeIf { engine == null }
        changeLibrary { app, captured ->
            closing?.closeAndAwait()
            tracking?.join()
            TorrentOfflineLibrary.clearUnfinishedStreams(app, captured, entry)
            TorrentLibraryStore.removeProgress(app, captured, entry)
            OfflineDownloadSnapshots.requestRefresh()
        }
    }

    fun removeSaved(entry: TorrentLibraryEntry) {
        changeLibrary { app, captured -> TorrentLibraryStore.removeSaved(app, captured, entry) }
    }

    private fun changeLibrary(action: suspend (Application, UserScope) -> Unit) {
        val captured = owner ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            try { action(app, captured); AccountSyncManager.get(app).requestProfileSync(captured.accountId) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutable.update { it.copy(error = "Could not save the Torrent library. Please try again.") } }
        }
    }

    fun openLibraryPage(page: TorrentLibraryPage, originKey: String) {
        val access = com.nikhil.niktv.data.ProfilePortalAccess
        if (page == TorrentLibraryPage.MY_LIST && access.tab(access.TORRENTS, "My List") in access.hidden(getApplication(), owner)) return
        if (mutable.value.libraryPage == page && !mutable.value.downloadsOpen && mutable.value.title == null) return
        cancelLibraryMetadata()
        job?.cancel(); generation++; pauseHomeLoading()
        libraryOrigin = originKey
        pendingResume = null; libraryPlayback = false
        mutable.update { it.copy(directSources = null, home = false, homeCollection = null, libraryPage = page, downloadsOpen = false, title = null,
            sources = null, query = "", titles = emptyList(), loading = null, error = null, returnFocus = null) }
    }

    /** Rebuild a session from identity. Device-local descriptor URLs never enter sync. */
    fun resumeLibrary(entry: TorrentLibraryEntry, originKey: String? = null) {
        if (!permitted(entry.series)) return
        cancelLibraryMetadata()
        pauseHomeLoading()
        pendingResume = entry; libraryPlayback = true
        explicitSourceChoice = false
        downloadTarget = null
        titleOrigin = originKey ?: "home:continue:${entry.key}"
        val card = entry.card
        mutable.update { it.copy(title = card, seasons = emptyList(), episodes = emptyList(), season = entry.season,
            episode = entry.tmdbEpisode, sources = null, selectedSource = null, error = null, returnFocus = null,
            sourcesOpen = false, transferPurpose = TorrentTransferPurpose.STREAM) }
        if (card == null) {
            launch("Reopening torrent…") { token ->
                val captured = owner
                val local = if (captured == null) null else mutable.value.downloads.firstOrNull {
                    it.media.id.startsWith("torrent:raw:${entry.infoHash}:") &&
                        TorrentOfflineLibrary.metadata(getApplication(), captured, it)?.fileName == entry.fileName
                }
                val localUri = local?.let { withContext(Dispatchers.IO) {
                    OfflineMediaDownloads.playableUri(getApplication(), it.requestId, it.sourceUrl, it.downloadId)
                } }
                if (token != generation) return@launch
                if (local != null && localUri != null) { playDownloadInternal(local, localUri, token, entry.positionMillis); return@launch }
                val stored = owner?.let { TorrentLibraryStore.source(getApplication(), it, entry.key) }
                val source = stored ?: validatedTorrentHash(entry.infoHash)?.let { torrentMagnet(it, entry.title) }
                if (token != generation) return@launch
                if (source != null) prepare(source)
                else mutable.update { it.copy(error = "Open the torrent link again to resume this video.", returnFocus = "manual") }
            }
        } else if (!card.series) resumeCatalog(entry, card)
        else {
            val savedEpisode = entry.tmdbEpisode
            mutable.update { it.copy(seasons = listOfNotNull(entry.season), episodes = listOfNotNull(savedEpisode)) }
            // Saved identity is sufficient for source lookup. Refresh the full
            // season list alongside it instead of delaying resume on metadata.
            if (savedEpisode != null) resumeCatalog(entry, card)
            libraryMetadataJob?.cancel()
            libraryMetadataJob = viewModelScope.launch {
                try {
                    val seasons = detailSeasonsLookup(card)
                    val number = entry.season?.takeIf { it in seasons } ?: seasons.firstOrNull()
                    val episodes = number?.let { episodesFor(card, it) }.orEmpty()
                    if (mutable.value.title?.key != card.key) return@launch
                    mutable.update { it.copy(seasons = seasons, season = number, episodes = episodes) }
                    if (savedEpisode == null) mutable.update { it.copy(error = "Choose an episode to continue.") }
                    else if (mutable.value.playing != null && mutable.value.nextTarget == null) planNextEpisode()
                } catch (cancel: CancellationException) { throw cancel }
                catch (_: Exception) { /* Keep the usable saved episode when metadata is unavailable. */ }
            }
        }
    }

    // History is a request to reopen this exact cut. Do not run alternate
    // providers or pick another completed encode of the same movie.
    private fun resumeCatalog(entry: TorrentLibraryEntry, card: DiscoveryCard) {
        val hash = validatedTorrentHash(entry.infoHash)
        if (hash == null || entry.fileName == null || entry.sizeBytes == null) {
            sources()
            return
        }
        val captured = owner ?: return
        val app = getApplication<Application>()
        launch("Checking saved stream…") { token ->
            val rows = ProfileStore(app).scoped(captured).offlineDownloads.first()
            val local = withContext(Dispatchers.IO) {
                rows.firstNotNullOfOrNull { row ->
                    if (!torrentOfflineMatches(row, card, entry.tmdbEpisode) ||
                        !row.requestId.startsWith(TorrentOfflineDownloads.PREFIX)) return@firstNotNullOfOrNull null
                    val job = TorrentOfflineDownloads.load(app, row.requestId.removePrefix(TorrentOfflineDownloads.PREFIX))
                        ?: return@firstNotNullOfOrNull null
                    if (job.owner != captured || job.state != "complete") return@firstNotNullOfOrNull null
                    val variant = row.torrentVariant ?: TorrentOfflineLibrary.legacyVariant(app, captured, row)
                    val file = TorrentVideoFile(job.fileIndex, job.fileName, job.sizeBytes)
                    if (!torrentCanResume(entry, card, entry.tmdbEpisode, file, variant?.substringBefore(':')))
                        return@firstNotNullOfOrNull null
                    TorrentOfflineDownloads.playableUri(app, row.requestId)?.let { row to it }
                }
            }
            if (token != generation || owner != captured) return@launch
            if (local != null) {
                playDownloadInternal(local.first, local.second, token, entry.positionMillis)
                return@launch
            }
            val stored = TorrentLibraryStore.source(app, captured, entry.key)
            if (token != generation || owner != captured) return@launch
            reopenTorrent(matchingTorrentMagnet(stored, hash) ?: torrentMagnet(hash, entry.title))
        }
    }

    fun progress(identity: String, position: Long, duration: Long) {
        val current = mutable.value.playing ?: return
        if (identity != current.progressKey) return
        if (position > 0) playbackStarted()
        if (progressIdentity != current.progressKey) {
            progressIdentity = current.progressKey; progressSavedAt = 0L
            progressPosition = 0L; progressDuration = 0L
        }
        progressPosition = position.coerceAtLeast(0)
        if (duration > 0) progressDuration = duration
        saveProgress()
    }

    fun alternateProgress(playing: PlayingMedia, position: Long, duration: Long) {
        val entry = torrentAlternateProgressEntry(playing, mutable.value.title, position, duration) ?: return
        if (alternateProgressEntry?.key != entry.key || alternateProgressEntry?.episode != entry.episode)
            alternateProgressSavedAt = 0
        alternateProgressEntry = entry
        persistAlternateProgress(force = false)
    }
    private fun persistAlternateProgress(force: Boolean) {
        val captured = owner ?: return
        val entry = alternateProgressEntry ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && alternateProgressSavedAt != 0L && now - alternateProgressSavedAt < 30_000) return
        alternateProgressSavedAt = now
        val app = getApplication<Application>()
        persistenceScope.launch {
            runCatching {
                TorrentLibraryStore.progress(app, captured, entry)
                AccountSyncManager.get(app).requestProfileSync(captured.accountId)
            }
        }
    }
    fun alternateClosed(playing: PlayingMedia) {
        persistAlternateProgress(force = true)
        val target = playing.alternateSource?.target ?: return
        val current = mutable.value
        if (current.title?.id != target.tmdbId) return
        if (target.series) {
            val episode = current.episodes.firstOrNull { it.seasonNumber == target.season && it.episodeNumber == target.episode }
            mutable.update { it.copy(sources = null, episode = episode ?: it.episode,
                returnFocus = episode?.let { ep -> "episode:${ep.seasonNumber}:${ep.episodeNumber}" }) }
        }
    }

    private fun progressEntry(): TorrentLibraryEntry? {
        val current = mutable.value
        val playing = current.playing ?: return null
        if (progressIdentity != playing.progressKey || progressPosition < 5_000) return null
        return torrentLibraryEntry(current.title, current.episode, lastFile, engine?.sourceInfoHash ?: offlineMetadata?.infoHash,
            progressPosition, progressDuration, playing.media.title)
    }

    private fun saveProgress(force: Boolean = false) {
        val captured = owner ?: return
        val entry = progressEntry() ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && progressSavedAt != 0L && now - progressSavedAt < 30_000) return
        progressSavedAt = now
        val app = getApplication<Application>()
        val localSource = lastSource.takeIf { entry.card == null || (entry.infoHash != null && torrentMagnetHash(it.orEmpty()) == entry.infoHash) }
        // These writes cannot delay Next or teardown, and survive this VM's
        // disposal. They retain their captured viewing owner throughout.
        persistenceScope.launch {
            runCatching {
                if (localSource != null) runCatching { TorrentLibraryStore.rememberSource(app, captured, entry.key, localSource) }
                TorrentLibraryStore.progress(app, captured, entry)
                AccountSyncManager.get(app).requestProfileSync(captured.accountId)
            }
        }
    }

    private fun safeLibraryOrigin(key: String?, exclude: String? = null): String? {
        key ?: return null
        val library = mutable.value.library
        fun homeFallback() = if (mutable.value.homeData.hero != null) "home:hero" else "search"
        val prefix = "home:continue:"
        if (key.startsWith(prefix)) {
            val eligible = library.continueWatching.filterNot { it.key == exclude }
            val id = key.removePrefix(prefix)
            if (id == "all" && eligible.size > 10 || eligible.take(10).any { it.key == id }) return key
            return eligible.firstOrNull()?.let { "$prefix${it.key}" } ?: homeFallback()
        }
        if (key.startsWith("download:")) return key.takeIf { origin -> mutable.value.downloads.any { origin == "download:${it.key}" } } ?: "downloads-back"
        if (key.startsWith("library:")) {
            val rows = if (mutable.value.libraryPage == TorrentLibraryPage.CONTINUE_WATCHING) library.continueWatching else library.saved
            return key.takeIf { origin -> rows.any {
                (mutable.value.libraryPage != TorrentLibraryPage.CONTINUE_WATCHING || it.key != exclude) && origin.endsWith(":${it.key}")
            } } ?: "library-back"
        }
        return key
    }

    private fun launch(label: String, action: suspend (Long) -> Unit) {
        job?.cancel()
        val token = ++generation
        mutable.update { it.copy(loading = label, error = null) }
        job = viewModelScope.launch {
            try { action(token) }
            catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) { if (token == generation) mutable.update { it.copy(error = error.message ?: "Please try again.") } }
            finally { if (token == generation) mutable.update { it.copy(loading = null) } }
        }
    }
    fun search() {
        if (mutable.value.query.isBlank() || mutable.value.loading != null && !mutable.value.awaitingSubmit) return
        cancelLibraryMetadata()
        val current = mutable.value
        pauseHomeLoading()
        pendingResume = null; libraryPlayback = false
        mutable.update { it.copy(home = false, homeCollection = null, libraryPage = null, downloadsOpen = false) }
        if (current.query.isBlank()) {
            job?.cancel(); generation++
            mutable.update { it.copy(title = null, sources = null, directSources = null, titles = emptyList(), loading = null, error = null) }
            applyDiscoveryConfiguration(mutable.value.surface)
            return
        }
        mutable.update { it.copy(awaitingSubmit = false) }
        if (current.advancedSearch) {
            mutable.update { it.copy(directSources = TorrentSearchSnapshot(), directSearchRevision = it.directSearchRevision + 1,
                title = null, sources = null, titles = emptyList()) }
            launch("Searching torrent websites…") { token ->
                val result = repository.searchDirect(current.query, torrentSearchScope(current.surface)) { update ->
                    if (token == generation) mutable.update { it.copy(directSources = update) }
                }
                if (token == generation) mutable.update { it.copy(directSources = result, returnFocus = null) }
            }
            return
        }
        launch(if (current.query.isBlank()) "Loading popular titles…" else "Searching TMDB…") { token ->
            val titles = if (current.surface == DashboardSurface.HOME) coroutineScope {
                val movies = async { if (permitted(false)) repository.titles(current.query.trim(), false) else emptyList() }
                val series = async { if (permitted(true)) repository.titles(current.query.trim(), true) else emptyList() }
                val films = movies.await()
                val shows = series.await()
                (0 until maxOf(films.size, shows.size)).flatMap { index ->
                    listOfNotNull(films.getOrNull(index), shows.getOrNull(index))
                }.distinctBy(DiscoveryCard::key)
            } else repository.titles(current.query.trim(), current.surface == DashboardSurface.SERIES)
            if (token == generation) mutable.update { it.copy(titles = titles, title = null, sources = null, returnFocus = null) }
        }
    }
    fun openLibraryDetails(entry: TorrentLibraryEntry, originKey: String? = null) {
        if (!permitted(entry.series)) return
        val card = entry.card ?: return
        val watched = entry.tmdbEpisode ?: mutable.value.library.continueWatching.firstOrNull { it.key == entry.key }?.tmdbEpisode
        open(card, originKey, initialEpisode = watched, startPlayback = false)
    }

    // Browsing a TMDB tile always opens details. Only Continue Watching
    // (resumeLibrary) or an explicit source action may initiate playback.
    fun open(card: DiscoveryCard, originKey: String? = null, preferAlternate: Boolean = true,
        initialEpisode: TmdbEpisode? = null, startPlayback: Boolean = false) {
        if (!permitted(card.series)) return
        job?.cancel(); generation++
        visibleEpisodeRows = emptyList(); forcedMetadata.clear()
        detailParents.clear()
        cancelLibraryMetadata()
        explicitSourceChoice = !preferAlternate
        pauseHomeLoading()
        pendingResume = null; libraryPlayback = false
        titleOrigin = originKey ?: "title:${card.key}"
        val anchor = initialEpisode?.takeIf { card.series }
        mutable.update { it.copy(title = card, seasons = emptyList(), season = anchor?.seasonNumber,
            episodes = listOfNotNull(anchor), episode = anchor,
            sources = null, sourcesOpen = false, selectedSource = null, sourceSearchStopped = false,
            loading = null, error = null, returnFocus = anchor?.let { "episode:${it.seasonNumber}:${it.episodeNumber}" },
            transferPurpose = TorrentTransferPurpose.STREAM) }
        if (!card.series) { if (startPlayback) findSources(preferAlternate) } else launch("Loading seasons…") { token ->
            val seasons = detailSeasonsLookup(card)
            val selected = initialEpisode?.seasonNumber ?: seasons.firstOrNull()
            if (token == generation) mutable.update { it.copy(seasons = seasons, season = selected) }
            selected?.let { number ->
                val episodes = episodesFor(card, number)
                if (token == generation) {
                    val selectedEpisode = anchor?.let { saved -> episodes.firstOrNull {
                        it.seasonNumber == saved.seasonNumber && it.episodeNumber == saved.episodeNumber
                    } ?: saved }
                    mutable.update { it.copy(episodes = if (selectedEpisode != null && episodes.none {
                        row -> row.seasonNumber == selectedEpisode.seasonNumber && row.episodeNumber == selectedEpisode.episodeNumber
                    }) episodes + selectedEpisode else episodes, episode = selectedEpisode) }
                    if (startPlayback) {
                        val start = selectedEpisode ?: episodes.minByOrNull { it.episodeNumber }
                        start?.let { episode(it, preferAlternate) }
                    }
                }
            }
        }
    }
    fun openRelated(card: DiscoveryCard) {
        if (!permitted(card.series)) return
        val current = mutable.value
        if (current.title?.key == card.key || !card.torrentPublished()) return
        val parents = detailParents.toList() + (current to titleOrigin)
        open(card)
        detailParents.addAll(parents.takeLast(32))
    }
    fun season(number: Int) {
        val card = mutable.value.title ?: return
        visibleEpisodeRows = emptyList(); forcedMetadata.clear()
        cancelLibraryMetadata()
        pendingResume = null
        mutable.update { it.copy(season = number, episodes = emptyList(), sources = null, episode = null) }
        launch("Loading season $number…") { token ->
            val episodes = episodesFor(card, number)
            if (token == generation) mutable.update { it.copy(episodes = episodes) }
        }
    }
    fun episode(value: TmdbEpisode, preferAlternate: Boolean = true) {
        cancelLibraryMetadata()
        explicitSourceChoice = !preferAlternate
        pendingResume = null
        mutable.update { it.copy(episode = value, transferPurpose = TorrentTransferPurpose.STREAM) }
        findSources(preferAlternate)
    }

    /** Server selection never enters the playback path. Torrent remains an explicit alternative. */
    fun downloadEpisode(value: TmdbEpisode) {
        val card = mutable.value.title?.takeIf { it.series } ?: return
        if (owner == null) { mutable.update { it.copy(notice = "Open a profile before downloading.") }; return }
        if (mutable.value.episodes.none { it.seasonNumber == value.seasonNumber && it.episodeNumber == value.episodeNumber }) return
        pendingServerDownload = card to value
        val starter = alternateDownloadStarter
        if (starter == null) { downloadEpisodeUsingTorrent(value); return }
        starter(torrentAlternateRequest(card, value)) { target, stream -> downloadServer(card, value, stream, target) }
    }

    fun downloadTorrentInstead() {
        val (card, episode) = pendingServerDownload ?: return
        if (episode != null) {
            if (mutable.value.title?.key == card.key) downloadEpisodeUsingTorrent(episode)
        } else {
            if (mutable.value.title?.key != card.key) open(card, preferAlternate = false, startPlayback = false)
            explicitSourceChoice = true
            mutable.update { it.copy(transferPurpose = TorrentTransferPurpose.DOWNLOAD, episode = null) }
            findSources(preferAlternate = false)
        }
    }

    fun downloadMovie(request: com.nikhil.niktv.ui.AlternateSourceRequest) {
        if (owner == null) { mutable.update { it.copy(notice = "Open a profile before downloading.") }; return }
        val current = mutable.value
        val card = (listOfNotNull(current.title) + current.titles + current.homeData.shelves.flatMap { it.cards } +
            (current.library.continueWatching + current.library.saved).mapNotNull { it.card })
            .firstOrNull { !it.series && it.media.id == request.item.id } ?: return
        pendingServerDownload = card to null
        val starter = alternateDownloadStarter
        if (starter == null) { downloadTorrentInstead(); return }
        starter(torrentAlternateRequest(card)) { target, stream -> downloadServer(card, null, stream, target) }
    }

    fun downloadEpisodeUsingTorrent(value: TmdbEpisode) {
        val current = mutable.value
        if (owner == null) { mutable.update { it.copy(notice = "Open a profile before downloading.") }; return }
        if (current.title?.series != true || current.episodes.none {
            it.seasonNumber == value.seasonNumber && it.episodeNumber == value.episodeNumber
        }) return
        cancelLibraryMetadata()
        pendingResume = null
        explicitSourceChoice = true
        mutable.update { it.copy(episode = value, transferPurpose = TorrentTransferPurpose.DOWNLOAD) }
        findSources(preferAlternate = false)
    }

    private fun downloadServer(card: DiscoveryCard, episode: TmdbEpisode?, stream: com.nikhil.niktv.data.AlternateStream, target: com.nikhil.niktv.data.AlternateSourceTarget) {
        val captured = owner ?: return
        if (!com.nikhil.niktv.data.alternateStreamDownloadable(stream)) {
            mutable.update { it.copy(notice = "This source cannot be downloaded. Choose another server or a torrent.") }; return
        }
        viewModelScope.launch {
            try {
                serverDownloads.lock()
                try {
                    val app = getApplication<Application>()
                    val existing = ProfileStore(app).scoped(captured).offlineDownloads.first()
                        .firstOrNull { !it.requestId.startsWith(TorrentOfflineDownloads.PREFIX) && torrentOfflineMatches(it, card, episode) }
                    if (existing != null && withContext(Dispatchers.IO) {
                        OfflineMediaDownloads.info(app, existing.requestId, existing.downloadId).status
                    } !in setOf(OfflineDownloadStatus.FAILED, OfflineDownloadStatus.MISSING)) {
                        mutable.update { it.copy(notice = "This episode is already downloaded or downloading.") }; return@launch
                    }
                    val title = card.title + episode?.let { " - S${it.seasonNumber}E${it.episodeNumber}" }.orEmpty()
                    var handle: com.nikhil.niktv.data.OfflineDownloadHandle? = null
                    withContext(NonCancellable + Dispatchers.IO) {
                        try {
                            handle = OfflineMediaDownloads.enqueue(app, captured, title,
                                stream.url, stream.headers, stream.format, stream.abibli)
                            TorrentOfflineLibrary.register(app, captured, requireNotNull(handle), card, episode,
                                TorrentVideoFile(-1, "$title.mp4", 0L), null,
                                com.nikhil.niktv.ui.selectedAlternateTarget(target, stream).copy(preferredHeight = stream.height))
                        } catch (failure: Exception) {
                            handle?.let { OfflineMediaDownloads.remove(app, it.requestId, it.downloadId) }
                            throw failure
                        }
                    }
                    existing?.let { runCatching { ProfileStore(app).deleteReplacedOfflineFile(it, captured) } }
                    mutable.update { it.copy(notice = "Server download queued. Find it in Offline downloads.") }
                } finally { serverDownloads.unlock() }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                mutable.update { it.copy(notice = "Could not queue this server download. Choose another server or a torrent.") }
            }
        }
    }
    fun sources() = findSources(preferAlternate = true)

    /** An explicit user choice bypasses alternate servers and searches torrents. */
    fun torrentSources() {
        explicitSourceChoice = true
        findSources(preferAlternate = false)
    }

    fun showTorrentSources() {
        if (mutable.value.sources != null) mutable.update { it.copy(sourcesOpen = true) }
        else torrentSources()
    }

    fun selectTorrentSource(source: TorrentSource) {
        if (mutable.value.sources?.results?.any { it.key == source.key } == true)
            mutable.update { it.copy(selectedSource = source) }
    }

    /** Keep partial results usable and reject callbacks from the cancelled search. */
    fun stopTorrentSourceSearch() {
        if (!mutable.value.sourcesOpen || mutable.value.loading == null) return
        generation++
        job?.cancel(); job = null
        mutable.update { it.copy(loading = null, sourceSearchStopped = true) }
    }

    fun dismissTorrentSources() {
        val current = mutable.value
        mutable.update { it.copy(sourcesOpen = false, returnFocus = current.episode?.let { ep ->
            "episode:${ep.seasonNumber}:${ep.episodeNumber}"
        } ?: "movie-sources") }
    }

    fun searchTorrents(request: com.nikhil.niktv.ui.AlternateSourceRequest) {
        mutable.update { it.copy(transferPurpose = TorrentTransferPurpose.STREAM) }
        val current = mutable.value
        val target = request.series ?: request.item
        val card = (listOfNotNull(current.title) + current.titles + current.homeData.shelves.flatMap { it.cards } +
            (current.library.continueWatching + current.library.saved).mapNotNull { it.card })
            .firstOrNull { it.media.id == target.id } ?: return
        explicitSourceChoice = true
        val episode = if (card.series && request.episode != null) TmdbEpisode(
            request.season ?: request.item.seasonNumber ?: 1, request.episode,
            request.item.title, request.item.description, request.item.episodeAirDate, request.item.logo) else null
        if (current.title?.key != card.key) open(card, preferAlternate = false, initialEpisode = episode, startPlayback = true)
        else if (episode != null && current.episode?.seasonNumber == episode.seasonNumber &&
            current.episode.episodeNumber == episode.episodeNumber && current.sources != null) showTorrentSources()
        else if (episode != null) this.episode(episode, preferAlternate = false)
        else if (!card.series) showTorrentSources()
        else mutable.update { it.copy(sources = null, episode = null) }
    }

    private fun findSources(preferAlternate: Boolean) {
        val card = mutable.value.title ?: return
        val episode = mutable.value.episode
        mutable.update { it.copy(sources = if (preferAlternate) null else TorrentSearchSnapshot(emptyList(), emptySet(), emptyMap()),
            sourcesOpen = !preferAlternate, sourceSearchStopped = false, selectedSource = null, files = emptyList()) }
        launch("Checking offline copy…") { token ->
            val offline = if (explicitSourceChoice) null else completedDownload(card, episode)
            if (token != generation) return@launch
            if (offline != null) {
                playDownloadInternal(offline.first, offline.second, token, pendingResume?.positionMillis ?: 0L)
                return@launch
            }
            val starter = alternateStarter
            if (preferAlternate && !explicitSourceChoice && starter != null) {
                mutable.update { it.copy(loading = null) }
                starter(torrentAlternateRequest(card, episode).copy(resumePositionMillis = pendingResume?.positionMillis)) { outcome ->
                    if (token == generation) when (outcome) {
                        com.nikhil.niktv.ui.AlternateAutoplayOutcome.UNAVAILABLE -> findSources(preferAlternate = false)
                        com.nikhil.niktv.ui.AlternateAutoplayOutcome.PLAYING,
                        com.nikhil.niktv.ui.AlternateAutoplayOutcome.CANCELLED -> mutable.update {
                            it.copy(loading = null, sources = null, sourcesOpen = false)
                        }
                    }
                }
                return@launch
            }
            mutable.update { it.copy(loading = "Searching torrent sources…", sourcesOpen = true,
                sources = TorrentSearchSnapshot(emptyList(), emptySet(), emptyMap())) }
            val results = torrentSourcesLookup(card, episode) { update ->
                if (token == generation) mutable.update { it.copy(sources = update) }
            }
            if (token == generation) {
                mutable.update { it.copy(sources = results) }
                pendingResume?.infoHash?.takeUnless { explicitSourceChoice }?.let { preferred -> results.results.firstOrNull { it.infoHash == preferred } }
                    ?.let(::source)
            }
        }
    }
    fun source(source: TorrentSource) {
        if (mutable.value.transferPurpose == TorrentTransferPurpose.DOWNLOAD) { download(source); return }
        if (source.addon?.url != null) { playStremioHttp(source); return }
        // Listing categories are hints. The actual metadata filenames decide playback.
        downloadTarget = TorrentDownloadTarget(mutable.value.title, mutable.value.episode, source)
        mutable.update { it.copy(selectedSource = source, transferPurpose = TorrentTransferPurpose.STREAM, returnFocus = "source:${source.key}") }
        val current = mutable.value
        val card = current.title
        if (card == null) {
            launch("Checking offline copy…") { token ->
                val offline = mutable.value.downloads.firstOrNull { source.infoHash.isNotBlank() && it.media.id.startsWith("torrent:raw:${source.infoHash}:") &&
                    (source.addon?.fileIndex == null || it.media.id.substringAfterLast(':').toIntOrNull() == source.addon.fileIndex) }
                val uri = offline?.let { withContext(Dispatchers.IO) {
                    OfflineMediaDownloads.playableUri(getApplication(), it.requestId, it.sourceUrl, it.downloadId)
                } }
                if (token != generation) return@launch
                if (offline != null && uri != null) playDownloadInternal(offline, uri, token)
                else prepare(source.source)
            }
            return
        }
        launch("Checking offline copy…") { token ->
            val hash = validatedTorrentHash(source.infoHash) ?: torrentMagnetHash(source.source)
            pendingResume = torrentResumeForSelection(current.library.continueWatching, card, current.episode, hash)
            val offline = completedDownload(card, current.episode, source)
            if (token != generation) return@launch
            if (offline != null) playDownloadInternal(offline.first, offline.second, token)
            else reopenTorrent(source.source)
        }
    }
    fun copyMagnet(source: TorrentSource) {
        viewModelScope.launch {
            try {
                val resolved = repository.resolveSource(source)
                val magnet = resolved.magnetUri.takeIf { torrentMagnetHash(it) != null }
                    ?: throw IllegalStateException("This source provides a torrent file, not a magnet link.")
                val app = getApplication<Application>()
                val clipboard = app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Magnet link", magnet))
                mutable.update { it.copy(notice = "Magnet link copied.") }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { mutable.update { it.copy(notice = error.message ?: "Could not copy the magnet link. Try again.") } }
        }
    }
    fun download(source: TorrentSource) {
        if (source.addon?.url != null) {
            val card = mutable.value.title ?: return
            val episode = mutable.value.episode
            val stream = requireNotNull(source.addon)
            downloadServer(card, episode, com.nikhil.niktv.data.AlternateStream(stream.id, source.provider,
                requireNotNull(stream.url), stream.headers, stremioVideoFormat(stream.url)),
                com.nikhil.niktv.data.AlternateSourceTarget(card.title, card.series, card.id,
                    card.date?.take(4)?.toIntOrNull(), episode?.seasonNumber, episode?.episodeNumber))
            return
        }
        val card = mutable.value.title
        if (owner == null) { mutable.update { it.copy(error = "Open a profile before downloading.") }; return }
        val episode = mutable.value.episode
        if (card?.series == true && episode == null) return
        val captured = owner
        val app = getApplication<Application>()
        val cached = episodeCache.filterKeys { it.first == card?.id }.mapKeys { it.key.second }
        val seasons = mutable.value.seasons
        // Independent of navigation and playback. Leaving this screen cannot cancel the request.
        if (mutable.value.sourcesOpen && mutable.value.transferPurpose == TorrentTransferPurpose.DOWNLOAD) {
            dismissTorrentSources()
        }
        persistenceScope.launch {
            val message = try {
                val result = enqueueTorrentSource(app, captured, card, episode, source)
                if (card?.series == true) runCatching { TorrentOfflineLibrary.rememberSequence(app, captured, card.id, seasons, cached) }
                result
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { "Could not queue this download. Check Downloads and try again." }
            withContext(Dispatchers.Main.immediate) {
                if (viewModelScope.isActive) {
                    mutable.update { it.copy(notice = message) }
                    if (mutable.value.downloadsOpen) refreshFileDownloads()
                    OfflineDownloadSnapshots.requestRefresh()
                }
            }
        }
    }
    fun chooseSource(position: Long) {
        val current = mutable.value
        val card = current.title ?: return
        val saved = (progressEntry() ?: current.library.continueWatching.firstOrNull {
            it.tmdbId == card.id && it.series == card.series &&
                (!card.series || it.season == current.episode?.seasonNumber && it.episode == current.episode?.episodeNumber)
        })?.let { if (position > 0) it.copy(positionMillis = position) else it }
        val fromLibrary = libraryPlayback
        exitPlayer()
        libraryPlayback = fromLibrary
        pendingResume = saved
        explicitSourceChoice = true
        mutable.update { it.copy(title = card, episode = current.episode, seasons = current.seasons,
            season = current.season, episodes = current.episodes, sources = current.sources,
            returnFocus = current.selectedSource?.let { source -> "source:${source.key}" }, transferPurpose = TorrentTransferPurpose.STREAM) }
        if (current.sources?.results.isNullOrEmpty()) sources()
    }
    fun openTorrentFile(uri: android.net.Uri) {
        exitPlayer()
        pauseHomeLoading()
        launch("Reading torrent file…") { token ->
            val source = TorrentDescriptorStore.import(getApplication(), uri)
            if (token == generation) manual(source)
        }
    }

    fun manual(source: String) {
        cancelLibraryMetadata()
        pendingResume = null; libraryPlayback = false
        downloadTarget = null
        // The generic link entry has no verified TMDB association. Never attach
        // its file/progress to a title or episode left behind by navigation.
        mutable.update { it.copy(title = null, episode = null, season = null, seasons = emptyList(), episodes = emptyList(),
            sources = null, selectedSource = null, transferPurpose = TorrentTransferPurpose.STREAM, returnFocus = "manual") }
        prepare(source)
    }
    fun prepare(source: String) {
        pauseHomeLoading()
        stopNextPreparation(); nextPlanJob?.cancel()
        videoStarted = false
        offlineMetadata = null
        stopTransfer()
        val closing = lastClosingEngine
        mutable.update { it.copy(transfer = TorrentStreamStatus(stage = "Connecting to torrent…"), files = emptyList(), error = null) }
        lastSource = source.trim(); retrySource = source.trim()
        val selected = TorrentStreamEngine(getApplication(), streamOptions().copy(
            allowDownloadFiles = downloadTarget != null && downloadTarget?.card == null))
        engine = selected
        launch("Connecting to torrent…") { token ->
            repository.detailProvider(source.trim())?.let { provider -> mutable.update { it.copy(
                loading = "Resolving $provider source…", transfer = TorrentStreamStatus(stage = "Resolving $provider source…")) } }
            val resolved = repository.resolveInput(source.trim())
            if (token != generation || engine !== selected) return@launch
            lastSource = resolved
            mutable.update { it.copy(loading = "Connecting to torrent…") }
            closing?.closeAndAwait()
            observeTransfer(selected)
            val files = selected.prepare(resolved)
            if (token != generation || engine !== selected) return@launch
            mutable.update { it.copy(files = files) }
            val episode = mutable.value.episode
            val matching = episode?.let { ep -> files.filter { torrentEpisodeFileMatches(it.name, ep.seasonNumber, ep.episodeNumber) } }
            val remembered = pendingResume?.let { saved -> files.singleOrNull { file ->
                file.name.substringAfterLast('/').substringAfterLast('\\') == saved.fileName && file.sizeBytes == saved.sizeBytes
            } }
            val addon = mutable.value.selectedSource?.takeIf { it.source == source.trim() }?.addon
            val restoring = pendingResume?.takeIf { libraryPlayback && !explicitSourceChoice && it.card != null &&
                it.infoHash != null && mutable.value.selectedSource == null }
            val automatic = if (restoring != null) {
                remembered?.takeIf { torrentCanResume(restoring, mutable.value.title, episode, it, selected.sourceInfoHash) }
                    ?: throw java.io.IOException("The saved video is no longer available from this torrent. Choose another source.")
            } else if (addon != null) selectStremioTorrentFile(files, addon, episode)
                ?: throw java.io.IOException("The add-on's selected media file is not available in this torrent.")
            else if (remembered != null && pendingResume?.infoHash == selected.sourceInfoHash) remembered
            else if (episode != null) matching?.singleOrNull() else files.singleOrNull()
            if (automatic != null && (automatic.media || mutable.value.transferPurpose == TorrentTransferPurpose.DOWNLOAD))
                selectFile(selected, automatic, token)
        }
    }
    fun file(value: TorrentVideoFile) {
        // Selecting again while native buffering is in flight used to cancel its owner.
        if (mutable.value.loading != null) return
        val selected = engine ?: return
        launch(if (mutable.value.transferPurpose == TorrentTransferPurpose.DOWNLOAD || !value.media)
            "Queuing download…" else "Buffering video…") { token -> selectFile(selected, value, token) }
    }
    private suspend fun selectFile(selected: TorrentStreamEngine, file: TorrentVideoFile, token: Long) {
        if (mutable.value.transferPurpose == TorrentTransferPurpose.STREAM && file.media) {
            startFile(selected, file, token); return
        }
        queueFile(selected, file, token, downloadTarget ?: return, false)
    }

    suspend fun playingDownloadKey(snapshot: TorrentPortalState): String? {
        if (snapshot.transfer == null || snapshot.playing?.offlinePlayback != false) return null
        val captured = owner ?: return null
        val selected = engine ?: return null
        val file = lastFile ?: return null
        val input = lastSource ?: return null
        val hash = selected.sourceInfoHash ?: snapshot.selectedSource?.infoHash.orEmpty()
        val identity = snapshot.title?.let { torrentOfflineMediaId(it, snapshot.episode) }
            ?: "torrent:raw:$hash:${file.index}"
        val source = snapshot.selectedSource?.let { torrentDownloadInput(it, input) } ?: input
        return matchingTorrentDownload(snapshot.downloads, identity, torrentFileVariant(hash, source, file.index)) {
            TorrentOfflineLibrary.legacyVariant(getApplication(), captured, it)
        }?.key
    }

    private fun trackStream(selected: TorrentStreamEngine, snapshot: TorrentPortalState) {
        val captured = owner ?: return
        val app = getApplication<Application>()
        val file = selected.streamingFile ?: return
        val input = lastSource ?: return
        val cacheKey = selected.cacheKey ?: return
        val hash = selected.sourceInfoHash ?: snapshot.selectedSource?.infoHash.orEmpty()
        val source = snapshot.selectedSource?.let { torrentDownloadInput(it, input) } ?: input
        val card = snapshot.title
        val episode = snapshot.episode
        if (card?.series == true && episode == null) return
        val identity = if (card == null) "torrent:raw:$hash:${file.index}" else torrentOfflineMediaId(card, episode)
        val variant = torrentFileVariant(hash, source, file.index)
        val seasons = snapshot.seasons
        val cached = episodeCache.filterKeys { it.first == card?.id }.mapKeys { it.key.second }
        streamTracking = persistenceScope.launch {
            try {
                val existing = matchingTorrentDownload(ProfileStore(app).scoped(captured).offlineDownloads.first(), identity, variant) {
                    TorrentOfflineLibrary.legacyVariant(app, captured, it)
                }
                val saved = existing?.let { TorrentOfflineDownloads.load(app, it.requestId.removePrefix(TorrentOfflineDownloads.PREFIX)) }
                if (existing != null && (saved == null || saved.owner != captured || saved.streamCacheKey != cacheKey ||
                    saved.state != "paused" || saved.fileIndex != file.index || saved.fileName != file.name || saved.sizeBytes != file.sizeBytes)) return@launch
                val job = saved ?: TorrentDownloadJob(java.util.UUID.randomUUID().toString(), identity,
                    card?.title ?: file.name.substringAfterLast('/'), source, file.index, file.name, file.sizeBytes,
                    captured, state = "paused", streamCacheKey = cacheKey)
                if (!TorrentOfflineDownloads.attachStream(app, job)) return@launch
                try {
                    if (saved == null) {
                        val handle = com.nikhil.niktv.data.OfflineDownloadHandle(TorrentOfflineDownloads.PREFIX + job.id, fileType = job.extension.uppercase())
                        try {
                            if (card == null) TorrentOfflineLibrary.registerRaw(app, captured, handle, file, hash, onlyIfAbsent = true)
                            else TorrentOfflineLibrary.register(app, captured, handle, card, episode, file, hash,
                                torrentVariant = variant, onlyIfAbsent = true)
                        } catch (failure: Exception) {
                            ProfileStore(app).deleteUnreferencedTransfer(handle.requestId, -1, captured)
                            throw failure
                        }
                        if (card?.series == true) runCatching { TorrentOfflineLibrary.rememberSequence(app, captured, card.id, seasons, cached) }
                    }
                    OfflineDownloadSnapshots.requestRefresh()
                    selected.status.first { progress ->
                        if (progress.stage == "Closed" || progress.error != null) return@first true
                        if (progress.stage.startsWith("Checking")) return@first false
                        val bytes = progress.verifiedRanges.sumOf { it.endExclusiveBytes - it.startBytes }
                        val complete = if (bytes == file.sizeBytes) selected.verifiedStreamFile(file) else null
                        !TorrentOfflineDownloads.recordStream(app, job, bytes, complete)
                    }
                } finally {
                    TorrentOfflineDownloads.detachStream(job.id)
                    OfflineDownloadSnapshots.requestRefresh()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (selected.status.value.stage != "Closed") mutable.update { it.copy(notice = "Could not save this stream offline. Check storage or use Download.") }
            }
        }
    }

    private var savingStream = false

    fun downloadPlayingTorrent() {
        val snapshot = mutable.value
        val selected = engine ?: return
        val file = lastFile ?: return
        if (savingStream || snapshot.playing?.offlinePlayback != false) return
        savingStream = true
        val token = generation
        viewModelScope.launch {
            try {
                queueFile(selected, file, token, TorrentDownloadTarget(snapshot.title, snapshot.episode, snapshot.selectedSource), true)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutable.update { it.copy(notice = "Could not save this stream. Check free space and try again.") } }
            finally { savingStream = false }
        }
    }

    private suspend fun queueFile(selected: TorrentStreamEngine, file: TorrentVideoFile, token: Long,
        target: TorrentDownloadTarget, keepPlaying: Boolean) {
        val captured = owner ?: return
        val app = getApplication<Application>()
        val card = target.card
        val metadataHash = selected.sourceInfoHash ?: target.source?.infoHash.orEmpty()
        val resolved = requireNotNull(lastSource)
        val downloadSource = target.source?.let { torrentDownloadInput(it, resolved) } ?: resolved
        val identity = if (card == null) "torrent:raw:$metadataHash:${file.index}" else torrentOfflineMediaId(card, target.episode)
        val variant = torrentFileVariant(metadataHash, downloadSource, file.index)
        val existing = if (!file.media) null else matchingTorrentDownload(
            ProfileStore(app).scoped(captured).offlineDownloads.first(), identity, variant
        ) { TorrentOfflineLibrary.legacyVariant(app, captured, it) }
        if (token != generation || engine !== selected) return
        val priorFile = if (!file.media) withContext(Dispatchers.IO) {
            TorrentOfflineDownloads.files(app, captured).firstOrNull { it.identity == identity }
        } else null
        if (priorFile != null && priorFile.state in setOf("paused", "stopped", "failed")) {
            stopTransfer()
            mutable.update { it.copy(files = emptyList(), transfer = null) }
            controlTransfer(TorrentOfflineDownloads.PREFIX + priorFile.id, true)
            return
        }
        if (priorFile != null && priorFile.state !in setOf("failed", "cancelled")) {
            stopTransfer()
            mutable.update { it.copy(files = emptyList(), transfer = null, notice = "This file is already in Torrent downloads.") }
            refreshFileDownloads()
            return
        }
        val mirrored = existing?.let { entry -> withContext(Dispatchers.IO) {
            TorrentOfflineDownloads.load(app, entry.requestId.removePrefix(TorrentOfflineDownloads.PREFIX))?.let {
                it.streamCacheKey != null && it.owner == captured && it.state == "paused"
            }
        } } == true
        if (existing != null && !(mirrored && keepPlaying)) {
            val info = withContext(Dispatchers.IO) { OfflineMediaDownloads.info(app, existing.requestId, existing.downloadId) }
            if (token != generation || engine !== selected) return
            if (info.status in setOf(OfflineDownloadStatus.PAUSED, OfflineDownloadStatus.FAILED) &&
                existing.requestId.startsWith(TorrentOfflineDownloads.PREFIX)) {
                val retained = withContext(Dispatchers.IO) {
                    TorrentOfflineDownloads.load(app, existing.requestId.removePrefix(TorrentOfflineDownloads.PREFIX))
                }
                if (token != generation || engine !== selected) return
                if (retained != null && retained.owner == captured && retained.state != "cancelled") {
                    if (!keepPlaying) {
                        stopTransfer()
                        mutable.update { it.copy(files = emptyList(), transfer = null) }
                    }
                    if (retained.samePayload(downloadSource, file)) controlTransfer(existing.requestId, true)
                    else mutable.update { it.copy(notice = "A different source is saved. Resume it in Downloads or choose Redownload to start over.") }
                    return
                }
            }
            if (info.status !in setOf(OfflineDownloadStatus.FAILED, OfflineDownloadStatus.MISSING)) {
                if (keepPlaying) {
                    mutable.update { it.copy(notice = "Already in Torrent downloads.") }
                    return
                }
                stopTransfer()
                mutable.update { it.copy(files = emptyList(), transfer = null, notice = if (info.status == OfflineDownloadStatus.COMPLETE) "Already available in Offline downloads." else "This video is already downloading.") }
                return
            }
        }
        var handle: com.nikhil.niktv.data.OfflineDownloadHandle? = null
        var registration: OfflineMediaDownload? = null
        var committed = false
        val cachedSeasons = episodeCache.filterKeys { it.first == card?.id }.mapKeys { it.key.second }
        val seasons = mutable.value.seasons
        try {
            // Cancellation during the enqueue/metadata boundary must still own
            // the new request and clean it up, rather than abandon a hidden worker.
            withContext(NonCancellable + Dispatchers.IO) {
                val title = if (card == null) file.name.substringAfterLast('/')
                    else if (target.episode == null) card.title else "${card.title} · S${target.episode.seasonNumber}:E${target.episode.episodeNumber}"
                handle = TorrentOfflineDownloads.enqueue(app, identity, title,
                    downloadSource, file.index, file.name, file.sizeBytes, captured, genericFile = !file.media,
                    seedPartial = if (keepPlaying) ({ root -> selected.copyStreamPieces(root, file) }) else null)
                registration = when {
                    !file.media -> null
                    card == null -> TorrentOfflineLibrary.registerRaw(app, captured, handle!!, file, metadataHash)
                    else -> TorrentOfflineLibrary.register(app, captured, handle!!, card, target.episode, file, metadataHash,
                        torrentVariant = if (existing == null) variant else existing.torrentVariant)
                }
                if (card?.series == true) TorrentOfflineLibrary.rememberSequence(app, captured, card.id, seasons, cachedSeasons)
            }
            currentCoroutineContext().ensureActive()
            if (!keepPlaying && (token != generation || engine !== selected)) return
            committed = true
        } finally {
            if (!committed) withContext(NonCancellable + Dispatchers.IO) {
                val store = ProfileStore(app)
                val removed = registration?.let { store.deleteOfflineFiles(listOf(it), captured).isNotEmpty() } == true
                if (!removed) handle?.let { store.deleteUnreferencedTransfer(it.requestId, it.downloadId, captured) }
            }
        }
        if (keepPlaying) {
            if (mirrored && existing != null) persistenceScope.launch { runCatching { ProfileStore(app).deleteReplacedOfflineFile(existing, captured) } }
            mutable.update { it.copy(notice = "Saved to download queue.") }
            return
        }
        stopTransfer()
        downloadTarget = null
        mutable.update { it.copy(files = emptyList(), transfer = null, notice = if (file.media) "Download queued. Find it in Offline downloads." else "File queued. Find it in Torrent downloads.") }
        refreshFileDownloads()
        if (priorFile != null) {
            val request = TorrentOfflineDownloads.PREFIX + priorFile.id
            runCatching { ProfileStore(app).deleteUnreferencedTransfer(request, -1, captured) }
        }
        if (existing != null) persistenceScope.launch { runCatching { ProfileStore(app).deleteReplacedOfflineFile(existing, captured) } }
    }
    private suspend fun startFile(selected: TorrentStreamEngine, file: TorrentVideoFile, token: Long, position: Long = 0) {
        val url = selected.play(file.index)
        if (token != generation || engine !== selected) return
        lastFile = file
        val current = mutable.value
        val saved = pendingResume
        val sameManualFile = saved?.let { torrentCanResume(it, current.title, current.episode, file, selected.sourceInfoHash) } == true
        val resumePosition = if (position > 0) position else saved?.positionMillis?.takeIf { sameManualFile } ?: 0L
        pendingResume = null
        explicitSourceChoice = false
        val title = current.title
        val episode = current.episode
        val display = if (episode != null) "${title?.title.orEmpty()} · S${episode.seasonNumber}:E${episode.episodeNumber} · ${episode.name.orEmpty()}"
            else title?.title ?: file.name.substringAfterLast('/')
        val media = if (title != null && episode != null) episodeMedia(TorrentEpisodeTarget(title, episode)).copy(title = display)
            else title?.media?.copy(id = "torrent:tmdb:movie:${title.id}", title = display)
                ?: MediaItem("torrent:manual:${lastSource.hashCode()}:${file.index}", display, null, null)
        videoStarted = false
        mutable.update { it.copy(playing = makePlaying(media, url, file, resumePosition, title, episode),
            nextTarget = null, nextStatus = null, nextReady = false, advanceRequested = false) }
        planNextEpisode()
    }

    private fun stremioVideoFormat(url: String): String = when (url.substringBefore('?').substringAfterLast('.').lowercase()) {
        "m3u8" -> "hls"
        "mpd" -> "dash"
        else -> "mp4"
    }

    private fun playStremioHttp(source: TorrentSource) {
        val playback = source.addon ?: return
        val url = playback.url ?: return
        val card = mutable.value.title ?: return
        val episode = mutable.value.episode
        pauseHomeLoading(); stopNextPreparation(); nextPlanJob?.cancel(); stopTransfer()
        downloadTarget = null
        val position = pendingResume?.positionMillis ?: 0L
        pendingResume = null; offlineMetadata = null
        // Persist title/episode progress, never the signed HTTP URL or headers.
        lastSource = null; retrySource = null
        lastFile = TorrentVideoFile(-1, "stremio.${stremioVideoFormat(url)}", source.sizeBytes)
        val media = if (episode != null) episodeMedia(TorrentEpisodeTarget(card, episode)) else card.media.copy(id = "torrent:tmdb:movie:${card.id}")
        videoStarted = false
        mutable.update { it.copy(selectedSource = source, sourcesOpen = false, files = emptyList(), transfer = null,
            loading = null, error = null, transferPurpose = TorrentTransferPurpose.STREAM,
            playing = makePlaying(media, url, requireNotNull(lastFile), position, card, episode).copy(
                playbackFormat = stremioVideoFormat(url), streamRequestHeaders = playback.headers, sidecarSubtitles = playback.subtitles)) }
        planNextEpisode()
    }
    fun retry(position: Long) {
        val current = mutable.value
        val media = current.playing ?: return
        if (current.selectedSource?.addon?.url != null) {
            mutable.update { it.copy(playing = media.copy(resumePositionMillis = position.coerceAtLeast(0),
                playbackAttemptId = java.util.UUID.randomUUID().toString(), decoderSessionId = java.util.UUID.randomUUID().toString())) }
            return
        }
        val file = lastFile ?: return
        // A healthy torrent lease already owns its loopback route. Reopening the
        // player's connection must not try to select/start the torrent twice.
        if (media.offlinePlayback || engine != null && current.transfer?.error == null) {
            mutable.update { it.copy(playing = media.copy(resumePositionMillis = position.coerceAtLeast(0),
                playbackAttemptId = java.util.UUID.randomUUID().toString(), decoderSessionId = java.util.UUID.randomUUID().toString())) }
            return
        }
        val source = lastSource ?: return
        stopNextPreparation(); nextPlanJob?.cancel()
        stopTransfer()
        val closing = lastClosingEngine
        val selected = TorrentStreamEngine(getApplication(), streamOptions())
        engine = selected
        mutable.update { it.copy(playing = null) }
        observeTransfer(selected)
        launch("Reconnecting to torrent…") { token ->
            closing?.closeAndAwait()
            val files = selected.prepare(source)
            if (token != generation || engine !== selected) return@launch
            val sameFile = files.singleOrNull { it.index == file.index && it.name == file.name && it.sizeBytes == file.sizeBytes }
            if (sameFile != null) startFile(selected, sameFile, token, position)
            else mutable.update { it.copy(files = files, error = "Choose the video again to continue.") }
        }
    }
    fun playbackEngine(value: PlaybackEngine) { mutable.update { it.copy(playbackEngine = value) }; viewModelScope.launch { ProfileStore(getApplication()).setPlaybackEngine(value) } }
    fun retryDecoder(position: Long) {
        // Match the shared player's bounded decoder recovery. It excludes the
        // failed codec internally; changing a global engine preference here
        // would bypass that policy and affect other portals.
        mutable.update { state -> state.copy(playing = state.playing?.let {
            it.copy(decoderRecoveryCount = (it.decoderRecoveryCount + 1).coerceAtMost(3))
        }) }
        retry(position)
    }
    fun exitPlayer() {
        cancelLibraryMetadata()
        val wasPlaying = mutable.value.playing != null
        val completedKey = progressEntry()?.takeIf { it.completed }?.key
        saveProgress(force = true)
        job?.cancel(); generation++
        nextPlanJob?.cancel(); stopNextPreparation(); videoStarted = false
        stopTransfer()
        val returning = if (wasPlaying && offlineEpisodeReturn) mutable.value.episode?.let { "episode:${it.seasonNumber}:${it.episodeNumber}" }
            else if (wasPlaying && libraryPlayback) safeLibraryOrigin(titleOrigin, completedKey) else mutable.value.returnFocus
        mutable.update { it.copy(playing = null, loading = null, files = emptyList(), transfer = null, error = null,
            title = if (wasPlaying && libraryPlayback) null else it.title,
            sources = if (wasPlaying && libraryPlayback) null else it.sources, returnFocus = returning,
            nextTarget = null, nextStatus = null, nextReady = false, advanceRequested = false) }
        if (wasPlaying) { libraryPlayback = false; pendingResume = null; offlineMetadata = null; offlineEpisodeReturn = false }
        downloaded.value = null
    }
    fun cancelTransfer() { exitPlayer(); explicitSourceChoice = true }
    fun chooseAfterFailure() {
        if (mutable.value.title == null) return
        generation++
        job?.cancel()
        stopTransfer()
        explicitSourceChoice = true
        mutable.update { it.copy(transfer = null, error = null, files = emptyList(), loading = null,
            transferPurpose = TorrentTransferPurpose.STREAM) }
        torrentSources()
    }

    fun retryTransfer() {
        if (mutable.value.loading != null) return
        val active = engine
        val stalled = active?.stalledFile
        if (stalled != null && active.status.value.error == null) file(stalled)
        else (retrySource ?: lastSource)?.let(::prepare)
    }
    private fun stopTransfer() {
        transferJob?.cancel(); transferJob = null
        engine?.let { lastClosingEngine = it; it.close() }; engine = null
    }
    fun back(): Boolean {
        visibleEpisodeRows = emptyList(); forcedMetadata.clear()
        cancelLibraryMetadata()
        val current = mutable.value
        if (current.playing != null) { exitPlayer(); return true }
        if (current.transfer != null || current.files.isNotEmpty()) { cancelTransfer(); return true }
        if (current.sourcesOpen && current.sources != null) { dismissTorrentSources(); return true }
        job?.cancel(); generation++
        if (current.downloadsOpen) {
            mutable.update { it.copy(downloadsOpen = false, rootSurface = downloadsOriginSurface, home = downloadsOriginSurface == DashboardSurface.HOME,
                series = downloadsOriginSurface == DashboardSurface.SERIES, title = null, sources = null, loading = null, error = null, returnFocus = "downloads") }
            applyDiscoveryConfiguration(downloadsOriginSurface)
            return true
        }
        if (current.title != null) {
            if (detailParents.isNotEmpty()) {
                val (parent, origin) = detailParents.removeLast()
                titleOrigin = origin
                // Returning from a related title is navigation only. A previously
                // dismissed, unfinished search must not restart autoplay on Back.
                mutable.update { it.copy(title = parent.title, seasons = parent.seasons, season = parent.season,
                    episodes = parent.episodes, episode = parent.episode, sources = parent.sources,
                    sourcesOpen = false, selectedSource = parent.selectedSource, transferPurpose = parent.transferPurpose,
                    sourceSearchStopped = parent.sourceSearchStopped || parent.sources?.finished == false,
                    loading = null, error = parent.error,
                    returnFocus = if (parent.title?.series == true) "series-options" else "movie-sources") }
                return true
            }
            mutable.update { it.copy(title = null, sources = null, loading = null, error = null,
                returnFocus = safeLibraryOrigin(titleOrigin) ?: "title:${current.title.key}") }
            return true
        }
        if (current.homeCollection != null) {
            mutable.update { it.copy(rootSurface = collectionOriginSurface, home = collectionOriginSurface == DashboardSurface.HOME, series = collectionOriginSurface == DashboardSurface.SERIES,
                homeCollection = null, titles = emptyList(), loading = null,
                error = null, returnFocus = collectionOrigin ?: "home:hero") }
            applyDiscoveryConfiguration(collectionOriginSurface)
            return true
        }
        if (current.libraryPage != null) {
            val returning = safeLibraryOrigin(libraryOrigin)
            mutable.update { it.copy(home = it.surface == DashboardSurface.HOME, series = it.surface == DashboardSurface.SERIES,
                libraryPage = null, returnFocus = returning,
                loading = null, error = null) }
            return true
        }
        if (!current.home) { home(); return true }
        return false
    }
    private fun episodeMedia(target: TorrentEpisodeTarget): MediaItem {
        val ep = target.episode
        return MediaItem("torrent:tmdb:${target.card.id}:${ep.seasonNumber}:${ep.episodeNumber}",
            "S${ep.seasonNumber}:E${ep.episodeNumber} · ${ep.name.orEmpty()}", ep.stillUrl ?: target.card.poster, null,
            description = ep.overview, seasonNumber = ep.seasonNumber, episodeNumber = ep.episodeNumber,
            episodeAirDate = ep.airDate, externalTmdbId = target.card.id)
    }
    private fun makePlaying(media: MediaItem, url: String, file: TorrentVideoFile, position: Long,
        card: DiscoveryCard?, episode: TmdbEpisode?): PlayingMedia = PlayingMedia(
        media.copy(seasonNumber = episode?.seasonNumber, episodeNumber = episode?.episodeNumber), url,
        if (episode != null) CatalogType.SERIES else CatalogType.MOVIES,
        series = card?.takeIf { it.series }?.media,
        episodeQueue = if (card?.series == true) mutable.value.episodes.map { episodeMedia(TorrentEpisodeTarget(card, it)) } else emptyList(),
        resumePositionMillis = position, progressKey = media.id, playbackFormat = file.name.substringAfterLast('.', "mp4"),
        directFullscreen = true, externalPlayback = true, userScope = owner,
        sidecarSubtitles = (engine?.subtitles.orEmpty().map {
            PlaybackSidecarSubtitle(id = "torrent-subtitle:${it.index}:${it.name.hashCode()}", label = it.label,
                language = it.language, url = it.url, fileName = it.name.substringAfterLast('/').substringAfterLast('\\'))
        } + mutable.value.selectedSource?.addon?.subtitles.orEmpty()).distinctBy { it.url })

    private fun planNextEpisode() {
        nextPlanJob?.cancel(); stopNextPreparation()
        val current = mutable.value
        val card = current.title?.takeIf { it.series } ?: return
        val episode = current.episode ?: return
        val activeMedia = current.playing?.progressKey ?: return
        nextPlanJob = viewModelScope.launch {
            try {
                val target = findNextTorrentEpisode(card, episode, current.seasons, current.episodes,
                    { repository.seasons(card) }, { episodesFor(card, it) })
                if (mutable.value.playing?.progressKey != activeMedia) return@launch
                val offline = target?.let { completedDownload(it.card, it.episode) }
                if (mutable.value.playing?.progressKey != activeMedia) return@launch
                target?.let { nextDownloadPolicy.select("${it.card.id}:${it.episode.seasonNumber}:${it.episode.episodeNumber}") }
                mutable.update { it.copy(nextTarget = target,
                    nextDownloadPaused = nextDownloadPolicy.paused.value, nextDownloadCancelled = nextDownloadPolicy.cancelled,
                    nextReady = offline != null, nextStatus = if (offline != null) "Next episode is available offline" else null,
                    playing = it.playing?.copy(nextEpisode = target?.let(::episodeMedia))) }
                if (target != null && offline == null && mutable.value.prefetchEnabled && videoStarted) startNextPreparation(background = true)
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { mutable.update { it.copy(nextStatus = "Next episode information is unavailable. Open the episode list to try again.") } }
        }
    }
    fun playbackStarted() {
        if (videoStarted) return
        videoStarted = true
        if (mutable.value.prefetchEnabled) startNextPreparation(background = true)
    }
    fun prefetch(enabled: Boolean) {
        val captured = owner ?: return
        viewModelScope.launch { TorrentPlaybackPreferences.set(getApplication(), captured, enabled) }
    }
    fun nextEpisodeDownloadActions(request: com.nikhil.niktv.ui.AlternateSourceRequest): com.nikhil.niktv.ui.EpisodePrefetchActions? {
        val target = mutable.value.nextTarget ?: return null
        if (engine == null || !torrentPrefetchRequestMatches(target, request) ||
            (nextPrepareJob?.isActive != true && preparedNext == null && !mutable.value.nextFailed && !nextDownloadPolicy.cancelled && !nextDownloadPolicy.paused.value)) return null
        fun current() = mutable.value.nextTarget?.let { torrentPrefetchRequestMatches(it, request) } == true
        return com.nikhil.niktv.ui.EpisodePrefetchActions(nextDownloadPolicy.paused.value, nextDownloadPolicy.cancelled,
            pauseOrResume = {
                if (current()) {
                    if (nextDownloadPolicy.paused.value || nextDownloadPolicy.cancelled) {
                        nextDownloadPolicy.resume()
                        mutable.update { it.copy(nextDownloadPaused = false, nextDownloadCancelled = false, nextStatus = "Resuming next episode download…") }
                        startNextPreparation(background = true)
                    } else {
                        nextDownloadPolicy.pause()
                        com.nikhil.niktv.ui.MediaDownloadBadges.pause(owner, episodeMedia(target), nextPrefetchSourceKey)
                        mutable.update { it.copy(nextDownloadPaused = true, nextStatus = "Next episode download paused") }
                    }
                }
            }, cancel = {
                if (current()) {
                    nextDownloadPolicy.cancel()
                    stopNextPreparation()
                    mutable.update { it.copy(nextDownloadPaused = false, nextDownloadCancelled = true,
                        advanceRequested = false, nextStatus = "Next episode download cancelled") }
                }
            }, redownload = {
                if (current()) {
                    val sourceKey = nextPrefetchSourceKey
                    stopNextPreparation()
                    nextDownloadPolicy.redownload()
                    com.nikhil.niktv.ui.MediaDownloadBadges.publish(owner, episodeMedia(target),
                        com.nikhil.niktv.ui.MediaDownloadBadgeState(null), source = sourceKey)
                    mutable.update { it.copy(nextDownloadPaused = false, nextDownloadCancelled = false, nextStatus = "Redownloading next episode…") }
                    startNextPreparation(background = true)
                }
            })
    }
    private fun startNextPreparation(background: Boolean) {
        if (mutable.value.nextReady && preparedNext == null) return
        val target = mutable.value.nextTarget ?: return
        val currentEngine = engine ?: return
        if (preparedNext != null || nextPrepareJob?.isActive == true) return
        nextForeground.value = !background
        if (!nextDownloadPolicy.canStart(background)) {
            mutable.update { it.copy(nextStatus = "Next episode download cancelled", nextDownloadCancelled = true) }
            return
        }
        mutable.update { it.copy(nextStatus = if (nextDownloadPolicy.paused.value) "Next episode download paused" else "Looking for the next episode…", nextReady = false, nextFailed = false) }
        nextPrepareJob = viewModelScope.launch {
            try {
                val prepared = prepareTorrentEpisode(getApplication(), repository, target, currentEngine.status,
                    background, mutable.value.selectedSource?.quality, { message ->
                        if (engine === currentEngine && !nextDownloadPolicy.cancelled) mutable.update { it.copy(nextStatus = message) }
                    }, foreground = nextForeground, streamCacheOwner = streamOptions().streamCacheOwner,
                    onProgress = { status, sourceKey ->
                        if (engine === currentEngine && mutable.value.nextTarget == target && !nextDownloadPolicy.cancelled) {
                            nextPrefetchSourceKey = sourceKey
                            com.nikhil.niktv.ui.MediaDownloadBadges.publish(owner, episodeMedia(target),
                                com.nikhil.niktv.ui.mediaDownloadBadgeState(status.downloadedBytes, status.totalBytes,
                                    ready = mutable.value.nextReady, paused = status.backgroundPaused, warning = status.storageWarning), source = sourceKey)
                            mutable.update { it.copy(nextStorageWarning = status.storageWarning) }
                        }
                    }, userPaused = nextDownloadPolicy.paused, freshDownload = nextDownloadPolicy.freshDownload)
                if (engine !== currentEngine || mutable.value.nextTarget != target) { prepared.close(); return@launch }
                preparedNext = prepared
                val transfer = prepared.engine.status.value
                com.nikhil.niktv.ui.MediaDownloadBadges.publish(owner, episodeMedia(target),
                    com.nikhil.niktv.ui.mediaDownloadBadgeState(transfer.downloadedBytes, transfer.totalBytes, ready = true,
                        paused = transfer.backgroundPaused, warning = transfer.storageWarning), source = prepared.source.key)
                mutable.update { it.copy(nextReady = true, nextFailed = false, nextStatus = "Next episode is buffered") }
                if (mutable.value.advanceRequested) switchToPreparedNext()
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                if (engine === currentEngine && !nextDownloadPolicy.cancelled) mutable.update { it.copy(nextReady = false, nextFailed = true,
                    nextStatus = "Next episode needs another source. ${error.message.orEmpty()}") }
            }
        }
    }
    fun nextEpisode() {
        val target = mutable.value.nextTarget ?: return
        if (mutable.value.advanceRequested) return
        nextDownloadPolicy.resume()
        mutable.update { it.copy(advanceRequested = true, nextDownloadPaused = false, nextDownloadCancelled = false) }
        val playingKey = mutable.value.playing?.progressKey
        viewModelScope.launch {
            val local = completedDownload(target.card, target.episode)
            if (mutable.value.playing?.progressKey != playingKey) return@launch
            if (local != null) {
                playDownloadInternal(local.first, local.second, generation)
            } else if (mutable.value.playing?.offlinePlayback == true) chooseNextSource()
            else {
                nextForeground.value = true
                if (preparedNext != null) switchToPreparedNext() else startNextPreparation(background = false)
            }
        }
    }
    fun retryNext() {
        stopNextPreparation()
        nextDownloadPolicy.resume()
        mutable.update { it.copy(advanceRequested = true, nextDownloadPaused = false, nextDownloadCancelled = false) }
        nextForeground.value = true
        startNextPreparation(background = false)
    }
    fun chooseNextSource() {
        val target = mutable.value.nextTarget ?: return
        val fromLibrary = libraryPlayback
        exitPlayer()
        libraryPlayback = fromLibrary
        mutable.update { it.copy(title = target.card, episode = target.episode, season = target.episode.seasonNumber, returnFocus = null) }
        sources()
    }
    fun queueEpisode(item: MediaItem) {
        val current = mutable.value
        val episode = current.episodes.firstOrNull { it.seasonNumber == item.seasonNumber && it.episodeNumber == item.episodeNumber } ?: return
        val fromLibrary = libraryPlayback
        exitPlayer()
        libraryPlayback = fromLibrary
        mutable.update { it.copy(title = current.title, episode = episode, season = episode.seasonNumber, returnFocus = null) }
        sources()
    }
    private suspend fun switchToPreparedNext() {
        saveProgress(force = true)
        val prepared = preparedNext ?: return
        preparedNext = null
        try { prepared.adopt() }
        catch (cancel: CancellationException) { prepared.close(); throw cancel }
        catch (error: Exception) {
            prepared.close()
            mutable.update { it.copy(nextReady = false, nextFailed = true, nextStatus = "Next episode could not start. ${error.message.orEmpty()}") }
            return
        }
        // Promote the prepared torrent before closing its predecessor, so its
        // bandwidth gate cannot mistake normal handoff for abandoned playback.
        stopTransfer()
        engine = prepared.engine
        lastFile = prepared.file; lastSource = prepared.source.source; retrySource = prepared.source.detailUrl ?: lastSource
        val episode = prepared.target.episode
        mutable.update { it.copy(title = prepared.target.card, episode = episode, season = episode.seasonNumber,
            episodes = episodeCache[prepared.target.card.id to episode.seasonNumber].orEmpty(),
            selectedSource = prepared.source, sources = TorrentSearchSnapshot(listOf(prepared.source)),
            returnFocus = "source:${prepared.source.key}", transfer = prepared.engine.status.value,
            nextTarget = null, nextReady = false, nextStatus = null, advanceRequested = false) }
        observeTransfer(prepared.engine)
        val media = episodeMedia(prepared.target).copy(title = "${prepared.target.card.title} · S${episode.seasonNumber}:E${episode.episodeNumber} · ${episode.name.orEmpty()}")
        videoStarted = false
        mutable.update { it.copy(playing = makePlaying(media, prepared.url, prepared.file, 0, prepared.target.card, episode)) }
        planNextEpisode()
    }
    private fun stopNextPreparation() {
        mutable.value.nextTarget?.let { com.nikhil.niktv.ui.MediaDownloadBadges.cached(owner, episodeMedia(it), source = nextPrefetchSourceKey ?: preparedNext?.source?.key) }
        nextPrefetchSourceKey = null
        nextPrepareJob?.cancel(); nextPrepareJob = null
        preparedNext?.close(); preparedNext = null
        mutable.update { it.copy(nextReady = false, nextFailed = false, nextStatus = null, nextStorageWarning = null) }
    }
    fun focusRestored() { mutable.update { it.copy(returnFocus = null) } }
    override fun onCleared() { saveProgress(force = true); persistAlternateProgress(force = true); episodeMetadataJob?.cancel(); libraryMetadataJob?.cancel(); nextPlanJob?.cancel(); stopNextPreparation(); stopTransfer(); super.onCleared() }

    companion object {
        private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
