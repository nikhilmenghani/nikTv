package com.nikhil.niktv.discovery

import com.nikhil.niktv.ui.mobileLandscapeFontRatio
import com.nikhil.niktv.ui.isTvLikeDevice
import android.content.Context
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.*
import android.widget.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.*
import androidx.recyclerview.widget.ListAdapter
import coil3.asDrawable
import coil3.imageLoader
import coil3.request.*
import com.nikhil.niktv.data.thumbnailArtworkUrl
import com.nikhil.niktv.ui.isTvLikeDevice
import kotlinx.coroutines.*

private const val HERO_ROW = "__discovery_hero__"
private const val ROW_ALL = "__row_all__"
private const val ROW_REMOVE = "__row_remove__"
internal typealias RecycledHeroContent = @Composable (focused: (String) -> Unit, down: () -> Unit, up: () -> Unit) -> Unit

internal data class NativeRowViewport(var item: String, var offset: Int)
internal class RecycledPosition(var row: String = "", var item: String = "") {
    val columns = mutableMapOf<String, String>()
    var anchorRow = ""
    var anchorOffset = 0
    val horizontal = mutableMapOf<String, NativeRowViewport>()
    fun snapshot(): List<String> {
        fun <T> bounded(values: Map<String, T>): List<Map.Entry<String, T>> {
            val important = values.entries.filter { it.key == row || it.key == anchorRow }
            return values.entries.filterNot { it.key == row || it.key == anchorRow }.takeLast(256 - important.size) + important
        }
        val rememberedColumns = bounded(columns); val rememberedHorizontal = bounded(horizontal)
        return listOf("viewport-v2", row, item, anchorRow, anchorOffset.toString(), rememberedColumns.size.toString()) +
            rememberedColumns.flatMap { listOf(it.key, it.value) } + listOf(rememberedHorizontal.size.toString()) +
            rememberedHorizontal.flatMap { listOf(it.key, it.value.item, it.value.offset.toString()) }
    }
    companion object {
        fun restore(values: List<String>): RecycledPosition = runCatching {
            if (values.firstOrNull() != "viewport-v2") return@runCatching RecycledPosition(values[0], values[1]).also { p ->
                values.drop(2).chunked(2).forEach { p.columns[it[0]] = it[1] }
            }
            val v = values.iterator(); v.next()
            RecycledPosition(v.next(), v.next()).also { p ->
                p.anchorRow = v.next(); p.anchorOffset = v.next().toInt()
                repeat(v.next().toInt().coerceIn(0, 256)) { p.columns[v.next()] = v.next() }
                repeat(v.next().toInt().coerceIn(0, 256)) { p.horizontal[v.next()] = NativeRowViewport(v.next(), v.next().toInt()) }
            }
        }.getOrElse { RecycledPosition() }
        val Saver = listSaver<RecycledPosition, String>(
            save = { it.snapshot() }, restore = ::restore)
    }
}

/** Full feed, but only viewport holders and a small shared card pool are materialized. */
@Composable
internal fun RecycledDiscoveryRows(rows: List<NativeDiscoveryRow>, modifier: Modifier,
    focusEntry: FocusRequester, up: () -> Unit, visible: (String) -> Unit = {}, animateFocus: Boolean = true,
    containedCaptions: Boolean = false, cardShadows: Boolean = false, homeTileProportions: Boolean = false,
    hero: RecycledHeroContent? = null, heroFocusEntry: (String) -> Boolean = { false }, restoreSelection: Boolean = true, heroActivity: ((HeroActivity) -> Unit)? = null, heroHeightPx: Int? = null, cacheTileDrawing: Boolean = false, focusRestorer: NativeDiscoveryFocusRestorer? = null,
    popupAnchor: (androidx.compose.ui.unit.IntRect) -> Unit = {}, showSkeletons: Boolean = false,
    navigationTrace: ((String) -> Unit)? = null, restoreTouchSelection: Boolean = false, reconcileSkeletons: Boolean = false,
    transparentBackground: Boolean = false, restoreViewportOnEntry: Boolean = restoreSelection,
    allowFocus: Boolean = true, focused: (String, String) -> Unit = { _, _ -> },
    retainFocusWhileLoading: Boolean = false,
    visibleWindow: ((List<String>) -> Unit)? = null) {
    val position = rememberSaveable(saver = RecycledPosition.Saver) { RecycledPosition() }
    val host = LocalView.current
    val parentComposition = rememberCompositionContext()
    val navigationInsetPx = with(LocalDensity.current) { LocalHeroNavigationInset.current.roundToPx() }
    val headerScroll = LocalDiscoveryHeaderScroll.current
    val displayedRows = remember(rows, hero != null) {
        if (hero != null) listOf(NativeDiscoveryRow(HERO_ROW, "", emptyList(), isHero = true)) + rows else rows
    }
    val configuration = LocalConfiguration.current
    key(containedCaptions, cardShadows, homeTileProportions, heroHeightPx, cacheTileDrawing, showSkeletons, restoreTouchSelection, reconcileSkeletons,
        configuration.screenWidthDp, configuration.screenHeightDp, configuration.fontScale,
        configuration.smallestScreenWidthDp, configuration.uiMode) {
    AndroidView(factory = { RailRecycler(it, position, containedCaptions, cardShadows, homeTileProportions, heroHeightPx, parentComposition, cacheTileDrawing, showSkeletons, restoreTouchSelection, reconcileSkeletons).apply {
        allowEntryFocus(allowFocus)
    } }, modifier = modifier.focusRequester(focusEntry),
        onRelease = { focusRestorer?.detach(it); it.release() }, update = { view ->
            view.allowEntryFocus(allowFocus)
            focusRestorer?.attach(view, preserveViewport = { view.requestSavedFocus(preserveViewport = true) }) {
                // A mounted saved tile needs focus, not another row alignment. Entering
                // the Compose host first can reveal it before viewport restoration runs.
                if (view.requestSavedFocus(preserveViewport = true)) true
                else { runCatching { focusEntry.requestFocus() }; view.requestSavedFocus() }
            }
            view.navigationInsetPx = navigationInsetPx
            view.onHeaderScroll = headerScroll
            view.setBackgroundColor(if (transparentBackground) Color.TRANSPARENT else Color.rgb(9, 11, 16))
            view.animateFocus = animateFocus
            view.restoreSelection = restoreSelection
            view.restoreViewportOnEntry = restoreViewportOnEntry
            view.heroContent = hero; view.heroFocusEntry = heroFocusEntry
            view.onHeroActivity = heroActivity
            view.onPopupAnchor = popupAnchor
            view.onNavigationTrace = navigationTrace
            view.onSelected = focused
            view.retainFocusWhileLoading = retainFocusWhileLoading
            view.focusHost = host
            view.onVisibleWindow = visibleWindow
            view.onUp = { view.leave(up) }; view.onVisible = visible; view.update(displayedRows)
            view.publishHeaderScroll()
        })
    }
}

private fun NativeDiscoveryItem.samePresentation(other: NativeDiscoveryItem) =
    id == other.id && title == other.title && subtitle == other.subtitle &&
        artwork == other.artwork && progress == other.progress && source == other.source && fitArtwork == other.fitArtwork &&
        artworkPending == other.artworkPending
private val rowDiff = object : DiffUtil.ItemCallback<NativeDiscoveryRow>() {
    override fun areItemsTheSame(a: NativeDiscoveryRow, b: NativeDiscoveryRow) = a.id == b.id
    override fun areContentsTheSame(a: NativeDiscoveryRow, b: NativeDiscoveryRow) =
        a.isHero == b.isHero && a.title == b.title && a.loading == b.loading && a.actionLabel == b.actionLabel && (a.action != null) == (b.action != null) &&
            (a.viewAll != null) == (b.viewAll != null) && a.items.size == b.items.size &&
            a.items.indices.all { a.items[it].samePresentation(b.items[it]) }
}
private val cardDiff = object : DiffUtil.ItemCallback<NativeDiscoveryItem>() {
    override fun areItemsTheSame(a: NativeDiscoveryItem, b: NativeDiscoveryItem) = a.id == b.id
    override fun areContentsTheSame(a: NativeDiscoveryItem, b: NativeDiscoveryItem) = a.samePresentation(b)
}

private class RailRecycler(context: Context, private val position: RecycledPosition,
    private val containedCaptions: Boolean, private val cardShadows: Boolean, private val homeTileProportions: Boolean, private val heroHeightPx: Int?,
    private val parentComposition: CompositionContext, private val cacheTileDrawing: Boolean, private val showSkeletons: Boolean,
    private val restoreTouchSelection: Boolean, private val reconcileSkeletons: Boolean) : RecyclerView(context), ComponentCallbacks2 {
    private val landscapeTextRatio = context.resources.configuration.run {
        mobileLandscapeFontRatio(context.isTvLikeDevice(this))
    }
    private val tileCache = NativeTileCachePolicy(cacheTileDrawing)
    var navigationInsetPx = 0
    var onHeaderScroll: ((Float) -> Unit)? = null
    fun publishHeaderScroll() {
        val publish = onHeaderScroll ?: return
        val first = vertical.findFirstVisibleItemPosition()
        val hero = (findViewHolderForAdapterPosition(0) as? RowHolder)?.itemView
        val offset = when {
            rowAdapter.currentList.firstOrNull()?.isHero != true -> 0
            first == 0 && hero != null -> (-hero.top).coerceAtLeast(0)
            first > 0 || savedAnchorRow.isNotBlank() && savedAnchorRow != HERO_ROW -> navigationInsetPx
            else -> 0
        }
        publish(offset.coerceIn(0, navigationInsetPx.coerceAtLeast(0)).toFloat())
    }
    var focusHost: View? = null
    var onNavigationTrace: ((String) -> Unit)? = null
    private fun trace(event: String) {
        onNavigationTrace?.let { report ->
            val focused = rootView.findFocus()
            val first = vertical.findFirstVisibleItemPosition()
            report("$event epoch=$epoch pending=$pending selected=${position.row}:${position.item} anchor=${position.anchorRow}:${position.anchorOffset} first=$first:${vertical.findViewByPosition(first)?.top} bounds=$top/$height policy=$restoreSelection restoring=$restoringViewport/$restoringSelectionViewport nativeFocus=${hasFocus()} window=${hasWindowFocus()} touch=$isInTouchMode focus=${focused?.javaClass?.simpleName}:${focused?.tag}")
        }
    }
    private var callbacksRegistered = false
    private var pressure = false
    private var warmPoolJob: Job? = null
    var onHeroActivity: ((HeroActivity) -> Unit)? = null
    private var touchingHeroFeed = false
    private val scrollingChildren = mutableSetOf<RecyclerView>()
    private var ownsRemoteFocus = false
    private var entryFocusAllowed = true
    private var touchEntryKeyThrough = Long.MIN_VALUE
    private val touchModeObserver = ViewTreeObserver.OnTouchModeChangeListener { touching ->
        if (onNavigationTrace != null) trace("touch-mode:$touching")
        if (!touching && restoreSelection && restoringSelectionViewport && hasWindowFocus() &&
            rootView.findFocus() == null) {
            val saved = models[position.row]
            if (saved?.isHero == false && saved.items.any { it.id == position.item }) {
                // A remounted feed has no child for ViewRoot to enter yet. Only
                // recover a saved viewport with no other control owning focus.
                touchEntryKeyThrough = android.os.SystemClock.uptimeMillis()
                ownsRemoteFocus = true
                requestSavedFocus()
            }
        }
    }
    private val focusObserver = ViewTreeObserver.OnGlobalFocusChangeListener { old, new ->
        reportHeroActivity()
        // A settled selected holder can be recycled after pending was cleared.
        // Recover only this island's lost focus, never an explicit exit or touch.
        if (ownsRemoteFocus && (pending?.first ?: position.row) != HERO_ROW && old != null && isDescendant(old) &&
            (new == null || new === focusHost)) {
            val ticket = epoch
            if (isAttachedToWindow && hasWindowFocus() && !isInTouchMode) {
                // Keep key dispatch in this island during the layout handoff;
                // otherwise the next arrow can be consumed by Compose's host.
                val policy = descendantFocusability
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                requestFocus()
                descendantFocusability = policy
            }
            postOnAnimation {
                val focused = rootView.findFocus()
                if (ticket == epoch && ownsRemoteFocus && pending == null &&
                    isAttachedToWindow && hasWindowFocus() && !isInTouchMode &&
                    (focused == null || focused === focusHost || focused === this)) {
                    reveal(position.row, position.item)
                }
            }
        }
    }
    private fun isDescendant(view: View): Boolean {
        var parent = view.parent
        while (parent != null) {
            if (parent === this) return true
            parent = parent.parent
        }
        return view === this
    }
    private fun reportHeroActivity() {
        val report = onHeroActivity ?: return
        val header = findViewHolderForAdapterPosition(0)?.takeIf { models[rowAdapter.currentList.firstOrNull()?.id]?.isHero == true }?.itemView
        val visible = Rect()
        val shown = header != null && header.getGlobalVisibleRect(visible) && visible.height() >= header.height * .8f
        report(HeroActivity(shown, hasWindowFocus(), hasFocus(), scrollState != SCROLL_STATE_IDLE || scrollingChildren.isNotEmpty(), touchingHeroFeed, false))
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!callbacksRegistered) { context.applicationContext.registerComponentCallbacks(this); callbacksRegistered = true }
        tileCache.windowFocus(hasWindowFocus())
        viewTreeObserver.addOnGlobalFocusChangeListener(focusObserver)
        if (restoreTouchSelection) viewTreeObserver.addOnTouchModeChangeListener(touchModeObserver)
    }
    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalFocusChangeListener(focusObserver)
        if (restoreTouchSelection) viewTreeObserver.removeOnTouchModeChangeListener(touchModeObserver)
        if (callbacksRegistered) { context.applicationContext.unregisterComponentCallbacks(this); callbacksRegistered = false }
        tileCache.windowFocus(false); refreshTileLayers()
        removeCallbacks(reportWindow)
        windowScheduled = false
        touchingHeroFeed = false; scrollingChildren.clear()
        onHeroActivity?.invoke(HeroActivity(false, false, false, false, false, false))
        super.onDetachedFromWindow()
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (onNavigationTrace != null) trace("window-focus:$hasWindowFocus")
        tileCache.windowFocus(hasWindowFocus); refreshTileLayers()
        if (!hasWindowFocus) for (index in 0 until childCount) (getChildViewHolder(getChildAt(index)) as? RowHolder)?.cancelRemoteInput()
        if (hasWindowFocus && hasFocus()) pending?.let { reveal(it.first, it.second) }
        reportHeroActivity()
    }
    private fun refreshTileLayers() {
        for (index in 0 until childCount) (getChildViewHolder(getChildAt(index)) as? RowHolder)?.refreshTileLayers()
    }
    override fun onConfigurationChanged(newConfig: Configuration) { super.onConfigurationChanged(newConfig) }
    override fun onLowMemory() = trimTileCaches()
    override fun onTrimMemory(level: Int) {
        if (level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) { tileCache.windowFocus(false); refreshTileLayers() }
        else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) trimTileCaches()
    }
    private fun trimTileCaches() {
        pressure = true; warmed = true; tileCache.memoryPressure(); warmPoolJob?.cancel()
        pool.clear(); recycledViewPool.clear(); setItemViewCacheSize(0)
        for (index in 0 until childCount) (getChildViewHolder(getChildAt(index)) as? RowHolder)?.trimTileCaches()
        refreshTileLayers()
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        trace("layout")
        if (restoringViewport && width > 0 && height > 0) {
            restoringViewport = false
            val target = pending; val ticket = epoch
            postOnAnimation { if (target != null && ticket == epoch && pending == target && hasFocus()) reveal(target.first, target.second) }
        }
        reportHeroActivity()
        publishHeaderScroll()
        scheduleWindow()
    }
    override fun onScrolled(dx: Int, dy: Int) {
        super.onScrolled(dx, dy)
        if (viewportInitialized && !restoringViewport) {
            val index = vertical.findFirstVisibleItemPosition()
            rowAdapter.currentList.getOrNull(index)?.let { row ->
                vertical.findViewByPosition(index)?.let { view -> position.anchorRow = row.id; position.anchorOffset = view.top - paddingTop }
            }
        }
        reportHeroActivity()
        publishHeaderScroll()
        if (dy != 0 && scrollState == SCROLL_STATE_IDLE) scheduleWindow()
    }
    override fun onScrollStateChanged(state: Int) {
        super.onScrollStateChanged(state)
        reportHeroActivity()
        scheduleWindow()
    }
    // A provider preview is one bounded request window. Reporting each new
    // holder separately lets the last attachment cancel the other visible rows.
    var onVisibleWindow: ((List<String>) -> Unit)? = null
    private var windowScheduled = false
    private val reportWindow = Runnable {
        windowScheduled = false
        val report = onVisibleWindow ?: return@Runnable
        val first = vertical.findFirstVisibleItemPosition()
        if (first == NO_POSITION || scrollState != SCROLL_STATE_IDLE) return@Runnable
        val visible = (first..vertical.findLastVisibleItemPosition()).mapNotNull { index ->
            rowAdapter.currentList.getOrNull(index)?.takeUnless { it.isHero }?.id
        }
        if (visible.isNotEmpty()) report(visible)
    }
    private fun scheduleWindow() {
        if (onVisibleWindow == null) return
        if (scrollState != SCROLL_STATE_IDLE) {
            removeCallbacks(reportWindow)
            windowScheduled = false
        } else if (!windowScheduled && isAttachedToWindow) {
            // Rebinding cards must not keep postponing the visible window.
            windowScheduled = postDelayed(reportWindow, 400)
        }
    }
    override fun requestChildRectangleOnScreen(child: View, rect: Rect, immediate: Boolean): Boolean {
        // Android/Compose may temporarily focus a newly attached hero while the
        // saved card is still binding. Its implicit reveal must not overwrite
        // the restored row offset. Explicit directional/touch input releases
        // this guard immediately; successful restoration releases it next frame.
        if (restoringSelectionViewport) return false
        if (rowAdapter.currentList.firstOrNull()?.isHero == true &&
            findViewHolderForAdapterPosition(0)?.itemView === child) {
            // A late hero bring-into-view request is not a new user selection.
            // External-route remounts can deliver it after the one-frame restore
            // guard has ended. Only the committed/pending hero may reveal it.
            if ((pending?.first ?: position.row) != HERO_ROW) return false
            if (!child.hasFocus()) return false
            stopScroll()
            queueRowScroll(0)
            return true
        }
        val visibleRect = if (navigationInsetPx > 0) Rect(rect).apply { top -= navigationInsetPx } else rect
        return super.requestChildRectangleOnScreen(child, visibleRect, immediate)
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchingHeroFeed = true; restoringSelectionViewport = false
                abandonPendingFocus()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touchingHeroFeed = false
        }
        val result = super.dispatchTouchEvent(event)
        reportHeroActivity()
        return result
    }
    var heroContent by mutableStateOf<RecycledHeroContent?>(null)
    var heroFocusEntry: (String) -> Boolean = { false }
    var restoreSelection = true
    var restoreViewportOnEntry = true
    var animateFocus = true
        set(value) {
            if (field && !value) findFocus()?.let { it.animate().cancel(); it.scaleX = 1f; it.scaleY = 1f }
            field = value
        }
    var onUp: () -> Unit = {}
    var onVisible: (String) -> Unit = {}
    var onSelected: (String, String) -> Unit = { _, _ -> }
    var retainFocusWhileLoading = false
    var onPopupAnchor: (androidx.compose.ui.unit.IntRect) -> Unit = {}
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val images = DiscoveryTileArtworkLoader()
    private var warmed = false
    private var lastInputAt = 0L
    private val pool = RecycledViewPool().apply { setMaxRecycledViews(0, 16) }
    private var models = emptyMap<String, NativeDiscoveryRow>()
    private var railItems = emptyMap<String, List<NativeDiscoveryItem>>()
    private var submitted: List<NativeDiscoveryRow>? = null
    private var pending: Pair<String, String>? = null
    private var loadingFocusRow: String? = null
    private var loadingEntryRow: String? = null
    private var parkingLoadingFocus = false
    private val savedAnchorRow = position.anchorRow
    private val savedAnchorOffset = position.anchorOffset
    private var viewportInitialized = false
    private var restoringViewport = false
    private var restoringSelectionViewport = false
    private var epoch = 0L
    private val stableIds = mutableMapOf<String, Long>()
    private fun stableId(key: String) = stableIds.getOrPut(key) { stableIds.size.toLong() }
    private var queuedRowScroll = false
    private fun queueRowScroll(index: Int) {
        queuedRowScroll = true
        vertical.scrollToPositionWithOffset(index, if (index == 0) 0 else navigationInsetPx + dp(8))
    }
    private val vertical = object : LinearLayoutManager(context) {
        override fun onLayoutCompleted(state: RecyclerView.State?) {
            super.onLayoutCompleted(state)
            queuedRowScroll = false
        }
        override fun onRequestChildFocus(parent: RecyclerView, state: RecyclerView.State, child: View, focused: View?): Boolean {
            // RecyclerView's internal focus reveal calls the LayoutManager
            // directly, bypassing requestChildRectangleOnScreen below. During
            // restoration/explicit navigation the row coordinator owns reveal;
            // a competing smooth scroll would overwrite its saved viewport.
            return restoringViewport || restoringSelectionViewport || pending != null ||
                super.onRequestChildFocus(parent, state, child, focused)
        }
    }
    private val motion = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    private val rowAdapter = object : ListAdapter<NativeDiscoveryRow, RowHolder>(rowDiff) {
        init { setHasStableIds(true) }
        override fun getItemId(position: Int) = stableId("row:${getItem(position).id}")
        override fun getItemViewType(position: Int) = if (getItem(position).isHero) 1 else 0
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = RowHolder(type == 1)
        override fun onBindViewHolder(holder: RowHolder, index: Int) { holder.bind(getItem(index)) }
        override fun onViewRecycled(holder: RowHolder) { holder.cancelVisibility(); holder.cards.submitList(emptyList()) }
        override fun onViewDetachedFromWindow(holder: RowHolder) { holder.cancelVisibility(); holder.stopMotion(); reportHeroActivity() }
        override fun onFailedToRecycleView(holder: RowHolder): Boolean { holder.stopMotion(); return true }
        override fun onViewAttachedToWindow(holder: RowHolder) {
            holder.refreshTileLayers()
            holder.scheduleVisibility()
        }
        override fun onCurrentListChanged(previous: MutableList<NativeDiscoveryRow>, current: MutableList<NativeDiscoveryRow>) {
            if (!viewportInitialized && current.isNotEmpty()) {
                val anchor = current.indexOfFirst { it.id == savedAnchorRow }
                if (!restoreViewportOnEntry || anchor >= 0 || current.any { !it.isHero } || savedAnchorRow.isBlank()) {
                    viewportInitialized = true
                    if (restoreViewportOnEntry && anchor >= 0) {
                        restoringViewport = true
                        restoringSelectionViewport = restoreSelection
                        vertical.scrollToPositionWithOffset(anchor, savedAnchorOffset)
                    }
                }
            }
            // The outer recycler can keep Android focus after a swipe. Only
            // directional navigation may reveal a saved row on a list update.
            if (!isInTouchMode && hasFocus() && findFocus()?.tag !is String &&
                (position.row != HERO_ROW || findFocus() === this@RailRecycler)) {
                val row = current.firstOrNull { it.id == position.row && (it.isHero || it.items.isNotEmpty()) } ?: current.firstOrNull { it.isHero || it.items.isNotEmpty() }
                val target = pending ?: row?.let { it.id to selectionFor(it) }
                target?.let { reveal(it.first, it.second) }
            }
        }
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    private fun px(n: Float) = (n * resources.displayMetrics.density + .5f).toInt()
    private val polishedCaptions = containedCaptions && !homeTileProportions
    private val posterGeometry = resources.configuration.let {
        nativePosterGeometry(it.screenWidthDp.toFloat(), it.screenHeightDp.toFloat(), it.fontScale,
            phone = usesDiscoveryPhoneLayout(it, context.isTvLikeDevice(it)))
    }
    init {
        layoutManager = vertical; adapter = rowAdapter; itemAnimator = null
        recycledViewPool.setMaxRecycledViews(0, 4)
        recycledViewPool.setMaxRecycledViews(1, 1)
        // Retain a small neighborhood of prepared rows; avoid rebinding the same
        // posters during short direction reversals without materializing the feed.
        setItemViewCacheSize(4); clipToPadding = false
        // The hero extends across the row gutters; the recycler's outline still
        // contains drawing at the screen edge.
        clipChildren = false
        // Keep scroll clearance inside the viewport so cards paint behind the glass dock.
        setPadding(dp(18), dp(10), dp(18), dp(if (usesDiscoveryPhoneLayout(resources.configuration, context.isTvLikeDevice(resources.configuration))) 120 else 24))
        setBackgroundColor(Color.rgb(9, 11, 16)); outlineProvider = ViewOutlineProvider.BOUNDS; clipToOutline = true
        isFocusable = true; isFocusableInTouchMode = true
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }
    fun allowEntryFocus(allowed: Boolean) {
        if (entryFocusAllowed == allowed) return
        entryFocusAllowed = allowed
        descendantFocusability = if (allowed && !parkingLoadingFocus) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
        isFocusableInTouchMode = allowed
        isFocusable = allowed
    }
    fun update(rows: List<NativeDiscoveryRow>) {
        if (submitted === rows) return
        rows.firstOrNull { it.id == loadingFocusRow && it.items.isNotEmpty() }?.takeIf { !isInTouchMode && hasFocus() }?.let { loaded ->
            pending = loaded.id to (position.columns[loaded.id] ?: loaded.items.first().id)
            loadingFocusRow = null
            loadingEntryRow = loaded.id
            (findViewHolderForAdapterPosition(rowAdapter.currentList.indexOfFirst { it.id == loaded.id }) as? RowHolder)?.enableControlsFocus(false)
            // Park before DiffUtil/layout disables or recycles the loading heading.
            parkingLoadingFocus = true
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS; requestFocus()
        }
        val previous = rowAdapter.currentList.map { it.id }
        val replacement = nativeRowReplacement(previous, rows.map { it.id }, position.row)
        if (!isInTouchMode && hasFocus() && position.row in previous && position.row != replacement && replacement != null) {
            // Park inside this island while DiffUtil removes its focused holder.
            val policy = descendantFocusability
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS; requestFocus(); descendantFocusability = policy
            pending = replacement to (position.columns[replacement] ?: rows.first { it.id == replacement }.items.firstOrNull()?.id.orEmpty())
            position.row = replacement; position.item = pending!!.second
        }
        submitted = rows
        models = rows.associateBy { it.id }
        railItems = rows.associate { row -> row.id to buildList {
            addAll(row.items)
            // Loading categories have no selectable tail until media is ready.
            if (row.items.isNotEmpty()) {
                row.viewAll?.let { add(NativeDiscoveryItem(ROW_ALL, "View all", onClick = it)) }
                row.action?.let { add(NativeDiscoveryItem(ROW_REMOVE, "×", onClick = it)) }
            }
        } }
        rowAdapter.submitList(rows.toList())
    }
    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        val arrow = direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT ||
            direction == View.FOCUS_UP || direction == View.FOCUS_DOWN
        val saved = models[position.row]
        if (restoreTouchSelection && arrow && restoreSelection && !hasFocus() && !isInTouchMode &&
            isFocusable && visibility == View.VISIBLE && saved?.isHero == false &&
            saved.items.any { it.id == position.item }) {
            // On hardware re-entry Android's spatial search can choose a clipped
            // edge poster. Offer the island anchor, whose existing entry path
            // restores the committed item. This never requests focus away from
            // navigation, the hero or another window; Tab order is unchanged.
            views.add(this)
            return
        }
        super.addFocusables(views, direction, focusableMode)
    }
    override fun onRequestFocusInDescendants(direction: Int, previouslyFocusedRect: Rect?): Boolean {
        trace("entry")
        ownsRemoteFocus = true
        val resumeViewport = restoreViewportOnEntry && savedAnchorRow.isNotBlank()
        // At the top, Down from the menu enters the visible hero. A remembered
        // poster is only the entry target when restoring a scrolled viewport.
        val atHero = savedAnchorRow == HERO_ROW && savedAnchorOffset >= -navigationInsetPx
        val enterHero = heroContent != null && !restoreSelection && (!resumeViewport || atHero)
        val row = if (enterHero) models[HERO_ROW] else
            models[position.row]?.takeIf { it.isHero || it.items.isNotEmpty() }
                ?: models[savedAnchorRow]?.takeIf { resumeViewport && (it.isHero || it.items.isNotEmpty()) }
                ?: rowAdapter.currentList.firstOrNull { it.isHero || it.items.isNotEmpty() }
        val target = if (enterHero) HERO_ROW to "play" else
            pending ?: row?.let { it.id to selectionFor(it) }
        target?.let {
            if (restoringViewport) { pending = it; epoch++; return false }
            // Compose hero focus cannot be committed from Android's descendant
            // search: the bridge would subsequently focus this outer anchor and
            // erase it. Complete that handoff on the next frame instead.
            if (it.first == HERO_ROW) {
                pending = it
                val ticket = ++epoch
                postOnAnimation {
                    if (ticket == epoch && pending == it && isAttachedToWindow && hasWindowFocus() && hasFocus()) reveal(it.first, it.second)
                }
                return false
            }
            val index = rowAdapter.currentList.indexOfFirst { row -> row.id == it.first }
            val holder = findViewHolderForAdapterPosition(index) as? RowHolder
            // Returning false after a successful child request would focus the
            // outer anchor again and erase the just-restored card's focus.
            if (holder?.focus(it.second, false) == true) { pending = null; finishViewportRestore(); return true }
            reveal(it.first, it.second)
        }
        return false // Outer native anchor owns entry until the recycled holder is laid out.
    }
    private fun reveal(row: String, item: String) {
        if (onNavigationTrace != null) trace("reveal:$row:$item")
        if (parkingLoadingFocus && row != loadingEntryRow) {
            parkingLoadingFocus = false; descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        val index = rowAdapter.currentList.indexOfFirst { it.id == row }
        if (index < 0) return
        if (restoringViewport) { pending = row to item; epoch++; return }
        // A previous row's smooth reveal must not keep moving after a reversal.
        stopScroll()
        pending = row to item; val ticket = ++epoch
        val attached = findViewHolderForAdapterPosition(index) as? RowHolder
        if (row == HERO_ROW) queueRowScroll(0)
        else if (queuedRowScroll && attached != null) {
            // stopScroll stops motion but cannot revoke a pending layout anchor.
            // A reversal before layout must replace it or the old jump recycles
            // the newly focused row. Preserve the current viewport for its reveal.
            vertical.scrollToPositionWithOffset(index, attached.itemView.top - paddingTop)
        }
        if (attached?.focus(item, false) == true) { pending = null; finishViewportRestore(); return }
        // Recycling a focused offscreen holder must not transfer focus outside this island.
        val policy = descendantFocusability
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        requestFocus()
        descendantFocusability = policy
        val current = findViewHolderForAdapterPosition(index) as? RowHolder
        if (current == null) queueRowScroll(index)
        fun retry(attempt: Int) { postOnAnimation {
            if (ticket != epoch || pending?.first != row || !isAttachedToWindow || !hasWindowFocus()) {
                if (onNavigationTrace != null) trace("retry-abort:$row:$item:$ticket:$attempt")
                return@postOnAnimation
            }
            if (!hasFocus()) {
                // Rebinding/recycling can park native focus on Compose's host.
                // Keep the latest requested row alive through that handoff,
                // without competing with touch, another native control, a popup
                // or a newer request. Explicit exits invalidate epoch/pending.
                val focused = rootView.findFocus()
                if (isInTouchMode || (focused != null && focused !== focusHost)) return@postOnAnimation
                val policy = descendantFocusability
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                val acquired = requestFocus()
                descendantFocusability = policy
                if (!acquired || !hasFocus()) {
                    if (attempt < 30) retry(attempt + 1)
                    return@postOnAnimation
                }
            }
            // Async feed updates can insert/remove rows while the target is laying out.
            // Resolve the stable identity again rather than focusing an old numeric slot.
            val currentIndex = rowAdapter.currentList.indexOfFirst { it.id == row }
            if (currentIndex < 0) { pending = null; return@postOnAnimation }
            val holder = findViewHolderForAdapterPosition(currentIndex) as? RowHolder
            if (holder == null) queueRowScroll(currentIndex)
            if (holder == null || !holder.focus(item)) {
                if (attempt < 30) retry(attempt + 1)
                else if (onNavigationTrace != null) trace("retry-exhausted:$row:$item")
            }
            else { pending = null; finishViewportRestore() }
        } }
        retry(0)
    }
    private fun finishViewportRestore() {
        if (restoringSelectionViewport) postOnAnimation { restoringSelectionViewport = false }
    }
    fun requestSavedFocus(preserveViewport: Boolean = false): Boolean {
        if (!isAttachedToWindow || !hasWindowFocus()) return false
        val row = models[position.row] ?: rowAdapter.currentList.firstOrNull { it.items.isNotEmpty() } ?: return false
        val item = position.item.takeIf { position.row == row.id } ?: row.items.firstOrNull()?.id ?: return false
        val index = rowAdapter.currentList.indexOfFirst { it.id == row.id }
        val holder = findViewHolderForAdapterPosition(index) as? RowHolder
        if (preserveViewport) {
            if (holder == null || holder.itemView.bottom <= paddingTop ||
                holder.itemView.top >= height - paddingBottom) return false
            // A popup did not navigate away: its mounted tile needs focus, not reveal.
            val wasRestoring = restoringSelectionViewport
            restoringSelectionViewport = true
            val focused = holder?.focus(item, scroll = false, fromTouch = true, preserveViewport = true) == true
            if (focused) finishViewportRestore() else restoringSelectionViewport = wasRestoring
            return focused
        }
        if (holder?.focus(item, fromTouch = true) == true) { finishViewportRestore(); return true }
        restoreSelection = true
        requestFocusFromTouch()
        reveal(row.id, item)
        return false
    }
    fun leave(action: () -> Unit) {
        ownsRemoteFocus = false
        touchEntryKeyThrough = Long.MIN_VALUE
        trace("leave")
        if (parkingLoadingFocus) { parkingLoadingFocus = false; descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS }
        epoch++; pending = null
        val policy = descendantFocusability
        val focusable = isFocusable
        // The destination FocusRequester transfers Android focus to its own
        // Compose owner. Clearing first leaves the nested hero visually focused
        // but without key ownership when a menu target has detached after a modal.
        // Keep the originating control until that transfer actually succeeds.
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS; isFocusable = false
        try {
            action()
        } finally {
            isFocusable = focusable; descendantFocusability = policy
            if (hasFocus()) ownsRemoteFocus = !isInTouchMode
        }
    }
    private fun abandonPendingFocus() {
        ownsRemoteFocus = false
        touchEntryKeyThrough = Long.MIN_VALUE
        epoch++; pending = null
        if (parkingLoadingFocus) { parkingLoadingFocus = false; descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS }
    }
    private fun selectionFor(row: NativeDiscoveryRow): String =
        position.item.takeIf { position.row == row.id && it.isNotBlank() }
            ?: position.columns[row.id] ?: if (row.isHero) "play" else row.items.firstOrNull()?.id.orEmpty()
    private fun adjacent(row: String, step: Int) {
        val list = rowAdapter.currentList
        val source = pending?.first ?: row
        var index = list.indexOfFirst { it.id == source } + step
        // A saved genre can be below shelves that are still loading on return.
        // Down waits for the next shelf, but Up must always offer a way out.
        if (step < 0 && retainFocusWhileLoading) {
            while (index >= 0 && list[index].loading && list[index].items.isEmpty()) index--
        }
        if (index < 0) onUp()
        else list.getOrNull(index)?.let {
            if (retainFocusWhileLoading && it.loading && it.items.isEmpty()) {
                onVisible(it.id)
                return
            }
            reveal(it.id, position.columns[it.id] ?: if (it.isHero) "play" else it.items.firstOrNull()?.id.orEmpty())
        }
    }
    private fun selected(row: String, item: String) {
        ownsRemoteFocus = !isInTouchMode
        if (onNavigationTrace != null) trace("selected:$row:$item")
        loadingEntryRow?.takeIf { it != row }?.let { old ->
            loadingEntryRow = null
            (findViewHolderForAdapterPosition(rowAdapter.currentList.indexOfFirst { it.id == old }) as? RowHolder)?.enableControlsFocus(true)
        }
        loadingFocusRow = row.takeIf { item.isBlank() && models[row]?.items.isNullOrEmpty() }
        position.row = row; position.item = item.ifBlank { position.columns[row].orEmpty() }
        if (item.isNotBlank() && item != ROW_ALL && item != ROW_REMOVE) position.columns[row] = item
        onSelected(row, item)
    }
    private fun horizontal(row: String, item: String, direction: Int) {
        val items = railItems[row].orEmpty()
        val next = items.indexOfFirst { it.id == item } + direction
        items.getOrNull(next)?.let { reveal(row, it.id) }
    }
    private fun focusRowAction(row: String): Boolean {
        val model = models[row] ?: return false
        val item = if (model.action != null) ROW_REMOVE else if (model.viewAll != null) ROW_ALL else return false
        if (model.items.isEmpty()) return false
        reveal(row, item)
        return true
    }
    override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
        if (event == null) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            lastInputAt = android.os.SystemClock.uptimeMillis()
            val arrow = event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            if (restoreTouchSelection && arrow && touchEntryKeyThrough != Long.MIN_VALUE) {
                val entryTime = touchEntryKeyThrough
                touchEntryKeyThrough = Long.MIN_VALUE
                // Consume the arrow whose touch-mode transition restored focus.
                // If ViewRoot already consumed it, the next newer arrow proceeds.
                if (event.eventTime <= entryTime) return true
            }
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> restoringSelectionViewport = false
            }
            if (event.keyCode == KeyEvent.KEYCODE_TAB) abandonPendingFocus()
        }
        // The committed cursor remains authoritative even while recycling has
        // parked focus on this outer anchor. Platform focus search would drop
        // or reinterpret an arrow before the requested holder is attached.
        val target = pending ?: (position.row to position.item).takeIf {
            ownsRemoteFocus && it.first != HERO_ROW && models.containsKey(it.first)
        }
        if (target != null && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { adjacent(target.first, 1); return true }
                KeyEvent.KEYCODE_DPAD_UP -> { adjacent(target.first, -1); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { horizontal(target.first, target.second, 1); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { horizontal(target.first, target.second, -1); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }
    private inner class RowHolder(private val hero: Boolean = false) : ViewHolder(LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL; layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        if (hero) { clipChildren = false; clipToPadding = false }
    }) {
        var rowId = ""
        private var visibilityJob: Job? = null
        fun cancelVisibility() { visibilityJob?.cancel(); visibilityJob = null }
        fun scheduleVisibility() {
            cancelVisibility()
            if (hero || onVisibleWindow != null) return
            val row = rowId
            // Neighbouring rows can attach in the same frame. Their independent
            // metadata loads must not cancel one another's visibility callback.
            visibilityJob = work.launch {
                delay(400)
                if (itemView.isAttachedToWindow && rowId == row) onVisible(row)
            }
        }
        private var restoreHorizontal = false
        private var horizontalLayoutPending = false
        private var awaitingSkeletonCards = false
        private val title = TextView(context).apply {
            textSize = 17f * landscapeTextRatio; setTextColor(Color.WHITE); typeface = discoveryCaptionTypeface
            setPadding(dp(3), dp(5), 0, dp(6)); ViewCompat.setAccessibilityHeading(this, true)
        }
        private val horizontal = object : RecyclerView(context) {
            override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                super.onLayout(changed, l, t, r, b)
                horizontalLayoutPending = false
                rememberHorizontalViewport()
                if (reconcileSkeletons) clearSkeletonIfCardsBound()
            }
        }.apply {
            layoutManager = object : LinearLayoutManager(context, HORIZONTAL, false) {
                override fun onRequestChildFocus(parent: RecyclerView, state: RecyclerView.State, child: View, focused: View?): Boolean =
                    restoringSelectionViewport || super.onRequestChildFocus(parent, state, child, focused)
            }.apply {
                // Nested RV defaults prepare only two cards. Prepare one visible rail
                // within GapWorker's frame deadline instead of inflating it on Down.
                initialPrefetchItemCount = 9
            }
            addOnScrollListener(object : OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) { rememberHorizontalViewport() }
                override fun onScrollStateChanged(recyclerView: RecyclerView, state: Int) {
                    if (state == SCROLL_STATE_IDLE) scrollingChildren.remove(recyclerView) else scrollingChildren.add(recyclerView)
                    reportHeroActivity()
                }
            })
            setRecycledViewPool(pool); itemAnimator = null; setItemViewCacheSize(1)
            setPadding(dp(4), dp(5), dp(4), dp(10)); clipToPadding = false; isFocusable = false
        }
        private val skeleton = if (showSkeletons) DiscoveryRowSkeleton(context,
            if (polishedCaptions) px(posterGeometry.width) else dp(104)).apply { visibility = View.GONE } else null
        val cards = object : ListAdapter<NativeDiscoveryItem, ViewHolder>(cardDiff) {
            init { setHasStableIds(true) }
            override fun getItemId(position: Int) = stableId("card:$rowId:${getItem(position).id}")
            override fun getItemViewType(position: Int): Int {
                val id = getItem(position).id
                return if (id == ROW_ALL || id == ROW_REMOVE) 1 else 0
            }
            override fun onCreateViewHolder(parent: ViewGroup, type: Int): ViewHolder = if (type == 1) ControlHolder() else CardHolder()
            override fun onBindViewHolder(holder: ViewHolder, index: Int) {
                when (holder) {
                    is CardHolder -> holder.bind(rowId, getItem(index))
                    is ControlHolder -> holder.bind(rowId, getItem(index))
                }
            }
            override fun onViewRecycled(holder: ViewHolder) { (holder as? CardHolder)?.cancel() }
            override fun onViewAttachedToWindow(holder: ViewHolder) {
                (holder as? CardHolder)?.let {
                    it.cacheLayer(tileCache.enabled)
                    if (awaitingSkeletonCards && (it.itemView.tag as? String)?.startsWith("$rowId:") == true) {
                        awaitingSkeletonCards = false; skeleton?.visibility = View.GONE
                    }
                }
            }
            override fun onViewDetachedFromWindow(holder: ViewHolder) { (holder as? CardHolder)?.apply { cacheLayer(false); cancelRemoteInput() } }
            override fun onFailedToRecycleView(holder: ViewHolder): Boolean { (holder as? CardHolder)?.cancel(); return true }
        }
        init {
            if (hero) {
                (itemView as LinearLayout).addView(ComposeView(context).apply {
                    setParentCompositionContext(parentComposition)
                    setContent { heroContent?.invoke({ item ->
                        if (pending == null || pending == (HERO_ROW to item)) selected(HERO_ROW, item)
                    }, { adjacent(HERO_ROW, 1) }, { onUp() }) }
                }, LinearLayout.LayoutParams(-1, heroHeightPx ?: -2).apply {
                    // The hero paints across the rail gutters; controls retain their inset.
                    leftMargin = -this@RailRecycler.paddingLeft
                    rightMargin = -this@RailRecycler.paddingRight
                })
            } else {
            (itemView as LinearLayout).addView(title, LinearLayout.LayoutParams(-1, -2))
            val rail: View = if (skeleton == null) horizontal else FrameLayout(context).apply {
                addView(horizontal, FrameLayout.LayoutParams(-1, -1))
                addView(skeleton, FrameLayout.LayoutParams(-1, -1))
            }
            (itemView as LinearLayout).addView(rail, LinearLayout.LayoutParams(-1,
                if (polishedCaptions) px(posterGeometry.railHeight) else dp(if (homeTileProportions) 167 else 172 + (48 * resources.configuration.fontScale).toInt())))
            horizontal.adapter = cards
            title.setOnFocusChangeListener { _, focused ->
                if (focused && (pending == null || pending?.first == rowId)) { epoch++; pending = null; selected(rowId, "") }
            }
            title.setOnKeyListener { _, key, event ->
                if (event.action != KeyEvent.ACTION_DOWN) false else when (key) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> { adjacent(rowId, 1); true }
                    KeyEvent.KEYCODE_DPAD_UP -> { adjacent(rowId, -1); true }
                    else -> false
                }
            }
            }
        }
        fun bind(row: NativeDiscoveryRow) {
            if (hero) { rowId = row.id; return }
            val wasLoadingFocus = !isInTouchMode && title.isFocused
            if (rowId != row.id) { cancelVisibility(); restoreHorizontal = true; horizontalLayoutPending = false; cards.submitList(emptyList()); horizontal.stopScroll(); horizontal.scrollToPosition(0) }
            val changedRow = rowId != row.id
            rowId = row.id; title.text = row.title; title.tag = "${row.id}:loading"
            if (changedRow && itemView.isAttachedToWindow) scheduleVisibility()
            val pendingContent = showSkeletons && row.loading && row.items.isEmpty()
            skeleton?.tag = "${row.id}:skeleton"
            awaitingSkeletonCards = !pendingContent && row.items.isNotEmpty() && skeleton?.visibility == View.VISIBLE
            if (pendingContent) skeleton?.visibility = View.VISIBLE
            else if (!awaitingSkeletonCards) skeleton?.visibility = View.GONE
            title.contentDescription = if (pendingContent) "${row.title}. Loading titles" else row.title
            enableControlsFocus(loadingEntryRow != row.id)
            if (wasLoadingFocus && row.items.isNotEmpty()) {
                // Disabling the loading heading first lets Android choose a tail
                // button before the first asynchronous card is attached.
                pending = row.id to (this@RailRecycler.position.columns[row.id] ?: row.items.first().id)
                parkingLoadingFocus = true
                this@RailRecycler.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                this@RailRecycler.requestFocus()
            }
            title.isFocusable = row.items.isEmpty()
            title.setOnClickListener { models[rowId]?.action?.invoke() }
            title.isClickable = row.items.isEmpty() && row.action != null && !row.loading
            if (title.isClickable) title.text = "${row.title} · ${row.actionLabel.orEmpty()}"
            cards.submitList(railItems[row.id].orEmpty()) {
                if (restoreHorizontal && rowId == row.id) {
                    val saved = this@RailRecycler.position.horizontal[row.id]
                    val index = cards.currentList.indexOfFirst { it.id == saved?.item }
                    if (saved != null && index >= 0) {
                        horizontalLayoutPending = true
                        (horizontal.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(index, saved.offset)
                    }
                    restoreHorizontal = false
                }
                if (reconcileSkeletons) clearSkeletonIfCardsBound()
            }
            if (wasLoadingFocus && row.items.isNotEmpty()) reveal(row.id, this@RailRecycler.position.columns[row.id] ?: row.items.first().id)
            if (!warmed) {
                warmed = true
                warmPoolJob = work.launch {
                    delay(500)
                    repeat(16) {
                        while (android.os.SystemClock.uptimeMillis() - lastInputAt < 400) delay(100)
                        if (pool.getRecycledViewCount(0) < 16) pool.putRecycledView(cards.createViewHolder(horizontal, 0))
                        delay(32)
                    }
                    repeat(3) {
                        while (android.os.SystemClock.uptimeMillis() - lastInputAt < 400) delay(100)
                        if (recycledViewPool.getRecycledViewCount(0) < 3)
                            recycledViewPool.putRecycledView(rowAdapter.createViewHolder(this@RailRecycler, 0))
                        delay(32)
                    }
                }
            }
        }
        private fun clearSkeletonIfCardsBound() {
            if (!awaitingSkeletonCards) return
            for (index in 0 until horizontal.childCount) {
                val holder = horizontal.getChildViewHolder(horizontal.getChildAt(index)) as? CardHolder ?: continue
                if (holder.represents(rowId, cards.currentList)) {
                    awaitingSkeletonCards = false
                    skeleton?.visibility = View.GONE
                    return
                }
            }
        }
        fun enableControlsFocus(enabled: Boolean) {
            for (index in 0 until horizontal.childCount) (horizontal.getChildViewHolder(horizontal.getChildAt(index)) as? ControlHolder)?.button?.isFocusable = enabled
        }
        private fun rememberHorizontalViewport() {
            if (rowId.isBlank() || restoreHorizontal || horizontalLayoutPending) return
            val layout = horizontal.layoutManager as LinearLayoutManager
            val index = layout.findFirstVisibleItemPosition()
            val item = cards.currentList.getOrNull(index) ?: return
            val view = layout.findViewByPosition(index) ?: return
            this@RailRecycler.position.horizontal.getOrPut(rowId) { NativeRowViewport(item.id, 0) }.apply {
                this.item = item.id; offset = view.left - horizontal.paddingLeft
            }
        }
        fun refreshTileLayers() {
            for (index in 0 until horizontal.childCount) (horizontal.getChildViewHolder(horizontal.getChildAt(index)) as? CardHolder)?.cacheLayer(tileCache.enabled)
        }
        fun trimTileCaches() { horizontal.setItemViewCacheSize(0); stopMotion() }
        fun cancelRemoteInput() {
            for (index in 0 until horizontal.childCount) (horizontal.getChildViewHolder(horizontal.getChildAt(index)) as? CardHolder)?.cancelRemoteInput()
        }
        fun stopMotion() {
            cancelRemoteInput()
            if (onHeroActivity != null) { scrollingChildren.remove(horizontal); reportHeroActivity() }
            for (index in 0 until horizontal.childCount) horizontal.getChildAt(index).apply {
                animate().cancel(); scaleX = 1f; scaleY = 1f
                setLayerType(View.LAYER_TYPE_NONE, null)
            }
        }
        fun focus(id: String, scroll: Boolean = true, fromTouch: Boolean = false, preserveViewport: Boolean = false): Boolean {
            if (hero) return runCatching { heroFocusEntry(id) }.getOrDefault(false)
            if (restoreHorizontal || horizontalLayoutPending) return false
            if (cards.currentList.isEmpty()) {
                if (models[rowId]?.items?.isNotEmpty() == true) return false
                return title.requestFocus().also { focused ->
                if (focused) itemView.requestRectangleOnScreen(Rect(0, 0, itemView.width, itemView.height), false)
                }
            }
            val index = cards.currentList.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: 0
            val holder = horizontal.findViewHolderForAdapterPosition(index)
            if (holder == null) { if (scroll) horizontal.scrollToPosition(index); return false }
            if (pending?.first == rowId) pending = rowId to cards.currentList[index].id
            // A holder can be attached but only a few pixels visible after a fast
            // reversal. Resolve its horizontal visibility locally before focus;
            // a nested requestRectangleOnScreen alone can be rejected mid-reveal.
            horizontal.stopScroll()
            val card = holder.itemView
            val start = horizontal.paddingLeft + dp(3)
            val end = horizontal.width - horizontal.paddingRight - dp(3)
            val dx = when {
                card.left < start -> card.left - start
                card.right > end -> card.right - end
                else -> 0
            }
            if (!preserveViewport && dx != 0 && horizontal.canScrollHorizontally(if (dx > 0) 1 else -1)) horizontal.scrollBy(dx, 0)
            val target = (holder as? ControlHolder)?.button ?: holder.itemView
            val releaseParking = parkingLoadingFocus && loadingEntryRow == rowId
            if (releaseParking) { parkingLoadingFocus = false; this@RailRecycler.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS }
            if (fromTouch) target.isFocusableInTouchMode = true
            // A horizontal key can arrive before the vertical reveal finishes.
            // Complete the same row's reveal now, otherwise repeated Left/Right
            // restarts the animation every time and focus can stay offscreen.
            val finishRowReveal = !fromTouch && this@RailRecycler.position.row == rowId &&
                this@RailRecycler.position.item != id
            val focused = target.requestFocus()
            if (!focused && releaseParking) { parkingLoadingFocus = true; this@RailRecycler.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS }
            if (fromTouch && !focused) target.isFocusableInTouchMode = false
            // Horizontal visibility is already resolved above. Reveal the whole
            // category directly in the vertical owner, including its heading and
            // focus padding. A card's nested rectangle can leave the first rail
            // clipped beneath a tall hero after a vertical reversal.
            if (focused && !preserveViewport) itemView.requestRectangleOnScreen(
                Rect(0, 0, itemView.width, itemView.height), finishRowReveal)
            return focused
        }
    }
    /** Compact, image-free controls recycle with the rail after its last media. */
    private inner class ControlHolder : ViewHolder(FrameLayout(context).apply {
        layoutParams = LayoutParams(dp(88), LayoutParams.MATCH_PARENT).apply { marginEnd = dp(6) }
    }) {
        private var row = ""
        private var identity = ""
        val button = TextView(context).apply {
            gravity = Gravity.CENTER; includeFontPadding = false; setTextColor(Color.WHITE)
            isFocusable = true; isSoundEffectsEnabled = false
            setOnClickListener {
                selected(row, identity)
                if (identity == ROW_ALL) models[row]?.viewAll?.invoke() else models[row]?.action?.invoke()
            }
            setOnFocusChangeListener { _, focused ->
                val valid = pending == null || pending == (row to identity)
                frame(focused && valid)
                if (focused && valid) { epoch++; pending = null; selected(row, identity) }
                if (!focused) isFocusableInTouchMode = false
            }
            setOnKeyListener { _, key, event ->
                if (event.action != KeyEvent.ACTION_DOWN) false else when (key) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { horizontal(row, identity, 1); true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { horizontal(row, identity, -1); true }
                    KeyEvent.KEYCODE_DPAD_UP -> { adjacent(row, -1); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { adjacent(row, 1); true }
                    else -> false
                }
            }
        }
        init { (itemView as FrameLayout).addView(button, FrameLayout.LayoutParams(dp(76), dp(40), Gravity.CENTER)) }
        private fun frame(focused: Boolean) {
            button.background = GradientDrawable().apply {
                cornerRadius = dp(7).toFloat(); setColor(if (focused) Color.rgb(229,9,37) else Color.rgb(29,33,42))
                setStroke(dp(if (focused) 2 else 1), if (focused) Color.WHITE else Color.rgb(55,61,73))
            }
        }
        fun bind(rowId: String, item: NativeDiscoveryItem) {
            row = rowId; identity = item.id
            val all = identity == ROW_ALL
            button.text = item.title; button.textSize = (if (all) 12f else 20f) * landscapeTextRatio
            button.tag = "$row:${if (all) "all" else "action"}"
            button.contentDescription = if (all) "View all ${models[row]?.title.orEmpty()}" else models[row]?.actionLabel
            button.isFocusable = loadingEntryRow != row
            itemView.layoutParams = itemView.layoutParams.apply { width = dp(if (all) 88 else 52) }
            button.layoutParams = button.layoutParams.apply { width = dp(if (all) 76 else 40) }
            frame(button.isFocused)
        }
    }
    private inner class CardHolder : ViewHolder(FrameLayout(context).apply {
        isFocusable = true; isFocusableInTouchMode = false
        if (android.os.Build.VERSION.SDK_INT >= 26) defaultFocusHighlightEnabled = false
        layoutParams = LayoutParams(if (polishedCaptions) px(posterGeometry.width) else dp(104), LayoutParams.MATCH_PARENT).apply { marginEnd = dp(12) }
        setPadding(dp(4), dp(4), dp(4), dp(4)); isSoundEffectsEnabled = false
    }) {
        private var row = ""; private var identity = ""; private var imageJob: Job? = null
        private var artwork: String? = null
        private val artworkPlaceholder = if (showSkeletons) GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF293342.toInt(), 0xFF171D27.toInt())) else null
        private val activation = NativeTileActivation()
        private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        private val progress = NativeDiscoveryProgress(context)
        private val title = TextView(context).apply {
            textSize = (if (polishedCaptions) 10f * posterGeometry.textScale else if (homeTileProportions) 8.7f else 12f) * landscapeTextRatio
            setTextColor(Color.WHITE); typeface = discoveryCaptionTypeface
            minLines = if (polishedCaptions) 1 else 2; maxLines = if (polishedCaptions) 6 else 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        private val subtitle = TextView(context).apply {
            textSize = (if (polishedCaptions) 8.5f * posterGeometry.textScale else if (homeTileProportions) 7.4f else 10f) * landscapeTextRatio
            setTextColor(Color.LTGRAY); maxLines = if (polishedCaptions) 4 else 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        private val source = TextView(context).apply {
            textSize = 9f * landscapeTextRatio; typeface = Typeface.DEFAULT_BOLD; maxLines = 1
            setPadding(dp(5), dp(3), dp(5), dp(3)); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        init {
            // Enable only attached foreground tiles; recycled/pooled cards retain no layer.
            if (!containedCaptions) (LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }).also { column ->
                (itemView as FrameLayout).addView(column, FrameLayout.LayoutParams(-1, -1))
                column.apply {
                addView(image, LinearLayout.LayoutParams(-1, dp(147)))
                addView(progress, LinearLayout.LayoutParams(-1, dp(3))); addView(title); addView(subtitle)
                }
            } else (itemView as FrameLayout).apply {
                val poster = FrameLayout(context).apply {
                    background = GradientDrawable().apply { cornerRadius = dp(7).toFloat(); setColor(Color.rgb(21,26,34)) }
                    clipToOutline = true
                }
                addView(poster, FrameLayout.LayoutParams(-1, -1))
                poster.addView(image, FrameLayout.LayoutParams(-1, -1))
                poster.addView(View(context).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.TRANSPARENT, 0x00000000, 0x8C000000.toInt(), 0xF5000000.toInt())) }, FrameLayout.LayoutParams(-1, -1))
                val caption = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(3), dp(6), dp(3), dp(7))
                    addView(title); addView(subtitle)
                }
                poster.addView(caption, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = dp(3) })
                poster.addView(progress, FrameLayout.LayoutParams(-1, dp(3), Gravity.BOTTOM))
                if (polishedCaptions) poster.addView(source, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = dp(6); marginStart = dp(6) })
            }
            itemView.setOnClickListener { selected(row, identity); models[row]?.items?.firstOrNull { it.id == identity }?.onClick?.invoke() }
            itemView.setOnLongClickListener {
                selected(row, identity)
                models[row]?.items?.firstOrNull { it.id == identity }?.onLongClick?.let {
                    val location = IntArray(2); itemView.getLocationInWindow(location)
                    onPopupAnchor(androidx.compose.ui.unit.IntRect(location[0], location[1], location[0] + itemView.width, location[1] + itemView.height))
                    it(); true
                } ?: false
            }
            itemView.setOnFocusChangeListener { _, focused ->
                if (onNavigationTrace != null) trace("card-focus:$row:$identity:$focused")
                if (!focused) { activation.cancel(); itemView.isFocusableInTouchMode = false }
                val cursor = this@RailRecycler.position
                if (focused && restoreTouchSelection && restoreSelection && !ownsRemoteFocus && !isInTouchMode &&
                    pending == null && hasWindowFocus() && (cursor.row != row || cursor.item != identity)) {
                    val saved = models[cursor.row]
                    if (saved?.isHero == false && saved.items.any { it.id == cursor.item }) {
                        // ViewRoot can focus an edge child directly while leaving
                        // touch mode, bypassing the island's normal entry hook.
                        val target = cursor.row to cursor.item
                        pending = target; ownsRemoteFocus = true
                        val ticket = ++epoch
                        itemView.postOnAnimation {
                            if (ticket != epoch || pending != target) return@postOnAnimation
                            val current = this@RailRecycler.findFocus()
                            if (!isAttachedToWindow || !hasWindowFocus() || isInTouchMode || !restoreSelection ||
                                (current !== itemView && current !== this@RailRecycler)) {
                                pending = null; ownsRemoteFocus = false
                                return@postOnAnimation
                            }
                            reveal(target.first, target.second)
                        }
                    }
                }
                val valid = pending == null || pending == (row to identity)
                val highlighted = focused && (!restoreTouchSelection || valid)
                frame(highlighted); itemView.animate().cancel()
                if (motion && animateFocus && !pressure) {
                    val animation = itemView.animate().scaleX(if (highlighted) 1.025f else 1f).scaleY(if (highlighted) 1.025f else 1f).setDuration(320)
                    if (!tileCache.enabled) animation.withLayer()
                    animation.start()
                }
                else { itemView.scaleX = 1f; itemView.scaleY = 1f }
                if (focused && valid) {
                    epoch++; pending = null; selected(row, identity)
                    if (loadingEntryRow == row) {
                        loadingEntryRow = null
                        (findViewHolderForAdapterPosition(rowAdapter.currentList.indexOfFirst { it.id == row }) as? RowHolder)?.enableControlsFocus(true)
                    }
                }
            }
            itemView.setOnKeyListener { _, key, e ->
                if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    when (e.action) {
                        KeyEvent.ACTION_DOWN -> activation.down(key, e.eventTime, e.isLongPress)
                        KeyEvent.ACTION_UP -> when (activation.up(key, e.eventTime, e.isCanceled, ViewConfiguration.getLongPressTimeout().toLong())) {
                            NativeTileActivation.Action.CLICK -> itemView.performClick()
                            NativeTileActivation.Action.LONG_CLICK -> if (!itemView.performLongClick()) itemView.performClick()
                            NativeTileActivation.Action.NONE -> Unit
                        }
                    }
                    true
                } else if (e.action != KeyEvent.ACTION_DOWN) false else when (key) {
                    KeyEvent.KEYCODE_MENU -> focusRowAction(row)
                    KeyEvent.KEYCODE_DPAD_UP -> { adjacent(row, -1); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { adjacent(row, 1); true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { horizontal(row, identity, -1); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { horizontal(row, identity, 1); true }
                    else -> false
                }
            }
        }
        private fun frame(focused: Boolean) {
            itemView.elevation = if (cardShadows && focused) dp(4).toFloat() else 0f
            itemView.background = GradientDrawable().apply {
                cornerRadius = dp(if (cardShadows) 10 else 7).toFloat(); setColor(Color.rgb(21,26,34))
                setStroke(dp(if (focused) 2 else 1), if (focused) Color.WHITE else if (cardShadows) Color.rgb(43,48,58) else Color.rgb(49,57,70))
            }
        }
        fun cancelRemoteInput() { activation.cancel() }
        fun represents(rowId: String, items: List<NativeDiscoveryItem>) = row == rowId && items.any { it.id == identity }
        fun cacheLayer(enabled: Boolean) {
            if (!enabled) {
                itemView.animate().cancel()
                // A window handoff can cancel the focus tween before its first
                // frame. Settle to the intended state rather than retaining an
                // arbitrary intermediate scale after returning from a popup.
                val scale = if (itemView.isFocused && motion && animateFocus && !pressure) 1.025f else 1f
                itemView.scaleX = scale; itemView.scaleY = scale
            }
            val type = if (enabled) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
            if (itemView.layerType != type) itemView.setLayerType(type, null)
        }
        fun cancel() { activation.cancel(); imageJob?.cancel(); imageJob = null; cacheLayer(false); image.setImageDrawable(null); image.background = null; row = ""; identity = ""; artwork = null }
        fun bind(rowId: String, item: NativeDiscoveryItem) {
            val replacement = row != rowId || identity != item.id || artwork != item.artwork
            if (replacement) { cancel(); itemView.scaleX = 1f; itemView.scaleY = 1f }
            row = rowId; identity = item.id; artwork = item.artwork; itemView.tag = "$row:$identity"
            item.onVisible?.invoke()
            frame(itemView.isFocused)
            title.text = item.title
            subtitle.text = if (polishedCaptions) item.subtitle else listOfNotNull(item.source?.label, item.subtitle.takeIf(String::isNotBlank)).joinToString(" · ")
            subtitle.visibility = if (subtitle.text.isBlank()) View.GONE else View.VISIBLE
            source.text = item.source?.label; source.visibility = if (item.source == null) View.GONE else View.VISIBLE
            item.source?.let { tag ->
                source.setTextColor(tag.foreground.toArgb())
                source.background = GradientDrawable().apply { cornerRadius = dp(5).toFloat(); setColor(tag.background.toArgb()); setStroke(dp(1), tag.foreground.copy(alpha = .45f).toArgb()) }
            }
            itemView.contentDescription = listOfNotNull(item.title, item.source?.label, item.subtitle.takeIf(String::isNotBlank)).joinToString(", ")
            progress.fraction = item.progress
            if (!replacement) {
                if (item.artwork.isNullOrBlank()) image.background = artworkPlaceholder.takeIf { item.artworkPending }
                return
            }
            image.background = artworkPlaceholder.takeIf { !item.artwork.isNullOrBlank() || item.artworkPending }
            image.scaleType = if (item.fitArtwork) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
            val logoPadding = if (item.fitArtwork) dp(12) else 0
            image.setPadding(logoPadding, logoPadding, logoPadding, if (item.fitArtwork) dp(48) else 0)
            item.artwork?.let { url -> imageJob = work.launch {
                try {
                    val w = if (polishedCaptions) px(posterGeometry.width - 8f) else dp(104)
                    val h = if (polishedCaptions) px(posterGeometry.posterHeight) else dp(147)
                    val result = images.load(url) {
                        withContext(Dispatchers.IO) { context.imageLoader.execute(ImageRequest.Builder(context).data(thumbnailArtworkUrl(url, w)).size(w,h).build()) }
                    }
                    ensureActive(); image.background = null
                    if (result is SuccessResult) image.setImageDrawable(result.image.asDrawable(resources))
                } catch (c: CancellationException) { throw c } catch (_: Exception) {
                    if (isActive && row == rowId && identity == item.id && artwork == url) image.background = null
                }
            } }
        }
    }
    fun release() { removeCallbacks(reportWindow); epoch++; focusHost = null; work.cancel(); adapter = null; pool.clear(); recycledViewPool.clear() }
}
