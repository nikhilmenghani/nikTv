package com.nikhil.niktv.ui

import org.junit.Assert.*
import org.junit.Test

class SettingsSearchIndexTest {
    @Test fun idsAreDeterministicAndScopedToTheOwningPage() {
        assertEquals(settingsSearchId(SettingsPage.PLAYBACK, "Playback engine"),
            settingsSearchId(SettingsPage.PLAYBACK, "  PLAYBACK-engine "))
        assertNotEquals(settingsSearchId(SettingsPage.PLAYBACK, "View logs"),
            settingsSearchId(SettingsPage.DIAGNOSTICS, "View logs"))
    }

    @Test fun breadcrumbsDescribeTheFullNestedRoute() {
        val entry = SettingsSearchEntry("logs", "View logs", SettingsPage.DIAGNOSTICS)
        assertEquals("App & updates › Diagnostics", entry.breadcrumb)
        val source = SettingsSearchEntry("source", "Base URL", SettingsPage.TORRENT_SOURCES)
        assertEquals("Library & backup › Search & refresh › Torrent sources", source.breadcrumb)
    }

    @Test fun blankPunctuationAndUnknownQueriesHaveNoMatches() {
        val entries = settingsSearchEntries(hasPortal = true, debug = false)
        assertTrue(searchSettings(entries, "  ").isEmpty())
        assertTrue(searchSettings(entries, "& - ?").isEmpty())
        assertTrue(searchSettings(entries, "unobtainium").isEmpty())
    }

    @Test fun titlesAreCaseAndAccentInsensitiveAndRankAheadOfAliasOnlyMatches() {
        val entries = listOf(
            SettingsSearchEntry("alias", "Screen settings", SettingsPage.DISPLAY, listOf("brightness")),
            SettingsSearchEntry("prefix", "Brightness mode", SettingsPage.DISPLAY),
            SettingsSearchEntry("exact", "Brightness", SettingsPage.DISPLAY)
        )
        assertEquals(listOf("exact", "prefix", "alias"), searchSettings(entries, " BRÍGHTNESS ").map { it.id })
    }

    @Test fun usefulAliasesFindActualControlsAcrossNestedPages() {
        val entries = settingsSearchEntries(hasPortal = true, debug = false)
        assertEquals("Playback engine", searchSettings(entries, "decoder").first().title)
        assertEquals("Keep screen awake", searchSettings(entries, "screen timeout").first().title)
        assertEquals("Include URLs & credentials", searchSettings(entries, "unmask").first().title)
        assertTrue(searchSettings(entries, "mytorrentclub").any { it.page == SettingsPage.TORRENT_SOURCES })
        assertTrue(searchSettings(entries, "automatic backup").any { it.page == SettingsPage.BACKUP_DESTINATION })
    }

    @Test fun everyQueryTermMustMatchAndResultOrderIsStable() {
        val entries = settingsSearchEntries(hasPortal = true, debug = false)
        val results = searchSettings(entries, "playback decoder")
        assertEquals(listOf("Playback engine"), results.map { it.title })
        assertEquals(searchSettings(entries, "authentication"), searchSettings(entries.reversed(), "authentication"))
        assertTrue(searchSettings(entries, "decoder unobtainium").isEmpty())
    }

    @Test fun portalAndDebugVisibilityDoNotLeakUnavailableTargets() {
        val basic = settingsSearchEntries(hasPortal = false, debug = false)
        assertTrue(basic.none { it.page == SettingsPage.CONNECTION })
        assertTrue(basic.none { it.title == "Initial category load" })
        assertTrue(basic.none { it.title == "Manual pull only (debug)" })
        val configured = settingsSearchEntries(hasPortal = true, debug = true)
        assertTrue(configured.any { it.title == "Renew expired sessions automatically" })
        assertTrue(configured.any { it.title == "Manual pull only (debug)" })
    }

    @Test fun hiddenAndContextDependentRoutesAreNotSearchShortcuts() {
        val forbidden = setOf(SettingsPage.CATALOG_BACKUP, SettingsPage.CATALOG_TRANSFER_PROGRESS,
            SettingsPage.PROFILE_DETAILS, SettingsPage.VIEWER_PORTALS, SettingsPage.PARENTAL, SettingsPage.XTREAM_CONTENT)
        val entries = settingsSearchEntries(hasPortal = true, debug = true)
        assertTrue(entries.none { it.page in forbidden })
        assertTrue(searchSettings(entries, "pinch to zoom").any { it.page == SettingsPage.PROFILES })
    }

    @Test fun indexContainsUniqueLabelsOnlyAndDoesNotInventDynamicPreferenceValues() {
        val entries = settingsSearchEntries(hasPortal = true, debug = true)
        assertEquals(entries.size, entries.map { it.id }.distinct().size)
        assertTrue(entries.all { it.id.isNotBlank() && it.title.isNotBlank() && it.breadcrumb.isNotBlank() })
        assertTrue(entries.filterNot { it.id.startsWith("page:") }.all { it.id == settingsSearchId(it.page, it.title) })
        assertFalse(entries.any { it.title.contains("https://") || it.title.contains("ghp_") })
    }
}
