package com.nikhil.niktv.update

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nikhil.niktv.BuildConfig
import com.nikhil.niktv.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class UpdatePackage(val assetSuffix: String, val displayName: String) {
    AUTO("", "Automatic"),
    ARM64("arm64-v8a", "64-bit ARM"),
    ARM32("armeabi-v7a", "32-bit ARM"),
    UNIVERSAL("universal", "Universal"),
    FIRE_TV("firetv", "Fire TV")
}

data class UpdateInfo(
    val version: String,
    val downloadUrl: String,
    val updatePackage: UpdatePackage = UpdatePackage.UNIVERSAL,
    val totalBytes: Long? = null
)

data class DownloadedApkCleanup(
    val fileCount: Int,
    val totalBytes: Long,
    val deletedCount: Int = 0,
    val deletedBytes: Long = 0L,
    val folderAccessRequired: Boolean = false,
)

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState

    data class Queued(
        val downloadId: Long,
        val version: String,
        val downloadUrl: String
    ) : UpdateDownloadState

    data class Downloading(
        val downloadId: Long,
        val version: String,
        val downloadUrl: String,
        val bytesDownloaded: Long,
        val totalBytes: Long?,
        val percent: Int?
    ) : UpdateDownloadState

    data class Paused(
        val downloadId: Long,
        val version: String,
        val downloadUrl: String,
        val bytesDownloaded: Long,
        val totalBytes: Long?,
        val reason: String
    ) : UpdateDownloadState

    data class Ready(
        val downloadId: Long,
        val version: String,
        val downloadUrl: String,
        val contentUri: Uri,
        val awaitingUnknownSourcesPermission: Boolean = false
    ) : UpdateDownloadState

    data class Installing(
        val downloadId: Long,
        val version: String,
        val downloadUrl: String,
        val contentUri: Uri
    ) : UpdateDownloadState

    data class InstallerLaunched(
        val downloadId: Long,
        val version: String,
        val downloadUrl: String,
        val contentUri: Uri
    ) : UpdateDownloadState

    data class Failed(
        val downloadId: Long?,
        val version: String,
        val downloadUrl: String,
        val reasonCode: Int?,
        val message: String
    ) : UpdateDownloadState
}

enum class InstallHandoff {
    UNKNOWN_SOURCES_SETTINGS_LAUNCHED,
    INSTALLER_LAUNCHED
}

object AppUpdates {
    private val distribution = UpdateChannel.forPackage(BuildConfig.APPLICATION_ID)
    private val isolatedRegression = isIsolatedUpdateRegression(BuildConfig.APPLICATION_ID)
    private const val PERIODIC = "niktv-periodic-update"
    private const val STARTUP = "niktv-startup-update"
    private const val BACKGROUND_DOWNLOAD = "niktv-background-update-download"
    private const val PREF_BACKGROUND_TARGET = "background_download_target"
    private const val PREF_PRIVATE_DOWNLOAD = "private_download"
    private const val PREF_TOTAL_BYTES = "total_bytes"
    private const val PREF_FILE_NAME = "file_name"
    private const val PREF_PENDING_TOTAL_BYTES = "pending_total_bytes"
    private const val PREFS = "app_update_download"
    private const val PREF_ID = "download_id"
    private const val PREF_VERSION = "version"
    private const val PREF_URL = "url"
    private const val PREF_PENDING_VERSION = "pending_version"
    private const val PREF_PENDING_URL = "pending_url"
    private const val PREF_INSTALL_AFTER_DOWNLOAD = "install_after_download"
    private const val PREF_ENFORCE_UPDATES = "enforce_updates"
    private const val PREF_STARTUP_CHECK = "startup_check_enabled"
    private const val PREF_UPDATE_PACKAGE = "update_package"
    private const val CHANNEL = "niktv-updates"
    private const val AVAILABLE_NOTIFICATION_ID = 1001
    private const val READY_NOTIFICATION_ID = 1002
    private const val DEV_VERSION_URL =
        "https://raw.githubusercontent.com/nikhilmenghani/nikTv/main/dev.txt"
    private const val RELEASE_VERSION_URL =
        "https://raw.githubusercontent.com/nikhilmenghani/nikTv/main/release.txt"
    private const val RELEASE_BY_TAG_URL =
        "https://api.github.com/repos/nikhilmenghani/nikTv/releases/tags/"
    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/nikhilmenghani/nikTv/releases/latest"
    private const val APK_MIME = "application/vnd.android.package-archive"
    private val VERSION_PATTERN = Regex("""\d+\.\d+\.\d+""")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableDownloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val downloadState: StateFlow<UpdateDownloadState> = mutableDownloadState.asStateFlow()
    private val mutablePendingUpdate = MutableStateFlow<UpdateInfo?>(null)
    val pendingUpdate: StateFlow<UpdateInfo?> = mutablePendingUpdate.asStateFlow()
    private val mutableUpdateEnforcementEnabled = MutableStateFlow(!distribution.development)
    val updateEnforcementEnabled: StateFlow<Boolean> = mutableUpdateEnforcementEnabled.asStateFlow()
    private val mutableStartupUpdateCheckEnabled = MutableStateFlow(true)
    val startupUpdateCheckEnabled: StateFlow<Boolean> = mutableStartupUpdateCheckEnabled.asStateFlow()
    private val mutableUpdatePackage = MutableStateFlow(UpdatePackage.AUTO)
    val updatePackage: StateFlow<UpdatePackage> = mutableUpdatePackage.asStateFlow()

    const val ACTION_REQUEST_UPDATE_DOWNLOAD =
        "com.nikhil.niktv.action.REQUEST_UPDATE_DOWNLOAD"
    const val PUBLIC_DOWNLOADS_PERMISSION_MESSAGE =
        "Storage permission is needed to save the update in Downloads/NikTV. Allow it and try again."

    @Volatile
    private var initialized = false
    private lateinit var appContext: Context
    private var pollJob: Job? = null

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        check(context.packageName == BuildConfig.APPLICATION_ID &&
            (context.packageName == distribution.applicationId || isolatedRegression)) { "Update package identity mismatch" }
        appContext = context.applicationContext
        initialized = true
        if (isolatedRegression) {
            // Regression APKs share neither update/install nor public-download cleanup
            // behavior with the user's installed development and release applications.
            mutableUpdateEnforcementEnabled.value = false
            mutableStartupUpdateCheckEnabled.value = false
            mutablePendingUpdate.value = null
            mutableDownloadState.value = UpdateDownloadState.Idle
            runCatching {
                WorkManager.getInstance(appContext).cancelUniqueWork(STARTUP)
                WorkManager.getInstance(appContext).cancelUniqueWork(PERIODIC)
                WorkManager.getInstance(appContext).cancelUniqueWork(BACKGROUND_DOWNLOAD)
            }
            return
        }
        mutableUpdateEnforcementEnabled.value = preferences().getBoolean(PREF_ENFORCE_UPDATES, !distribution.development)
        mutableStartupUpdateCheckEnabled.value =
            preferences().getBoolean(PREF_STARTUP_CHECK, true)
        mutableUpdatePackage.value = runCatching {
            UpdatePackage.valueOf(
                preferences().getString(PREF_UPDATE_PACKAGE, null) ?: UpdatePackage.AUTO.name
            )
        }.getOrDefault(UpdatePackage.AUTO)
        createChannel(appContext)
        notificationManager().cancel(AVAILABLE_NOTIFICATION_ID)
        notificationManager().cancel(READY_NOTIFICATION_ID)
        restorePendingUpdate()

        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
        )
        val workManager = WorkManager.getInstance(appContext)
        if (mutableStartupUpdateCheckEnabled.value) {
            workManager.enqueueUniqueWork(
                STARTUP,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<UpdateCheckWorker>().setConstraints(constraints).build()
            )
        } else {
            workManager.cancelUniqueWork(STARTUP)
        }
        restoreDownload()
        mutablePendingUpdate.value?.let(::scheduleBackgroundDownload)
    }

    fun refreshPreferences() {
        if (!initialized) return
        if (isolatedRegression) return
        mutableUpdateEnforcementEnabled.value = preferences().getBoolean(PREF_ENFORCE_UPDATES, !distribution.development)
        mutableStartupUpdateCheckEnabled.value = preferences().getBoolean(PREF_STARTUP_CHECK, true)
        mutableUpdatePackage.value = runCatching {
            UpdatePackage.valueOf(preferences().getString(PREF_UPDATE_PACKAGE, null) ?: UpdatePackage.AUTO.name)
        }.getOrDefault(UpdatePackage.AUTO)
    }

    fun setUpdateEnforcementEnabled(enabled: Boolean) {
        if (isolatedRegression) return
        check(initialized) { "AppUpdates has not been initialized" }
        preferences().edit().putBoolean(PREF_ENFORCE_UPDATES, enabled).apply()
        mutableUpdateEnforcementEnabled.value = enabled
    }

    fun setStartupUpdateCheckEnabled(enabled: Boolean) {
        if (isolatedRegression) return
        check(initialized) { "AppUpdates has not been initialized" }
        preferences().edit().putBoolean(PREF_STARTUP_CHECK, enabled).apply()
        mutableStartupUpdateCheckEnabled.value = enabled
        if (!enabled) {
            WorkManager.getInstance(appContext).cancelUniqueWork(STARTUP)
        }
    }

    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        if (isolatedRegression) return@withContext null
        val versionFileName = if (distribution.development) "dev.txt" else "release.txt"
        val versionFileUrl = if (distribution.development) DEV_VERSION_URL else RELEASE_VERSION_URL

        val advertisedVersion = fetchText(versionFileUrl).trim()

        require(isValidUpdateVersion(advertisedVersion)) {
            "$versionFileName must contain a version in x.y.z format; received '$advertisedVersion'"
        }

        if (!isNewer(advertisedVersion, BuildConfig.VERSION_NAME)) {
            return@withContext null
        }

        fun releaseAt(url: String) = Json.parseToJsonElement(fetchText(url, "application/vnd.github+json")).jsonObject
        val (release, usePublishedTag) = try {
            releaseAt("$RELEASE_BY_TAG_URL${expectedReleaseTag(advertisedVersion)}") to false
        } catch (error: UpdateHttpException) {
            // The release commit updates release.txt before the signed APKs are published.
            if (distribution.development || error.code != 404) throw error
            releaseAt(LATEST_RELEASE_URL) to true
        }
        val actualTag = release["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val version = if (usePublishedTag) {
            actualTag.removePrefix("v").also { publishedVersion ->
                require(isValidUpdateVersion(publishedVersion) && !isNewer(publishedVersion, advertisedVersion)) {
                    "GitHub returned an unexpected published release tag: '$actualTag'"
                }
            }
        } else advertisedVersion
        if (!isNewer(version, BuildConfig.VERSION_NAME)) return@withContext null
        val expectedTag = expectedReleaseTag(version)
        val selectedPackage = effectiveUpdatePackage()
        val expectedAssetName = expectedApkAssetName(version, selectedPackage)

        if (actualTag != expectedTag) {
            error(
                "GitHub release tag mismatch: expected '$expectedTag', " +
                    "received '$actualTag'"
            )
        }

        val prerelease =
            release["prerelease"]?.jsonPrimitive?.booleanOrNull == true

        if (prerelease != distribution.development) {
            val expectedChannel = if (distribution.development) "development" else "release"
            error(
                "GitHub release '$expectedTag' does not belong to the " +
                    "$expectedChannel update channel"
            )
        }

        val asset = release["assets"]
            ?.jsonArray
            ?.firstOrNull { asset ->
                asset.jsonObject["name"]
                    ?.jsonPrimitive
                    ?.contentOrNull == expectedAssetName
            }
            ?.jsonObject
            ?: error(
                "Release '$expectedTag' does not contain the expected APK " +
                    "'$expectedAssetName'"
            )

        val update = UpdateInfo(
            version = version,
            downloadUrl = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull
                ?: error("Release APK download URL is missing"),
            updatePackage = selectedPackage,
            totalBytes = asset["size"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0L }
        )

        check(isUpdateForCurrentChannel(update)) {
            "Resolved APK URL does not belong to the current update channel"
        }

        update
    }

    @Synchronized
    fun download(context: Context, update: UpdateInfo, background: Boolean = false,
        privateStorage: Boolean = background, restartWaiting: Boolean = false): Long {
        check(!clearingApks) { "Update cache is being cleared. Try again shortly." }
        check(!isolatedRegression) { "App updates are disabled in the isolated regression build." }
        ensureInitialized(context)
        require(update.version.isNotBlank()) { "Update version is missing" }
        require(update.downloadUrl.startsWith("https://")) { "Update download URL is invalid" }
        require(isUpdateForCurrentChannel(update)) {
            val channel = if (distribution.development) "debug" else "release"
            "The requested APK does not belong to the $channel update channel"
        }
        // Never replace the installer's open file from background prefetch.
        if (background) when (val state = mutableDownloadState.value) {
            is UpdateDownloadState.Installing -> return state.downloadId
            is UpdateDownloadState.InstallerLaunched -> return state.downloadId
            else -> Unit
        }
        reusableUpdateDownload(mutableDownloadState.value, update, restartWaiting = restartWaiting)?.let { id ->
            clearPendingUpdate(update)
            return id
        }
        if (!privateStorage && !canWritePublicDownloads(context)) {
            persistPendingUpdate(update)
            throw SecurityException(PUBLIC_DOWNLOADS_PERMISSION_MESSAGE)
        }

        currentDownloadIfUsable()?.let { current ->
            pollJob?.cancel()
            runCatching { downloadManager().remove(current.downloadId) }
                .onFailure {
                    Log.w(TAG, "Could not remove superseded download ${current.downloadId}", it)
                }
            clearDownloadMetadata()
            mutableDownloadState.value = UpdateDownloadState.Idle
        }
        val previousId = (mutableDownloadState.value as? UpdateDownloadState.Failed)?.downloadId
        if (previousId != null) {
            runCatching { downloadManager().remove(previousId) }
                .onFailure { Log.w(TAG, "Could not remove failed download $previousId", it) }
        }

        val kind = updatePackageForUrl(update.downloadUrl) ?: update.updatePackage.takeUnless { it == UpdatePackage.AUTO } ?: effectiveUpdatePackage()
        val fileName = reusableApkFileName(distribution, kind)
        val folder = if (privateStorage) File(requireNotNull(appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)), "updates")
            else File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "NikTV")
        prepareReusableUpdateApk(folder, fileName, downloadManager().installerDownloads()) { id -> downloadManager().remove(id) > 0 }
        val request = if (privateStorage) privateUpdateRequest(appContext, update, fileName, allowMetered = !background)
            else DownloadManager.Request(Uri.parse(update.downloadUrl))
            .setTitle("${distribution.appName} ${update.version}")
            .setDescription("Downloading NikTV update")
            .setMimeType(APK_MIME)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_DOWNLOADS,
                "NikTV/$fileName"
            )

        return try {
            // Only a user-initiated install may arm installer handoff. A stale
            // failed/manual request must never turn prefetch into an app switch.
            if (background) preferences().edit().putBoolean(PREF_INSTALL_AFTER_DOWNLOAD, false).apply()
            val id = downloadManager().enqueue(request)
            preferences().edit()
                .putLong(PREF_ID, id)
                .putString(PREF_VERSION, update.version)
                .putString(PREF_URL, update.downloadUrl)
                .putBoolean(PREF_PRIVATE_DOWNLOAD, privateStorage)
                .putString(PREF_FILE_NAME, fileName)
                .putLong(PREF_TOTAL_BYTES, update.totalBytes?.takeIf { it > 0L } ?: -1L)
                .apply()
            mutableDownloadState.value = UpdateDownloadState.Queued(id, update.version, update.downloadUrl)
            clearPendingUpdate(update)
            startPolling(id, update.version, update.downloadUrl)
            id
        } catch (exception: Exception) {
            preferences().edit()
                .remove(PREF_ID)
                .putString(PREF_VERSION, update.version)
                .putString(PREF_URL, update.downloadUrl)
                .apply()
            mutableDownloadState.value = UpdateDownloadState.Failed(
                downloadId = null,
                version = update.version,
                downloadUrl = update.downloadUrl,
                reasonCode = null,
                message = "Could not start download: ${exception.message ?: exception.javaClass.simpleName}"
            )
            throw exception
        }
    }

    /** Starts one user-visible update flow and hands the APK to Android's installer when ready. */
    @Synchronized
    fun downloadAndInstall(context: Context, update: UpdateInfo): Long {
        check(!isolatedRegression) { "App updates are disabled in the isolated regression build." }
        ensureInitialized(context)
        preferences().edit().putBoolean(PREF_INSTALL_AFTER_DOWNLOAD, true).apply()
        val id = download(context, update, privateStorage = true, restartWaiting = true)
        if (mutableDownloadState.value is UpdateDownloadState.Ready) {
            handOffCompletedDownload()
        }
        return id
    }

    /** Explicit cancellation is recoverable: keep the offered version, remove its partial file. */
    @Synchronized
    fun cancelDownload(context: Context) {
        check(!isolatedRegression) { "App updates are disabled in the isolated regression build." }
        ensureInitialized(context)
        val state = mutableDownloadState.value
        val update = when (state) {
            is UpdateDownloadState.Queued -> UpdateInfo(state.version, state.downloadUrl)
            is UpdateDownloadState.Downloading -> UpdateInfo(state.version, state.downloadUrl, totalBytes = state.totalBytes)
            is UpdateDownloadState.Paused -> UpdateInfo(state.version, state.downloadUrl, totalBytes = state.totalBytes)
            else -> return
        }
        val id = requireNotNull(currentDownloadIfUsable()).downloadId
        pollJob?.cancel()
        downloadManager().remove(id)
        WorkManager.getInstance(appContext).cancelUniqueWork(BACKGROUND_DOWNLOAD)
        preferences().edit().putBoolean(PREF_INSTALL_AFTER_DOWNLOAD, false).remove(PREF_BACKGROUND_TARGET).apply()
        clearDownloadMetadata()
        mutableDownloadState.value = UpdateDownloadState.Idle
        persistPendingUpdate(update)
    }

    fun retry(context: Context): Long {
        val failed = mutableDownloadState.value as? UpdateDownloadState.Failed
            ?: error("There is no failed update download to retry")
        return download(context, UpdateInfo(failed.version, failed.downloadUrl))
    }

    fun requiresLegacyStoragePermission(): Boolean =
        Build.VERSION.SDK_INT in Build.VERSION_CODES.N..Build.VERSION_CODES.P

    fun canWritePublicDownloads(context: Context): Boolean =
        !requiresLegacyStoragePermission() ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED

    fun canStartDownload(update: UpdateInfo): Boolean =
        !isolatedRegression && reusableUpdateDownload(mutableDownloadState.value, update) == null

    fun deferDownload(context: Context, update: UpdateInfo) {
        check(!isolatedRegression) { "App updates are disabled in the isolated regression build." }
        ensureInitialized(context)
        persistPendingUpdate(update)
    }

    fun deferDownloadAndInstall(context: Context, update: UpdateInfo) {
        check(!isolatedRegression) { "App updates are disabled in the isolated regression build." }
        ensureInitialized(context)
        preferences().edit().putBoolean(PREF_INSTALL_AFTER_DOWNLOAD, true).apply()
        persistPendingUpdate(update)
    }

    fun dismissPendingUpdate(update: UpdateInfo) {
        clearPendingUpdate(update)
    }

    @Synchronized
    fun install(context: Context): InstallHandoff {
        check(!clearingApks) { "Update cache is being cleared. Try again shortly." }
        check(!isolatedRegression) { "App updates are disabled in the isolated regression build." }
        ensureInitialized(context)
        val state = mutableDownloadState.value
        val candidate = when (state) {
            is UpdateDownloadState.Ready -> InstallCandidate(
                state.downloadId, state.version, state.downloadUrl, state.contentUri
            )
            is UpdateDownloadState.InstallerLaunched -> InstallCandidate(
                state.downloadId, state.version, state.downloadUrl, state.contentUri
            )
            else -> error("The update is not ready to install")
        }

        val uri = downloadManager().getUriForDownloadedFile(candidate.downloadId)
            ?: run {
                mutableDownloadState.value = UpdateDownloadState.Failed(
                    candidate.downloadId,
                    candidate.version,
                    candidate.downloadUrl,
                    null,
                    "The downloaded APK is no longer available. Download it again."
                )
                error("The downloaded APK is no longer available")
            }

        try {
            validateDownloadedApk(
                context = appContext,
                uri = uri,
                expectedVersion = candidate.version
            )
        } catch (exception: Exception) {
            val reason =
                exception.message ?: exception.javaClass.simpleName

            mutableDownloadState.value = UpdateDownloadState.Failed(
                candidate.downloadId,
                candidate.version,
                candidate.downloadUrl,
                null,
                "Update APK rejected: $reason"
            )

            preferences()
                .edit()
                .putBoolean(PREF_INSTALL_AFTER_DOWNLOAD, false)
                .apply()

            throw IllegalStateException(
                "Update APK rejected: $reason",
                exception
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            openUnknownSourcesSettings(appContext)
            mutableDownloadState.value = UpdateDownloadState.Ready(
                candidate.downloadId,
                candidate.version,
                candidate.downloadUrl,
                uri,
                awaitingUnknownSourcesPermission = true
            )
            return InstallHandoff.UNKNOWN_SOURCES_SETTINGS_LAUNCHED
        }

        mutableDownloadState.value = UpdateDownloadState.Installing(
            candidate.downloadId, candidate.version, candidate.downloadUrl, uri
        )
        try {
            launchPackageInstaller(appContext, uri)
        } catch (exception: Exception) {
            mutableDownloadState.value = UpdateDownloadState.Ready(
                candidate.downloadId, candidate.version, candidate.downloadUrl, uri
            )
            throw IllegalStateException(
                "Android could not open the package installer: ${exception.message ?: exception.javaClass.simpleName}",
                exception
            )
        }
        mutableDownloadState.value = UpdateDownloadState.InstallerLaunched(
            candidate.downloadId, candidate.version, candidate.downloadUrl, uri
        )
        preferences().edit().putBoolean(PREF_INSTALL_AFTER_DOWNLOAD, false).apply()
        notificationManager().cancel(READY_NOTIFICATION_ID)
        return InstallHandoff.INSTALLER_LAUNCHED
    }

    fun openDownloads(context: Context) {
        ensureInitialized(context)
        val primary = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            appContext.startActivity(primary)
        } catch (first: Exception) {
            val fallback = Intent(Intent.ACTION_VIEW, Uri.parse("content://downloads/public_downloads"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                appContext.startActivity(fallback)
            } catch (second: Exception) {
                second.addSuppressed(first)
                throw IllegalStateException("No Downloads app is available on this device", second)
            }
        }
    }

    fun savedLocation(version: String): String {
        val ownDownload = initialized && preferences().getString(PREF_VERSION, null) == version
        // Old downloads keep their actual versioned path until the next transfer replaces them.
        val name = if (ownDownload) preferences().getString(PREF_FILE_NAME, null)
            ?: legacyApkFileName(version, effectiveUpdatePackage()) else reusableApkFileName(distribution, effectiveUpdatePackage())
        return if (ownDownload && preferences().getBoolean(PREF_PRIVATE_DOWNLOAD, false)) "NikTV update cache/$name"
            else "Downloads/NikTV/$name"
    }

    suspend fun obsoleteDownloadedApks(context: Context): DownloadedApkCleanup =
        withContext(Dispatchers.IO) {
            cleanUpdateApks(context, delete = false)
        }

    @Volatile private var clearingApks = false

    suspend fun cachedApks(context: Context, delete: Boolean = false): DownloadedApkCleanup = withContext(Dispatchers.IO) {
        if (isolatedRegression) return@withContext DownloadedApkCleanup(0, 0L)
        ensureInitialized(context)
        synchronized(this@AppUpdates) {
            check(!clearingApks) { "Update cache is already being cleared." }
            if (delete) {
                check(mutableDownloadState.value !is UpdateDownloadState.Queued &&
                    mutableDownloadState.value !is UpdateDownloadState.Downloading &&
                    mutableDownloadState.value !is UpdateDownloadState.Paused &&
                    mutableDownloadState.value !is UpdateDownloadState.Installing &&
                    mutableDownloadState.value !is UpdateDownloadState.InstallerLaunched) {
                    "Finish or cancel the current update before clearing its APK cache."
                }
                clearingApks = true
            }
        }
        try {
            val manager = downloadManager()
            val records = manager.installerDownloads()
            val protected = if (mutableDownloadState.value is UpdateDownloadState.Ready) NO_DOWNLOAD_ID else preferences().getLong(PREF_ID, NO_DOWNLOAD_ID)
            val folders = listOfNotNull(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { File(it, "updates") },
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "NikTV"))
            val files = folders.distinctBy { it.canonicalPath }.flatMap { cachedUpdateInstallers(it, distribution, records, protected) }
            var removed = 0; var bytes = 0L
            for (apk in files) if (delete) {
                val cleared = deleteCachedUpdateInstaller(apk, records) { ids -> manager.remove(*ids) }
                if (cleared) {
                    removed++; bytes += apk.bytes
                    if (apk.id == preferences().getLong(PREF_ID, NO_DOWNLOAD_ID) ||
                        apk.file.name == preferences().getString(PREF_FILE_NAME, null) &&
                            (apk.file.parentFile?.name == "updates") == preferences().getBoolean(PREF_PRIVATE_DOWNLOAD, false)) {
                        clearDownloadMetadata(); mutableDownloadState.value = UpdateDownloadState.Idle
                    }
                }
            }
            DownloadedApkCleanup(files.size, files.sumOf { it.bytes }, removed, bytes, folderAccessRequired = needsInstallerFolderAccess())
        } finally { if (delete) synchronized(this@AppUpdates) { clearingApks = false } }
    }

    suspend fun deleteObsoleteDownloadedApks(context: Context): DownloadedApkCleanup =
        withContext(Dispatchers.IO) {
            cleanUpdateApks(context, delete = true)
        }

    private fun needsInstallerFolderAccess(): Boolean =
        BuildConfig.FIRE_TV_APK && !BuildConfig.DEBUG &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()

    internal fun requestInstallerFolderAccess(context: Context) {
        check(needsInstallerFolderAccess()) { "The folder access request is unavailable." }
        context.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun cleanUpdateApks(context: Context, delete: Boolean): DownloadedApkCleanup {
        if (isolatedRegression) return DownloadedApkCleanup(0, 0L)
        ensureInitialized(context)
        val directory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "NikTV"
        )
        val manager = downloadManager()
        val installers = olderUpdateInstallers(directory, distribution, BuildConfig.VERSION_NAME,
            manager.installerDownloads(), preferences().getLong(PREF_ID, NO_DOWNLOAD_ID))
        var deletedCount = 0
        var deletedBytes = 0L
        if (delete) for (installer in installers) {
            val removed = runCatching {
                if (installer.id != NO_DOWNLOAD_ID && manager.remove(installer.id) > 0) true
                else installer.file.canonicalFile == installer.file && installer.file.delete()
            }.onFailure {
                Log.w(TAG, "Failed to delete update installer ${installer.file.name}", it)
            }.getOrDefault(false)
            if (removed) {
                deletedCount++
                deletedBytes += installer.bytes
            }
        }
        return DownloadedApkCleanup(installers.size, installers.sumOf { it.bytes }, deletedCount, deletedBytes,
            folderAccessRequired = needsInstallerFolderAccess())
    }

    fun setUpdatePackage(updatePackage: UpdatePackage) {
        check(initialized) { "AppUpdates has not been initialized" }
        preferences().edit().putString(PREF_UPDATE_PACKAGE, updatePackage.name).apply()
        mutableUpdatePackage.value = updatePackage
        mutablePendingUpdate.value?.let(::clearPendingUpdate)
        WorkManager.getInstance(appContext).cancelUniqueWork(BACKGROUND_DOWNLOAD)
        preferences().edit().remove(PREF_BACKGROUND_TARGET).apply()
    }

    fun effectiveUpdatePackage(): UpdatePackage = resolveUpdatePackage(
        mutableUpdatePackage.value,
        Build.SUPPORTED_ABIS.toList(),
        Build.MANUFACTURER
    )

    fun notifyAvailable(context: Context, update: UpdateInfo) {
        ensureInitialized(context)
        if (!isUpdateForCurrentChannel(update) || !isNewer(update.version, BuildConfig.VERSION_NAME)) return
        // In-app discovery must work even when Android/Fire OS hides notifications.
        persistPendingUpdate(update)
        runCatching { scheduleBackgroundDownload(update) }
            .onFailure { Log.w(TAG, "Could not schedule background update download", it) }
        val ready = mutableDownloadState.value as? UpdateDownloadState.Ready
        if (ready?.version == update.version && ready.downloadUrl == update.downloadUrl) {
            notifyReadyToInstall(update.version)
            return
        }
        if (!notificationsAllowed(context)) return
        val intent = Intent(context, UpdateActionReceiver::class.java)
            .setAction(UpdateActionReceiver.DOWNLOAD_AND_INSTALL)
            .putExtra("version", update.version)
            .putExtra("url", update.downloadUrl)
        val action = PendingIntent.getBroadcast(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        notify(
            context,
            AVAILABLE_NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("${distribution.appName} ${update.version} is available")
                .setContentText("Downloads in the background on Wi-Fi. Install when ready.")
                .setAutoCancel(true)
                .addAction(android.R.drawable.stat_sys_download, "Download & Install", action)
                .build()
        )
    }

    private fun scheduleBackgroundDownload(update: UpdateInfo) {
        if (isolatedRegression || !isUpdateForCurrentChannel(update)) return
        val target = "${update.version}|${update.downloadUrl}"
        val sameTarget = preferences().getString(PREF_BACKGROUND_TARGET, null) == target
        WorkManager.getInstance(appContext).enqueueUniqueWork(BACKGROUND_DOWNLOAD,
            if (sameTarget) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
            backgroundUpdateWork(update))
        preferences().edit().putString(PREF_BACKGROUND_TARGET, target).apply()
    }

    private fun notifyReadyToInstall(version: String) {
        if (!notificationsAllowed(appContext)) return
        val intent = Intent(appContext, UpdateActionReceiver::class.java)
            .setAction(UpdateActionReceiver.INSTALL)
        val action = PendingIntent.getBroadcast(
            appContext,
            2,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        notify(
            appContext,
            READY_NOTIFICATION_ID,
            NotificationCompat.Builder(appContext, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("${distribution.appName} $version is ready")
                .setContentText("Tap to finish installing the update.")
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setContentIntent(action)
                .setAutoCancel(true)
                .addAction(android.R.drawable.stat_sys_download_done, "Install", action)
                .build()
        )
    }

    private fun restoreDownload() {
        val prefs = preferences()
        val id = prefs.getLong(PREF_ID, -1L)
        val version = prefs.getString(PREF_VERSION, null).orEmpty()
        val url = prefs.getString(PREF_URL, null).orEmpty()
        if (id < 0 || version.isBlank() || url.isBlank()) {
            mutableDownloadState.value = UpdateDownloadState.Idle
            return
        }
        val restoredUpdate = UpdateInfo(version, url)
        if (
            !isNewer(version, BuildConfig.VERSION_NAME) ||
            !isUpdateForCurrentChannel(restoredUpdate)
        ) {
            runCatching { downloadManager().remove(id) }
                .onFailure {
                    Log.w(TAG, "Could not remove stale/cross-channel download $id", it)
                }
            clearDownloadMetadata()
            mutableDownloadState.value = UpdateDownloadState.Idle
            return
        }
        mutableDownloadState.value = UpdateDownloadState.Queued(id, version, url)
        startPolling(id, version, url)
    }

    private fun startPolling(id: Long, version: String, url: String) {
        pollJob?.cancel()
        pollJob = scope.launch {
            var keepPolling: Boolean
            do {
                keepPolling = try {
                    queryDownload(id, version, url)
                } catch (exception: Exception) {
                    mutableDownloadState.value = UpdateDownloadState.Failed(
                        id,
                        version,
                        url,
                        null,
                        "Could not read download status: ${exception.message ?: exception.javaClass.simpleName}"
                    )
                    false
                }
                if (keepPolling) {
                    val delayMillis =
                        if (mutableDownloadState.value is UpdateDownloadState.Paused) 3_000L else 1_000L
                    delay(delayMillis)
                }
            } while (keepPolling)
        }
    }

    internal suspend fun refreshCompletedDownload(context: Context, id: Long): Unit = withContext(Dispatchers.IO) {
        if (isolatedRegression) return@withContext
        ensureInitialized(context)
        val prefs = preferences()
        // The receiver is exported for Download Manager, so never trust the
        // broadcast itself: inspect only this app's persisted, owned download.
        if (id != prefs.getLong(PREF_ID, -1L)) return@withContext
        queryDownload(id, prefs.getString(PREF_VERSION, null).orEmpty(), prefs.getString(PREF_URL, null).orEmpty())
        Unit
    }

    @Synchronized
    private fun queryDownload(id: Long, version: String, url: String): Boolean {
        if (id != preferences().getLong(PREF_ID, -1L)) return false
        if (mutableDownloadState.value is UpdateDownloadState.Installing ||
            mutableDownloadState.value is UpdateDownloadState.InstallerLaunched) return false
        val query = DownloadManager.Query().setFilterById(id)
        val result = downloadManager().query(query)
            ?: error("Android Download Manager returned no status cursor")
        result.use { cursor ->
            if (!cursor.moveToFirst()) {
                mutableDownloadState.value = UpdateDownloadState.Failed(
                    id, version, url, null, "The download is no longer listed by Android. Try again."
                )
                return false
            }
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val bytes = cursor.getLong(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            ).coerceAtLeast(0L)
            val rawTotal = cursor.getLong(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            )
            val total = rawTotal.takeIf { it > 0L } ?: preferences().getLong(PREF_TOTAL_BYTES, -1L).takeIf { it > 0L }
            val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            when (status) {
                DownloadManager.STATUS_PENDING -> {
                    mutableDownloadState.value = UpdateDownloadState.Queued(id, version, url)
                    return true
                }
                DownloadManager.STATUS_RUNNING -> {
                    mutableDownloadState.value = UpdateDownloadState.Downloading(
                        id, version, url, bytes, total, downloadPercent(bytes, total)
                    )
                    return true
                }
                DownloadManager.STATUS_PAUSED -> {
                    mutableDownloadState.value = UpdateDownloadState.Paused(
                        id, version, url, bytes, total, pausedReasonMessage(reason)
                    )
                    return true
                }
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val uri = downloadManager().getUriForDownloadedFile(id)
                    mutableDownloadState.value = if (uri != null) {
                        UpdateDownloadState.Ready(id, version, url, uri)
                    } else {
                        UpdateDownloadState.Failed(
                            id,
                            version,
                            url,
                            null,
                            "Android reports a completed download, but the APK cannot be opened."
                        )
                    }
                    if (uri != null && preferences().getBoolean(PREF_INSTALL_AFTER_DOWNLOAD, false)) {
                        handOffCompletedDownload()
                    } else if (uri != null) {
                        notificationManager().cancel(AVAILABLE_NOTIFICATION_ID)
                        notifyReadyToInstall(version)
                    }
                    return false
                }
                DownloadManager.STATUS_FAILED -> {
                    mutableDownloadState.value = UpdateDownloadState.Failed(
                        id, version, url, reason, downloadFailureMessage(reason)
                    )
                    return false
                }
                else -> {
                    mutableDownloadState.value = UpdateDownloadState.Failed(
                        id, version, url, reason, "Android reported an unknown download status ($status)."
                    )
                    return false
                }
            }
        }
    }

    private fun currentDownloadIfUsable(): ActiveDownload? = when (val state = mutableDownloadState.value) {
        is UpdateDownloadState.Queued -> ActiveDownload(state.downloadId, state.version)
        is UpdateDownloadState.Downloading -> ActiveDownload(state.downloadId, state.version)
        is UpdateDownloadState.Paused -> ActiveDownload(state.downloadId, state.version)
        is UpdateDownloadState.Ready -> ActiveDownload(state.downloadId, state.version)
        is UpdateDownloadState.Installing -> ActiveDownload(state.downloadId, state.version)
        is UpdateDownloadState.InstallerLaunched -> ActiveDownload(state.downloadId, state.version)
        else -> null
    }

    private fun downloadManager(): DownloadManager =
        appContext.getSystemService(DownloadManager::class.java)

    private fun preferences() = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun notificationManager(): NotificationManager =
        appContext.getSystemService(NotificationManager::class.java)

    private fun handOffCompletedDownload() {
        val ready = mutableDownloadState.value as? UpdateDownloadState.Ready ?: return
        runCatching { install(appContext) }
            .onSuccess { handoff ->
                if (handoff == InstallHandoff.UNKNOWN_SOURCES_SETTINGS_LAUNCHED) {
                    notifyReadyToInstall(ready.version)
                }
            }
            .onFailure { exception ->
                Log.w(TAG, "Could not open the installer automatically", exception)
                if (mutableDownloadState.value is UpdateDownloadState.Ready) {
                    notifyReadyToInstall(ready.version)
                }
            }
    }

    private fun clearDownloadMetadata() {
        preferences().edit().remove(PREF_ID).remove(PREF_VERSION).remove(PREF_URL).remove(PREF_TOTAL_BYTES).remove(PREF_FILE_NAME).apply()
    }

    private fun restorePendingUpdate() {
        val prefs = preferences()
        val version = prefs.getString(PREF_PENDING_VERSION, null).orEmpty()
        val url = prefs.getString(PREF_PENDING_URL, null).orEmpty()
        val restoredUpdate = UpdateInfo(version, url, totalBytes = prefs.getLong(PREF_PENDING_TOTAL_BYTES, -1L).takeIf { it > 0L })
        mutablePendingUpdate.value = if (
            version.isNotBlank() &&
            url.startsWith("https://") &&
            isNewer(version, BuildConfig.VERSION_NAME) &&
            isUpdateForCurrentChannel(restoredUpdate)
        ) {
            restoredUpdate
        } else {
            preferences().edit().remove(PREF_PENDING_VERSION).remove(PREF_PENDING_URL).remove(PREF_PENDING_TOTAL_BYTES).apply()
            null
        }
    }

    private fun persistPendingUpdate(update: UpdateInfo) {
        require(isUpdateForCurrentChannel(update)) { "Update belongs to a different distribution" }
        preferences().edit()
            .putString(PREF_PENDING_VERSION, update.version)
            .putString(PREF_PENDING_URL, update.downloadUrl)
            .putLong(PREF_PENDING_TOTAL_BYTES, update.totalBytes?.takeIf { it > 0L } ?: -1L)
            .apply()
        mutablePendingUpdate.value = update
    }

    private fun clearPendingUpdate(update: UpdateInfo) {
        if (mutablePendingUpdate.value?.let { it.version == update.version && it.downloadUrl == update.downloadUrl } != true) return
        preferences().edit().remove(PREF_PENDING_VERSION).remove(PREF_PENDING_URL).remove(PREF_PENDING_TOTAL_BYTES).apply()
        mutablePendingUpdate.value = null
    }

    private fun ensureInitialized(context: Context) {
        if (!initialized) initialize(context)
    }

    private fun fetchText(
        url: String,
        accept: String? = null
    ): String {
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-cache")

        if (!accept.isNullOrBlank()) {
            requestBuilder.header("Accept", accept)
        }

        val response = client.newCall(requestBuilder.build()).execute()

        response.use {
            if (!it.isSuccessful) {
                throw UpdateHttpException(it.code, url)
            }

            return it.body?.string().orEmpty()
        }
    }

    private class UpdateHttpException(val code: Int, url: String) :
        IllegalStateException("GitHub returned HTTP $code for $url")

    private fun expectedReleaseTag(version: String): String = distribution.releaseTag(version)

    private fun expectedApkAssetName(version: String, updatePackage: UpdatePackage): String =
        "NikTV-${expectedReleaseTag(version)}-${updatePackage.assetSuffix}.apk"

    private fun isUpdateForCurrentChannel(update: UpdateInfo): Boolean =
        !isolatedRegression && distribution.accepts(update.version, update.downloadUrl)

    @Suppress("DEPRECATION")
    private fun validateDownloadedApk(
        context: Context,
        uri: Uri,
        expectedVersion: String
    ) {
        val temporaryApk = File.createTempFile(
            "niktv-update-validation-",
            ".apk",
            context.cacheDir
        )

        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Downloaded APK could not be opened")

            input.use { source ->
                temporaryApk.outputStream().use { destination ->
                    source.copyTo(destination)
                }
            }

            val packageInfo = context.packageManager.getPackageArchiveInfo(
                temporaryApk.absolutePath,
                updateArchiveSignatureFlags(Build.VERSION.SDK_INT)
            ) ?: error("Android could not verify the downloaded APK. Download it again.")

            val expectedPackage = context.packageName
            val downloadedPackage = packageInfo.packageName

            if (downloadedPackage != expectedPackage) {
                error(
                    "APK package mismatch. Expected '$expectedPackage' " +
                        "but downloaded '$downloadedPackage'"
                )
            }

            val signatureFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val installedInfo = context.packageManager.getPackageInfo(expectedPackage, signatureFlags)
            verifyUpdateSigners(installedInfo.signerCertificates(), packageInfo.signerCertificates())

            val downloadedVersion = packageInfo.versionName.orEmpty()

            if (
                downloadedVersion.isBlank() ||
                compareAppVersions(
                    downloadedVersion,
                    expectedVersion
                ) != 0
            ) {
                error(
                    "APK version mismatch. Expected '$expectedVersion' " +
                        "but downloaded '$downloadedVersion'"
                )
            }

            Log.i(
                TAG,
                "Validated update APK: " +
                    "package=$downloadedPackage, " +
                    "version=$downloadedVersion"
            )
        } finally {
            if (!temporaryApk.delete()) {
                Log.d(
                    TAG,
                    "Could not immediately delete temporary APK validation file"
                )
            }
        }
    }

    private fun isNewer(candidate: String, installed: String) =
        compareAppVersions(candidate, installed) > 0

    internal fun isValidUpdateVersion(version: String): Boolean =
        VERSION_PATTERN.matches(version)

    internal fun compareAppVersions(a: String, b: String): Int {
        // Build/channel labels (for example `dev-v` and `-dev`) do not change the
        // underlying app version. Only compare the numeric version components.
        val left = Regex("\\d+").findAll(a).map { it.value.toInt() }.toList()
        val right = Regex("\\d+").findAll(b).map { it.value.toInt() }.toList()
        repeat(maxOf(left.size, right.size)) { i ->
            left.getOrElse(i) { 0 }.compareTo(right.getOrElse(i) { 0 })
                .takeIf { it != 0 }
                ?.let { return it }
        }
        return 0
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    private fun notificationsAllowed(context: Context) =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun notify(context: Context, id: Int, notification: android.app.Notification) =
        context.getSystemService(NotificationManager::class.java).notify(id, notification)

    private fun openUnknownSourcesSettings(context: Context) {
        val packageUri = Uri.parse("package:${context.packageName}")
        val primary = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(primary)
        } catch (first: Exception) {
            val fallback = Intent(Settings.ACTION_SECURITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(fallback)
            } catch (second: Exception) {
                second.addSuppressed(first)
                throw IllegalStateException("Android could not open unknown-app-source settings", second)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun launchPackageInstaller(context: Context, uri: Uri) {
        fun Intent.withApkGrant() = apply {
            clipData = ClipData.newRawUri("NikTV update", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val viewIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .withApkGrant()
        try {
            context.startActivity(viewIntent)
        } catch (first: Exception) {
            val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE)
                .setData(uri)
                .withApkGrant()
            try {
                context.startActivity(installIntent)
            } catch (second: Exception) {
                second.addSuppressed(first)
                throw second
            }
        }
    }

    private fun legacyApkFileName(
        version: String,
        updatePackage: UpdatePackage = effectiveUpdatePackage()
    ): String {
        val safeVersion =
            version.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "update" }

        return if (distribution.development) {
            "NikTV-dev-v$safeVersion-${updatePackage.assetSuffix}.apk"
        } else {
            "NikTV-v$safeVersion-${updatePackage.assetSuffix}.apk"
        }
    }

    private val client = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
    private const val TAG = "AppUpdates"

    private data class InstallCandidate(
        val downloadId: Long,
        val version: String,
        val downloadUrl: String,
        val uri: Uri
    )

    private data class ActiveDownload(val downloadId: Long, val version: String)
}

internal fun resolveUpdatePackage(
    preference: UpdatePackage,
    supportedAbis: List<String>,
    manufacturer: String
): UpdatePackage {
    if (preference != UpdatePackage.AUTO) return preference
    if (manufacturer.contains("amazon", ignoreCase = true)) return UpdatePackage.FIRE_TV
    return when {
        supportedAbis.any { it.equals("arm64-v8a", ignoreCase = true) } -> UpdatePackage.ARM64
        supportedAbis.any { it.equals("armeabi-v7a", ignoreCase = true) } -> UpdatePackage.ARM32
        else -> UpdatePackage.UNIVERSAL
    }
}

// On Android 9 and 10, getPackageArchiveInfo only collects certificates when
// GET_SIGNATURES is present. Still require SigningInfo on API 28 and above.
@Suppress("DEPRECATION")
internal fun updateArchiveSignatureFlags(sdk: Int): Int =
    if (sdk >= Build.VERSION_CODES.P) PackageManager.GET_SIGNATURES or PackageManager.GET_SIGNING_CERTIFICATES
    else PackageManager.GET_SIGNATURES

internal fun verifyUpdateSigners(installed: Set<String>, downloaded: Set<String>) {
    check(installed.isNotEmpty()) { "Android could not read the installed NikTV signing certificate." }
    check(downloaded.isNotEmpty()) { "Android could not read the update signing certificate. Download the APK again." }
    check(installed == downloaded) {
        "APK signature mismatch. The update was not signed by the installed NikTV key."
    }
}

@Suppress("DEPRECATION")
internal fun android.content.pm.PackageInfo.signerCertificates(): Set<String> {
    val packageSignatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        signingInfo?.let { info ->
            if (info.hasMultipleSigners()) info.apkContentsSigners.orEmpty().toList()
            else info.signingCertificateHistory.orEmpty().toList()
        }.orEmpty()
    } else {
        signatures.orEmpty().toList()
    }
    return packageSignatures.map { signature ->
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(signature.toByteArray())
            .joinToString("") { byte -> "%02x".format(byte) }
    }.toSet()
}

internal fun downloadPercent(bytesDownloaded: Long, totalBytes: Long?): Int? =
    totalBytes?.takeIf { it > 0L }?.let {
        ((bytesDownloaded.coerceIn(0L, it).toDouble() / it.toDouble()) * 100.0).toInt()
    }

internal fun formatDownloadBytes(bytes: Long): String {
    val safeBytes = bytes.coerceAtLeast(0L)
    if (safeBytes < 1024L) return "$safeBytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = safeBytes.toDouble()
    var unit = -1
    do {
        value /= 1024.0
        unit++
    } while (value >= 1024.0 && unit < units.lastIndex)
    return String.format(Locale.US, if (value >= 10) "%.0f %s" else "%.1f %s", value, units[unit])
}

internal fun updateDownloadSizeText(bytesDownloaded: Long, totalBytes: Long?): String {
    val total = totalBytes?.takeIf { it > 0L }
    val downloaded = bytesDownloaded.coerceAtLeast(0L).let { if (total != null) it.coerceAtMost(total) else it }
    return if (total == null) "${formatDownloadBytes(downloaded)} downloaded · Total size unavailable"
        else "${formatDownloadBytes(downloaded)} / ${formatDownloadBytes(total)} · ${formatDownloadBytes(total - downloaded)} remaining"
}

internal fun pausedReasonMessage(reason: Int): String = when (reason) {
    DownloadManager.PAUSED_WAITING_TO_RETRY -> "Paused while Android waits to retry"
    DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Paused until a network is available"
    DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Android is waiting for an unmetered connection. Retry the download to start it manually."
    DownloadManager.PAUSED_UNKNOWN -> "Download paused by Android"
    else -> "Download paused (reason $reason)"
}

internal fun downloadFailureMessage(reason: Int): String = when (reason) {
    DownloadManager.ERROR_CANNOT_RESUME -> "Download failed because Android could not resume it."
    DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Download failed because storage is unavailable."
    DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "Download failed because the destination file already exists."
    DownloadManager.ERROR_FILE_ERROR -> "Download failed because Android could not write the APK."
    DownloadManager.ERROR_HTTP_DATA_ERROR -> "Download failed because of an HTTP data error."
    DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Download failed because the device is out of storage space."
    DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Download failed because the server redirected too many times."
    DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Download failed because the server returned an unsupported HTTP response."
    DownloadManager.ERROR_UNKNOWN -> "Download failed for an unknown Android Download Manager reason."
    else -> "Download failed (Android reason $reason)."
}

class UpdateCheckWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        AppUpdates.initialize(applicationContext)
        AppUpdates.check()?.let { AppUpdates.notifyAvailable(applicationContext, it) }
        Result.success()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (exception: Exception) {
        Log.w("UpdateCheckWorker", "Update check failed; WorkManager will retry", exception)
        Result.retry()
    }
}

class UpdateActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == INSTALL) {
            runCatching { AppUpdates.install(context) }
                .onFailure { Log.e("UpdateActionReceiver", "Could not open update installer", it) }
            return
        }
        if (intent.action != DOWNLOAD_AND_INSTALL) return
        val version = intent.getStringExtra("version").orEmpty()
        val url = intent.getStringExtra("url").orEmpty()
        val update = UpdateInfo(version, url)
        try {
            AppUpdates.downloadAndInstall(context, update)
        } catch (exception: Exception) {
            Log.e("UpdateActionReceiver", "Could not start update download", exception)
        }
    }

    companion object {
        const val DOWNLOAD_AND_INSTALL = "com.nikhil.niktv.DOWNLOAD_AND_INSTALL_UPDATE"
        const val INSTALL = "com.nikhil.niktv.INSTALL_DOWNLOADED_UPDATE"
    }
}
