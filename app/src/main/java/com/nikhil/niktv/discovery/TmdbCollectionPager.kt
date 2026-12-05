package com.nikhil.niktv.discovery

import com.nikhil.niktv.model.TmdbBrowseOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** One page at a time. Old queries cannot publish after Apply, even if cancellation is ignored. */
internal class TmdbCollectionPager(private val scope: CoroutineScope,
    private val fetch: suspend (TmdbBrowseOptions, Int, Boolean, (WatchProviderPage) -> Unit) -> WatchProviderPage) {
    private val mutable = MutableStateFlow(WatchProviderRow())
    val state = mutable.asStateFlow()
    private val mutableOptions = MutableStateFlow(TmdbBrowseOptions())
    val options = mutableOptions.asStateFlow()
    @Volatile private var epoch = 0L
    private var request: Job? = null
    private var retry: Pair<Int, List<DiscoveryCard>>? = null
    fun configure(value: TmdbBrowseOptions) {
        if (value == options.value) return
        stop(); retry = null; mutableOptions.value = value; mutable.value = WatchProviderRow(); load()
    }
    fun load(more: Boolean = false, refresh: Boolean = false) {
        if (request?.isActive == true) return
        val before = state.value
        if (!refresh && before.error == null && ((!more && before.page > 0) || (more && !before.more))) return
        val token = ++epoch
        val captured = options.value
        val failed = retry.takeIf { !refresh && before.error != null }
        val page = failed?.first ?: if (more && !refresh) before.page + 1 else 1
        val previous = failed?.second ?: if (page > 1) before.cards else emptyList()
        mutable.value = before.copy(loading = true, error = null)
        fun publish(result: WatchProviderPage, loading: Boolean) {
            if (token != epoch || captured != options.value) return
            mutable.value = WatchProviderRow((previous + result.cards).distinctBy { it.key }, result.page,
                result.page < result.totalPages && result.page < 500, loading)
        }
        request = scope.launch {
            try {
                publish(fetch(captured, page, refresh) { publish(it, true) }, false)
                if (token == epoch) retry = null
            }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { if (token == epoch) {
                retry = page to previous
                mutable.value = state.value.copy(loading = false, error = "Could not load titles. Retry when connected.")
            } }
        }
    }
    fun stop() { epoch++; request?.cancel(); request = null; mutable.value = state.value.copy(loading = false) }
}
