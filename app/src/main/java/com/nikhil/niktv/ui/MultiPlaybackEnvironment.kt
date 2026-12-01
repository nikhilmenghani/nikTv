package com.nikhil.niktv.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.nikhil.niktv.model.Category
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.PlayingMedia
import com.nikhil.niktv.model.PortalCatalogPage

/** Browse and resolve through the existing portal owner, never a second authentication client. */
internal class MultiPlaybackEnvironment(
    val categories: suspend () -> List<Category>,
    val channels: suspend (Category, Int) -> PortalCatalogPage,
    val resolveChannel: suspend (MediaItem) -> PlayingMedia,
    val resolveMedia: suspend (PlayingMedia, MediaItem) -> PlayingMedia = { _, item -> resolveChannel(item) },
    val saveCombination: suspend (com.nikhil.niktv.model.SavedPlaybackCombination, PlayingMedia) -> Unit = { _, _ -> error("Saving is unavailable") },
    val reportProgress: ((PlayingMedia, Long, Long) -> Unit)? = null
)
internal val LocalMultiPlaybackEnvironment = staticCompositionLocalOf<MultiPlaybackEnvironment?> { null }

/** Bounded, local still for a paused return; never serialized or synced. */
internal val LocalPausedMultiPlaybackPreview = staticCompositionLocalOf<android.graphics.Bitmap?> { null }
