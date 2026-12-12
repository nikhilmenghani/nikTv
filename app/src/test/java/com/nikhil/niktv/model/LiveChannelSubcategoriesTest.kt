package com.nikhil.niktv.model

import org.junit.Assert.*
import org.junit.Test

class LiveChannelSubcategoriesTest {
    private val english = Category("22", "INDIA | ENGLISH MOVIES", CatalogType.LIVE_TV)
    private val collection = Category("@collection:LANGUAGE:English:hash", "English", CatalogType.LIVE_TV)
    private fun item(name: String) = MediaItem(name, name, null, null)
    @Test fun channelIdentityWinsOverMixedProviderFolders() {
        mapOf("STAR MOVIE" to LiveChannelSubcategory.MOVIES, "CNN" to LiveChannelSubcategory.NEWS,
            "TLC" to LiveChannelSubcategory.DOCUMENTARIES, "COLORS INFINITY" to LiveChannelSubcategory.ENTERTAINMENT,
            "Nick Hindi" to LiveChannelSubcategory.KIDS, "Aastha" to LiveChannelSubcategory.DEVOTIONAL,
            "Willow HD" to LiveChannelSubcategory.CRICKET).forEach { (name, expected) ->
            assertEquals(name, expected, LiveChannelSubcategories.classify(item(name), english))
        }
        assertEquals(LiveChannelSubcategory.MOVIES, LiveChannelSubcategories.classify(item("Unknown network"), english))
        assertEquals(LiveChannelSubcategory.OTHER, LiveChannelSubcategories.classify(item("Unknown network"), null))
        assertEquals(LiveChannelSubcategory.NEWS, LiveChannelSubcategories.classify(item("CNN").copy(description = "Live cricket movie cartoon"), english))
    }
    @Test fun everyGroupingAndRawCategoryCanHideTypesWithStableMembershipIdentity() {
        for (mode in listOf(CategoryBrowseMode.LANGUAGE, CategoryBrowseMode.REGION, CategoryBrowseMode.TOPIC,
            CategoryBrowseMode.SERVICE, CategoryBrowseMode.QUALITY)) {
            val raw = Category("1", "INDIA | ENGLISH NEWS BBC HD", CatalogType.LIVE_TV)
            val group = CategoryOrganization.organize(listOf(raw), mode).first()
            val excluded = mapOf(LiveChannelSubcategories.scope(group) to setOf("NEWS"))
            assertTrue(mode.name, LiveChannelSubcategories.hidden(LiveChannelSubcategory.NEWS, raw, collection, excluded))
            assertTrue(LiveChannelSubcategories.hidden(LiveChannelSubcategory.NEWS, raw, group.copy(id = group.id.substringBeforeLast(':') + ":newhash"), excluded))
            assertFalse(LiveChannelSubcategories.hidden(LiveChannelSubcategory.MOVIES, raw, group, excluded))
        }
        assertTrue(LiveChannelSubcategories.hidden(LiveChannelSubcategory.NEWS, english, collection,
            mapOf("category:22" to setOf("NEWS"))))
        assertFalse(LiveChannelSubcategories.hidden(LiveChannelSubcategory.OTHER, english, collection, emptyMap()))
    }
    @Test fun bilingualSourceRemainsWhenOneLanguagePermitsIt() {
        val source = english.copy(title = "HINDI | ENGLISH")
        val rawView = source
        val excluded = mapOf(LiveChannelSubcategories.languageScope("English") to setOf("NEWS"))
        assertFalse(LiveChannelSubcategories.hidden(LiveChannelSubcategory.NEWS, source, rawView, excluded))
        assertTrue(LiveChannelSubcategories.hidden(LiveChannelSubcategory.NEWS, source, rawView,
            excluded + (LiveChannelSubcategories.languageScope("Hindi") to setOf("NEWS"))))
    }
    @Test fun configurationIncludesEveryProviderCategoryAndGrouping() {
        val groups = LiveChannelSubcategories.configurationGroups(listOf(english))
        assertFalse(groups.any { '\uFFFD' in it.title })
        assertTrue(groups.any { it.id == english.id })
        assertTrue(groups.any { it.id.startsWith("@collection:LANGUAGE:") })
        assertTrue(groups.any { it.id.startsWith("@collection:REGION:") })
        assertTrue(groups.any { it.id.startsWith("@collection:TOPIC:") })
        assertEquals(groups.size, groups.map(LiveChannelSubcategories::scope).distinct().size)
    }

    @Test fun sharedLabelCacheDoesNotLeakCategoryOrCollectionRules() {
        val sameLabel = english.copy(id = "23")
        val anotherGroup = collection.copy(id = "@collection:QUALITY:HD:hash")
        val visibility = LiveChannelSubcategories.Visibility(mapOf(
            "category:22" to setOf("NEWS"),
            "@collection:QUALITY:HD" to setOf("KIDS"),
            "@collection:REGION:India" to setOf("MOVIES"),
            "@collection:LANGUAGE:English" to setOf("SPORTS")
        ))
        assertTrue(visibility.hidden(LiveChannelSubcategory.MOVIES, english, collection))
        assertTrue(visibility.hidden(LiveChannelSubcategory.NEWS, english, collection))
        assertFalse(visibility.hidden(LiveChannelSubcategory.NEWS, sameLabel, collection))
        assertTrue(visibility.hidden(LiveChannelSubcategory.SPORTS, sameLabel, anotherGroup))
        assertTrue(visibility.hidden(LiveChannelSubcategory.KIDS, english, anotherGroup))
        assertFalse(visibility.hidden(LiveChannelSubcategory.KIDS, english, collection))
        assertFalse(visibility.hidden(LiveChannelSubcategory.MOVIES, english.copy(title = "US | MOVIES"), collection))
        assertFalse(LiveChannelSubcategories.Visibility(mapOf("category:22" to emptySet())).active)
    }
}
