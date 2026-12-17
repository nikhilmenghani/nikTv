package com.nikhil.niktv.sports

internal data class SportsChannelEntry(val category: SportsCategory? = null, val channel: SportsChannel? = null) {
    val key get() = category?.id ?: requireNotNull(channel).key
}
internal fun sportsChannelShelf(title: String): String {
    val text = title.lowercase()
    return when {
        listOf("cricket", "sports", "sport", "football", "soccer").any { it in text } -> "Sports channels"
        listOf("movie", "cinema", "entertainment", "series", "drama").any { it in text } -> "Movies & entertainment"
        listOf("news", "business").any { it in text } -> "News"
        listOf("kids", "cartoon", "children", "animation").any { it in text } -> "Kids"
        listOf("discovery", "documentary", "nature", "science").any { it in text } -> "Discovery & learning"
        listOf("devotional", "religion", "spiritual").any { it in text } -> "Devotional"
        else -> "More channels"
    }
}
internal fun sportsChannelSections(categories: List<SportsCategory>, favourites: List<SportsChannel>): List<SportsRowSection<SportsChannelEntry>> = buildList {
    if (favourites.isNotEmpty()) add(SportsRowSection("Pinned channels", favourites.map { SportsChannelEntry(channel = it) }))
    val grouped = categories.groupBy { sportsChannelShelf(it.title) }
    for (title in listOf("Sports channels", "Movies & entertainment", "News", "Kids", "Discovery & learning", "Devotional", "More channels")) {
        grouped[title]?.let { add(SportsRowSection(title, it.map { SportsChannelEntry(category = it) })) }
    }
}
