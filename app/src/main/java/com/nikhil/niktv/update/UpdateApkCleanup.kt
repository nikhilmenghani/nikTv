package com.nikhil.niktv.update

import android.app.DownloadManager
import android.net.Uri
import java.io.File

internal data class UpdateInstallerDownload(
    val id: Long,
    val file: File,
    val bytes: Long,
    val completed: Boolean,
    val active: Boolean = !completed,
)

internal fun DownloadManager.installerDownloads(): List<UpdateInstallerDownload> =
    query(DownloadManager.Query())?.use { cursor ->
        val localUriColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)
        val idColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
        val statusColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
        val bytesColumn = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
        buildList {
            while (cursor.moveToNext()) {
                val uri = cursor.getString(localUriColumn)?.let(Uri::parse)
                val path = uri?.takeIf { it.scheme == "file" && it.authority.isNullOrEmpty() }?.path
                    ?: continue
                add(UpdateInstallerDownload(
                    cursor.getLong(idColumn),
                    File(path),
                    cursor.getLong(bytesColumn).coerceAtLeast(0L),
                    cursor.getInt(statusColumn) == DownloadManager.STATUS_SUCCESSFUL,
                    cursor.getInt(statusColumn) in setOf(DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED),
                ))
            }
        }
    }.orEmpty()

private val installerName = Regex(
    """NikTV-(dev-v|v)?(\d+\.\d+\.\d+)(?:-(?:firetv|arm64-v8a|armeabi-v7a|universal))?(?: \(\d+\))?\.apk""",
    RegexOption.IGNORE_CASE,
)

/** Only owned direct APK leaves. Retain files with any active manager record. */
internal fun cachedUpdateInstallers(directory: File, channel: UpdateChannel,
    downloads: List<UpdateInstallerDownload>, protectedId: Long): List<UpdateInstallerDownload> {
    val folder = directory.canonicalFile
    val reusable = UpdatePackage.entries.filter { it != UpdatePackage.AUTO }.map { reusableApkFileName(channel, it) }.toSet()
    val registered = downloads.filter { runCatching { it.file.parentFile?.canonicalFile == folder }.getOrDefault(false) }
        .groupBy { it.file.name }
    return (folder.listFiles().orEmpty().toList() + registered.keys.map { File(folder, it) }).distinct().mapNotNull { file ->
        if ((file.exists() && !file.isFile) || runCatching { file.canonicalFile != file }.getOrDefault(true)) return@mapNotNull null
        val match = installerName.matchEntire(file.name)
        val ownedVersion = match != null && match.groupValues[1].equals("dev-v", true) == channel.development
        if (!ownedVersion && file.name !in reusable) return@mapNotNull null
        val records = registered[file.name].orEmpty()
        if (records.any { it.active || it.id == protectedId }) return@mapNotNull null
        UpdateInstallerDownload(records.firstOrNull()?.id ?: NO_DOWNLOAD_ID, file, if (file.isFile) file.length() else records.firstOrNull()?.bytes ?: 0L, true, false)
    }
}

internal fun deleteCachedUpdateInstaller(apk: UpdateInstallerDownload,
    downloads: List<UpdateInstallerDownload>, removeDownloads: (LongArray) -> Int): Boolean = runCatching {
    check(apk.file.canonicalFile == apk.file)
    val visible = apk.file.exists()
    val records = downloads.filter { runCatching { it.file.canonicalFile == apk.file }.getOrDefault(false) }
    check(records.none { it.active })
    val ids = records.map { it.id }.toLongArray()
    val managerRemoved = ids.isNotEmpty() && removeDownloads(ids) > 0
    if (apk.file.exists()) check(apk.file.isFile && apk.file.delete())
    !apk.file.exists() && (managerRemoved || visible)
}.getOrDefault(false)

internal fun olderUpdateInstallers(
    downloadDirectory: File,
    channel: UpdateChannel,
    installedVersion: String,
    downloads: List<UpdateInstallerDownload>,
    protectedDownloadId: Long,
): List<UpdateInstallerDownload> {
    val directory = downloadDirectory.canonicalFile
    fun isOlderInstaller(file: File): Boolean {
        if (file.parentFile != directory) return false
        val match = installerName.matchEntire(file.name) ?: return false
        val (prefix, version) = match.destructured
        if (prefix.equals("dev-v", ignoreCase = true) != channel.development) return false
        if (version.split('.').any { it.toIntOrNull() == null }) return false
        return AppUpdates.compareAppVersions(version, installedVersion) < 0
    }

    val registered = downloads.mapNotNull { download ->
        val path = runCatching { download.file.parentFile?.canonicalFile }.getOrNull()
        if (path != directory) return@mapNotNull null
        val file = File(directory, download.file.name)
        // Download Manager can expose a legacy alias for the parent. Check the actual leaf as well.
        if (runCatching { file.canonicalFile }.getOrNull() != file || !isOlderInstaller(file)) {
            return@mapNotNull null
        }
        download.copy(file = file)
    }.groupBy { it.file }

    return buildList {
        for (records in registered.values) {
            if (records.all { it.completed && it.id != protectedDownloadId }) add(records.first())
        }
        for (file in directory.listFiles().orEmpty()) {
            if (file in registered || !isOlderInstaller(file) || !file.isFile ||
                runCatching { file.canonicalFile }.getOrNull() != file) continue
            add(UpdateInstallerDownload(NO_DOWNLOAD_ID, file, file.length(), completed = true))
        }
    }
}

internal const val NO_DOWNLOAD_ID = -1L


internal fun updatePackageForUrl(url: String): UpdatePackage? = UpdatePackage.entries
    .firstOrNull { it != UpdatePackage.AUTO && url.substringBefore('?').endsWith("-${it.assetSuffix}.apk") }

internal fun reusableApkFileName(channel: UpdateChannel, kind: UpdatePackage): String {
    require(kind != UpdatePackage.AUTO) { "Resolve the APK type before choosing its filename" }
    return "NikTV-${if (channel.development) "dev-" else ""}update-${kind.assetSuffix}.apk"
}

/** Download Manager refuses to overwrite a destination. Clear only this exact owned leaf. */
internal fun prepareReusableUpdateApk(directory: File, fileName: String,
    downloads: List<UpdateInstallerDownload>, removeDownload: (Long) -> Boolean) {
    require(Regex("NikTV-(dev-)?update-(arm64-v8a|armeabi-v7a|universal|firetv)\\.apk").matches(fileName))
    val folder = directory.canonicalFile
    check(folder.exists() || folder.mkdirs()) { "Could not open the update download folder" }
    val target = File(folder, fileName)
    check(target.canonicalFile == target) { "Update destination must not be a symbolic link" }
    val records = downloads.filter { it.file.parentFile?.canonicalFile == folder && it.file.name == fileName }
    check(records.all { it.completed }) { "Another update download is still using this file. Try again after it finishes." }
    for (record in records) check(removeDownload(record.id)) { "Could not replace the previous update download. Try again." }
    check(!target.exists() || target.isFile && target.delete()) { "Could not replace the previous update APK. Check access to the download folder." }
}
