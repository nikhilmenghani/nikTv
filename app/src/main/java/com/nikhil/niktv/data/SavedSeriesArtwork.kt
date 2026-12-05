package com.nikhil.niktv.data

import com.nikhil.niktv.model.MediaItem

/** Presentation enrichment must survive saving/sync without changing the IPTV playback identity. */
internal fun MediaItem.withSavedSeriesArtwork(series: TmdbSeries): MediaItem = copy(
    externalTmdbId = series.id,
    logo = series.posterUrl ?: series.backdropUrl ?: logo
)
