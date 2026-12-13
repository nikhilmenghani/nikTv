package com.nikhil.niktv.data

import com.nikhil.niktv.model.MediaItem
import kotlinx.serialization.Serializable

@Serializable
internal data class EpisodeDownloadSelection(val season: Int, val fromEpisode: Int? = null, val numbers: List<Int> = emptyList()) {
    init {
        require(season >= 0)
        require((fromEpisode != null && fromEpisode > 0 && numbers.isEmpty()) ||
            (fromEpisode == null && numbers.isNotEmpty() && numbers.all { it > 0 }))
    }
    fun select(rows: List<MediaItem>): List<MediaItem> {
        val wanted = numbers.toSet()
        val selected = rows.filter { it.seasonNumber == season && it.episodeNumber?.let { n ->
            if (fromEpisode != null) n >= fromEpisode else n in wanted
        } == true }
        require(selected.isNotEmpty()) { "No matching episodes are available in Season $season." }
        if (fromEpisode == null) {
            val missing = wanted - selected.mapNotNull { it.episodeNumber }.toSet()
            require(missing.isEmpty()) { "Episodes ${missing.sorted().joinToString()} are not available in Season $season." }
        }
        return selected
    }
}

internal fun parseEpisodeDownloadSelection(season: Int, input: String): EpisodeDownloadSelection {
    require(input.length in 1..2000) { "Enter episode numbers or ranges, for example 23-27,29,30." }
    val numbers = sortedSetOf<Int>()
    input.split(',').forEach { token ->
        val match = Regex("\\s*(\\d+)\\s*(?:-\\s*(\\d+)\\s*)?").matchEntire(token)
        require(match != null) { "Use episode numbers and ascending ranges, for example 23-27,29,30." }
        val start = match.groupValues[1].toIntOrNull()
        val end = if (match.groupValues[2].isEmpty()) start else match.groupValues[2].toIntOrNull()
        require(start != null && end != null && start > 0 && end >= start && end - start < 10000) { "Enter a valid ascending episode range." }
        numbers.addAll(start..end)
        require(numbers.size <= 10000) { "Choose up to 10,000 episodes at a time." }
    }
    return EpisodeDownloadSelection(season, numbers = numbers.toList())
}
