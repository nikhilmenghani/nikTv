# Popup presentation audit

This audit covers every app-owned `AlertDialog`, `Dialog`, dropdown, popup and bottom-sheet host at the start of the migration (release commit `5805b4f2`, v0.6.61). Shared wrappers can expose many screens from one host. Android permission screens, the system keyboard and system file pickers remain owned by Android.

The inventory contains **128 original host sites**: **81 migrated interactive popups**, **one existing mobile search sheet consolidated into the shared host**, **43 retained centered/full-page dialogs**, **two passive hints**, and **the existing tile action-sheet host**.

## Decisions

### Progressive option sheets (2026-12-12)

Option menus start with a narrow single column. The host measures the heading, wrapped option labels and fixed footer before placement. When the content exceeds 75% of available screen height, the sheet widens to two and then three columns where readable widths fit. At the widest layout the body scrolls and the header/footer stay fixed. Portrait phones retain a single column. Cards within an action group share their measured height and width, and shorter rows remain centred.

The shared policy covers tile actions and portal menus, season selection, settings pickers, portal/profile action lists, IPTV availability/quality, audio tracks, player engines and decoder choices, orientation, Sports choices, region selection, restore checkpoints and playback/torrent source choices. Mixed editor forms, multi-control filters, programme guides, diagnostics, media/cast browsers and update pages keep content-oriented layouts. Picture mode retains the compact overlay used to preview the video. PIN entry and destructive confirmations retain their existing presentation.

Sizing happens within one measurement pass with continuously mounted menu actions. Large torrent source lists retain a lazy grid and scroll the selected item into view before returning focus. Selected entry, touch editing, Close/Back, directional navigation and internal scrolling use the shared focus and sheet controls. Transparent side gutters dismiss narrow menus through the same callback as an outside tap.

Verification covers real Poco portrait/landscape windows, tablet wide windows and TV configuration fixtures. Checks exercise one/two/three-column sizing, equal card bounds, touch scrolling, return to directional input, selected-season entry, portal switching, player choice, retained source results and late-result focus. Seven focused JVM tests and Debug lint supplement the device checks. Evidence and APK identity manifests are retained under `D:/workspace/artifacts/progressive-sheets-20261212`.

Use bottom sheets for actions, selectors, filters, compact editors and player choices. They reuse the Continue Watching action-sheet surface, rounded focus frames, colors and shared dismissal host. Rich selectors retain a larger tablet/TV width. Mobile landscape uses the same host with bounded height.

Series details now open Cast and Related from More into the shared bounded sheet on mobile, tablet/TV and mobile landscape. Episode content remains mounted underneath. Watch trailer belongs in More rather than the series hero action row. IPTV/TMDB reuse existing metadata rows; Torrent loads supplemental metadata through the shared cache on demand.

Keep PIN/password entry and confirmations centered: they are deliberate, short decisions rather than browsing surfaces. Keep compact preparation/progress and recoverable-error dialogs centered. Preserve page-sized cast/related/provider browsers, profile/connection setup and trailer playback so they retain their viewport and navigation context. Passive hover labels stay non-modal.

### Converted to shared bottom sheets

| Area | Popups |
| --- | --- |
| Navigation and tile actions | Main/overflow menu; portal selectors; Easy media actions; category pin/remove; recent-channel actions; series extra actions; actor-credit sort |
| Seasons and episodes | Standard and Easy season selection; episode sorting/view/jump options; Go to episode; new-episode list; full descriptions |
| Categories and filters | IPTV categories/subcategories; TMDB section/category configuration; search category picker; collection chooser; availability flags; Torrent provider filter and category settings; provider region; Sports source, group, compatibility and availability selectors |
| Player | Audio; subtitles/online subtitle search; playback speed; gestures; playback engine; video decoder; video sizing; picture mode; more options; quality/source selection; intro timing; programme schedule/summary; app orientation/settings; brightness |
| Multi-View | Pane settings; channel/category picker; current media list |
| Profiles and settings | Profile/portal chooser; profile actions/tools; portal mappings; settings pickers; single-field settings editor; update settings |
| Library and tools | Backup activity; catalog diagnostics/database pages; catalog portal/checkpoint chooser; category/pinned-item reordering; TMDB metadata lookup; remote connection/controls; Torrent open-file/link editor; Sports add-playlist and server selector; cricket match/scorecard picker; actor information; programme guide |

### Retained presentations

| Area | Presentation and reason |
| --- | --- |
| Profile/admin/parental PIN and password reveal | Centered keypad or password dialog; deliberate identity/security interaction |
| Destructive/import/restore/exit confirmations | Centered confirmation, including profile deletion, My List removal, downloads/recordings, storage cleanup, playlist removal, catalog merge, GitHub restore and exit |
| Playback/import/backup/error notices | Compact centered recovery dialog, including missing IPTV match, expired authorization/portal diagnostics, unavailable streams/highlights and external-player failure |
| Stream/episode preparation | Existing compact centered Torrent preparation/file selector, alternate-episode progress and Go to episode loading/retry |
| Updates and still-watching | Mandatory update page and time-sensitive still-watching confirmation; Settings update choices now use the shared bottom sheet |
| Page-sized flows | Full-screen actor credits, related/movie details, providers/genres, profile/connection setup and trailer/video surfaces |
| Focus hints and Android UI | Two passive hover/caption hints remain non-modal. Android owns permission, keyboard and file-picker windows. |
| Continue Watching/media long press | Existing bottom-sheet action hosts retained as the visual reference |

## Focus and dismissal contract

- A selector enters at its selected option; the season list starts with the selected lazy item in the viewport.
- The host does not schedule a second root focus request that can override the caller's selection.
- Header/footer stay fixed while the body scrolls. Touch scrolling, edge overscroll and remote focus scrolling cannot drag, minimize or dismiss the sheet; sheet gestures are disabled in the shared host.
- Back is dispatched to the sheet owner before hiding, so a nested editor or selector can unwind one level and remain usable.
- Outside dismissal is disabled during nested editing, reordering or a protected save. Back/Close retain the caller's rules; swipe dismissal is disabled for all sheets.
- Escape and Back share the owner callback. Origin controls remain mounted for direct focus return.
- Subtitle editor activations have separate IME sessions so a rapid Back-to-touch reopen cannot reuse a previous keyboard-hide observation.

## Validation

Validation uses the isolated `com.nikhil.niktv.regression` package and local media/synthetic data. No content-provider playback/search is needed for these checks. Fire TV remains untouched and tablet media volume is zero.

- Tablet: 15 targeted device cases passed across menu/season entry, fixed-header/footer scrolling, nested Back, settings, quality, captions, audio/speed/seek, gesture switches, category filters and Multi-View settings/media lists.
- Poco: 13 affected cases passed across D-pad, touch, phone/landscape caption layouts, quality, settings, Sports gestures and the Torrent provider picker (phone, short landscape, tablet and TV configurations). The caption Back-to-touch reopen was additionally repeated three times successfully after fixing its IME-session race.
- The retained profile PIN setup flow passed its existing device check.
- All 16 targeted focus/viewport/menu-position unit checks passed with the loopback-only network guard and Gradle offline mode. Debug lint and both isolated APK builds passed.
- Short recordings and screenshots were inspected for selected-season entry, scroll stability, origin return and matching rounded focus borders. Device validation covers the shared presentation families with fixtures; provider-dependent screens were reviewed in code.

The long-description sheet also passed on both devices: Close receives entry focus, Up enters the text, only the text scrolls, and Back restores the trigger. Device fixtures exercise the shared tablet/TV layout and mobile portrait/landscape presentations. The review build uses the existing NikTV Dev package.

## Complete host inventory

Line numbers below refer to the pre-migration v0.6.61 source, allowing each original popup to be accounted for even after its code moved.

| Original source | Popup/function | Result |
| --- | --- | --- |
| `ExternalVideoActivity.kt:77` | Could not open video (`onCreate`) | Centered dialog (unchanged) |
| `DiscoveryActorDialog.kt:92` | DiscoveryActorDialog (`DiscoveryActorDialog`) | Full-page flow (unchanged) |
| `DiscoveryActorDialog.kt:115` | DiscoveryActorDialog (`DiscoveryActorDialog`) | Bottom sheet (shared) |
| `DiscoveryActorDialog.kt:217` | ActorInformationDialog (`ActorInformationDialog`) | Bottom sheet (shared) |
| `DiscoveryLibraryFeed.kt:347` | DiscoveryLibraryFeed (`DiscoveryLibraryFeed`) | Bottom sheet (shared) |
| `DiscoveryLibraryFeed.kt:391` | Remove from My List? (`LibraryRemoveDialog`) | Centered dialog (unchanged) |
| `DiscoveryPhoneUi.kt:169` | DiscoveryPhoneBottomNavigation (`DiscoveryPhoneBottomNavigation`) | Bottom sheet (shared) |
| `DiscoveryScreenHost.kt:791` | Exit NikTV? (`PhoneBottomBar`) | Centered dialog (unchanged) |
| `DiscoveryTopNavigation.kt:338` | IPTV categories (`DiscoveryCategoryAccess`) | Bottom sheet (shared) |
| `DiscoveryUi.kt:634` | ${surface.trialTitle()} display options (`DiscoveryPreviewContent`) | Bottom sheet (shared) |
| `DiscoveryUi.kt:687` | DiscoveryPreviewContent (`DiscoveryPreviewContent`) | Full-page flow (unchanged) |
| `DiscoveryUi.kt:1417` | TMDB categories (`DiscoveryPreviewContent`) | Bottom sheet (shared) |
| `DiscoveryUi.kt:1972` | DiscoveryActionHint (`DiscoveryActionHint`) | Passive hint (unchanged) |
| `EasyBrowseScreen.kt:309` | EasyMediaTile (`EasyMediaTile`) | Bottom sheet (shared) |
| `EasyBrowseScreen.kt:626` | EasySeasonPicker (`EasySeasonPicker`) | Bottom sheet (shared) |
| `PortalHeader.kt:115` | PortalOptionsMenu (`PortalOptionsMenu`) | Bottom sheet (shared) |
| `ProviderMediaDetailScreen.kt:560` | ProviderDetailHeader (`ProviderDetailHeader`) | Full-page flow (unchanged) |
| `ProviderMediaDetailScreen.kt:606` | ProviderMovieDetailDialog (`ProviderMovieDetailDialog`) | Full-page flow (unchanged) |
| `WatchProvidersScreen.kt:122` | WatchProvidersScreen (`WatchProvidersScreen`) | Full-page flow (unchanged) |
| `WatchProvidersScreen.kt:322` | Provider region (`WatchRegionDialog`) | Bottom sheet (shared) |
| `CricketHighlightsScreen.kt:234` | Highlight unavailable (`CricketHighlightsContent`) | Centered dialog (unchanged) |
| `SportsBrowseUi.kt:284` | Unable to update playlists (`SportsBrowseContent`) | Centered dialog (unchanged) |
| `SportsDialogs.kt:21` | SportsBrowseChoiceDialog (`SportsBrowseChoiceDialog`) | Bottom sheet (shared) |
| `SportsDialogs.kt:37` | Stream compatibility (`SportsResolverModeDialog`) | Bottom sheet (shared) |
| `SportsDialogs.kt:57` | SportsItemDialog (`SportsItemDialog`) | Bottom sheet (shared) |
| `SportsDialogs.kt:75` | Channel availability (`SportsAvailabilityFilterDialog`) | Bottom sheet (shared) |
| `SportsDialogs.kt:93` | Playlist groups (`SportsGroupDialog`) | Bottom sheet (shared) |
| `SportsDialogs.kt:111` | Add playlist (`SportsAddPlaylistDialog`) | Bottom sheet (shared) |
| `SportsDialogs.kt:126` | SportsRemovePlaylistDialog (`SportsRemovePlaylistDialog`) | Centered dialog (unchanged) |
| `SportsDialogs.kt:135` | SportsPlaybackErrorDialog (`SportsPlaybackErrorDialog`) | Centered dialog (unchanged) |
| `SportsNavigation.kt:193` | SportsPortalMenu (`SportsPortalMenu`) | Bottom sheet (shared) |
| `SportsNavigation.kt:235` | SportsDropdown (`SportsDropdown`) | Bottom sheet (shared) |
| `SportsPlayer.kt:69` | Unable to play this stream (`SportsPlayer`) | Centered dialog (unchanged) |
| `SportsServersDialog.kt:42` | SportsServersDialog (`SportsServersDialog`) | Bottom sheet (shared) |
| `SportsUnifiedBrowse.kt:39` | SportsSourceFilter (`SportsSourceFilter`) | Bottom sheet (shared) |
| `TorrentPortalScreen.kt:939` | TorrentCategoriesDialog (`TorrentCategoriesDialog`) | Bottom sheet (shared) |
| `TorrentPortalScreen.kt:995` | TorrentConfigurationDialog (`TorrentConfigurationDialog`) | Bottom sheet (shared) |
| `TorrentPortalScreen.kt:1279` | TorrentOpenDialog (`TorrentOpenDialog`) | Bottom sheet (shared) |
| `TorrentPreparationDialog.kt:69` | TorrentPreparationDialog (`TorrentPreparationDialog`) | Compact preparation dialog (unchanged) |
| `TorrentProviderFilter.kt:56` | TorrentProviderFilter (`TorrentProviderFilter`) | Bottom sheet (shared) |
| `AccountScreens.kt:586` | AccountProfileGate (`AccountProfileGate`) | Centered dialog (unchanged) |
| `AccountScreens.kt:966` | Manage profiles (`UserProfilesScreen`) | Bottom sheet (shared) |
| `AccountScreens.kt:978` | Offline downloads (`UserProfilesScreen`) | Bottom sheet (shared) |
| `AccountScreens.kt:991` | UserProfilesScreen (`UserProfilesScreen`) | Bottom sheet (shared) |
| `AccountScreens.kt:1008` | Tools for ${profile.name} (`UserProfilesScreen`) | Bottom sheet (shared) |
| `AccountScreens.kt:1014` | Delete ${profile.name} across devices? (`UserProfilesScreen`) | Centered dialog (unchanged) |
| `AccountScreens.kt:1019` | Import into ${profile.name}? (`UserProfilesScreen`) | Centered dialog (unchanged) |
| `AccountScreens.kt:1150` | Portals for $name (`PortalMappingsDialog`) | Bottom sheet (shared) |
| `AdminProfilesScreen.kt:146` | Password for ${profile.name} (`AdminProfilesScreen`) | Centered PIN/password dialog (unchanged) |
| `AdminProfilesScreen.kt:165` | Delete ${profile.name}? (`AdminProfilesScreen`) | Centered dialog (unchanged) |
| `AlternateEpisodeProgress.kt:20` | AlternateEpisodeProgress (`AlternateEpisodeProgress`) | Compact preparation dialog (unchanged) |
| `AnchoredTileMenu.kt:75` | TileOptionsSheet (`TileOptionsSheet`) | Existing reference sheet |
| `AppBrightnessPreferences.kt:191` | AppBrightnessControl (`AppBrightnessControl`) | Bottom sheet (shared) |
| `AudioTrackControls.kt:32` | Audio language (`PlayerAudioTrackDialog`) | Bottom sheet (shared) |
| `BackupActivityDialog.kt:26` | BackupActivityDialog (`BackupActivityDialog`) | Bottom sheet (shared) |
| `CatalogDialogs.kt:132` | TmdbHomeSectionsDialog (`TmdbHomeSectionsDialog`) | Bottom sheet (shared) |
| `CatalogDialogs.kt:231` | ProjectCardConfirmationDialog (`ProjectCardConfirmationDialog`) | Centered dialog (unchanged) |
| `CatalogDialogs.kt:285` | SeriesHeroActionIcon (`SeriesHeroActionIcon`) | Passive hint (unchanged) |
| `CatalogOperationPanels.kt:324` | CatalogOperationPanel (`CatalogOperationPanel`) | Bottom sheet (shared) |
| `CatalogOperationPanels.kt:661` | ${type.title} · newest records ${offset + 1}–${offset + (rows?.size ?: 0)} (`CatalogDatabasePanel`) | Bottom sheet (shared) |
| `CatalogProfileSettings.kt:75` | Choose catalog portal (`CatalogProfileSettings`) | Bottom sheet (shared) |
| `CatalogProfileSettings.kt:139` | Restore ${profile.displayName} (`CatalogProfileSettings`) | Bottom sheet (shared) |
| `CatalogProfileSettings.kt:148` | Merge catalog checkpoint? (`CatalogProfileSettings`) | Centered dialog (unchanged) |
| `CategoryPickerUi.kt:121` | CategoryManagerDialog (`CategoryManagerDialog`) | Bottom sheet (shared) |
| `CompactSettingsUi.kt:197` | SettingsPickerRow (`SettingsPickerRow`) | Bottom sheet (shared) |
| `CompactSettingsUi.kt:269` | SettingsTextEditRow (`SettingsTextEditRow`) | Bottom sheet (shared) |
| `CricketScoreOverlay.kt:519` | CricketMatchPicker (`CricketMatchPicker`) | Bottom sheet (shared) |
| `EasyPlayerQueue.kt:55` | EasyPlayerQueue (`EasyPlayerQueue`) | Bottom sheet (shared) |
| `EpisodeDestinationDialog.kt:29` | Go to episode (`EpisodeNumberDialog`) | Bottom sheet (shared) |
| `EpisodeDestinationDialog.kt:57` | EpisodeDestinationDialog (`EpisodeDestinationDialog`) | Centered dialog (unchanged) |
| `IntroSkipControls.kt:169` | Intro timing (`IntroTimingDialog`) | Bottom sheet (shared) |
| `IptvChannelAvailability.kt:163` | Channel availability (`IptvAvailabilityControl`) | Bottom sheet (shared) |
| `LanPlaybackDialog.kt:258` | LanPlaybackDialog (`LanPlaybackDialog`) | Bottom sheet (shared) |
| `ModernProfileSwitchDialog.kt:43` | Portals (`ModernProfileSwitchDialog`) | Bottom sheet (shared) |
| `MultiPlaybackChannelPicker.kt:61` | MultiPlaybackChannelPicker (`MultiPlaybackChannelPicker`) | Bottom sheet (shared) |
| `MultiPlaybackControls.kt:64` | MultiPlaybackSettings (`MultiPlaybackSettings`) | Bottom sheet (shared) |
| `MultiPlaybackScreen.kt:306` | MultiPlaybackScreen (`MultiPlaybackScreen`) | Bottom sheet (shared) |
| `NewEpisodesSection.kt:84` | NewEpisodesSection (`NewEpisodesSection`) | Bottom sheet (shared) |
| `NikTvApp.kt:830` | Remove offline download? (`NikTvAppContent`) | Centered dialog (unchanged) |
| `NikTvApp.kt:880` | Not found on IPTV (`NikTvAppContent`) | Centered dialog (unchanged) |
| `NikTvApp.kt:903` | NikTvAppContent (`NikTvAppContent`) | Centered dialog (unchanged) |
| `NikTvApp.kt:951` | NikTV backup (`NikTvAppContent`) | Centered dialog (unchanged) |
| `NikTvUpdateScreen.kt:307` | Update settings (`MandatoryNikTvUpdateScreen`) | Bottom sheet (shared) |
| `OfflineDownloadsScreen.kt:295` | Import device recordings? (`OfflineDownloadsScreen`) | Centered dialog (unchanged) |
| `OfflineDownloadsScreen.kt:309` | OfflineDownloadsScreen (`OfflineDownloadsScreen`) | Centered dialog (unchanged) |
| `OfflineDownloadsScreen.kt:318` | Delete recording? (`OfflineDownloadsScreen`) | Centered dialog (unchanged) |
| `ParentalControlsUi.kt:203` | ParentalPinDialog (`ParentalPinDialog`) | Centered PIN/password dialog (unchanged) |
| `PlaybackSpeedOverlay.kt:43` | PlaybackSpeedOverlay (`PlaybackSpeedOverlay`) | Bottom sheet (shared) |
| `PlayerEngineQuickOverlay.kt:53` | Choose player (`PlayerEngineQuickOverlay`) | Bottom sheet (shared) |
| `PlayerGestureControlsDialog.kt:42` | PlayerGestureControlsDialog (`PlayerGestureControlsDialog`) | Bottom sheet (shared) |
| `PlayerLiveSchedule.kt:59` | PlayerLiveScheduleSummary (`PlayerLiveScheduleSummary`) | Bottom sheet (shared) |
| `PlayerLiveSchedule.kt:146` | Programme guide (`PlayerLiveScheduleOverlay`) | Bottom sheet (shared) |
| `PlayerScreen.kt:3968` | Picture mode (`PictureModeQuickOverlay`) | Compact video preview dialog (shared) |
| `PlayerScreen.kt:4070` | Playback information (`PlayerMoreOptionsDialog`) | Bottom sheet (shared) |
| `PortalQualityDialog.kt:25` | Source and quality (`PortalQualityDialog`) | Bottom sheet (shared) |
| `ProfileSetupEditor.kt:314` | ProfileSetupFormContent (`ProfileSetupFormContent`) | Full-page flow (unchanged) |
| `ProfileStorageSettings.kt:139` | ProfileStorageSettings (`ProfileStorageSettings`) | Centered dialog (unchanged) |
| `ProviderMetadataLookup.kt:66` | ProviderMetadataLookupDialog (`ProviderMetadataLookupDialog`) | Bottom sheet (shared) |
| `ReorderItemsDialog.kt:91` | ReorderItemsDialog (`ReorderItemsDialog`) | Bottom sheet (shared) |
| `SeriesEpisodeToolbar.kt:153` | SeriesEpisodeToolbar (`SeriesEpisodeToolbar`) | Bottom sheet (shared) |
| `SeriesSeasonDropdown.kt:54` | SeriesSeasonDropdown (`SeriesSeasonDropdown`) | Bottom sheet (shared) |
| `SettingsScreen.kt:256` | ModernSettingsScreen (`ModernSettingsScreen`) | Full-page flow (unchanged) |
| `SettingsScreen.kt:1227` | Restore GitHub backup (`ModernSettingsScreen`) | Centered dialog (unchanged) |
| `SettingsScreen.kt:1869` | ModernSettingsScreen (`ModernSettingsScreen`) | Centered dialog (unchanged) |
| `SettingsScreen.kt:2055` | ViewerProfileSettings (`ViewerProfileSettings`) | Full-page flow (unchanged) |
| `SettingsScreen.kt:2064` | ViewerProfileSettings (`ViewerProfileSettings`) | Full-page flow (unchanged) |
| `SubtitleControls.kt:297` | SubtitleSelectionDialog (`SubtitleSelectionDialog`) | Bottom sheet (shared) |
| `TrailerDialog.kt:44` | TrailerDialog (`TrailerDialog`) | Centered dialog (unchanged) |
| `TrailerDialog.kt:71` | TrailerDialog (`TrailerDialog`) | Centered dialog (unchanged) |
| `UiOrientationPreferences.kt:204` | App settings (`OrientationSettingsDialog`) | Bottom sheet (shared) |
| `VideoDecoderQuickOverlay.kt:22` | Video decoder (`VideoDecoderQuickOverlay`) | Bottom sheet (shared) |
| `VideoResizeQuickOverlay.kt:60` | Video resize (`VideoResizeQuickOverlay`) | Compact video preview dialog (shared) |
| `WatchingControls.kt:135` | StillWatchingPrompt (`StillWatchingPrompt`) | Centered dialog (unchanged) |
| `CollectionGridDialog.kt:90` | CollectionGridDialog (`CollectionGridDialog`) | Bottom sheet (shared) |
| `DiscoveryCatalogComponents.kt:1256` | Customize Home (`ModernCustomizeHomeDialog`) | Bottom sheet (shared) |
| `DiscoveryCatalogComponents.kt:1353` | $screenTitle options (`ModernBrowseOptionsDialog`) | Bottom sheet (shared) |
| `DiscoveryCatalogComponents.kt:1488` | ModernQuickActionCell (`ModernQuickActionCell`) | Bottom sheet (shared) |
| `DiscoveryCatalogComponents.kt:1874` | ModernDestinationTile (`ModernDestinationTile`) | Bottom sheet (shared) |
| `DiscoveryCatalogComponents.kt:4095` | Description and cast (`FullDescriptionDialog`) | Bottom sheet (shared) |
| `DiscoveryCategoryControls.kt:171` | CollectionDialog (`CollectionDialog`) | Bottom sheet (shared) |
| `DiscoveryFavoritesContent.kt:320` | Remove from My List? (`ModernFavoriteCard`) | Centered dialog (unchanged) |
| `DiscoverySearchContent.kt:1209` | SearchCategoryPicker (`SearchCategoryPicker`) | Bottom sheet (shared) |
| `DiscoverySearchContent.kt:1221` | SearchCategoryPicker (`SearchCategoryPicker`) | Bottom sheet (shared) |
| `DiscoverySeriesContent.kt:747` | DiscoverySeriesContent (`DiscoverySeriesContent`) | Bottom sheet (shared) |
| `DiscoverySeriesContent.kt:1539` | ModernEpisodeCard (`ModernEpisodeCard`) | Centered dialog (unchanged) |
| `PlayerEngineQuickOverlay.kt:60` | Choose player (`PlayerEngineQuickOverlay`) | Bottom sheet (shared) |
| `PlayerScreen.kt:3819` | Picture mode (`PictureModeQuickOverlay`) | Compact video preview dialog (delegates to shared player) |
| `PlayerScreen.kt:3921` | Playback information (`PlayerMoreOptionsDialog`) | Bottom sheet (shared) |

## Player sheet follow-up

Alternate playback and server downloads share a compact source sheet, capped at the available screen height. The list scrolls independently with fixed header/footer; swipe dismissal is disabled. Full title and episode references wrap without ellipses. Close or Back hides the sheet without a floating bar; the original tile action reopens its retained choices without a new lookup. Pause/Resume gates new provider requests and suspends lookup deadlines; in-flight HTTP requests may finish. Cancel stops the lookup while keeping fetched choices. Explicit Refresh starts a new lookup. Completed results stay session-cached for one hour, isolated by viewer, portal and movie/episode/query; signed links are never persisted or synced. Tile action menus use compact title-only rows.

Autoplay waits for six distinct successful servers while lookup is active, including when an early 1080p result is ready. Manual Play is available with the first playable result. A completed search with fewer servers uses its best result; the 30-second empty-search fallback does not force early playback of partial results. Pause autoplay, Pause/Resume search and Cancel are separate compact icon controls in the status row.

Tile menus offer Search from another source separately from Play from another source. Search-only sessions never start playback at the server threshold, timeout, completion, refresh, or MovieBox title selection. They reuse cached/in-flight results, hide the autoplay control and require explicit Play. Shared IPTV/TMDB and Torrent movie/episode/library actions use the same manual entry point.

Media tile menus show their available actions directly in one flat sheet; the earlier visible categories and submenus have been reverted. Search from another source, Search torrent files, Search MovieBox and Play from another source remain separate leaf actions where supported, alongside download, metadata, library and management actions. Manual server search receives initial directional focus. Back or Close dismisses directly to the originating tile. Typed groups remain internal caller organization only. See the [seven-sheet action inventory](media-action-menu-inventory.md) and [current presentation contract](tile-action-categories.md).

Torrent episode cards adapt their metadata/progress into `ModernEpisodeCard`, the actual IPTV card component. Typography, thumbnail geometry, metadata/status placement, descriptions, glass tint and focus shapes therefore share one implementation on phone, landscape, tablet and TV. The optional options callback keeps portal-specific long-press actions separate. Library Open details carries the saved season/episode as the initial data and focus anchor before refreshing metadata; it never starts a source lookup or playback.

Torrent movie and episode source results use the same shared bottom-sheet host, leaving the details/episode list mounted behind it. Starting or cancelling alternate-server playback never creates an empty torrent-results page. Torrents are searched only by an explicit torrent action or the existing exhausted-server fallback. Closing the torrent sheet keeps its in-flight lookup and fetched results; reopening reuses them, while Search again explicitly refreshes.

MovieBox catalogue choices use a nested source sheet with fixed-height artwork/title/year rows and return directly to Source options. Transfer badges share byte-based progress across episode, player-queue and source-choice components, scoped by viewing profile and canonical episode/source identity. Readiness to start is distinct from a complete download. Pausing/stopping prefetch retains a Cached percentage rather than claiming the full file is downloaded. Source sheets warn below 256 MB free; torrent startup/runtime warnings also include remaining bytes, the safety reserve and other stream reservations. Streaming remains allowed with a warning; an explicit offline download still requires enough space.

Player choices inherit the owning window's immersive system-bar policy, so opening a sheet does not move the playback dock. Focus chrome stays inside measured choice bounds without zooming into adjacent buttons. Sports delegates to the same player focus implementation. See [player sheet layout validation](player-sheet-layout.md) for the reproduced causes and device checks.

## Live video preview exception

Video resize and Picture mode use `PlayerPreviewOverlay`, a compact, undimmed corner dialog capped at 440 dp wide and 75% of the screen height. The video remains visible while previewing a mode; only explicit Save/Apply persists it, while Skip/Back restores the saved choice. The body scrolls independently on short windows and the action row stays visible. Selected-mode entry, explicit directional neighbors, rounded focus frames and the owning player's existing return-to-control behavior are retained. Sports delegates its picture-mode picker to the shared implementation; resize is already shared by regular/Sports ExoPlayer, MPV and VLC. Split view cycles video fit directly in its centralized control bar and does not open a size sheet.

This is a deliberate exception to the bottom-sheet default: viewing the picture being adjusted is the purpose of these controls. Track, source, decoder, gesture and other nonvisual choices retain their existing sheets. The preview dialog inherits immersive bars and disables background dimming so it does not shift the player dock or mask the effect being evaluated.

Shared action focus chrome follows the active native window and directional input, while keeping the underlying logical focus target intact. This avoids two white focus frames during a modal preview and retained remote frames after touch. See the [compact preview evidence and validation limits](../verification/ui-audit-v0.6.72/preview-overlay.md) for tablet/phone comparisons and the separately tracked Fire TV rerun.


## Cast and Related collections (2026-12-10)

Series Cast and Related use the same full-width `SeriesExtrasSheet`, compact header/divider, darker glass tint and bounded card viewport across IPTV, TMDB and Torrent. Both collections share their outer card width/height only. `SeriesExtrasCard` gives Cast rounded portrait photos with two reserved name lines and one role line. `SeriesRelatedPosterTile` reuses the original `DiscoveryPhoneMediaCard`: edge-to-edge poster, gradual bottom shade, overlaid title/year/rating and TMDB badge. Related does not use the actor photo frame or separate text panel. Actor photos retain their original URLs/cache. Extra role aliases/years remain on the actor credits page. Card focus stays inside the rounded bounds without scaling, and is shown only for directional input in the active window.

Wide windows use a lazy horizontal rail; portrait phones use an independently scrolling two-column grid. The sheet does not shrink or dismiss during swipes. Card/image sizes adapt to short windows and font scale. Both collections reserve the same body footprint during loading and empty states to avoid resizing when data arrives. Existing Close/Back and actor-detail return routes are retained.

Offline validation: tablet wide and TV-configuration checks passed (portrait phone case skipped on tablet); Poco portrait, landscape and TV-configuration checks passed. The checks compare Cast/Related card bounds and sheet positions after the opening animation settles, navigate offscreen items and Close, switch to touch, and swipe the phone grid while asserting the sheet remains fixed. The existing production cast → actor credits → series-detail navigation regression also passed on tablet. No physical Fire TV interaction was used. The Close control returns Down to the last focused card after scrolling, rather than an unmounted first item; this behavior passed in the final rerun on both devices. Evidence: `D:/workspace/artifacts/cast-related-return-20261210`; production-route log: `D:/workspace/artifacts/cast-related-20261210/tablet.log` (its separate initial presentation-fixture failures were corrected in the final run).


Related poster correction: the original full-bleed poster, bottom gradient, overlaid metadata and source badge are restored through `DiscoveryPhoneMediaCard`; only its height/width are constrained to the compact Cast footprint. The source badge remains decorative and exposes its source through the containing tile's accessibility state description. The corrected style, geometry and navigation checks passed on tablet and Poco; final evidence is under `D:/workspace/artifacts/related-poster-release-check-20261210`.

### Update presentation refinement (2026-12-10)

The startup/profile update gate remains a compact centered panel within its own full-screen page. Settings → App updates uses the same panel in `NikContentSheet`, replacing the older centered update dialog. Update settings remain in `NikChoiceSheet`. Header and actions stay visible while status/error details scroll in short windows. Installation requests use the app-specific update cache; explicitly saving an APK to public Downloads remains a separate action with legacy Android permission guidance.

### Episode batch downloads

The IPTV and Torrent episode action menus open the same `NikContentSheet` for a selection such as `23-27,29,30`. It remains mounted after the originating menu closes, uses the shared touch and remote search editor, and provides Download and Cancel controls. The selected season is shown explicitly. The inclusive remaining-episodes action queues the current episode and later available episodes within that season. Queue ownership and selection are persisted through the existing series downloader.

The native picker and both search regressions passed on Poco and tablet. The picker, shared search presentation and episode action navigation passed on physical Fire TV. Offline fixtures were used. Evidence is in `D:/workspace/ai/niktv-validation/episode-selection`.
