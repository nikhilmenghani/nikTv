package com.nikhil.niktv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.SearchContentType

internal enum class AlternateAutoplayOutcome { PLAYING, UNAVAILABLE, CANCELLED }

/** The original catalogue identity is retained; a resolved URL is never a tile identity. */
data class AlternateSourceRequest(
    val item: MediaItem,
    val type: CatalogType,
    val series: MediaItem? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val releaseYear: Int? = null,
    val resumePositionMillis: Long? = null
)

internal val LocalChooseIptvMovieVersion = staticCompositionLocalOf<((com.nikhil.niktv.data.TmdbMovie) -> Unit)?> { null }

internal val LocalResetTileSources = staticCompositionLocalOf<((AlternateSourceRequest) -> Unit)?> { null }

internal val LocalPlayAlternateSource = staticCompositionLocalOf<((AlternateSourceRequest) -> Unit)?> { null }
internal val LocalSearchAlternateSource = staticCompositionLocalOf<((AlternateSourceRequest) -> Unit)?> { null }
internal val LocalSearchMovieBox = staticCompositionLocalOf<((AlternateSourceRequest) -> Unit)?> { null }

internal fun alternateSourceSupportsVlc(source: com.nikhil.niktv.model.AlternatePlaybackSource?): Boolean =
    source?.streams?.firstOrNull { it.id == source.selectedId }?.vlcCompatible != false

/** Only compatible native streams need the bridge; known native timing failures keep their guard. */
internal fun alternateStreamNeedsHeaderBridge(stream: com.nikhil.niktv.data.AlternateStream): Boolean =
    stream.route == com.nikhil.niktv.data.AlternatePlaybackRoute.NATIVE && stream.vlcCompatible &&
        stream.abibli == null && !stream.format.equals("dash", true) && vlcHeaderOptions(stream.headers) == null

/** Explicit live context wins over a surrounding movie/series screen's inferred type. */
internal fun alternateSourceRequest(
    item: MediaItem,
    type: CatalogType?,
    series: MediaItem? = null,
    season: Int? = null,
    episode: Int? = null
): AlternateSourceRequest? {
    if (type == CatalogType.LIVE_TV || type == CatalogType.RADIO ||
        item.searchResultType == SearchContentType.LIVE_TV || item.channelNumber != null ||
        item.liveProgramme != null || item.liveSchedule.isNotEmpty()) return null
    val resolvedType = when {
        item.searchResultType == SearchContentType.MOVIES -> CatalogType.MOVIES
        item.searchResultType == SearchContentType.SERIES -> CatalogType.SERIES
        series != null || item.episodeNumber != null || episode != null -> CatalogType.SERIES
        item.id.startsWith("tmdb-movie:") -> CatalogType.MOVIES
        item.id.startsWith("tmdb-series:") -> CatalogType.SERIES
        else -> type
    }
    if (resolvedType != CatalogType.MOVIES && resolvedType != CatalogType.SERIES) return null
    return AlternateSourceRequest(item, resolvedType, series,
        (season ?: item.seasonNumber)?.takeIf { it >= 0 },
        (episode ?: item.episodeNumber)?.takeIf { it > 0 })
}

@Composable
internal fun AlternateSourceMenuItem(
    item: MediaItem, type: CatalogType? = null, dismiss: () -> Unit,
    series: MediaItem? = null, season: Int? = null, episode: Int? = null,
    includeReset: Boolean = true
) {
    val play = LocalPlayAlternateSource.current
    val search = LocalSearchAlternateSource.current
    val movieBox = LocalSearchMovieBox.current
    val prefetch = LocalEpisodePrefetchActions.current
    val inferredType = type ?: LocalRecommendationTypeFor.current?.invoke(item, null)
    val request = alternateSourceRequest(item, inferredType, series, season, episode)
    request?.let { target -> prefetch?.invoke(target)?.let { EpisodePrefetchMenuActions(it, dismiss) } }
    if (play != null && request != null) NikDropdownMenuItem(
        text = { Text("Play from another source") },
        leadingIcon = { Icon(Icons.Default.AltRoute, contentDescription = null) },
        onClick = { dismiss(); play(request) }
    )
    if (search != null && request != null) NikDropdownMenuItem(
        text = { Text("Search alternate sources") },
        modifier = androidx.compose.ui.Modifier.preferredTileMenuAction(),
        leadingIcon = { Icon(Icons.Default.ManageSearch, contentDescription = null) },
        onClick = { dismiss(); search(request) }
    )
    if (movieBox != null && request != null) NikDropdownMenuItem(
        text = { Text("Search MovieBox") },
        leadingIcon = { Icon(Icons.Default.ManageSearch, contentDescription = null) },
        onClick = { dismiss(); movieBox(request) }
    )
    if (includeReset) ResetTileMenuItem(item, type, dismiss, series, season, episode)
}

@Composable
internal fun ResetTileMenuItem(item: MediaItem, type: CatalogType? = null, dismiss: () -> Unit,
    series: MediaItem? = null, season: Int? = null, episode: Int? = null) {
    val reset = LocalResetTileSources.current ?: return
    val inferredType = type ?: LocalRecommendationTypeFor.current?.invoke(item, null)
    val request = alternateSourceRequest(item, inferredType, series, season, episode)
        ?: AlternateSourceRequest(item, inferredType ?: CatalogType.LIVE_TV, series, season, episode)
    NikDropdownMenuItem(text = { Text("Reset this tile") },
        leadingIcon = { Icon(Icons.Default.RestartAlt, null) },
        onClick = { dismiss(); reset(request) })
}

/** For metadata-only tiles which do not otherwise have a catalogue actions menu. */
@Composable
internal fun AlternateSourceOnlyMenu(expanded: Boolean, item: MediaItem, type: CatalogType, dismiss: () -> Unit) {
    if (!expanded) return
    val request = alternateSourceRequest(item, type)
    val reset = LocalResetTileSources.current
    val prefetch = request?.let { LocalEpisodePrefetchActions.current?.invoke(it) }
    CategorizedTileActionSheet(actions = listOfNotNull(
        tileMenuGroup("sources", "Play from another source", Icons.Default.AltRoute, sourceTileMenuActions(request, dismiss)),
        tileMenuGroup("downloads", "Downloads", androidx.compose.material.icons.Icons.Default.Download,
            prefetchTileMenuActions(prefetch, dismiss)),
        tileMenuGroup("manage", "Manage tile", Icons.Default.RestartAlt, listOfNotNull(reset?.let { action ->
            TileMenuAction("reset", "Reset this tile", Icons.Default.RestartAlt) { dismiss(); action(request ?: AlternateSourceRequest(item, type)) }
        }))), close = dismiss)
}
