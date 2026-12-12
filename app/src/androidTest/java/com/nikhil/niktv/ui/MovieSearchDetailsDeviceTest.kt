package com.nikhil.niktv.ui

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nikhil.niktv.data.TmdbClient
import com.nikhil.niktv.discovery.*
import com.nikhil.niktv.model.*
import org.junit.Assert.*
import org.junit.Test

/** Production screen host and movie dialog; no credentials, playback or remote data. */
class MovieSearchDetailsDeviceTest {
    @Test fun tabletSearchSelectionShowsDetailsAboveSearch() = verify(false)
    @Test fun tvLayoutSearchSelectionShowsDetailsAboveSearch() = verify(true)
    @Test fun portraitSearchKeepsResultsAfterKeyboardDismissal() = verify(false, phone = true)

    @Test fun legacyTabletSearchSelectionShowsDetailsAndRestoresResult() = verify(false, modern = false)

    private fun verify(tv: Boolean, modern: Boolean = true, phone: Boolean = false) {
        val ins = InstrumentationRegistry.getInstrumentation()
        check(ins.targetContext.packageName.endsWith(".regression"))
        val previousLayout = SearchLayoutPreferences.modern(ins.targetContext)
        SearchTestWindows.observe(ins)
        check(!TmdbClient().configured) { "This isolated fixture must not have metadata credentials" }
        val hostType = if (phone) PortraitFixtureHostActivity::class.java else LandscapeSearchFixtureHostActivity::class.java
        val host = ins.startActivitySync(Intent(ins.targetContext, hostType)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as androidx.activity.ComponentActivity
        fun imeVisibleNow() = if (tv) SearchTestWindows.keyboardVisible(ins) else
            host.window.decorView.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true
        val profile = PortalProfile("Fixture", "https://fixture.invalid", "fixture")
        val movie = MediaItem("english", "Avengers: Age of Ultron (English)", null, null,
            description = "A local movie description", portalCategoryId = "movies", searchResultType = SearchContentType.MOVIES)
        val app = mutableStateOf(NikTvState(savedProfile = profile,
            session = PortalSession(profile, "fixture", "https://fixture.invalid", "", "", ""),
            restoring = false, homeOpen = false, favoritesOpen = true, selectedType = CatalogType.MOVIES,
            rawCategoriesByType = mapOf(CatalogType.MOVIES to listOf(Category("movies", "Movies", CatalogType.MOVIES)))))
        var plays = 0
        val searchSubmits = java.util.concurrent.atomic.AtomicInteger()
        val closeFocusEvents = java.util.concurrent.CopyOnWriteArrayList<String>()
        ins.uiAutomation.setOnAccessibilityEventListener { event ->
            if (event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                closeFocusEvents += listOfNotNull(event.contentDescription?.toString(),
                    event.source?.contentDescription?.toString(), event.text.joinToString()).joinToString(" ")
            }
        }
        fun root(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 33) ins.uiAutomation.clearCache()
            return ins.uiAutomation.rootInActiveWindow
        }
        fun find(n: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
            n ?: return null
            if (n.text?.toString() == label || n.contentDescription?.toString() == label) return n
            repeat(n.childCount) { find(n.getChild(it), label)?.let { found -> return found } }
            return null
        }
        fun control(label: String): AccessibilityNodeInfo? {
            var node = find(root(), label)
            while (node != null && !node.isFocusable && !node.isClickable) node = node.parent
            return node
        }
        fun controlOwnsFocus(label: String): Boolean {
            if (Build.VERSION.SDK_INT >= 33) return control(label)?.isFocused == true
            // Below API33 both stale positive and negative flags are possible.
            // Search's selected underline is red. Only its directional focus
            // draws this pink frame, so a stale virtual-node flag cannot hide
            // correct navigation or mistake selection for actual focus.
            val target = control(label) ?: return false
            val bounds = Rect().also(target::getBoundsInScreen)
            val image = ins.uiAutomation.takeScreenshot() ?: return false
            try {
                val left = bounds.left.coerceIn(0, image.width)
                val right = bounds.right.coerceIn(left, image.width)
                val top = bounds.top.coerceIn(0, image.height)
                val bottom = bounds.bottom.coerceIn(top, image.height)
                if (right - left < 48 || bottom == top) return false
                val edge = ((bottom - top) / 3).coerceAtLeast(1)
                return ((top until top + edge) + (bottom - edge until bottom)).any { y ->
                    val pink = (left until right).count { x ->
                        val pixel = image.getPixel(x, y)
                        android.graphics.Color.red(pixel) >= 235 && android.graphics.Color.green(pixel) in 140..220 &&
                            android.graphics.Color.blue(pixel) in 150..235
                    }
                    pink >= (right - left) * .65f
                }
            } finally { image.recycle() }
        }
        fun queryOwnsFocus(): Boolean {
            if (root()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.className?.toString()?.endsWith("EditText") == true) return true
            if (Build.VERSION.SDK_INT >= 33) return false
            // Fire OS can retain a stale virtual-node focus flag after the
            // read-only editor regains Compose focus. Its rendered red frame
            // comes directly from queryFocused; require a broad border run,
            // rather than mistaking the small red search icon for focus.
            val query = find(root(), app.value.searchQuery) ?: return false
            val bounds = Rect().also(query::getBoundsInScreen)
            val image = ins.uiAutomation.takeScreenshot() ?: return false
            try {
                val left = bounds.left.coerceIn(0, image.width)
                val right = bounds.right.coerceIn(left, image.width)
                if (right - left < 48) return false
                return (bounds.top.coerceAtLeast(0) until bounds.bottom.coerceAtMost(image.height)).any { y ->
                    val red = (left until right).count { x ->
                        val pixel = image.getPixel(x, y)
                        android.graphics.Color.red(pixel) >= 240 && android.graphics.Color.green(pixel) in 25..100 &&
                            android.graphics.Color.blue(pixel) in 30..120
                    }
                    red >= (right - left) * .65f
                }
            } finally { image.recycle() }
        }
        fun await(message: String, condition: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 10000
            while (SystemClock.uptimeMillis() < deadline) { ins.waitForIdleSync(); if (condition()) return; SystemClock.sleep(40) }
            NavigationAuditEvidence.capture("movie-search-details-failure-$tv")
            ins.sendStatus(0, android.os.Bundle().apply { putString("stream", "MOVIE_SEARCH modern=$modern tv=$tv open=${app.value.searchOpen} submits=${searchSubmits.get()} hostWindowFocused=${host.hasWindowFocus()}\n" + SearchTestWindows.diagnostics(ins)) })
            assertTrue(message, condition())
        }
        try {
            SearchLayoutPreferences.setModern(ins.targetContext, modern)
            ins.setInTouchMode(false)
            ins.runOnMainSync { host.setContent {
                val configuration = Configuration(LocalConfiguration.current).apply {
                    if (tv) uiMode = Configuration.UI_MODE_TYPE_TELEVISION
                }
                CompositionLocalProvider(LocalConfiguration provides configuration) {
                    MaterialTheme(colorScheme = NikColors) {
                        DiscoveryScreenHost(
                            state = app.value,
                            selectType = { },
                            selectCategory = { },
                            play = { },
                            openTrendingMovie = { },
                            selectTmdbMovieMatch = { },
                            closeTmdbMovieMatches = { },
                            openTrendingSeries = { },
                            selectTmdbSeriesMatch = { },
                            closeTmdbSeriesMatches = { },
                            closeSeries = { },
                            refreshCatalog = { },
                            openFavorites = { },
                            closeFavorites = { },
                            openHome = { },
                            openRecent = { },
                            openSeriesFromHome = { },
                            removeRecent = { },
                            dismissRecommendation = { },
                            dismissWatchedEpisode = { _, _ -> },
                            markEpisodeWatched = { _, _ -> },
                            clearRecent = { },
                            openFavorite = { },
                            toggleFavorite = { },
                            toggleFavoriteEntry = { },
                            openSettings = { },
                            closeSettings = { },
                            reauthenticate = { },
                            editProfile = { },
                            logout = { },
                            setCacheIntervalMinutes = { },
                            setInitialCatalogItems = { },
                            setPlayerControlsTimeoutSeconds = { },
                            setKeepAwakeOnlyDuringPlayback = { },
                            setAutomaticReauthentication = { },
                            setPlaybackEngine = { },
                            setSeriesStartSeason = { },
                            loadSeriesSeason = { },
                            setUseTmdbEpisodeMetadata = { },
                            refreshTmdbEpisodeCache = { },
                            downloadForOffline = { _, _, _ -> },
                            removeOfflineDownload = { _, _ -> }, removeOfflineEntry = {},
                            removeAllOfflineDownloads = { },
                            toggleSeriesWatch = { },
                            openWatchedEpisode = { _, _ -> },
                            setBrowseLayout = { },
                            openSearch = { app.value = app.value.copy(searchOpen = true, searchQuery = "age of ultron", searchType = SearchContentType.MOVIES, searchResults = listOf(movie)) },
                            closeSearch = { app.value = app.value.copy(searchOpen = false) },
                            setSearchType = { },
                            setSearchQuery = { },
                            search = { searchSubmits.incrementAndGet() },
                            useRecentSearch = { },
                            deleteRecentSearch = { },
                            openSearchResult = { item -> app.value = app.value.copy(providerMovieDetails = ProviderMovieDetails(profile.cacheKey(), item, listOf(item))) },
                            loadMoreSearch = { },
                            loadMoreCatalog = { },
                            loadMoreEpisodes = { },
                            setSearchCategory = { },
                            addProfile = { },
                            exportBackup = { },
                            importBackup = { },
                            importBackupContent = { },
                            openProfileSwitcher = { },
                            switchProfile = { },
                            removeProfile = { },
                            setPreconfiguredProfileEnabled = { _, _ -> },
                            openCategoryManager = { },
                            removeCategoryFilter = { _, _ -> },
                            setTmdbSections = { _, _ -> },
                            resetScreenConfiguration = { },
                            openModernTmdbSection = { },
                            openModernIptvCategory = { },
                            closeModernSection = { },
                            loadMoreModernTmdbSection = { },
                            enrichFocusedCatalogMetadata = { _, _ -> },
                            enrichVisibleLiveGuides = { },
                            refreshLiveProgramme = { },
                            refreshTmdbMatches = { _, _ -> },
                            findChannelsInCategory = { },
                            cancelCategoryFind = { },
                            openOfflineDownloads = { },
                            closeOfflineDownloads = { },
                            playOfflineDownload = { },
                            playRecording = { },
                            playProviderMovie = { plays++ },
                            closeProviderMovie = { app.value = app.value.copy(providerMovieDetails = null) },
                        )
                    }
                }
            } }
            await("Production Search control is available") { control("Search") != null }
            var search = find(root(), "Search")
            while (search != null && !search.isClickable) search = search.parent
            assertTrue(requireNotNull(search).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("Search action opens the production search route") { app.value.searchOpen }
            // The genuine phone-landscape IME can cover the result viewport.
            // Back must hide that IME without removing the result surface;
            // the retained editor can then be reopened or navigated away from.
            run {
                await("Search focuses its query editor") {
                    queryOwnsFocus()
                }
                if (root()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isEditable != true) {
                    ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                }
                await("Search owns an editable query and active IME before submission") {
                    root()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isEditable == true && imeVisibleNow()
                }
                val queryBeforeBack = app.value.searchQuery
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Dismissing keyboard preserves the production query and results") {
                    app.value.searchOpen && SearchTestWindows.appOwnsInput(ins) &&
                        !imeVisibleNow() && queryOwnsFocus()
                }
                assertEquals(queryBeforeBack, app.value.searchQuery)
                NavigationAuditEvidence.capture("movie-search-keyboard-dismissed-$modern-$tv")
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
                await("Retained query can reopen its keyboard") { imeVisibleNow() }
                assertTrue("The active editor accepts the IME Search action", SearchTestWindows.submitSearch(ins, host,
                    if (tv) android.view.inputmethod.EditorInfo.IME_ACTION_NEXT else android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH))
                await("Submit invokes the query's production Search action") { searchSubmits.get() == 1 }
                await("Submit keeps Search open with the app query focused") {
                    app.value.searchOpen && SearchTestWindows.appOwnsInput(ins) &&
                        host.window.decorView.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) != true
                }
                // A hidden/inactive IME may remain in accessibility's window list.
                // Real key delivery is the stronger proof that input returned.
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
                await("Native Right after submit reaches Clear in the app") {
                    app.value.searchOpen && control("Clear search")?.isFocused == true
                }
                closeFocusEvents.clear()
                ins.sendKeySync(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
                try {
                    await("Native Left DOWN returns directly to the read-only query") {
                        queryOwnsFocus()
                    }
                    NavigationAuditEvidence.capture("movie-search-query-left-down-$modern-$tv")
                } finally { ins.sendKeySync(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)) }
                await("Native Left UP preserves the query focus") {
                    queryOwnsFocus()
                }
                assertFalse("Query return must not visit the header: $closeFocusEvents",
                    closeFocusEvents.any { event -> event.split(' ').any { it == "Home" || it == "Back" } })
            }
            await("Search result is visible") { control(movie.title) != null }
            await("Search page owns the window before result navigation") { SearchTestWindows.appOwnsInput(ins) }
            if (!modern) assertNotNull("Legacy search retains the navigation tabs above its page", control("Movies"))
            NavigationAuditEvidence.capture("movie-search-layout-$modern-$tv")
            await("Query owns the starting focus for result navigation") {
                queryOwnsFocus()
            }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down enters the selected Movies filter") { controlOwnsFocus("Search type: Movies") }
            assertFalse("Query arrows must not fall back through Home or Back: $closeFocusEvents",
                closeFocusEvents.any { event -> event.split(' ').any { it == "Home" || it == "Back" } })
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Down reaches the provider action") { controlOwnsFocus("Search provider") }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            await("Result owns D-pad focus") { controlOwnsFocus(movie.title) }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Selected details appear without dismissing search") { control("Play") != null }
            assertTrue("The query remains available beneath the dialog", app.value.searchOpen)
            assertEquals(movie.id, app.value.providerMovieDetails?.item?.id)
            assertEquals("age of ultron", app.value.searchQuery)
            await("Dialog enters directly on Play") { control("Play")?.isFocused == true }
            fun playBounds(): Rect? = control("Play")?.let { target ->
                target.refresh() // Keep a usable fresh Fire OS snapshot even if refresh reports false.
                Rect().also(target::getBoundsInScreen)
            }
            val before = UiGeometrySettler.stableBounds(ins, host, ::playBounds,
                ready = { control("Play")?.isFocused == true })
            NavigationAuditEvidence.capture("movie-search-details-$tv")
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
            await("Right reaches My List") { control("My List")?.isFocused == true }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT)
            await("Left returns to Play") { control("Play")?.isFocused == true }
            assertEquals(before, playBounds())
            assertEquals(0, plays)
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            await("Play invokes the selected movie callback") { plays == 1 }
            ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await("Back returns to the same search result") { app.value.providerMovieDetails == null &&
                app.value.searchOpen && controlOwnsFocus(movie.title) }
            assertEquals("age of ultron", app.value.searchQuery)
            NavigationAuditEvidence.capture("movie-search-return-$tv")
            if (!modern) {
                closeFocusEvents.clear()
                ins.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("Closing legacy Search returns directly to its original Search button") {
                    !app.value.searchOpen && control("Search")?.isFocused == true
                }
                ins.waitForIdleSync()
                assertFalse("Legacy Search close must not flash Home or Back: $closeFocusEvents",
                    closeFocusEvents.any { it.split(' ').any { label -> label == "Home" || label == "Back" } })
                NavigationAuditEvidence.capture("movie-search-legacy-closed")
            }
        } finally {
            ins.uiAutomation.setOnAccessibilityEventListener(null)
            SearchLayoutPreferences.setModern(ins.targetContext, previousLayout)
            ins.runOnMainSync { host.finish() }; ins.setInTouchMode(true)
        }
    }
}
