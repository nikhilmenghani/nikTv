package com.nikhil.niktv.data

import android.app.Application
import androidx.room.withTransaction
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class UserSyncStoreTest {
    @Test fun savedSeriesArtworkSyncKeepsPortalScopedIptvIdsAndSurvivesSparseMetadata(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portals = listOf(PortalProfile("Stalker", "https://first.invalid", ""),
            PortalProfile("Other", "https://second.invalid", ""))
        portals.forEach { users.associatePortal(owner, it) }
        val media = MediaItem("321395", "Sony Set Hindi : Celebrity MasterChef Hindi", null, "private-command")
        val metadata = TmdbSeries(283216, "Celebrity MasterChef India", "Celebrity MasterChef India", null,
            "https://image.tmdb.org/t/p/w500/masterchef.jpg", null, "2025-01-27", null)
        val store = ProfileStore(context, memoryPreferences())
        store.saveFavorites(portals.map { FavoriteItem(FavoriteKind.SERIES, media.withSavedSeriesArtwork(metadata), profileKey = it.cacheKey()) })
        val records = users.snapshot("101").filter { it.collection == "favorites" && !it.deleted }
        assertEquals(2, records.size)
        assertEquals(2, records.map { it.recordId }.distinct().size)
        users.acknowledge("101", users.pending("101").map { it.mutationId })
        val record = records.first()
        val root = Json.parseToJsonElement(record.payload).jsonObject
        val entry = root.getValue("entry").jsonObject
        val sparse = JsonObject(entry.getValue("media").jsonObject - "logo" - "externalTmdbId")
        users.merge("101", listOf(record.copy(payload = JsonObject(root + ("entry" to JsonObject(entry + ("media" to sparse)))).toString(),
            revision = record.revision + 10, deviceId = "restoring-device", mutationId = "sparse-series-art")))
        val restored = store.favorites.first()
        assertEquals(2, restored.size)
        assertEquals(portals.map { it.cacheKey() }.toSet(), restored.map { it.profileKey }.toSet())
        restored.forEach { favorite ->
            assertEquals("321395", favorite.media.id)
            assertEquals(283216, favorite.media.externalTmdbId)
            assertEquals(metadata.posterUrl, favorite.media.logo)
        }
        assertFalse(records.any { it.payload.contains("private-command") || it.payload.contains("first.invalid") })
    }
    @Test fun releaseProfileLoadingEnablesOnlyTheChosenRegisteredPerson(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val people = users.profiles.first()
        assertFalse(users.hasProfileVisibilityConfiguration("101"))
        users.enableExistingProfileForViewing(people.first().id)
        assertEquals(setOf(people.first().id), users.enabledProfileIds("101"))
        users.setProfileEnabled(people.first().id, false)
        assertTrue(users.enabledProfileIds("101").isEmpty())
        assertTrue(users.hasProfileVisibilityConfiguration("101"))
        users.enableExistingProfileForViewing(people.last().id)
        assertEquals(setOf(people.last().id), users.enabledProfileIds("101"))
        try { users.enableExistingProfileForViewing(java.util.UUID.randomUUID().toString()); fail("An unknown person cannot be created by loading") }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun savedCombinationsSyncSeparatelyWithoutBreakingLegacyFavorites(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Combination fixture", "https://provider.invalid", "")
        users.associatePortal(owner, portal)
        val store = ProfileStore(context, memoryPreferences())
        val movie = MediaItem("movie-1", "Movie", null, "private-command", portalCategoryId = "movies")
        val normal = FavoriteItem(FavoriteKind.MOVIE, movie, profileKey = portal.cacheKey())
        val combo = normal.copy(media = movie.copy(id = "multi:fixture"), combination = SavedPlaybackCombination("fixture", listOf(
            SavedPlaybackPane(movie, CatalogType.MOVIES, positionMillis = 12000),
            SavedPlaybackPane(movie.copy(id = "live-1", portalCategoryId = "live"), CatalogType.LIVE_TV))))
        store.saveFavorites(listOf(normal, combo))
        val records = users.snapshot("101")
        val ordinary = records.single { it.collection == "favorites" && !it.deleted }
        assertFalse("Legacy favorites retain their old schema", ordinary.payload.contains("combination"))
        val separate = records.single { it.recordId.startsWith("saved_playback_combinations:") && !it.deleted }
        assertFalse(separate.payload.contains("private-command"))
        assertFalse(separate.payload.contains("https://provider.invalid"))
        assertTrue(separate.payload.contains("12000"))
        assertTrue(separate.payload.contains("movies"))
        assertEquals(2, store.favorites.first().size)
        store.saveFavorites(listOf(normal))
        assertTrue(users.snapshot("101").single { it.recordId == separate.recordId }.deleted)
        assertEquals(listOf(normal.key), store.favorites.first().map { it.key })
    }
    @Test fun confirmedHistoryArtworkSurvivesSparseSyncAndWorksWithoutTheSendingDeviceCache(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Artwork fixture", "https://provider.invalid", "")
        users.associatePortal(owner, portal)
        val store = ProfileStore(context, memoryPreferences())
        val item = MediaItem("472762", "Hera Pheri (Hindi) - HINDI | ALL TIME FAV MOVIES", null, "private-command")
        val recent = RecentItem(FavoriteKind.MOVIE, item, playedAtMillis = 1234, profileKey = portal.cacheKey())
        store.saveRecentlyPlayed(listOf(recent))
        val card = com.nikhil.niktv.discovery.DiscoveryCard(21614, false, "Hera Pheri", poster = "https://image.tmdb.org/t/p/w342/hera.jpg")
        assertTrue(store.updateRecentPresentation(owner) {
            com.nikhil.niktv.discovery.confirmedProviderRecents(it, portal.cacheKey(), item, CatalogType.MOVIES, card)
        })
        val enriched = users.snapshot("101").single { it.collection == "history" }
        users.acknowledge("101", users.pending("101").map { it.mutationId })
        val root = Json.parseToJsonElement(enriched.payload).jsonObject
        val entry = root.getValue("entry").jsonObject
        val sparseMedia = JsonObject(entry.getValue("media").jsonObject - "externalTmdbId" - "logo")
        val sparseEntry = JsonObject(entry + ("media" to sparseMedia) + ("playedAtMillis" to JsonPrimitive(9000)))
        users.merge("101", listOf(enriched.copy(payload = JsonObject(root + ("entry" to sparseEntry)).toString(),
            revision = enriched.revision + 10, deviceId = "sparse-device", mutationId = "sparse-history")))
        val synced = users.snapshot("101").single { it.collection == "history" }
        val restored = Json { ignoreUnknownKeys = true }.decodeFromJsonElement<RecentItem>(Json.parseToJsonElement(synced.payload).jsonObject.getValue("entry"))
        assertEquals(9000L, restored.playedAtMillis)
        assertEquals(card.id, restored.media.externalTmdbId)
        assertEquals(card.poster, restored.media.logo)
        assertFalse(synced.payload.contains("private-command"))
        val cache = com.nikhil.niktv.discovery.DiscoveryCache(java.io.File(context.cacheDir, java.util.UUID.randomUUID().toString()))
        var artwork = emptyMap<String, String>()
        com.nikhil.niktv.discovery.loadRecentArtwork(cache, listOf(restored), 1,
            lookup = { _, _ -> error("A fresh device must not need to search an already confirmed title") }, publish = { artwork = it })
        assertEquals(listOf(card.poster), artwork.values.toList())
    }
    @Test fun subscriptionAndBaselineRestoreAfterLocalRemoval(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Fixture", "https://provider.invalid", "local")
        users.associatePortal(owner, portal)
        val store = ProfileStore(context, memoryPreferences())
        val show = MediaItem("show", "Fixture show", null, null)
        store.saveWatchedSeries(listOf(WatchedSeries(portal.cacheKey(), show, knownEpisodeIds = setOf("105"), checkedAtMillis = 123)))
        val snapshot = users.snapshot("101").filter { it.profileId == owner.profileId }
        assertTrue(snapshot.any { it.collection == "series" && !it.deleted })
        store.saveWatchedSeries(emptyList())
        assertTrue(store.watchedSeries.first().isEmpty())
        users.replaceProfileFromRemote(owner, snapshot)
        val restored = store.watchedSeries.first().single()
        assertEquals(portal.cacheKey(), restored.profileKey)
        assertEquals(show.id, restored.series.id)
        assertEquals(setOf("105"), restored.knownEpisodeIds)
    }

    @Test fun manualPullOverridesNewerLocalEditsAndDropsOnlyThisProfilesQueue(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val profile = users.profiles.first().first()
        val owner = UserScope("101", profile.id)
        users.selectProfile(profile.id)
        val server = users.snapshot("101").filter { it.profileId == profile.id } + SyncRecord(
            "101", profile.id, "preferences", "season", """{"preference":"series_start_season","entry":"2"}""",
            1, "remote", "server-season")
        users.updateProfile(profile.copy(name = "Local test edit"))
        users.db.withTransaction {
            users.mutate(owner, "preferences", "season", """{"preference":"series_start_season","entry":"99"}""")
            users.mutate(owner, "preferences", "test-only", """{"preference":"recent_searches","entry":"test"}""")
            users.db.syncDao().putPreference(UserLocalPreference("101", profile.id, "offline_media_downloads", "local-files"))
        }
        val other = users.snapshot("101").filter { it.profileId != profile.id }
        val otherQueue = users.pending("101").filter { it.profileId != profile.id }
        users.replaceProfileFromRemote(owner, server)
        assertEquals(server.toSet(), users.snapshot("101").filter { it.profileId == profile.id }.toSet())
        assertEquals(other, users.snapshot("101").filter { it.profileId != profile.id })
        assertEquals(otherQueue, users.pending("101"))
        val preferences = users.db.syncDao().preferences("101", profile.id).associate { it.name to it.value }
        assertEquals("2", preferences["series_start_season"])
        assertEquals("local-files", preferences["offline_media_downloads"])
        assertNull(preferences["recent_searches"])
        assertEquals(profile.name, users.profiles.first().single { it.id == profile.id }.name)
    }

    @Test fun invalidMissingOrSwitchedProfilePullPreservesLocalData(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val profiles = users.profiles.first()
        val owner = UserScope("101", profiles.first().id)
        users.selectProfile(owner.profileId)
        val before = users.snapshot("101")
        val queued = users.pending("101")
        suspend fun rejected(records: List<SyncRecord>) {
            try { users.replaceProfileFromRemote(owner, records); fail("Unsafe pull accepted") }
            catch (_: IllegalArgumentException) { }
            assertEquals(before, users.snapshot("101")); assertEquals(queued, users.pending("101"))
        }
        rejected(emptyList())
        rejected(before.map { it.copy(accountId = "202") })
        rejected(before.map { it.copy(revision = -1) })
        users.selectProfile(profiles.last().id)
        rejected(before)
    }

    @Test fun playbackSnapshotReadsFreshSyncedProgressForItsCapturedViewerOnly(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val store = ProfileStore(context, memoryPreferences())
        store.savePlaybackProgress(listOf(PlaybackProgress("fixture-progress", 32_000, 600_000)))
        assertEquals(32_000L, store.playbackProgressSnapshot(owner).single().positionMillis)
        val progress = users.snapshot("101").single { it.collection == "progress" }
        users.acknowledge("101", users.pending("101").map { it.mutationId })
        users.merge("101", listOf(progress.copy(payload = progress.payload.replace("32000", "42000"),
            revision = progress.revision + 1, deviceId = "other-device", mutationId = "later-progress")))
        val other = users.createProfile("Other viewer")
        users.selectProfile(other.id)
        assertTrue(store.playbackProgressSnapshot(UserScope("101", other.id)).isEmpty())
        assertEquals(42_000L, store.playbackProgressSnapshot(owner).single().positionMillis)
    }
    @Test fun syncedEpisodeAdvanceDoesNotInheritThePreviousEpisodesPlaybackCommand(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Fixture", "https://provider.invalid", "")
        users.associatePortal(owner, portal)
        val store = ProfileStore(context, memoryPreferences())
        val series = MediaItem("series", "Fixture series", null, "/media/container.mpg")
        val first = MediaItem("series:1:1", "Episode 1", null, "/media/file_first.mpg",
            seasonNumber = 1, episodeNumber = 1, portalSeasonId = "season", portalEpisodeId = "first", streamType = "mkv")
        store.saveRecentlyPlayed(listOf(RecentItem(FavoriteKind.SERIES, series,
            lastPlayed = first, profileKey = portal.cacheKey())))
        val history = users.snapshot("101").single { it.collection == "history" }
        users.acknowledge("101", users.pending("101").map { it.mutationId })
        // Reimport the same identity: local commands remain usable and stay off the wire.
        users.merge("101", listOf(history.copy(revision = history.revision + 1,
            deviceId = "other", mutationId = "same-episode")))
        assertEquals(first.command, store.recentlyPlayed.first().single().lastPlayed?.command)
        val nextPayload = history.payload.replace("series:1:1", "series:1:2")
            .replace("Episode 1", "Episode 2").replace("\"episodeNumber\":1", "\"episodeNumber\":2")
            .replace("\"portalEpisodeId\":\"first\"", "\"portalEpisodeId\":\"second\"")
            .replace(",\"streamType\":\"mkv\"", "")
        users.merge("101", listOf(history.copy(payload = nextPayload, revision = history.revision + 2,
            deviceId = "other", mutationId = "next-episode")))
        val restored = store.recentlyPlayed.first().single()
        assertEquals("series:1:2", restored.lastPlayed?.id)
        assertEquals("second", restored.lastPlayed?.portalEpisodeId)
        assertNull(restored.lastPlayed?.command)
        assertNull(restored.lastPlayed?.streamType)
        assertEquals(series.command, restored.media.command)
    }
    @Test fun publicArtworkAndConfirmedIdentitySurviveSyncWithoutProviderUrls(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Artwork fixture", "https://provider.invalid", "")
        users.associatePortal(owner, portal)
        val public = "https://image.tmdb.org/t/p/w342/public-poster.jpg"
        val urls = listOf(public, "$public?token=private-token", "https://image.tmdb.org.evil.invalid/t/p/w342/poster.jpg")
        val favorites = urls.mapIndexed { index, url -> FavoriteItem(FavoriteKind.MOVIE,
            MediaItem("$index", "Masters of the Universe (2026)", url, "https://provider.invalid/private-stream", externalTmdbId = 454639),
            profileKey = portal.cacheKey()) }
        ProfileStore(context, memoryPreferences()).saveFavorites(favorites)
        val wire = users.snapshot("101").filter { it.collection == "favorites" }.map { it.payload }
        assertTrue(wire.any { public in it })
        assertTrue(wire.all { "454639" in it && "(2026)" in it })
        assertFalse(wire.any { "private-token" in it || "evil.invalid" in it || "private-stream" in it })
    }
    @Test fun sparseRemoteHistoryKeepsKnownArtworkIdentityAndProviderPlaybackMetadata(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Sparse metadata fixture", "https://provider.invalid", "")
        users.associatePortal(owner, portal)
        val store = ProfileStore(context, memoryPreferences())
        val media = MediaItem("movie", "Fixture movie", "https://image.tmdb.org/t/p/w342/known.jpg", "/media/movie.mpg",
            description = "Known description", streamType = "mkv", externalTmdbId = 454639,
            portalCategoryId = "english", contentLanguage = "English", contentGenres = listOf("Adventure"))
        store.saveRecentlyPlayed(listOf(RecentItem(FavoriteKind.MOVIE, media, profileKey = portal.cacheKey())))
        val history = users.snapshot("101").single { it.collection == "history" }
        users.acknowledge("101", users.pending("101").map { it.mutationId })
        val payload = Json.parseToJsonElement(history.payload).jsonObject
        val entry = payload.getValue("entry").jsonObject
        val sparse = entry.getValue("media").jsonObject.filterKeys {
            it !in setOf("description", "streamType", "externalTmdbId", "portalCategoryId", "contentLanguage", "contentGenres")
        }
        users.merge("101", listOf(history.copy(payload = JsonObject(payload + ("entry" to
            JsonObject(entry + ("media" to JsonObject(sparse))))).toString(), revision = history.revision + 1,
            deviceId = "sparse-device", mutationId = "sparse-history")))
        val restored = store.recentlyPlayed.first().single().media
        assertEquals(media.externalTmdbId, restored.externalTmdbId)
        assertEquals(media.streamType, restored.streamType)
        assertEquals(media.portalCategoryId, restored.portalCategoryId)
        assertEquals(media.contentLanguage, restored.contentLanguage)
        assertEquals(media.contentGenres, restored.contentGenres)
        assertEquals(media.description, restored.description)
        assertEquals(media.logo, restored.logo)
        assertEquals(media.command, restored.command)
    }
    @Test fun pendingLocalViewingImmediatelyShowsNewRemoteArtworkWithoutRewinding(): Unit = runBlocking {
        users.selectAccount("101")
        users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Fixture", "https://provider.invalid", "")
        users.associatePortal(owner, portal)
        val store = ProfileStore(context, memoryPreferences())
        val movie = MediaItem("movie", "Fixture", null, "/media/movie")
        store.saveRecentlyPlayed(listOf(RecentItem(FavoriteKind.MOVIE, movie, playedAtMillis = 5000, profileKey = portal.cacheKey())))
        val local = users.pending("101").single { it.collection == "history" }
        val payload = Json.parseToJsonElement(local.payload).jsonObject
        val entry = payload.getValue("entry").jsonObject
        val poster = "https://image.tmdb.org/t/p/w342/remote.jpg"
        val media = JsonObject(entry.getValue("media").jsonObject + mapOf(
            "externalTmdbId" to JsonPrimitive(1001), "logo" to JsonPrimitive(poster)))
        val olderViewing = JsonObject(entry + mapOf("media" to media, "playedAtMillis" to JsonPrimitive(1000)))
        users.merge("101", listOf(local.copy(payload = JsonObject(payload + ("entry" to olderViewing)).toString(),
            revision = local.revision + 10, deviceId = "other", mutationId = "matched-on-other-device")))

        val visible = store.recentlyPlayed.first().single()
        assertEquals(5000L, visible.playedAtMillis)
        assertEquals(poster, visible.media.logo)
        assertEquals(1001, visible.media.externalTmdbId)
        assertEquals(movie.command, visible.media.command)
    }
    @Test fun changedConfirmedMovieIdentityDoesNotReuseThePreviousMoviesArtwork(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Identity fixture", "https://provider.invalid", "")
        users.associatePortal(owner, portal)
        val store = ProfileStore(context, memoryPreferences())
        store.saveFavorites(listOf(FavoriteItem(FavoriteKind.MOVIE,
            MediaItem("movie", "Fixture movie", "https://image.tmdb.org/t/p/w342/old.jpg", "/media/old.mpg", externalTmdbId = 1),
            profileKey = portal.cacheKey())))
        val favorite = users.snapshot("101").single { it.collection == "favorites" }
        users.acknowledge("101", users.pending("101").map { it.mutationId })
        val payload = Json.parseToJsonElement(favorite.payload).jsonObject
        val entry = payload.getValue("entry").jsonObject
        val corrected = JsonObject(entry.getValue("media").jsonObject + mapOf(
            "externalTmdbId" to JsonPrimitive(2), "logo" to JsonNull))
        users.merge("101", listOf(favorite.copy(payload = JsonObject(payload + ("entry" to
            JsonObject(entry + ("media" to corrected)))).toString(), revision = favorite.revision + 1,
            deviceId = "corrected-device", mutationId = "corrected-identity")))
        val restored = store.favorites.first().single().media
        assertEquals(2, restored.externalTmdbId)
        assertNull(restored.logo)
        assertNull(restored.command)
    }
    private val context get() = RuntimeEnvironment.getApplication()
    private val users get() = UserSyncStore.get(context)

    @Test fun protectedChannelHistoryAndProgressStayLocalThroughMerge(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Privacy fixture", "https://privacy.invalid", "")
        users.associatePortal(owner, portal)
        ParentalControls.rememberCategories(context, portal.cacheKey(), CatalogType.LIVE_TV,
            listOf(Category("protected", "Protected category", CatalogType.LIVE_TV, isAdult = true)))
        val restricted = MediaItem("restricted", "Channel A", null, null, portalCategoryId = "protected")
        val regular = MediaItem("regular", "Channel B", null, null)
        val store = ProfileStore(context, memoryPreferences())
        val key = providerProgressKey(portal.cacheKey(), restricted, CatalogType.LIVE_TV, null)
        users.rememberPrivateViewing(owner, RecentItem(FavoriteKind.CHANNEL, restricted, profileKey = portal.cacheKey()))
        store.savePlaybackProgress(listOf(PlaybackProgress(key, 120_000, 600_000)))
        assertFalse(users.snapshot("101").any { it.collection == "progress" })
        store.saveRecentlyPlayed(listOf(RecentItem(FavoriteKind.CHANNEL, restricted, profileKey = portal.cacheKey()),
            RecentItem(FavoriteKind.CHANNEL, regular, profileKey = portal.cacheKey())))
        store.savePlaybackProgress(listOf(PlaybackProgress(key, 120_000, 600_000)))
        val wire = users.snapshot("101")
        assertFalse(wire.any { it.payload.contains("Channel A") || it.payload.contains("item:restricted") })
        assertTrue(wire.any { it.payload.contains("Channel B") })
        assertFalse(users.pending("101").any { it.payload.contains("Channel A") || it.payload.contains("item:restricted") })
        assertFalse(store.exportBackup().contains("Channel A"))
        users.merge("101", wire)
        assertEquals(setOf("restricted", "regular"), store.recentlyPlayed.first().map { it.media.id }.toSet())
        assertEquals(120_000L, store.playbackProgress.first().single().positionMillis)
    }

    @Test fun oldRemoteProtectedHistoryIsRedactedInsteadOfImported(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val restricted = RecentItem(FavoriteKind.CHANNEL, MediaItem("old-private", "Old private channel", null, null, isAdult = true), profileKey = "portal:fixture")
        val payload = "{\"preference\":\"recently_played\",\"entry\":${Json.encodeToString(restricted)}}"
        val old = SyncRecord("101", owner.profileId, "history", "recently_played:portal:fixture|CHANNEL|old-private",
            payload, 100, "other", "old-upload")
        users.merge("101", listOf(old))
        val redacted = users.snapshot("101").single { it.recordId == old.recordId }
        assertTrue(redacted.deleted)
        assertEquals("{}", redacted.payload)
        assertTrue(redacted.generation > old.generation)
        assertTrue(ProfileStore(context, memoryPreferences()).recentlyPlayed.first().isEmpty())
        val outstanding = users.pending("101")
        users.merge("101", listOf(old))
        assertEquals(redacted, users.snapshot("101").single { it.recordId == old.recordId })
        assertEquals(outstanding, users.pending("101"))
    }

    @Test fun pendingViewingWinsConcurrentUploadButCachedViewingAndDeletesDoNot(): Unit = runBlocking {
        val owner = UserScope("101", "viewer")
        users.db.withTransaction {
            users.mutate(owner, "history", "series", "{\"episode\":2}")
        }
        val local = users.snapshot("101").single()
        val remote = local.copy(payload = "{\"episode\":3}", revision = 100, deviceId = "other", mutationId = "other-start")
        users.merge("101", listOf(remote))
        val winner = users.snapshot("101").single()
        assertEquals(local.payload, winner.payload)
        assertTrue(winner.revision > remote.revision)
        assertTrue(users.pending("101").any { it.mutationId == winner.mutationId })
        users.acknowledge("101", users.pending("101").map { it.mutationId })
        val later = remote.copy(revision = winner.revision + 1, mutationId = "later")
        users.merge("101", listOf(later))
        assertEquals(later, users.snapshot("101").single())
        users.db.withTransaction { users.mutate(owner, "history", "series", local.payload) }
        val deleted = later.copy(deleted = true, generation = 1, revision = 500, mutationId = "deleted")
        users.merge("101", listOf(deleted))
        assertEquals(deleted, users.snapshot("101").single())
    }

    @Before fun reset(): Unit = runBlocking {
        withContext(Dispatchers.IO) { users.db.clearAllTables() }
        users.disconnect()
        context.getSharedPreferences("niktv_legacy_assignment", 0).edit().clear().commit()
        Unit
    }

    @Test fun scopedSnapshotIncludesTheFullRosterAndOnlyRequestedViewingData(): Unit = runBlocking {
        users.selectAccount("101")
        users.initializeDefaults("101")
        val profiles = users.profiles.first()
        users.db.withTransaction {
            profiles.forEach { users.mutate(UserScope("101", it.id), "progress", "fixture", "{}") }
            users.mutate(UserScope("202", profiles.first().id), "progress", "different-account", "{}")
        }
        val roster = users.snapshot("101", emptySet())
        assertEquals(profiles.map { it.id }.toSet(), roster.filter { it.collection == "profile" }.map { it.recordId }.toSet())
        assertTrue(roster.any { it.collection == "account" })
        assertFalse(roster.any { it.collection == "progress" })
        val selected = users.snapshot("101", setOf(profiles.first().id))
        assertEquals(roster.toSet(), selected.filterNot { it.collection == "progress" }.toSet())
        assertEquals(profiles.first().id, selected.single { it.collection == "progress" }.profileId)
        assertEquals(2, users.snapshot("101").count { it.collection == "progress" })
        assertTrue(selected.all { it.accountId == "101" })
    }

    @Test fun remoteRosterRenameKeepsTheViewersExistingLibrary(): Unit = runBlocking {
        users.selectAccount("101")
        users.initializeDefaults("101")
        val person = users.profiles.first().first()
        users.selectProfile(person.id)
        val store = ProfileStore(context, memoryPreferences())
        val movie = MediaItem("m1", "Fixture", null, null)
        store.saveRecentlyPlayed(listOf(RecentItem(FavoriteKind.MOVIE, movie)))
        val personRecord = users.snapshot("101", emptySet()).single { it.recordId == person.id }
        val renamed = personRecord.copy(payload = Json.encodeToString(person.copy(name = "Renamed")),
            revision = personRecord.revision + 10, deviceId = "other", mutationId = "rename")
        users.merge("101", listOf(renamed))
        assertEquals("Renamed", users.profiles.first().single { it.id == person.id }.name)
        assertEquals(movie.id, store.recentlyPlayed.first().single().media.id)
    }

    @Test fun aPreviouslyUnknownChildFromADeletedProfileCannotReturnOnTheNextSync(): Unit = runBlocking {
        users.selectAccount("101")
        users.initializeDefaults("101")
        val deleted = UserScope("101", users.profiles.first().first().id)
        users.deleteProfile(deleted.profileId)
        val portal = PortalProfile("Fixture", "https://provider.invalid", "")
        users.associatePortal(deleted, portal)
        assertFalse(users.hasPortalAssociation(deleted, portal))
        val unseen = SyncRecord("101", deleted.profileId, "progress", "new-on-another-device", "{}", 100, "other", "new-item")
        users.merge("101", listOf(unseen))
        val removed = users.snapshot("101").single { it.recordId == unseen.recordId }
        assertTrue(removed.deleted)
        assertTrue(removed.newerThan(unseen))
        val queued = users.pending("101")
        assertTrue(queued.any { it.mutationId == removed.mutationId })
        users.merge("101", listOf(unseen))
        assertEquals(removed, users.snapshot("101").single { it.recordId == unseen.recordId })
        assertEquals(queued, users.pending("101"))
    }

    @Test fun defaultsAreStableAndDeletedDefaultsAreNeverRecreated(): Unit = runBlocking {
        users.selectAccount("101")
        coroutineScope { repeat(2) { launch { users.initializeDefaults("101") } } }
        val initial = users.profiles.first()
        assertEquals(setOf("Family", "Kids"), initial.map { it.name }.toSet())
        assertEquals(2, initial.size)
        val family = initial.single { it.type == UserProfileType.GENERAL }
        assertEquals(UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL), family.id)
        users.updateProfile(family.copy(name = "Parents"))
        assertEquals(UserProfileType.GENERAL, users.profiles.first().single { it.id == family.id }.type)
        users.deleteProfile(family.id)
        users.initializeDefaults("101")
        assertEquals(listOf("Kids"), users.profiles.first().map { it.name })
        assertTrue(users.snapshot("101").any { it.recordId == family.id && it.deleted })
    }

    @Test fun mergeIsDeterministicIdempotentAndDeletionBeatsOlderDevices(): Unit = runBlocking {
        val owner = UserScope("101", "profile")
        val old = SyncRecord(owner.accountId, owner.profileId, "history", "movie:5", "{}", 2, "device-a", "a")
        val deletion = old.copy(revision = 3, deviceId = "device-b", mutationId = "delete", deleted = true, generation = 1)
        users.merge("101", listOf(deletion, old, deletion))
        assertEquals(deletion, users.snapshot("101").single())
        users.merge("101", listOf(old))
        assertEquals(deletion, users.snapshot("101").single())
        val concurrent = deletion.copy(deviceId = "device-c", mutationId = "concurrent")
        assertTrue(concurrent.newerThan(deletion))
        users.merge("101", listOf(concurrent, deletion))
        assertEquals(concurrent, users.snapshot("101").single())
        users.merge("101", listOf(old.copy(revision = 50_000, mutationId = "stale-device-high-counter")))
        assertEquals(concurrent, users.snapshot("101").single())
        assertThrows(IllegalArgumentException::class.java) { runBlocking { users.merge("102", listOf(old)) } }
    }

    @Test fun profileAndAccountIsolationIncludesLateCapturedWritesAndOutbox(): Unit = runBlocking {
        val base = memoryPreferences()
        val store = ProfileStore(context, base)
        users.selectAccount("101"); users.initializeDefaults("101")
        val family = UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL)
        val kids = UserSyncStore.defaultProfileId("101", UserProfileType.KIDS)
        users.selectProfile(family)
        val captured = store.captureScope()!!
        val parentFavorite = FavoriteItem(FavoriteKind.MOVIE, MediaItem("5", "Movie", null, null), profileKey = "local")
        store.saveFavorites(listOf(parentFavorite))
        users.selectProfile(kids)
        assertTrue(store.favorites.first().isEmpty())
        store.savePlaybackProgress(listOf(PlaybackProgress("movie:5", 300, 1000)), captured)
        assertTrue(store.playbackProgress.first().isEmpty())
        assertEquals(300L, store.scoped(captured).playbackProgress.first().single().positionMillis)
        users.selectAccount("202"); users.initializeDefaults("202")
        users.selectProfile(UserSyncStore.defaultProfileId("202", UserProfileType.GENERAL))
        assertTrue(store.favorites.first().isEmpty())
        assertEquals(listOf(parentFavorite), store.scoped(captured).favorites.first())
        assertTrue(users.pending("101").any { it.profileId == family && it.collection == "progress" })
        assertFalse(users.pending("202").any { it.collection == "progress" })
    }

    @Test fun migrationImportsIntoFamilyOnceAndKidsRemainsEmpty(): Unit = runBlocking {
        val favorite = FavoriteItem(FavoriteKind.MOVIE, MediaItem("legacy", "Legacy", null, null), profileKey = "local")
        val base = memoryPreferences(mutablePreferencesOf(stringPreferencesKey("favorites") to Json.encodeToString(listOf(favorite))))
        val store = ProfileStore(context, base)
        users.selectAccount("101"); users.initializeDefaults("101")
        assertTrue(store.migrateLegacy("101", true))
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        val kids = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.KIDS))
        assertEquals(listOf(favorite), store.scoped(family).favorites.first())
        assertTrue(store.scoped(kids).favorites.first().isEmpty())
        val count = users.pending("101").size
        assertFalse(store.migrateLegacy("101", true))
        assertEquals(count, users.pending("101").size)
        users.selectAccount("202"); users.initializeDefaults("202")
        assertFalse(store.migrateLegacy("202", true))
        assertTrue(store.scoped(UserScope("202", UserSyncStore.defaultProfileId("202", UserProfileType.GENERAL))).favorites.first().isEmpty())
    }

    @Test fun existingRemoteProfileRequiresExplicitLegacyAssignment(): Unit = runBlocking {
        val base = memoryPreferences(mutablePreferencesOf(stringPreferencesKey("playback_progress") to "[{\"key\":\"movie:5\",\"positionMillis\":100,\"durationMillis\":1000}]"))
        val store = ProfileStore(context, base)
        users.selectAccount("101")
        val remote = users.createProfile("Existing")
        users.initializeDefaults("101")
        assertEquals(listOf(remote), users.profiles.first())
        assertFalse(store.migrateLegacy("101", false))
        users.selectProfile(remote.id)
        assertTrue(store.playbackProgress.first().isEmpty())
        assertTrue(store.hasLegacyViewingData())
        store.importLegacyToProfile(UserScope("101", remote.id))
        assertEquals(100L, store.playbackProgress.first().single().positionMillis)
    }

    @Test fun secretBearingPortalAndMediaFieldsNeverEnterSyncPayloads(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portal = PortalProfile("Editable", "https://fixture.invalid", "fixture-mac", password = "fixture-password")
        users.associatePortal(owner, portal)
        val favorite = FavoriteItem(FavoriteKind.MOVIE, MediaItem("5", "Movie", "https://fixture.invalid/image?token=fixture-secret", "https://fixture.invalid/play/fixture-password"), profileKey = portal.cacheKey())
        val store = ProfileStore(context, memoryPreferences())
        store.saveFavorites(listOf(favorite))
        val wire = Json.encodeToString(users.snapshot("101"))
        listOf("fixture-password", "fixture-mac", "fixture-secret", "fixture.invalid", "catalog-v5").forEach { assertFalse(it, wire.contains(it)) }
        assertEquals(favorite, store.favorites.first().single())
    }

    @Test fun uploadAcknowledgesOnlyCapturedMutationsAndKeepsChangesMadeDuringUpload(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        users.acknowledge("101", users.pending("101").map { it.mutationId })
        val family = UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL)
        users.selectProfile(family)
        val store = ProfileStore(context, memoryPreferences())
        store.savePlaybackProgress(listOf(PlaybackProgress("movie:5", 100, 1000)))
        val uploaded = users.pending("101").map { it.mutationId }
        store.savePlaybackProgress(listOf(PlaybackProgress("movie:5", 200, 1000)))
        users.acknowledge("101", uploaded)
        assertEquals(1, users.pending("101").size)
        assertEquals(200L, store.playbackProgress.first().single().positionMillis)
        assertFalse(users.pending("101").single().mutationId in uploaded)
    }

    @Test fun historyMergeKeepsUnrelatedDeviceRecordsAndTombstonesOnlyRemovedRecord(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val store = ProfileStore(context, memoryPreferences())
        val local = RecentItem(FavoriteKind.MOVIE, MediaItem("5", "Local", null, null), profileKey = "portal:local")
        store.saveRecentlyPlayed(listOf(local))
        val remote = RecentItem(FavoriteKind.MOVIE, MediaItem("9", "Remote", null, null), profileKey = "portal:remote")
        val payload = "{\"preference\":\"recently_played\",\"entry\":${Json.encodeToString(remote)}}"
        val remoteRecord = SyncRecord("101", owner.profileId, "history", "recently_played:portal:remote|MOVIE|9", payload, 40, "other-device", "remote-1")
        users.merge("101", listOf(remoteRecord))
        assertEquals(setOf("5", "9"), store.recentlyPlayed.first().map { it.media.id }.toSet())
        store.saveRecentlyPlayed(store.recentlyPlayed.first().filterNot { it.media.id == "5" })
        val deleted = users.snapshot("101").single { it.collection == "history" && it.recordId.contains("|5") }
        assertTrue(deleted.deleted)
        users.merge("101", listOf(remoteRecord))
        assertEquals(listOf("9"), store.recentlyPlayed.first().map { it.media.id })
    }

    @Test fun mappingAPortalReprojectsUnmatchedRemoteResumeWithoutTitleMatching(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val owner = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(owner.profileId)
        val portalId = java.util.UUID.randomUUID().toString()
        val remoteProgress = PlaybackProgress("progress-v3|portal:$portalId|MOVIES|movie:5", 600, 1000)
        val payload = "{\"preference\":\"playback_progress\",\"entry\":${Json.encodeToString(remoteProgress)}}"
        users.merge("101", listOf(SyncRecord("101", owner.profileId, "progress", "playback_progress:${remoteProgress.key}", payload, 50, "device-b", "remote-resume")))
        val store = ProfileStore(context, memoryPreferences())
        assertEquals(remoteProgress.key, store.playbackProgress.first().single().key)
        val portal = PortalProfile("A completely different display name", "https://provider.invalid", "local-device-mac")
        users.mapPortal(owner, portalId, portal)
        assertEquals("progress-v3|${portal.cacheKey()}|MOVIES|movie:5", store.playbackProgress.first().single().key)
        assertEquals(600L, store.playbackProgress.first().single().positionMillis)
        assertFalse(Json.encodeToString(users.snapshot("101")).contains("local-device-mac"))
    }

    @Test fun oldBackupRestoreIntoSelectedUserRestoresPortalAssociationAndQueuesPortableViewing(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        users.selectProfile(UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        val portal = PortalProfile("Legacy portal", "https://legacy-provider.invalid", "legacy-local-mac")
        val favorite = FavoriteItem(FavoriteKind.MOVIE, MediaItem("movie-id", "Old favorite", null, "provider-command"), profileKey = portal.cacheKey())
        val store = ProfileStore(context, memoryPreferences())
        store.importBackup(oldBackup(portal, favorite))
        assertEquals(listOf(portal), store.profiles.first())
        assertEquals(listOf(favorite), store.favorites.first())
        val portable = users.pending("101").single { it.collection == "favorites" }
        assertTrue(portable.payload.contains("portal:"))
        assertFalse(portable.payload.contains("legacy-local-mac"))
        assertFalse(portable.payload.contains("legacy-provider.invalid"))
    }

    @Test fun oldBackupWithoutSelectedUserWaitsForExplicitAssignment(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val portal = PortalProfile("Unassigned", "https://legacy-provider.invalid", "legacy-local-mac")
        val favorite = FavoriteItem(FavoriteKind.MOVIE, MediaItem("movie-id", "Old favorite", null, null), profileKey = portal.cacheKey())
        val store = ProfileStore(context, memoryPreferences())
        store.importBackup(oldBackup(portal, favorite))
        assertTrue(store.favorites.first().isEmpty())
        assertFalse(users.pending("101").any { it.collection == "favorites" })
        assertTrue(store.hasLegacyViewingData())
        val kids = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.KIDS))
        users.selectProfile(kids.profileId)
        store.importLegacyToProfile(kids)
        assertEquals(listOf(favorite), store.favorites.first())
        assertEquals(listOf(portal), store.profiles.first())
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        assertTrue(store.scoped(family).favorites.first().isEmpty())
    }

    @Test fun removingOneUsersPortalKeepsAnotherUsersLocalConnection(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        val kids = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.KIDS))
        val portal = PortalProfile("Shared device connection", "https://provider.invalid", "local-mac")
        val store = ProfileStore(context, memoryPreferences())
        users.selectProfile(family.profileId)
        store.addProfile(portal)
        users.selectProfile(kids.profileId)
        store.addProfile(portal)
        store.scoped(family).removeProfile(portal)
        assertTrue(store.scoped(family).profiles.first().isEmpty())
        assertEquals(listOf(portal), store.scoped(kids).profiles.first())
        assertTrue(users.hasPortalAssociation(kids, portal))
        assertFalse(users.hasPortalAssociation(family, portal))
    }

    @Test fun devicePortalListObservesAssignmentsAndRemappingWithoutRepublishingForViewingWrites(): Unit = runBlocking {
        users.selectAccount("101")
        users.initializeDefaults("101")
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        val kids = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.KIDS))
        users.selectProfile(family.profileId)
        val store = ProfileStore(context, memoryPreferences())
        val portal = PortalProfile("Legacy device connection", "https://legacy.invalid", "legacy-mac")
        val second = PortalProfile("Second connection", "https://second.invalid", "second-mac")
        store.saveConnection(portal)
        store.scoped(kids).addProfile(second)
        assertNull(users.dao.portalId(family.accountId, portal.cacheKey()))

        val events = Channel<List<PortalProfile>>(Channel.UNLIMITED)
        val watching = launch { store.profiles.collect { events.send(it) } }
        suspend fun next() = withTimeout(5_000) { events.receive() }
        try {
            assertEquals(emptyList<PortalProfile>(), next())
            val original = requireNotNull(users.dao.portalId(family.accountId, portal.cacheKey()))
            users.associatePortal(family, portal)
            assertEquals(listOf(portal), next())

            val movie = MediaItem("movie-id", "Fixture movie", null, null)
            store.saveRecentlyPlayed(listOf(RecentItem(FavoriteKind.MOVIE, movie, profileKey = portal.cacheKey())))
            store.savePlaybackProgress(listOf(PlaybackProgress(providerProgressKey(portal.cacheKey(), movie, CatalogType.MOVIES, null), 400, 1_000)))
            val records = users.dao.records(family.accountId)
            assertTrue(records.any { it.collection == "history" } && records.any { it.collection == "progress" })
            assertNull("Viewing writes cannot republish identical portal choices", withTimeoutOrNull(300) { events.receive() })

            // An explicit remapping changes visibility even when no sync record changes.
            users.mapPortal(family, java.util.UUID.randomUUID().toString(), portal)
            assertEquals(emptyList<PortalProfile>(), next())
            users.mapPortal(family, original, portal)
            assertEquals(listOf(portal), next())
            users.selectProfile(kids.profileId)
            assertEquals(listOf(second), next())
            assertEquals(listOf(portal), store.scoped(family).profiles.first())
            users.removePortal(kids, second)
            assertEquals(emptyList<PortalProfile>(), next())
        } finally { watching.cancelAndJoin() }
    }

    @Test fun oldestUnscopedProgressStaysLocalWhileProviderIdentitySyncs(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        users.selectProfile(UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        val portal = PortalProfile("Provider", "https://provider.invalid", "local-mac")
        users.registerPortal("101", portal)
        val legacy = PlaybackProgress("MOVIES:5", 200, 1000)
        val provider = PlaybackProgress("progress-v3|${portal.cacheKey()}|MOVIES|movie:5", 600, 1000)
        val store = ProfileStore(context, memoryPreferences())
        store.savePlaybackProgress(listOf(legacy, provider))
        assertEquals(listOf(legacy, provider), store.playbackProgress.first())
        val synced = users.pending("101").filter { it.collection == "progress" }
        assertEquals(1, synced.size)
        assertTrue(synced.single().recordId.contains("progress-v3|portal:"))
        assertFalse(synced.single().payload.contains("MOVIES:5"))
    }

    @Test fun knownPortalIdentityDoesNotWaitForUnrelatedProfileEdits(): Unit = runBlocking {
        val portal = PortalProfile("Playback fixture", "https://playback.invalid", "local-mac")
        val identity = users.registerPortal("101", portal)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val edit = launch(Dispatchers.IO) {
            users.withEditLock { entered.complete(Unit); release.await() }
        }
        entered.await()
        try {
            assertEquals(identity, withTimeout(2_000L) { users.registerPortal("101", portal) })
        } finally {
            release.complete(Unit)
            edit.join()
        }
        assertEquals(listOf(LocalPortalMapping("101", portal.cacheKey(), identity)), users.dao.mappings("101"))
    }

    @Test fun concurrentPortalRegistrationStillCreatesOneIdentityAndReadsRemapping(): Unit = runBlocking {
        val portal = PortalProfile("Playback fixture", "https://playback.invalid", "local-mac")
        val identities = coroutineScope { List(4) { async(Dispatchers.IO) { users.registerPortal("101", portal) } }.awaitAll() }
        assertEquals(1, identities.distinct().size)
        assertEquals(1, users.dao.mappings("101").size)
        val mapped = java.util.UUID.randomUUID().toString()
        users.mapPortal(UserScope("101", "viewer"), mapped, portal)
        assertEquals(mapped, users.registerPortal("101", portal))
        assertNotEquals(mapped, users.registerPortal("202", portal))
    }

    @Test fun newlyCreatedPersonStartsEmptyAcrossEveryViewingCollectionAndLocalOfflineState(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val portal = PortalProfile("Shared provider", "https://provider.invalid", "device-local-mac")
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        val legacyFavorite = FavoriteItem(FavoriteKind.MOVIE, MediaItem("legacy", "Unassigned legacy", null, null))
        val base = memoryPreferences(mutablePreferencesOf(stringPreferencesKey("favorites") to Json.encodeToString(listOf(legacyFavorite))))
        val store = ProfileStore(context, base)
        users.selectProfile(family.profileId)
        populateViewingProfile(store, portal)
        assertFalse(store.recentlyPlayed.first().isEmpty())
        assertFalse(store.offlineDownloads.first().isEmpty())
        assertTrue(users.hasPortalAssociation(family, portal))

        val fresh = users.createProfile("A new person")
        users.selectProfile(fresh.id)
        assertTrue(store.favorites.first().isEmpty())
        assertTrue(store.recentlyPlayed.first().isEmpty())
        assertTrue(store.playbackProgress.first().isEmpty())
        assertTrue(store.watchedSeries.first().isEmpty())
        assertTrue(store.requestedRecommendations.first().isEmpty())
        assertTrue(store.dismissedRecommendations.first().isEmpty())
        assertTrue(store.recommendationProgress.first().isEmpty())
        assertTrue(store.recentSearches.first().isEmpty())
        assertTrue(store.categoryFilters.first().isEmpty())
        assertTrue(store.rememberedSeriesSeasons.first().isEmpty())
        assertTrue(store.browseLayouts.first().isEmpty())
        assertTrue(store.tmdbDashboardSections.first().isEmpty())
        assertEquals(SeriesStartSeason.LAST, store.seriesStartSeason.first())
        assertTrue(store.offlineDownloads.first().isEmpty())
        assertTrue(store.profiles.first().isEmpty())
        assertFalse(users.hasPortalAssociation(UserScope("101", fresh.id), portal))
        assertTrue(UserProfilePreferences.get(context, "home2_presentation").all.isEmpty())
        assertTrue(users.dao.preferences("101", fresh.id).isEmpty())
        assertEquals(listOf("profile"), users.snapshot("101").filter { it.profileId == fresh.id }.map { it.collection })

        users.selectProfile(family.profileId)
        assertFalse(store.favorites.first().isEmpty())
        assertFalse(store.recentlyPlayed.first().isEmpty())
        assertFalse(store.offlineDownloads.first().isEmpty())
        assertEquals(SeriesStartSeason.FIRST, store.seriesStartSeason.first())
        assertEquals("family-layout", UserProfilePreferences.get(context, "home2_presentation").getString("fixture", null))
    }

    @Test fun deletingPersonPreservesOthersRejectsLateCallbacksAndCannotLeakIntoSameNamedReplacement(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val portal = PortalProfile("Shared provider", "https://provider.invalid", "device-local-mac")
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        val store = ProfileStore(context, memoryPreferences())
        users.selectProfile(family.profileId)
        populateViewingProfile(store, portal)
        val staleFamily = users.snapshot("101").filter { it.profileId == family.profileId }
        val other = users.createProfile("Another person")
        users.selectProfile(other.id)
        store.saveFavorites(listOf(FavoriteItem(FavoriteKind.MOVIE, MediaItem("other", "Other favorite", null, null))))
        val otherRecords = users.snapshot("101").filter { it.profileId == other.id }
        val otherPreferences = users.dao.preferences("101", other.id)

        users.deleteProfile(family.profileId)
        val deleted = users.snapshot("101").filter { it.profileId == family.profileId }
        assertTrue(deleted.isNotEmpty() && deleted.all { it.deleted })
        assertEquals(UserScope("101", other.id), users.selectedScope.value)
        assertEquals(otherRecords, users.snapshot("101").filter { it.profileId == other.id })
        assertEquals(otherPreferences, users.dao.preferences("101", other.id))
        store.scoped(family).savePlaybackProgress(listOf(PlaybackProgress("late-callback", 500, 1000)))
        store.scoped(family).saveRecentlyPlayed(listOf(RecentItem(FavoriteKind.MOVIE, MediaItem("late", "Late callback", null, null))))
        assertEquals(deleted, users.snapshot("101").filter { it.profileId == family.profileId })
        users.merge("101", staleFamily.map { it.copy(revision = 1_000_000, deviceId = "stale-device", mutationId = "stale-${it.mutationId}") })
        assertEquals(deleted, users.snapshot("101").filter { it.profileId == family.profileId })
        assertThrows(IllegalArgumentException::class.java) { runBlocking { users.selectProfile(family.profileId) } }
        val replacement = users.createProfile("Family")
        assertNotEquals(family.profileId, replacement.id)
        users.selectProfile(replacement.id)
        assertTrue(store.favorites.first().isEmpty())
        assertTrue(store.recentlyPlayed.first().isEmpty())
        assertTrue(store.playbackProgress.first().isEmpty())
        assertTrue(store.offlineDownloads.first().isEmpty())
        assertTrue(store.profiles.first().isEmpty())
        assertTrue(UserProfilePreferences.get(context, "home2_presentation").all.isEmpty())
    }

    @Test fun rememberedNavigationIsLocalAndIndependentForEveryAccountAndPerson(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        val kids = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.KIDS))
        users.selectProfile(family.profileId)
        val records = users.snapshot("101")
        val pending = users.pending("101")
        users.rememberDestination(family, ViewerDestination(ViewerDestinationKind.PORTAL, "device-portal-one"))
        users.rememberDestination(family, ViewerDestination(ViewerDestinationKind.SPORTS))
        assertEquals(ViewerDestinationKind.SPORTS, users.rememberedDestination(family)?.kind)
        assertEquals("device-portal-one", users.rememberedPortalKey(family))
        users.selectProfile(kids.profileId)
        assertNull(users.rememberedDestination(kids))
        assertNull(users.rememberedPortalKey(kids))
        users.rememberDestination(kids, ViewerDestination(ViewerDestinationKind.OFFLINE))
        assertEquals(records, users.snapshot("101"))
        assertEquals(pending, users.pending("101"))
        val newPerson = users.createProfile("New person")
        assertNull(users.rememberedDestination(UserScope("101", newPerson.id)))
        users.selectProfile(family.profileId)

        users.selectAccount("202"); users.initializeDefaults("202")
        val other = UserScope("202", UserSyncStore.defaultProfileId("202", UserProfileType.GENERAL))
        assertNull(users.rememberedProfileId("202"))
        assertNull(users.rememberedDestination(other))
        users.selectProfile(other.profileId)
        users.rememberDestination(other, ViewerDestination(ViewerDestinationKind.PORTAL, "device-portal-two"))
        users.selectAccount("101")
        assertNull("The account gate must validate and restore explicitly", users.selectedScope.value)
        assertEquals(family.profileId, users.rememberedProfileId("101"))
        assertEquals(other.profileId, users.rememberedProfileId("202"))
        assertEquals(ViewerDestination(ViewerDestinationKind.SPORTS), users.rememberedDestination(family))
        assertEquals(ViewerDestination(ViewerDestinationKind.OFFLINE), users.rememberedDestination(kids))
        users.disconnect()
        assertNull(users.selectedScope.value)
        assertEquals(family.profileId, users.rememberedProfileId("101"))
    }

    @Test fun localAndRemoteProfileDeletionForgetOnlyThatPersonsNavigation(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        val kids = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.KIDS))
        users.setProfileEnabled(family.profileId, true)
        users.setProfileEnabled(kids.profileId, true)
        val enabledBeforeDeletion = users.enabledProfileIds("101")
        val deletedOptIn = async(start = CoroutineStart.UNDISPATCHED) {
            users.enabledProfiles.first { family.profileId !in it && kids.profileId in it }
        }
        users.selectProfile(family.profileId)
        users.rememberDestination(family, ViewerDestination(ViewerDestinationKind.PORTAL, "deleted-portal"))
        users.selectProfile(kids.profileId)
        users.rememberDestination(kids, ViewerDestination(ViewerDestinationKind.OFFLINE))
        users.deleteProfile(family.profileId)
        assertEquals(enabledBeforeDeletion - family.profileId, withTimeout(5_000) { deletedOptIn.await() })
        assertEquals(kids.profileId, users.rememberedProfileId("101"))
        assertEquals(kids, users.selectedScope.value)
        assertEquals(ViewerDestinationKind.OFFLINE, users.rememberedDestination(kids)?.kind)
        assertNull(users.rememberedDestination(family))
        assertNull(users.rememberedPortalKey(family))
        val live = users.snapshot("101").single { it.collection == "profile" && it.recordId == kids.profileId }
        users.merge("101", listOf(live.copy(deleted = true, generation = live.generation + 1,
            revision = live.revision + 1, deviceId = "other-device", mutationId = "remote-profile-removal")))
        assertNull(users.selectedScope.value)
        assertEquals(enabledBeforeDeletion - family.profileId - kids.profileId, users.enabledProfileIds("101"))
        assertNull(users.rememberedProfileId("101"))
        users.rememberDestination(kids, ViewerDestination(ViewerDestinationKind.PORTAL, "late-connect-callback"))
        assertNull(users.rememberedDestination(kids))
        assertNull(users.rememberedPortalKey(kids))
        val replacement = users.createProfile("Kids")
        assertNotEquals(kids.profileId, replacement.id)
        assertNull(users.rememberedDestination(UserScope("101", replacement.id)))
    }

    @Test fun missingProfilesAndMalformedLocalNavigationCannotBeRestored(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val local = context.getSharedPreferences("niktv_user_selection", 0)
        val missing = UserScope("101", java.util.UUID.randomUUID().toString())
        local.edit().putString("profile_101", missing.profileId)
            .putString("destination_101_${missing.profileId}", "{broken-json")
            .putString("portal_101_${missing.profileId}", "missing-portal").commit()
        assertNull(users.rememberedProfileId("101"))
        assertFalse(local.contains("destination_101_${missing.profileId}"))
        assertFalse(local.contains("portal_101_${missing.profileId}"))
        local.edit().putString("profile_101", "not-a-profile-uuid").commit()
        assertNull(users.rememberedProfileId("101"))
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(family.profileId)
        local.edit().putString("destination_101_${family.profileId}", "{broken-json").commit()
        assertNull(users.rememberedDestination(family))
        assertEquals(family.profileId, users.rememberedProfileId("101"))
        assertThrows(IllegalArgumentException::class.java) { runBlocking {
            users.rememberDestination(family, ViewerDestination(ViewerDestinationKind.PORTAL))
        } }
    }

    @Test fun processRecreationWaitsForAccountGateBeforeRestoringAValidatedViewer(): Unit = runBlocking {
        users.selectAccount("101"); users.initializeDefaults("101")
        val family = UserScope("101", UserSyncStore.defaultProfileId("101", UserProfileType.GENERAL))
        users.selectProfile(family.profileId)
        users.rememberDestination(family, ViewerDestination(ViewerDestinationKind.OFFLINE))
        val constructor = UserSyncStore::class.java.getDeclaredConstructor(android.content.Context::class.java)
        constructor.isAccessible = true
        val recreated = constructor.newInstance(context)
        try {
            assertEquals("101", recreated.selectedAccount.value)
            assertNull(recreated.selectedScope.value)
            assertEquals(family.profileId, recreated.rememberedProfileId("101"))
            assertEquals(ViewerDestinationKind.OFFLINE, recreated.rememberedDestination(family)?.kind)
            recreated.selectProfile(family.profileId)
            assertEquals(family, recreated.selectedScope.value)
        } finally { recreated.db.close() }
    }

    private suspend fun populateViewingProfile(store: ProfileStore, portal: PortalProfile) {
        val media = MediaItem("movie-one", "Fixture movie", null, null)
        val series = MediaItem("series-one", "Fixture series", null, null)
        val recent = RecentItem(FavoriteKind.MOVIE, media, profileKey = portal.cacheKey())
        val progress = PlaybackProgress("progress-v3|${portal.cacheKey()}|MOVIES|movie:movie-one", 120_000, 1_200_000)
        store.addProfile(portal)
        store.saveFavorites(listOf(FavoriteItem(FavoriteKind.MOVIE, media, profileKey = portal.cacheKey())))
        store.saveRecentlyPlayed(listOf(recent))
        store.savePlaybackProgress(listOf(progress))
        store.saveWatchedSeries(listOf(WatchedSeries(portal.cacheKey(), series)))
        store.requestRecommendations(recent, "MOVIES:1")
        store.dismissRecommendation(portal.cacheKey(), "MOVIES:2")
        store.saveRecommendationProgress(progress)
        store.addRecentSearch(RecentSearch("Fixture", SearchContentType.MOVIES, profileKey = portal.cacheKey()))
        store.saveCategoryFilter(portal.cacheKey(), CatalogType.MOVIES, listOf("category"))
        store.rememberSeriesSeason(portal.cacheKey(), series.id, 2)
        store.setBrowseLayout(portal.cacheKey(), BrowseLayout.LIST)
        store.setTmdbDashboardSections(portal.cacheKey(), DashboardSurface.HOME, listOf(TmdbHomeSection.FAMILY))
        store.setSeriesStartSeason(SeriesStartSeason.FIRST)
        store.saveOfflineDownloads(listOf(OfflineMediaDownload(profileKey = portal.cacheKey(), catalogType = CatalogType.MOVIES, media = media)))
        UserProfilePreferences.get(context, "home2_presentation").edit().putString("fixture", "family-layout").commit()
    }

    private fun oldBackup(portal: PortalProfile, favorite: FavoriteItem): String = buildJsonObject {
        put("formatVersion", 1)
        put("strings", buildJsonObject {
            put("saved_profiles", Json.encodeToString(listOf(portal)))
            put("favorites", Json.encodeToString(listOf(favorite)))
        })
        put("integers", buildJsonObject {})
    }.toString()

    private fun memoryPreferences(initial: Preferences = emptyPreferences()): DataStore<Preferences> = object : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        private val lock = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = lock.withLock { transform(state.value).also { state.value = it } }
    }
}
