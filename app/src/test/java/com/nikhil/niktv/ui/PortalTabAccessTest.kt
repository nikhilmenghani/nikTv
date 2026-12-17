package com.nikhil.niktv.ui

import com.nikhil.niktv.data.ProfilePortalAccess as Access
import com.nikhil.niktv.model.*
import com.nikhil.niktv.torrent.*
import org.junit.Assert.*
import org.junit.Test

class PortalTabAccessTest {
    @Test fun restrictionsStayWithTheConnectionAndAdminAlwaysWins() {
        val limits = setOf(Access.tab("xtream", "Live TV"), Access.TORRENTS)
        val hidden = Access.effective(emptySet(), limits, setOf(Access.tab("xtream", "Movies")))
        assertEquals(setOf("Live TV", "Movies"), Access.blocked(hidden, "xtream"))
        assertTrue(Access.blocked(hidden, "stalker").isEmpty())
        assertTrue(Access.TORRENTS in hidden)
        assertEquals(limits, Access.effective(emptySet(), limits, emptySet()))
    }

    @Test fun shrinkingAdminPermissionsNeverRestoresAnAdminHiddenTab() {
        val limits = Access.tabs("xtream").drop(1).map { Access.tab("xtream", it) }.toSet()
        assertEquals(limits, Access.effective(emptySet(), limits, setOf(Access.tab("xtream", "Home"))))
    }

    @Test fun hiddenChannelsLeaveHistorySearchAndPlaybackButCanBeRestored() {
        val channel = MediaItem("1", "News", null, null, searchResultType = SearchContentType.LIVE_TV)
        val movie = channel.copy(searchResultType = SearchContentType.MOVIES)
        for (type in PortalType.entries) {
            val state = NikTvState(savedProfile = PortalProfile("Portal", "https://fixture.invalid", "", portalType = type),
                blockedTabs = setOf("Live TV"), categories = listOf(Category("1", "News", CatalogType.LIVE_TV)),
                favorites = listOf(FavoriteItem(FavoriteKind.CHANNEL, channel)),
                recentlyPlayed = listOf(RecentItem(FavoriteKind.CHANNEL, channel)),
                searchResults = listOf(channel, movie),
                nowPlaying = PlayingMedia(channel, "https://fixture.invalid/video", CatalogType.LIVE_TV))
            val projection = XtreamContentProjection()
            val visible = projection.project(state)
            assertTrue(visible.categories.isEmpty() && visible.favorites.isEmpty() && visible.recentlyPlayed.isEmpty())
            assertNull(visible.nowPlaying)
            assertEquals(listOf(movie), visible.searchResults)
            assertEquals(2, projection.project(state.copy(blockedTabs = emptySet())).searchResults.size)
        }
    }

    @Test fun globalSearchSkipsBlockedRequestsEvenWithOlderCheckpoints() {
        for (checkpoint in listOf(null, GlobalSearchPager().snapshot())) {
            val pager = GlobalSearchPager(checkpoint = checkpoint, blockedTabs = setOf("Live TV"))
            assertEquals(setOf(SearchContentType.SERIES, SearchContentType.MOVIES), pager.snapshot().pending.map { it.type }.toSet())
        }
    }

    @Test fun torrentLibraryAndHomeUseTheSameRestrictions() {
        val show = TorrentLibraryEntry("show", title = "Show", series = true)
        val film = TorrentLibraryEntry("film", title = "Movie")
        val state = TorrentPortalState(library = TorrentLibraryState(listOf(show, film), listOf(show, film)))
        val result = state.visibleFor(setOf("Series"))
        assertTrue(result.homeData.shelves.none { it.section.series })
        assertEquals(listOf(film), result.library.saved)
        assertEquals(listOf(film), result.library.continueWatching)
        assertSame(state, state.visibleFor(emptySet()))
    }
}
