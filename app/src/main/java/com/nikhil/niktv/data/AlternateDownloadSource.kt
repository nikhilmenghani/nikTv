package com.nikhil.niktv.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Download requests are device-local. Embed pages are not video files. */
internal fun alternateStreamDownloadable(stream: AlternateStream): Boolean =
    stream.route == AlternatePlaybackRoute.NATIVE && stream.url.toHttpUrlOrNull() != null &&
        (stream.abibli == null || stream.abibli.videoId.matches(Regex("[A-Za-z0-9]{6}")))

internal fun offlineDownloadHeaders(headers: Map<String, String>): Map<String, String> = headers.also {
    require(it.size <= 32 && it.all { (name, value) ->
        name.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && value.length <= 4096 &&
            value.none { character -> character == '\r' || character == '\n' || character == '\u0000' }
    }) { "The server returned unsupported request headers." }
    require(Json.encodeToString(it).toByteArray(Charsets.UTF_8).size <= 6000) { "The server request headers are too large." }
}

internal fun offlineManifestMimeType(url: String, format: String? = null): String? = when {
    format.equals("hls", true) || format.equals("m3u8", true) || isSegmentedOfflineStream(url) -> "application/x-mpegURL"
    format.equals("dash", true) || format.equals("mpd", true) || url.substringBefore('?').endsWith(".mpd", true) -> "application/dash+xml"
    else -> null
}
