package com.nikhil.niktv.model

import org.junit.Assert.*
import org.junit.Test

class KnownPortalSearchItemsTest {
    private val hindi = MediaItem("hindi", "Avengers: Age of Ultron (Hindi-Amazon Prime) - HINDI | ENGLISH DUBB MOVIES", null, null)
    private val english = hindi.copy(id = "english", title = "Avengers: Age of Ultron (English)")
    @Test fun partialTitleFindsHindiAndEnglishKnownProviderVersions() {
        val recent = RecentItem(FavoriteKind.MOVIE, hindi, profileKey = "stalker")
        val favorite = FavoriteItem(FavoriteKind.MOVIE, english, profileKey = "stalker")
        val items = knownPortalSearchItems("stalker", SearchContentType.MOVIES, listOf(recent), listOf(favorite))
        assertEquals(listOf(hindi, english), items.filter { it.title.matchesTitleKeywords("age of ultron") })
    }
    @Test fun anotherPortalOrTypeCannotLeakIntoResults() {
        val rows = listOf(RecentItem(FavoriteKind.MOVIE, hindi, profileKey = "stalker"),
            RecentItem(FavoriteKind.MOVIE, english, profileKey = "xtream"),
            RecentItem(FavoriteKind.SERIES, english.copy(id = "show"), profileKey = "stalker"))
        assertEquals(listOf(hindi), knownPortalSearchItems("stalker", SearchContentType.MOVIES, rows, emptyList()))
        assertTrue(knownPortalSearchItems(null, SearchContentType.MOVIES, rows, emptyList()).isEmpty())
    }
    @Test fun knownItemsDeduplicateProviderIdsAndExcludePublicTmdbTiles() {
        val recent = RecentItem(FavoriteKind.MOVIE, hindi, profileKey = "stalker")
        val saved = FavoriteItem(FavoriteKind.MOVIE, hindi, profileKey = "stalker")
        assertEquals(listOf(hindi), knownPortalSearchItems("stalker", SearchContentType.MOVIES,
            listOf(recent, recent.copy(media = hindi.copy(id = "tmdb-movie:998"))),
            listOf(saved, saved.copy(media = english, source = FavoriteSource.TMDB))))
    }
}
