package com.nikhil.niktv.sports

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Test

/** Pure fixtures: no provider or credential requests. */
class SportsUnifiedRepositoryTest {
    private class Source(val slug: String) : SportsCatalogueRepository {
        override val transport = SportsTransport { _, _ -> error("Network must not be used") }
        override val servers = MutableStateFlow(SportsServersState())
        var eventsCalls = 0; var categoryCalls = 0; var channelCalls = 0; var filterCalls = 0
        var detailCalls = mutableListOf<String>()
        var failure: Exception? = null
        var rows = listOf(SportsChannel("one", "Willow", slug, group = "Cricket", direct = SportsStream(
            "https://fixture.invalid/live.mpd", "HD", headers = mapOf("Referer" to "https://fixture.invalid"), drmType = "clearkey", drmLicense = "00:11")))
        override suspend fun events(refresh: Boolean): List<SportsEvent> {
            eventsCalls++; delay(5); failure?.let { throw it }
            return listOf(SportsEvent("one", "India vs Pakistan", slug, "Cricket", "Test", "", "India", "Pakistan", null, null, emptyList()))
        }
        override suspend fun eventFilters(refresh: Boolean): List<SportsEventFilter> { filterCalls++; error("Use fetched events") }
        override suspend fun categories(refresh: Boolean): List<SportsCategory> { categoryCalls++; failure?.let { throw it }; return listOf(SportsCategory(slug, "Sports")) }
        override suspend fun channels(category: SportsCategory, refresh: Boolean): List<SportsChannel> { channelCalls++; failure?.let { throw it }; return rows }
        override suspend fun detail(slug: String, refresh: Boolean): SportsChannelDetail { detailCalls.add(slug); return SportsChannelDetail(streams = listOf(rows.single().direct!!), related = rows) }
        override suspend fun checkServers() = Unit
        override suspend fun selectServer(base: String?) = Unit
    }
    private fun fixtures() = linkedMapOf(SportsCatalogueSource.CRICFY to Source("cricket"),
        SportsCatalogueSource.PLAYFY to Source("playfy-cricket"), SportsCatalogueSource.FLIXQUEST_LIVE to Source("fql-awash-cricket"))

    @Test fun newScreenReusesListingsWithoutExtendingExpiryOrSharingPlaybackLinks() = runBlocking {
        var now = 10_000L
        val cache = SportsTileCache { now }
        val sources = fixtures()
        val first = SportsUnifiedRepository(sources, cache) { sources.keys }
        val second = SportsUnifiedRepository(sources, cache) { sources.keys }
        val pending = async { first.events() }
        assertEquals(second.events(), pending.await())
        assertTrue(sources.values.all { it.eventsCalls == 1 })
        now += 119_999
        assertEquals(3, second.events().size)
        assertEquals(10_000L, second.lastFetch(SportsTab.EVENTS))
        assertTrue(sources.values.all { it.eventsCalls == 1 })
        now++
        first.events()
        assertTrue(sources.values.all { it.eventsCalls == 2 })
        second.events(true)
        assertTrue(sources.values.all { it.eventsCalls == 3 })
        first.detail("cricket"); second.detail("cricket")
        assertEquals(2, sources.getValue(SportsCatalogueSource.CRICFY).detailCalls.size)
        val other = SportsUnifiedRepository(sources) { sources.keys }
        other.events()
        assertTrue(sources.values.all { it.eventsCalls == 4 })
    }

    @Test fun oldLiveTilesAreNotReturnedIndefinitelyWhenOffline() = runBlocking {
        var now = 1L
        val sources = fixtures()
        val hub = SportsUnifiedRepository(sources, SportsTileCache { now }) { sources.keys }
        hub.events()
        sources.values.forEach { it.failure = IllegalStateException() }
        now += 121_000
        assertEquals(3, hub.events().size)
        assertEquals(sources.keys, hub.failures.value.keys)
        now += 600_000
        try { hub.events(); fail("Do not show expired live events") } catch (_: SportsException) { }
        Unit
    }

    @Test fun onePermittedProviderLoadsAndSwitchingBackUsesFreshCache() = runBlocking {
        val sources = fixtures()
        var active = SportsHubPreferences.choose(sources.keys, emptySet())
        val hub = SportsUnifiedRepository(sources) { active }
        assertEquals("CRICFY", hub.events().single().catalogue)
        active = SportsHubPreferences.choose(sources.keys, setOf(SportsCatalogueSource.PLAYFY))
        assertEquals("PLAYFY", hub.events().single().catalogue)
        active = SportsHubPreferences.choose(sources.keys - SportsCatalogueSource.PLAYFY, active)
        assertEquals("CRICFY", hub.events().single().catalogue)
        assertEquals(listOf(1, 1, 0), sources.values.map { it.eventsCalls })
        hub.events(true)
        assertEquals(listOf(2, 1, 0), sources.values.map { it.eventsCalls })
        assertTrue(SportsHubPreferences.choose(emptySet(), active).isEmpty())
    }

    @Test fun allSourcesKeepTheirIdentityAndDoNotRefetchFilters() = runBlocking {
        val sources = fixtures(); val hub = SportsUnifiedRepository(sources) { sources.keys }
        val events = hub.events()
        assertEquals(3, events.size)
        assertEquals(sources.keys, events.map { sportsOrigin(it.asChannel()) }.toSet())
        assertEquals(listOf("Cricket"), hub.eventFilters().map { it.title })
        assertTrue(sources.values.all { it.eventsCalls == 1 && it.filterCalls == 0 })
        for (event in events) { val detail = hub.detail(event.slug); assertEquals(event.catalogue, detail.related.single().catalogue) }
        assertTrue(sources.values.all { it.detailCalls == listOf(it.slug) })
    }
    @Test fun aFailedSourceRetainsItsCacheWithoutHidingOtherSources() = runBlocking {
        val sources = fixtures(); val hub = SportsUnifiedRepository(sources) { sources.keys }
        hub.events(); sources.getValue(SportsCatalogueSource.PLAYFY).failure = IllegalStateException("private endpoint")
        assertEquals(3, hub.events(true).size)
        assertEquals(setOf(SportsCatalogueSource.PLAYFY), hub.failures.value.keys)
        assertFalse(hub.failures.value.values.single().contains("private endpoint"))
        sources.getValue(SportsCatalogueSource.PLAYFY).failure = null
        hub.events(true); assertTrue(hub.failures.value.isEmpty())
    }
    @Test fun disabledSourcesNeverFetchAndCannotBeOpenedFromOldFavourites() = runBlocking {
        val sources = fixtures(); var enabled = setOf(SportsCatalogueSource.PLAYFY)
        val hub = SportsUnifiedRepository(sources) { enabled }
        assertEquals(listOf("PLAYFY"), hub.events().map { it.catalogue })
        assertEquals(listOf("PLAYFY"), hub.categories().map { it.catalogue })
        assertEquals(0, sources.getValue(SportsCatalogueSource.CRICFY).eventsCalls)
        assertEquals(0, sources.getValue(SportsCatalogueSource.FLIXQUEST_LIVE).channelCalls)
        enabled = emptySet(); assertTrue(hub.events().isEmpty())
        try { hub.detail("playfy-cricket"); fail("Disabled source must not resolve") } catch (_: SportsException) { }
        assertTrue(sources.getValue(SportsCatalogueSource.PLAYFY).detailCalls.isEmpty())
    }
    @Test fun flixGroupsRefreshOnlyTheirOwningBackendAndKeepPlaybackMetadata() = runBlocking {
        val sources = fixtures(); val hub = SportsUnifiedRepository(sources) { sources.keys }
        val category = hub.categories().single { it.catalogue == "FLIXQUEST_LIVE" }
        val before = sources.values.sumOf { it.categoryCalls }
        val channel = hub.channels(category).single()
        assertEquals("Cricket", category.title); assertEquals("FLIXQUEST_LIVE", channel.catalogue)
        assertEquals("00:11", channel.direct!!.drmLicense)
        assertEquals("https://fixture.invalid", channel.direct.headers["Referer"])
        assertEquals(1, sources.getValue(SportsCatalogueSource.FLIXQUEST_LIVE).channelCalls)
        hub.channels(category, true)
        assertEquals(before, sources.values.sumOf { it.categoryCalls })
        assertEquals(2, sources.getValue(SportsCatalogueSource.FLIXQUEST_LIVE).channelCalls)
        // A restored group has enough identity to load lazily without browsing other providers.
        val restored = SportsUnifiedRepository(sources) { sources.keys }
        assertEquals(listOf(channel), restored.channels(category))
        assertEquals(before, sources.values.sumOf { it.categoryCalls })
    }
    @Test fun cancellationIsNeverReportedAsAnUnavailableProvider() = runBlocking {
        val sources = fixtures(); sources.getValue(SportsCatalogueSource.CRICFY).failure = CancellationException("Leaving page")
        val hub = SportsUnifiedRepository(sources) { setOf(SportsCatalogueSource.CRICFY) }
        try { hub.events(); fail("Cancellation must propagate") } catch (_: CancellationException) { }
        assertTrue(hub.failures.value.isEmpty())
    }
    @Test fun channelShelvesSeparatePinnedAndContentCategories() {
        val favourite = SportsChannel("one", "Willow", "willow")
        val shelves = sportsChannelSections(listOf(SportsCategory("1", "Sports"), SportsCategory("2", "Kids TV"), SportsCategory("3", "News")), listOf(favourite))
        assertEquals(listOf("Pinned channels", "Sports channels", "News", "Kids"), shelves.map { it.title })
        assertEquals(favourite, shelves.first().items.single().channel)
    }
}
