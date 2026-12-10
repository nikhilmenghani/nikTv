# Episode entry and viewport invariants

Continue Watching can contain an episode played on another source or device before the active IPTV catalogue offers it. Restored history is a playback reference, not proof that the provider currently lists that episode.

- Resolve an available episode by provider ID, then unique season/episode coordinates.
- Automatic entry must not scan older provider pages for a number newer than the loaded head. Keep the loaded episodes usable. Explicit Last watched and Go to episode remain user-requested lookups.
- Repeated/non-advancing pages remain errors, not evidence that the season is complete. Do not remove those safeguards or repeatedly retry them automatically.
- Once entry has completed, arriving episodes and metadata must preserve the user's established selection.

Torrent details use `StableEpisodeGrid` with stable episode keys, logical vertical neighbours and the shared `DiscoveryScrollCoordinator`. Spatial focus search alone cannot select an uncomposed next-row neighbour reliably. Retarget rapid D-pad input by the pending episode key; horizontal exits retain the caller's toolbar routing. Wide viewports fit complete rows using available pixels, font-scaled minimum heights and focus insets, rather than a device-specific offset. Portrait touch lists retain natural scrolling.

Detail header actions reuse `EpisodeToolbarIcon`, also used by Search and Sort. IPTV and Torrent episode artwork share the gradual fade in `DiscoveryEpisodeTile`.

## Offline regression evidence (2026-12-10)

- 23 targeted unit tests passed: entry identity, automatic lookup eligibility, repeated-page termination, cancellation and row geometry.
- The production IPTV series renderer was exercised on tablet and Poco with history at episode 4889 and loaded episodes through 4885. No manual lookup callback ran; adding 4889 later preserved the existing selection.
- Two- and four-column grid tests passed on tablet and Poco through eight offscreen row moves in each direction, including an appended-data update and fully visible first-row assertion.
- Existing tablet delayed-refresh focus and shared IPTV/Torrent card geometry/long-press-return regressions passed.

Local evidence is under `D:/workspace/artifacts/clean-ui/episode-entry-grid-tablet-20261210`, `episode-entry-grid-poco-20261210`, `episode-grid-rerun-0-20261210`, `episode-grid-rerun-1-20261210`, and `episode-card-final-tablet-20261210`. These are isolated local fixtures; no content-provider requests were needed. Fire TV was left undisturbed.


## Shared series presentation

IPTV (Stalker and Xtream), TMDB and Torrent series details reuse the current IPTV artwork/header treatment. `ProviderDetailHeader`, `SeriesDetailScaffold`, `SeriesEpisodePanel`, `SeriesEpisodeToolbar`, `SeriesEpisodeRow` and `ModernEpisodeCard` own their presentation. `TorrentSeriesDetailLayout` adapts Torrent state and callbacks; it does not fabricate IPTV state or merge source identities.

Wide layouts use a single horizontal poster rail or a fitted two-column List where width permits. Narrow lists remain one column. Phone portrait keeps compact artwork and controls; mobile landscape uses the same wide layout with short-window proportions. The actual window determines the layout, including split-screen windows. Series screens apply status/navigation insets once, without adding a separate lateral safe-area inset to Torrent's episode panel.

The poster rail owns its six-dp top/bottom content inset so every portal renders the same card bounds. Shared fitted-row calculations account for font scale and focus padding. Watched/resume status uses existing playback progress without changing card size. Source lookup, offline downloads, metadata refresh and other portal-specific actions remain in their existing options sheets.

Validation uses local metadata and artwork on the real production renderers. It compares hero action, season/search controls, poster and List card dimensions, then exercises rail navigation, toolbar return, view changes and watched-episode entry. Separate refresh tests verify that prepended episodes and metadata updates retain the focused episode. Physical Fire TV is not used for this change; its layout policy is exercised on tablet/Poco with TV configuration.


Final shared-layout checks: all three production-route tests passed on both tablet and Poco (portrait, wide and TV configuration). Episode options/metadata/download callbacks and season-picker entry/return also passed on both devices. The refresh-focus and offscreen column-navigation checks passed in the targeted validation run. Seven layout/row unit tests passed. These checks use local fixtures and do not establish physical Fire TV playback behavior.

Final screenshots and test logs: `D:/workspace/artifacts/unified-series-final-input-20261210`; options logs: `D:/workspace/artifacts/unified-series-window-check-20261210`. The test explicitly requests Compose keyboard input mode after its activity owns the window; Android touch mode alone does not reliably establish a D-pad scenario. The Dev APK installed on tablet and Samsung is `D:/workspace/artifacts/unified-series-installed-20261210/dev/debug.apk`, SHA-256 `12ece3eb0947602ea2aee787aa02d354672342890ade82bd0d7fd9d3b7029fb1`.
