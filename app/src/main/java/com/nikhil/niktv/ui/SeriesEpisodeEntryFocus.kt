package com.nikhil.niktv.ui

internal sealed interface SeriesEpisodeEntryFocus {
    data object Loading : SeriesEpisodeEntryFocus
    data object Back : SeriesEpisodeEntryFocus
    data class Episode(val index: Int, val id: String) : SeriesEpisodeEntryFocus
}

/** A remembered alternate-source ID is not evidence that provider work is still running. */
internal fun seriesEpisodePanelLoading(loading: Boolean, episodeIds: List<String>, target: SeriesEpisodeEntryFocus?): Boolean =
    episodeIds.isEmpty() && (loading || target == SeriesEpisodeEntryFocus.Loading)

/** Select once on entry, or restore the played episode after asynchronous loading. */
internal fun seriesEpisodeEntryFocusTarget(
    episodeIds: List<String>,
    loading: Boolean,
    returningEpisodeId: String?,
    initialEntryPending: Boolean
): SeriesEpisodeEntryFocus? {
    if (returningEpisodeId == null && !initialEntryPending) return null
    val returningIndex = returningEpisodeId?.let(episodeIds::indexOf) ?: -1
    if (returningIndex >= 0) {
        return SeriesEpisodeEntryFocus.Episode(returningIndex, episodeIds[returningIndex])
    }
    // An absent returning episode may still be in the provider response being loaded.
    if (loading && (episodeIds.isEmpty() || returningEpisodeId != null)) {
        return SeriesEpisodeEntryFocus.Loading
    }
    return episodeIds.firstOrNull()?.let { SeriesEpisodeEntryFocus.Episode(0, it) }
        ?: SeriesEpisodeEntryFocus.Back
}

/** A retry keeps its originating tile; Next/Previous must return to the item
 * actually playing instead of the first item used to enter the player. */
internal fun latestPlaybackReturnFocusId(previousOrigin: String?, previousMediaId: String?,
    mediaId: String, requestedOrigin: String = mediaId): String =
    if (previousMediaId == mediaId) previousOrigin ?: requestedOrigin else requestedOrigin

/** Alternate-source IDs need not equal a provider ID. Match only exact episode
 * coordinates from the recorded playback item, never a fuzzy episode title. */
internal fun providerEpisodeReturnFocusId(marker: String?, played: com.nikhil.niktv.model.MediaItem?,
    episodes: List<com.nikhil.niktv.model.MediaItem>): String? {
    if (marker == null || episodes.any { it.id == marker } || played?.id != marker) return marker
    val season = played.seasonNumber ?: return marker
    val number = played.episodeNumber ?: return marker
    return episodes.singleOrNull { it.seasonNumber == season && it.episodeNumber == number }?.id ?: marker
}
