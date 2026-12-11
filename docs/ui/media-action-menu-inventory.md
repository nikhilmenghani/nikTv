# Media action menu inventory

## Presentation and history

Media action sheets show one flat list/grid of applicable actions. They retain compact title-only rows, adaptive balanced columns on wide screens, a scrolling body, explicit Close and Back dismissal, and focus return to the originating tile. There is no category page, breadcrumb or extra submenu selection. Merely focusing an action never searches, plays or downloads anything.

The grouped presentation was introduced by `a24c87c9` ("Unify series details and streamline media action sheets"). Its parent, `f9cdc6fb67821cc8d861e6524122ff936d3c347f`, contains the previous flat presentation. That commit also includes unrelated series, focus and sports improvements; restoring menus must not revert those improvements.

`CategorizedTileActions.kt` retains typed groups as internal caller organization. `flatTileMenuActions` recursively exposes their leaves, preserving order, callbacks and availability. A disabled group disables its leaves. `initialFlatTileMenuAction` prefers the enabled manual server-search action so entering a menu does not start autoplay.

| Action identity | Grouped label | Restored displayed label |
| --- | --- | --- |
| `servers` | Alternate servers | Search alternate sources |
| `moviebox` | MovieBox | Search MovieBox |
| `autoplay` | Play best available | Play from another source |
| `torrents` | Torrent files | Search torrent files |

Manual server lookup keeps its previous **Search alternate sources** label. These source actions remain distinct: manual server lookup, MovieBox catalogue lookup, automatic playback, and torrent lookup. Each is shown only where its callback and media context support it. Empty groups expose no actions.

## Seven affected sheets

### 1. General media tile actions

Implementation: `ModernTileActionsMenu` in `app/src/main/java/com/nikhil/niktv/discovery/components/DiscoveryCatalogComponents.kt`.

All actions below are conditional; an entrypoint supplies only its applicable capabilities:

- Play, when direct playback is supplied.
- Search alternate sources; Search MovieBox; Play from another source. These require a valid movie/series request and the corresponding enabled source callback. Live TV/radio does not receive these movie/series actions.
- Pause next-episode download / Resume next-episode download; Cancel next-episode download; Redownload next episode, for a matching prefetch task. Cancel is omitted once cancelled; Redownload requires its callback.
- Download for later, when a download callback exists.
- Open series; View description, when supplied.
- Watch trailer, when a non-adult trailer item exists.
- Show Related, when recommendations are supported. Movies/series must be non-adult non-episode items; Live TV requires a current programme that can be matched for recommendations.
- Add to My List / Remove from My List, when favorites are supported.
- Pin channel / Unpin, when pinning is supported.
- Mark as unwatched, for a movie or identifiable episode when the progress callback exists; Mark as watched, when supplied.
- Choose IPTV version, when the movie identity and version chooser exist.
- Find TMDB details; Refresh poster, for non-adult provider movie/series items that are neither already TMDB entries nor individual episodes, when metadata lookup is supported.
- Refresh IPTV matches; Force fetch programme, when their callbacks exist.
- Reset this tile, when source reset is supported.
- Flag as unavailable / Remove flag, when availability flags are supported.
- Clear from this list, when the entrypoint supplies list removal.

This shared sheet is used by IPTV/TMDB Home rails, Continue Watching, New Episodes, My List, search results, provider/category grids, full-screen collections, Live TV channels, movie/detail menus and poster rails. Player media-list tile menus also use it through `VideoAppearancePreferences.kt`; both the player's grid and list inherit the flat presentation. It does not replace the player settings/control overlays.

### 2. IPTV episode actions

Implementation: `ModernEpisodeCard` in `app/src/main/java/com/nikhil/niktv/discovery/components/DiscoverySeriesContent.kt`.

- Search alternate sources; Search MovieBox; Play from another source, when alternate sources are enabled for the row.
- Matching next-episode Pause/Resume, Cancel and Redownload controls, with the task conditions described above.
- Download episode, when the file is absent, failed or missing and downloading is supported. Disabled while a download request is being submitted.
- Otherwise Delete download for a completed offline file, or Cancel download for an active offline download, when removal is supported.
- View description, when nonblank.
- Refresh TMDB details, when refresh is supported; changes to disabled "Refreshing TMDB details…" while active.
- Reset this tile, when alternate sources and reset are supported.

### 3. TMDB series episode actions

Implementation: `DiscoverySeriesEpisodes` in `app/src/main/java/com/nikhil/niktv/discovery/DiscoverySeriesEpisodes.kt`.

- Search alternate sources; Search MovieBox; Play from another source, according to available callbacks.
- Matching next-episode Pause/Resume, Cancel and Redownload controls.
- Download episode.
- View description, when the TMDB episode overview is nonblank.

### 4. Metadata-only tile actions

Implementation: `AlternateSourceOnlyMenu` in `app/src/main/java/com/nikhil/niktv/ui/AlternateSourceActions.kt`.

- Search alternate sources; Search MovieBox; Play from another source, for a valid movie/series request and available callbacks.
- Matching next-episode Pause/Resume, Cancel and Redownload controls.
- Reset this tile, when reset is supported.

Used by actor-credit tiles in `DiscoveryActorDialog.kt` and related/provider detail tiles in `ProviderMediaDetailScreen.kt` that do not expose a full catalogue action menu. This helper does not invent a torrent-search route for IPTV/TMDB entrypoints without one.

### 5. Torrent movie/episode actions

Implementation: `TorrentEpisodeTileActions` in `app/src/main/java/com/nikhil/niktv/torrent/TorrentEpisodeTileActions.kt`, called by `TorrentPortalScreen.alternateOptions`.

- Search alternate sources, when available.
- Search torrent files.
- Search MovieBox; Play from another source, when their callbacks exist.
- Matching next-episode Pause/Resume, Cancel and Redownload controls.
- Download for later, for a selected episode or supported movie download.
- Refresh TMDB info, when a selected episode can be refreshed.
- Reset this tile, when reset is supported.

### 6. Torrent source-result actions

Implementation: `TorrentPortalScreen.sourceOptions` in `app/src/main/java/com/nikhil/niktv/torrent/TorrentPortalScreen.kt`.

- Play for a media result, otherwise Choose file to play. Disabled if the result is not playable.
- Search alternate sources; Search MovieBox; Play from another source, only for a media result with a usable request and available callbacks.
- Download for later.
- Copy magnet link, for a result without an addon URL.
- Reset this tile, when a usable request and reset callback exist.

### 7. Torrent saved/Continue Watching actions

Implementation: `TorrentPortalScreen.libraryOptions` in `app/src/main/java/com/nikhil/niktv/torrent/TorrentPortalScreen.kt`.

- Search alternate sources; Search MovieBox; Play from another source, according to available callbacks.
- Search torrent files, when the saved entry has a TMDB card.
- Matching next-episode Pause/Resume, Cancel and Redownload controls.
- Open details, when a TMDB card exists.
- Watch trailer, for a non-adult TMDB card.
- Add to My List / Remove from My List, according to saved state.
- Reset this tile, when reset is supported.
- Remove from Continue Watching, when the entry is in that list.

## Scope and checks

The former visible groups were Play from another source, Downloads, Details & discover, My List & progress and Manage tile. These names are internal organization only; the source group's name remains visible solely as the separate automatic-play leaf. No grouped presentation was added to profile/settings pages, the portal chooser, or player settings/control overlays in this change.

`CategorizedTileActionsDeviceTest` covers the flat presentation in isolated fixtures: phone portrait versus tablet landscape columns, D-pad scrolling to every leaf, no category/breadcrumb navigation, safe initial manual-search focus, exactly one callback on explicit activation, and direct Back/Close return to the origin. Its production IPTV/Torrent fixture verifies direct MovieBox access without another lookup or autoplay. All callbacks are local; these tests make no provider requests. Test methods are supplied for the restored layout; refer to the task's validation evidence for execution results.

Current validation (2026-12-10): five targeted flat-menu unit tests passed offline. The 32-leaf scrolling/return fixture passed on tablet in phone/tablet layout branches; the production IPTV/Torrent source-selection fixture passed on tablet and Poco, including the restored manual-search label. Fire TV was not used. Logs: `D:/workspace/artifacts/settings-search-flat-menu-tablet-20261210.log` (flat-menu cases passed; its initial Settings search failure was fixed in later runs), and `settings-search-final-tablet-20261210.log` / `settings-search-final-poco-20261210.log` (production menu cases passed; keyboard geometry was corrected in the final Settings test run).
