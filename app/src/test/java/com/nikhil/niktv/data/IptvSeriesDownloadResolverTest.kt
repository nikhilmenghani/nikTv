package com.nikhil.niktv.data

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class IptvSeriesDownloadResolverTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val users get() = UserSyncStore.get(context)
    private val owner = UserScope("91001", UserSyncStore.defaultProfileId("91001", UserProfileType.GENERAL))
    private val series = MediaItem("show", "Fixture show", null, null)
    private val episode = MediaItem("show:2:1", "Episode", null, null, seasonNumber = 2,
        episodeNumber = 1, portalSeasonId = "second", portalEpisodeId = "old-file")

    private suspend fun prepare(fixture: IptvSeriesDownloadFixture): ProfileStore {
        users.selectAccount(owner.accountId)
        users.initializeDefaults(owner.accountId)
        users.selectProfile(owner.profileId)
        context.getSharedPreferences("github_configuration_accounts", Context.MODE_PRIVATE)
            .edit().putString("active", owner.accountId).commit()
        val preferences = object : DataStore<Preferences> {
            private val state = MutableStateFlow(emptyPreferences())
            private val lock = Mutex()
            override val data: Flow<Preferences> = state
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = lock.withLock {
                transform(state.value).also { state.value = it }
            }
        }
        return ProfileStore(context, preferences).also { it.save(fixture.session) }
    }

    private fun response(request: Request): Pair<Int, String> = 200 to when (request.url.queryParameter("action")) {
        "handshake" -> """{"js":{"token":"renewed-token"}}"""
        "get_profile" -> """{"js":{"id":"fixture","blocked":false}}"""
        "create_link" -> """{"js":{"cmd":"ffmpeg https://media.invalid/fresh.mp4"}}"""
        else -> when {
            request.url.queryParameter("episode_id") == "fresh-file" -> """{"js":{"data":[{"id":"fresh-file"}]}}"""
            request.url.queryParameter("season_id") == "second" ->
                """{"js":{"data":[{"id":"fresh-file","is_episode":true,"episode_number":1,"cmd":"/media/file_fresh-file.mpg"}],"max_page":1}}"""
            else -> """{"js":{"data":[{"id":"second","is_season":true,"season_number":2}],"max_page":1}}"""
        }
    }

    private fun resolver(fixture: IptvSeriesDownloadFixture, store: ProfileStore) =
        IptvSeriesDownloadResolver(context, owner, fixture.profile.cacheKey(), store) { _, allowed -> fixture.client(allowed) }

    @Test fun refreshesStrippedCommandsForTheCapturedPortalWithoutChangingActiveNavigation() = runBlocking {
        val fixture = IptvSeriesDownloadFixture(::response)
        val store = prepare(fixture)
        val other = fixture.session.copy(profile = fixture.profile.copy(portalUrl = "https://other.invalid"), token = "other-token")
        store.save(other)
        // A different viewing profile in the same account must not become the job owner.
        users.selectProfile(UserSyncStore.defaultProfileId(owner.accountId, UserProfileType.KIDS))
        resolver(fixture, store).use { resolver ->
            assertEquals("https://media.invalid/fresh.mp4", resolver.resolve(episode, series).url)
            assertEquals(mapOf("User-Agent" to "NikTV/0.1 Android"), resolver.playbackHeaders())
        }
        assertEquals("other-token", store.activeSession.first()?.token)
        assertTrue(fixture.requests.all { it.url.toString().startsWith(fixture.root + "/") })
        assertTrue(fixture.requests.last().url.queryParameter("cmd").orEmpty().contains("fresh-file"))
        assertEquals("saved-token", store.scoped(owner).sessionFor(fixture.profile)?.token)
    }

    @Test fun explicitExpiredTokenRenewsOnceAndDoesNotPersistItAsActive() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { request ->
            if (request.url.queryParameter("action") == "get_ordered_list" && request.header("Authorization") == "Bearer saved-token")
                200 to """{"js":{"error":"Token expired"}}""" else response(request)
        }
        val store = prepare(fixture)
        resolver(fixture, store).use { assertEquals("https://media.invalid/fresh.mp4", it.resolve(episode, series).url) }
        assertEquals(1, fixture.requests.count { it.url.queryParameter("action") == "handshake" })
        assertEquals("saved-token", store.activeSession.first()?.token)
    }

    @Test fun enumeratedDownloadsResolveEachFileWithoutWalkingSeasonPagesAgain() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { request ->
            val file = request.url.queryParameter("episode_id")
            200 to when {
                request.url.queryParameter("action") == "create_link" -> """{"js":{"cmd":"https://media.invalid/video.mp4?temporary=token"}}"""
                !file.isNullOrBlank() && file != "0" -> """{"js":{"data":[{"id":"$file"}]}}"""
                request.url.queryParameter("season_id") == "second" -> """{"js":{"data":[
                    {"id":"one","is_episode":true,"episode_number":1,"cmd":"ffmpeg /media/file_one.mpg"},
                    {"id":"two","is_episode":true,"episode_number":2,"cmd":"http://localhost/ch/two?token=private"},
                    {"id":"three","is_episode":true,"episode_number":3,"cmd":"https://provider.invalid/signed?secret=value"}],"max_page":1}}"""
                else -> """{"js":{"data":[{"id":"second","is_season":true,"season_number":2}],"max_page":1}}"""
            }
        }
        val store = prepare(fixture)
        val rows = resolver(fixture, store).use { it.enumerate(series).map(::seriesDownloadMediaSnapshot) }
        assertEquals(listOf("/media/file_one.mpg", null, null), rows.map { it.command })
        fixture.requests.clear()
        // A fresh resolver simulates resuming after process death with only the safe manifest.
        resolver(fixture, store).use { resolver -> rows.forEach { resolver.resolve(it, series) } }
        assertEquals(6, fixture.requests.size)
        assertTrue(fixture.requests.filter { it.url.queryParameter("action") == "get_ordered_list" }
            .all { it.url.queryParameter("episode_id") in setOf("one", "two", "three") })
    }

    @Test fun manifestSnapshotsRetainOnlyRelativeProviderFileReferences() {
        assertEquals("/media/file_123.mpg", seriesDownloadMediaSnapshot(episode.copy(command = "ffmpeg /media/file_123.mpg")).command)
        for (command in listOf("https://media.invalid/video.mp4?token=private", "http://localhost/ch/1", "/media/../private",
            "file:///private/video.mp4", "//provider.invalid/video", "/media/video.mpg?password=private"))
            assertNull(command, seriesDownloadMediaSnapshot(episode.copy(command = command)).command)
    }

    @Test fun fileKeyedStalkerEpisodeUsesItsParentShowForScopedQualityFiles() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { request ->
            val url = request.url
            200 to when {
                url.queryParameter("action") == "create_link" ->
                    """{"js":{"cmd":"https://media.invalid/selected.mp4"}}"""
                url.queryParameter("movie_id") == series.id && url.queryParameter("episode_id") == "file" ->
                    """{"js":{"data":[{"id":"high","is_file":true,"video_id":"show","series_id":"file","name":"1080p"}]}}"""
                else -> """{"js":{"data":[]}}"""
            }
        }
        val store = prepare(fixture)
        resolver(fixture, store).use {
            it.resolve(episode.copy(id = "file", portalEpisodeId = "file"), series)
        }
        assertEquals(series.id, fixture.requests.first().url.queryParameter("movie_id"))
        assertEquals("/media/file_high.mpg", fixture.requests.last().url.queryParameter("cmd"))
        assertEquals(2, fixture.requests.size)
    }

    @Test fun disabledAutomaticRenewalDoesNotAuthenticateAfterAnExpiredToken() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { 200 to """{"js":"Authorization failed"}""" }
        val store = prepare(fixture)
        store.scoped(owner).setAutomaticReauthentication(false)
        resolver(fixture, store).use { assertTrue(runCatching { it.resolve(episode, series) }.isFailure) }
        assertEquals(1, fixture.requests.size)
        assertFalse(fixture.requests.any { it.url.queryParameter("action") == "handshake" })
    }

    @Test fun xtreamPasswordRotationRebuildsAQueuedLaterSeasonUrlWithItsOriginalContainer() = runBlocking {
        val fixture = IptvSeriesDownloadFixture { 200 to """{"user_info":{"auth":1,"status":"Active"}}""" }
        val store = prepare(fixture)
        val old = fixture.profile.copy(portalType = PortalType.XTREAM, username = "viewer", password = "old")
        store.save(fixture.session.copy(profile = old))
        store.saveConnection(old.copy(password = "new password"))
        IptvSeriesDownloadResolver(context, owner, old.cacheKey(), store) { _, allowed -> fixture.client(allowed) }.use {
            val result = it.resolve(episode.copy(id = "provider-episode", streamType = "mkv"), series)
            assertEquals("${fixture.root}/series/viewer/new%20password/provider-episode.mkv", result.url)
        }
        assertEquals(1, fixture.requests.size)
        assertEquals("new password", fixture.requests.single().url.queryParameter("password"))
        assertEquals("old", store.activeSession.first()?.profile?.password)
    }

    @Test fun repeatedTokenDenialAndGenericGatewayDenialNeverCauseLoginLoops() = runBlocking {
        for (code in listOf(200, 403, 429)) {
            val fixture = IptvSeriesDownloadFixture { request ->
                if (request.url.queryParameter("action") == "get_ordered_list")
                    code to if (code == 200) """{"js":"Invalid token"}""" else "<html>Gateway denial</html>"
                else response(request)
            }
            val store = prepare(fixture)
            resolver(fixture, store).use { assertTrue(runCatching { it.resolve(episode, series) }.isFailure) }
            assertEquals(if (code == 200) 1 else 0, fixture.requests.count { it.url.queryParameter("action") == "handshake" })
        }
    }

    @Test fun accountOrConfigurationSwitchRejectsWorkBeforeAnyProviderRequest() = runBlocking {
        for (switchConfiguration in listOf(false, true)) {
            val fixture = IptvSeriesDownloadFixture(::response)
            val store = prepare(fixture)
            if (switchConfiguration) context.getSharedPreferences("github_configuration_accounts", Context.MODE_PRIVATE)
                .edit().putString("active", "91002").commit()
            else users.selectAccount("91002")
            resolver(fixture, store).use {
                assertTrue(runCatching { it.resolve(episode, series) }.exceptionOrNull() is IptvSeriesDownloadAccessException)
            }
            assertTrue(fixture.requests.isEmpty())
        }
    }

    @Test fun removedPortalAssignmentCannotBeRecreatedByAWorker() = runBlocking {
        val fixture = IptvSeriesDownloadFixture(::response)
        val store = prepare(fixture)
        users.removePortal(owner, fixture.profile)
        val mapping = users.dao.portalId(owner.accountId, fixture.profile.cacheKey())
        resolver(fixture, store).use {
            assertTrue(runCatching { it.enumerate(series) }.exceptionOrNull() is IptvSeriesDownloadAccessException)
        }
        assertTrue(fixture.requests.isEmpty())
        assertTrue(users.dao.records(owner.accountId).filter { it.profileId == owner.profileId && it.collection == "portals" && it.recordId == mapping }.all { it.deleted })
    }

    @Test fun explicitAuthenticationClassifierDoesNotTreatGatewayOrServerFailureAsExpiredCredentials() {
        assertTrue(iptvSeriesAuthenticationFailure(PortalHttpException(401, null, "denied")))
        assertTrue(iptvSeriesAuthenticationFailure(IllegalStateException("Authorization failed")))
        assertFalse(iptvSeriesAuthenticationFailure(PortalHttpException(403, null, "Forbidden")))
        assertFalse(iptvSeriesAuthenticationFailure(PortalHttpException(429, 30, "Limited", true)))
        assertFalse(iptvSeriesAuthenticationFailure(PortalHttpException(503, 30, "Unavailable", true)))
        assertFalse(iptvSeriesAuthenticationFailure(CancellationException("Authorization failed")))
    }
}
