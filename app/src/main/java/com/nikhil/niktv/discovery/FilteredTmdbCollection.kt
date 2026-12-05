package com.nikhil.niktv.discovery

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.model.TmdbBrowseOptions

/** A full collection owns its query; filtered pages never replace Home's provider preview. */
@Composable
internal fun FilteredTmdbCollection(provider: WatchProvider, label: String, spec: TmdbCollectionSpec,
    close: () -> Unit, metadataActive: Boolean, open: (DiscoveryCard, FocusRequester) -> Unit,
    focusRegistry: MutableMap<String, FocusRequester>? = null, controls: (@Composable () -> Unit)? = null,
    pageSource: (suspend (TmdbBrowseOptions, Int, Boolean, (WatchProviderPage) -> Unit) -> WatchProviderPage)? = null) {
    val context = LocalContext.current
    val owner = com.nikhil.niktv.ui.LocalViewingOwner.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { DiscoveryRepository(context) }
    val pager = remember(spec, owner, pageSource) { TmdbCollectionPager(scope) { options, page, refresh, stale ->
        pageSource?.invoke(options, page, refresh, stale) ?: repository.collectionPage(spec, options, page, stale, refresh)
    } }
    val source by pager.state.collectAsState()
    val options by pager.options.collectAsState()
    val row = remember(source, options) { if (spec.localOnly) source.copy(cards = source.cards.browse(options)) else source }
    WatchProviderCollection(provider, label, spec.series, row, load = { pager.load(it) },
        refresh = { pager.load(refresh = true) }, close = close, metadataActive = metadataActive,
        open = open, focusRegistry = focusRegistry, cancel = pager::stop, controls = controls,
        queryKey = options, scopeLimited = spec.localOnly && source.more, sourceCount = source.cards.size, browseControls = { activated, compact ->
            CollectionBrowseControls(options, pager::configure, Modifier,
                localOnly = spec.localOnly, more = source.more, fixedLanguage = spec.fixedLanguage, activated = activated, compact = compact)
        })
}
