package com.nikhil.niktv.torrent

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.ui.*

/** Source-specific actions sit inside the same artwork/hero/panel as IPTV and TMDB. */
@Composable
internal fun TorrentSeriesDetailLayout(card: DiscoveryCard, saved: Boolean, toggleSaved: () -> Unit,
    playLabel: String, canPlay: Boolean, play: () -> Unit, close: () -> Unit,
    progressLabel: String?, progressFraction: Float?, back: FocusRequester, playFocus: FocusRequester,
    focusEpisodes: () -> Unit, ready: () -> Unit, options: @Composable () -> Unit,
    toolbar: @Composable () -> Unit, posterRow: Boolean, loading: Boolean, refreshing: Boolean,
    openRelated: (DiscoveryCard) -> Unit,
    metadataSource: DiscoveryDataSource? = null, episodes: @Composable ColumnScope.() -> Unit) {
    val configuration = LocalConfiguration.current
    val television = LocalContext.current.isTvLikeDevice(configuration)
    val phone = configuration.usesSeriesPhoneLayout(television)
    val short = configuration.usesShortWideLayout(television)
    Box(Modifier.fillMaxSize().onGloballyPositioned { ready() }) {
        ProviderDetailHeader(card.media, CatalogType.SERIES, null,
            play = play, close = close, favorite = toggleSaved, isFavorite = saved,
            openTmdbMovie = { openRelated(it.tmdb.discovery()) },
            openTmdbSeries = { openRelated(it.tmdb.discovery()) },
            initialCard = card, metadataSource = metadataSource, openDiscoveryDetail = openRelated,
            compactSeries = phone, playLabel = playLabel, playEnabled = canPlay,
            progressLabel = progressLabel, progressFraction = progressFraction,
            playRequester = playFocus, backRequester = back,
            down = focusEpisodes, episodeDown = focusEpisodes,
            topDown = { runCatching { playFocus.requestFocus() } },
            heroUp = { runCatching { back.requestFocus() } },
            layout = { hero, _, _, _, _ ->
                SeriesDetailScaffold(header = {
                    CompositionLocalProvider(LocalProviderSynopsisActions provides options,
                        LocalProviderEpisodeControls provides if (phone) null else toolbar) { hero() }
                    if (phone) Box(Modifier.seriesEpisodeToolbarInsets(true)) { toolbar() }
                }, episodes = {
                    if (phone) Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize(), content = episodes)
                        SeriesEpisodeRefreshProgress(refreshing)
                    } else SeriesEpisodePanel(Modifier.fillMaxSize().padding(
                        start = if (short) 16.dp else 24.dp, end = if (short) 16.dp else 24.dp,
                        bottom = if (short) 8.dp else 16.dp), compact = short, loading = loading,
                        loadingColumns = if (posterRow) 6 else 2, posterRow = posterRow,
                        toolbar = null, refreshing = refreshing) {
                        Column(Modifier.fillMaxSize(), content = episodes)
                    }
                })
            })
    }
}
