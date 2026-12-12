package com.nikhil.niktv.model

import java.util.Locale

/** Stable programme types, independent of the currently airing EPG title. */
enum class LiveChannelSubcategory(val label: String) {
    MOVIES("Movies"), ENTERTAINMENT("Series & entertainment"), NEWS("News"),
    DOCUMENTARIES("Discovery & documentaries"), KIDS("Cartoons & kids"),
    DEVOTIONAL("Devotional"), CRICKET("Sports · Cricket"), SPORTS("Sports · Other"),
    MUSIC("Music"), OTHER("Unclassified")
}

object LiveChannelSubcategories {
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private fun normalize(value: String) = value.uppercase(Locale.ROOT)
        .replace(separators, " ").trim()
    private val patterns = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private fun has(value: String, words: String) = patterns.getOrPut(words) {
        Regex("(?<![\\p{L}\\p{N}])(?:$words)(?![\\p{L}\\p{N}])")
    }.containsMatchIn(value)

    fun classify(item: MediaItem, source: Category?): LiveChannelSubcategory {
        val name = normalize(item.title)
        // Recognizable channel identity takes precedence over a broad provider
        // folder: TLC/CNN/Colors Infinity can all appear in English Movies.
        return when {
            has(name, "NEWS|CNN|CNBC|MSNBC|BLOOMBERG|EURONEWS|WION|AAJ TAK|NDTV|TIMES NOW|REPUBLIC|GEO NEWS|ARY NEWS|GNN|SAMAA|DUNYA") -> LiveChannelSubcategory.NEWS
            has(name, "WILLOW|CRICKET|FOX CRIC|SKY SPORTS CRIC|TEN CRICKET|PTV SPORTS|GEO SUPER|A SPORTS") -> LiveChannelSubcategory.CRICKET
            has(name, "STAR SPORTS [123]|SONY (?:SPORTS |TEN )?[135]|TEN [135]|DD SPORTS|ASTRO CRICKET") -> LiveChannelSubcategory.CRICKET
            has(name, "SPORTS?|ESPN|TENNIS|GOLF|RACING|F1|FOOTBALL|SOCCER|NBA|NFL|MLB|WWE|UFC") -> LiveChannelSubcategory.SPORTS
            has(name, "AASTHA|ASTHA|SANSKAR|BHAKTI|BHAJAN|JINVANI|SADHNA|DARSHAN|RELIGIOUS|ISLAM|MADANI|QTV|PAIGHAM|GOD TV|DAYSTAR|ISAAC|NOOR TV|PEACE TV|HIDAYAT") -> LiveChannelSubcategory.DEVOTIONAL
            has(name, "KIDS|CARTOON|NICK(?:ELODEON|TOONS)?|NICK JR|CBEEBIES|CBBC|DISNEY|BOOMERANG|POGO|HUNGAMA|SONY YAY|TINY POP|BABY TV") -> LiveChannelSubcategory.KIDS
            has(name, "DISCOVERY|TLC|ANIMAL PLANET|NATIONAL GEO(?:GRAPHIC)?|NAT GEO|NATGEO|HISTORY|BBC EARTH|LOVE NATURE|SMITHSONIAN|SCIENCE|INVESTIGATION|DOCUMENTAR(?:Y|IES)") -> LiveChannelSubcategory.DOCUMENTARIES
            has(name, "MUSIC|SINGERS?|SONGS?|MTV|VH1|9XM|B4U MUSIC|ZING|ZOOM") -> LiveChannelSubcategory.MUSIC
            has(name, "MOVIES?|CINEMA|FILM|HBO|STARZ|SONY PIX|SONY MAX|STAR GOLD|PICTURE|TCM") -> LiveChannelSubcategory.MOVIES
            has(name, "SERIES|WEBSERIES|ENTERTAINMENT|COLORS|SONY SAB|SONY TV|SONY SET|STAR PLUS|STAR BHARAT|ZEE TV|UTSAV PLUS|COMEDY CENTRAL|FX|FXX|BBC|ITV|HUM|ARY DIGITAL|GEO TV") -> LiveChannelSubcategory.ENTERTAINMENT
            else -> fromCategory(source)
        }
    }

    private fun fromCategory(source: Category?): LiveChannelSubcategory {
        val title = normalize(source?.title.orEmpty())
        return when {
            has(title, "NEWS") -> LiveChannelSubcategory.NEWS
            has(title, "CRICKET") -> LiveChannelSubcategory.CRICKET
            has(title, "SPORTS?|EPL|NFL|NBA|MLB|UFC|WWE") -> LiveChannelSubcategory.SPORTS
            has(title, "KIDS|CARTOON|CHILDREN") -> LiveChannelSubcategory.KIDS
            has(title, "DOCUMENTAR(?:Y|IES)|DISCOVERY|HISTORY") -> LiveChannelSubcategory.DOCUMENTARIES
            has(title, "RELIGIOUS|ISLAMIC|CHRISTIAN|DEVOTIONAL") -> LiveChannelSubcategory.DEVOTIONAL
            has(title, "MUSIC|SINGERS?|SONGS?") -> LiveChannelSubcategory.MUSIC
            has(title, "MOVIES?|CINEMA") -> LiveChannelSubcategory.MOVIES
            has(title, "SERIES|DRAMA|ENTERTAINMENT|REALITY") -> LiveChannelSubcategory.ENTERTAINMENT
            else -> LiveChannelSubcategory.OTHER
        }
    }

    /** Collection hashes change with membership; a saved preference must not. */
    fun scope(category: Category): String = if (category.id.startsWith("@collection:"))
        category.id.substringBeforeLast(':') else "category:${category.id}"

    fun languageScope(label: String) = "@collection:LANGUAGE:$label"

    fun hidden(type: LiveChannelSubcategory, source: Category?, collection: Category,
        excluded: Map<String, Set<String>>): Boolean = Visibility(excluded).hidden(type, source, collection)

    /** One rule set per visibility snapshot. Thousands of channels can share the same
     * source, so resolve its label groups once, and only for modes with actual rules. */
    internal class Visibility(exclusions: Map<String, Set<String>>) {
        private val excluded = exclusions.filterValues { it.isNotEmpty() }
        val active get() = excluded.isNotEmpty()
        private val modes = listOf(CategoryBrowseMode.LANGUAGE, CategoryBrowseMode.REGION,
            CategoryBrowseMode.TOPIC, CategoryBrowseMode.SERVICE, CategoryBrowseMode.QUALITY)
            .filter { mode -> excluded.keys.any { it.startsWith("@collection:${mode.name}:") } }
        private val hiddenByTitle = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

        fun hidden(type: LiveChannelSubcategory, source: Category?, collection: Category): Boolean {
            if (!active) return false
            if (type.name in excluded["@collection:COLLECTIONS:All channels"].orEmpty()) return true
            if (type.name in excluded[scope(collection)].orEmpty()) return true
            if (source == null) return false
            if (type.name in excluded[scope(source)].orEmpty()) return true
            if (modes.isEmpty()) return false
            return type.name in hiddenByTitle.getOrPut(source.title) {
                buildSet {
                    for (mode in modes) {
                        // A bilingual source stays visible if either language permits it.
                        val groups = CategoryOrganization.labels(source, mode)
                            .map { excluded["@collection:${mode.name}:$it"].orEmpty() }
                        groups.firstOrNull()?.forEach { name -> if (groups.all { name in it }) add(name) }
                    }
                }
            }
        }
    }

    fun configurationGroups(categories: List<Category>): List<Category> =
        listOf(CategoryBrowseMode.COLLECTIONS, CategoryBrowseMode.LANGUAGE, CategoryBrowseMode.REGION,
            CategoryBrowseMode.TOPIC, CategoryBrowseMode.SERVICE, CategoryBrowseMode.QUALITY).flatMap { mode ->
            CategoryOrganization.organize(categories, mode)
                .filter { mode != CategoryBrowseMode.COLLECTIONS || it.id.startsWith("@collection:COLLECTIONS:") }
                .map { it.copy(title = "${mode.label} · ${it.title}") }
        } + categories.map { it.copy(title = "Provider category · ${it.title}") }
}
