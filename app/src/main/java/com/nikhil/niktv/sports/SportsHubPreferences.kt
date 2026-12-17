package com.nikhil.niktv.sports

import android.content.Context
import com.nikhil.niktv.data.*

internal object SportsHubPreferences {
    const val DOMAIN = "sports_hub_v1"
    fun allowed(hidden: Set<String>): Set<SportsCatalogueSource> = SportsCatalogueSource.entries.filterTo(linkedSetOf()) {
        when (it) { SportsCatalogueSource.CRICFY -> ProfilePortalAccess.SPORTS; SportsCatalogueSource.PLAYFY -> ProfilePortalAccess.PLAYFY; SportsCatalogueSource.FLIXQUEST_LIVE -> ProfilePortalAccess.FLIXQUEST_LIVE } !in hidden
    }
    fun choose(allowed: Set<SportsCatalogueSource>, preferred: Set<SportsCatalogueSource>): Set<SportsCatalogueSource> =
        setOfNotNull(allowed.firstOrNull { it in preferred } ?: allowed.firstOrNull())

    fun selected(context: Context, owner: UserScope?): Set<SportsCatalogueSource> =
        UserProfilePreferences.get(context, DOMAIN, owner = owner).getStringSet("sources", emptySet()).orEmpty()
            .mapNotNullTo(linkedSetOf()) { name -> SportsCatalogueSource.entries.firstOrNull { it.name == name } }
    fun save(context: Context, owner: UserScope?, selected: Set<SportsCatalogueSource>) {
        UserProfilePreferences.get(context, DOMAIN, owner = owner).edit().putStringSet("sources", selected.mapTo(mutableSetOf()) { it.name }).apply()
    }
}
