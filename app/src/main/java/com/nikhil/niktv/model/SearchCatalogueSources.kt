package com.nikhil.niktv.model

internal val MediaItem.hasSearchCategory: Boolean get() = !portalCategoryId.isNullOrBlank() && portalCategoryId != "*"

internal fun MediaItem.withSearchCategory(category: String): MediaItem =
    if (!hasSearchCategory && category.isNotBlank() && category != "*")
        copy(portalCategoryId = category) else this

/** IDs/categories can overlap across providers; never borrow another profile's rows. */
internal fun BrowseCatalogCache?.searchItemsForProfile(profileKey: String?, category: String): List<MediaItem> {
    if (this == null || profileKey == null || this.profileKey != profileKey) return emptyList()
    return if (category == "*") itemsByCategory.flatMap { (id, rows) -> rows.map { it.withSearchCategory(id) } }
        else itemsByCategory[category].orEmpty().map { it.withSearchCategory(category) }
}
