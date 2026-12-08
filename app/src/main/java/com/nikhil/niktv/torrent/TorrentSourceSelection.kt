package com.nikhil.niktv.torrent

/** A recommendation from listing metadata, not a promise that peers are reachable. */
internal fun rankedTorrentPlaybackSources(rows: List<TorrentSource>): List<TorrentSource> = rows.sortedWith(
    compareByDescending<TorrentSource> { it.playable && it.kind == TorrentContentKind.VIDEO }
        .thenByDescending { it.addon?.url != null }
        .thenByDescending { when { it.seeders >= 20 -> 3; it.seeders >= 5 -> 2; it.seeders > 0 -> 1; it.seeders < 0 -> 0; else -> -1 } }
        .thenBy { it.seasonPack }
        .thenByDescending { it.quality?.removeSuffix("p")?.toIntOrNull() ?: 0 }
        .thenByDescending { it.seeders }
        .thenBy { it.sizeBytes.takeIf { bytes -> bytes > 0 } ?: Long.MAX_VALUE }
        .thenBy { it.key }
)

internal fun recommendedTorrentPlaybackSource(rows: List<TorrentSource>): TorrentSource? =
    rankedTorrentPlaybackSources(rows).firstOrNull { it.playable && it.kind == TorrentContentKind.VIDEO }
