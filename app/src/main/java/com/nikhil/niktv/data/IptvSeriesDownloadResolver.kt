package com.nikhil.niktv.data

import android.content.Context
import com.nikhil.niktv.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A persistent job must wait for its own account, never adopt another account's configuration. */
internal class IptvSeriesDownloadAccessException(message: String) : IllegalStateException(message)

/** Resolves only the immutable connection selected when a series job was created.
 * Sessions remain local to this resolver; refreshing cannot change the active portal/profile. */
internal class IptvSeriesDownloadResolver(
    context: Context,
    private val owner: UserScope,
    private val portalKey: String,
    private val store: ProfileStore = ProfileStore(context),
    clientFactory: (Context, () -> Unit) -> StalkerPortalClient = { app, allowed ->
        StalkerPortalClient(app, backgroundRequests = true, checkRequestAllowed = allowed)
    }
) : AutoCloseable {
    private val app = context.applicationContext
    private val users = UserSyncStore.get(app)
    private val scoped = store.scoped(owner)
    private val lock = Mutex()
    @Volatile private var closed = false
    private val client = clientFactory(app, ::checkAccount)
    private var session: PortalSession? = null
    private var sessionConnection: PortalProfile? = null

    private fun checkAccount() {
        check(!closed) { "The series download resolver is closed." }
        if (users.selectedAccount.value != owner.accountId)
            throw IptvSeriesDownloadAccessException("Sign in to the account that queued this series to resume its download.")
        // RemoteCredentials uses this account marker before reading its process-wide values.
        // An unconfigured custom portal may have no configuration account at all.
        val configuredAccount = app.getSharedPreferences("github_configuration_accounts", Context.MODE_PRIVATE)
            .getString("active", null)
        if (configuredAccount != owner.accountId &&
            (configuredAccount != null || RemoteCredentials.values.isNotEmpty() || RemoteCredentials.configured(app)))
            throw IptvSeriesDownloadAccessException("The download account's local configuration is not available yet.")
    }

    private suspend fun connection(): PortalProfile {
        awaitSetupRecovery(app)
        currentCoroutineContext().ensureActive()
        checkAccount()
        val records = users.dao.records(owner.accountId)
        if (records.none { it.collection == "profile" && it.recordId == owner.profileId && !it.deleted })
            throw IptvSeriesDownloadAccessException("The profile that queued this series is no longer available.")
        val profile = scoped.connections.first().singleOrNull { it.cacheKey() == portalKey }
            ?: throw IptvSeriesDownloadAccessException("The IPTV connection used by this download is no longer available.")
        val mapping = users.dao.portalId(owner.accountId, portalKey)
        if (mapping == null || records.none { it.profileId == owner.profileId && it.collection == "portals" &&
                it.recordId == mapping && !it.deleted })
            throw IptvSeriesDownloadAccessException("This profile no longer has access to the download's IPTV connection.")
        UserProfilePreferences.warm(app, owner)
        if (!ProfilePortalAccess.allowed(app, profile, owner))
            throw IptvSeriesDownloadAccessException("The IPTV connection is disabled for this profile.")
        checkAccount()
        return RemoteCredentials.currentStalkerConnection(app, profile).also {
            checkAccount()
            check(it.cacheKey() == portalKey) { "The download's IPTV connection identity changed." }
        }
    }

    private suspend fun <T> withSession(operation: suspend (PortalSession) -> T): T = lock.withLock {
        val profile = connection()
        var active = session?.takeIf { sessionConnection?.let { saved -> sameStalkerCredentials(saved, profile) } == true }
            ?: scoped.sessionFor(profile)?.takeIf { sameStalkerCredentials(it.profile, profile) }
            ?: client.authenticate(profile)
        checkAccount()
        session = active
        sessionConnection = profile
        try {
            operation(active).also { validateSession(active) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (profile.portalType != PortalType.STALKER || !iptvSeriesAuthenticationFailure(failure) ||
                !scoped.automaticReauthentication.first()) throw failure
            val latest = connection()
            active = client.authenticate(latest)
            checkAccount()
            session = active
            sessionConnection = latest
            // Exactly one renewal. A second denial propagates to the persistent job.
            try { operation(active).also { validateSession(active) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (rejected: Exception) {
                if (iptvSeriesAuthenticationFailure(rejected))
                    throw IptvSeriesDownloadAccessException("The IPTV provider rejected the renewed session. Check the connection before resuming this series.")
                throw rejected
            }
        }
    }

    private suspend fun validateSession(active: PortalSession) {
        // Authentication fills a blank serial/MAC with this device's generated identity.
        // Compare the saved input credentials, so that normalization is not mistaken for rotation.
        val captured = sessionConnection?.takeIf { session === active } ?: active.profile
        if (!sameStalkerCredentials(captured, connection()))
            throw IptvSeriesDownloadAccessException("The IPTV credentials changed. Resume the series download to use the updated connection.")
    }

    suspend fun enumerate(series: MediaItem): List<MediaItem> = withSession { active ->
        client.allSeriesEpisodes(active, series) { validateSession(active) }
    }

    suspend fun resolve(episode: MediaItem, series: MediaItem): PortalPlaybackResolution = withSession { active ->
        val current = if (active.profile.portalType == PortalType.XTREAM) episode
            else seriesDownloadMediaSnapshot(episode).let { saved ->
                if (!saved.command.isNullOrBlank()) saved else {
                    // Provider media IDs identify the actual file; episode ordinals do not.
                    // The detail/create_link pair refreshes its command without another season scan.
                    val fileId = saved.portalEpisodeId?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,200}")) }
                        ?: throw IllegalStateException("This episode has no stable provider file reference. Refresh the series before downloading it.")
                    saved.copy(command = "/media/file_$fileId.mpg")
                }
            }
        validateSession(active)
        client.resolvePlayback(active, current, CatalogType.SERIES,
            preferredHeight = PortalQualityPreferences.height(app, owner))
    }

    fun playbackHeaders(): Map<String, String> = mapOf("User-Agent" to "NikTV/0.1 Android")

    override fun close() { closed = true; session = null; sessionConnection = null; client.close() }
}

/** Persist stable Stalker file references, never signed media URLs or Xtream credentials. */
internal fun seriesDownloadMediaSnapshot(media: MediaItem): MediaItem {
    val command = media.command?.trim()?.removePrefix("ffmpeg ")?.removePrefix("ffrt ")?.trim()
        ?.takeIf { it.matches(Regex("/media/[A-Za-z0-9][A-Za-z0-9_./-]{0,1000}")) &&
            it.split('/').none { segment -> segment == "." || segment == ".." } && !it.contains("//") }
    return media.copy(command = command)
}

/** Generic gateway denial and rate limits must not trigger another login. */
internal fun iptvSeriesAuthenticationFailure(error: Throwable): Boolean = when (error) {
    is CancellationException, is IptvSeriesDownloadAccessException -> false
    is PortalHttpException -> error.statusCode == 401 ||
        (error.statusCode != 429 && error.statusCode < 500 && error.authorizationRejected)
    else -> portalAuthorizationRejected(error.message.orEmpty())
}
