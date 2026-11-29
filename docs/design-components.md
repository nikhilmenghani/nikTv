# Shared design components

Use visual roles from `ui/NikDesign.kt` before adding screen-specific dimensions or colors. `NikColors` remains the application color scheme; these roles describe component surfaces and spacing, not another theme.

| Change | Shared owner | Callers |
| --- | --- | --- |
| Popup tint, corners, outline, elevation | `NikPopupSurface` | Settings choice dialogs, episode options and season menus |
| Rounded input fields | `NikDesign.fieldShape` | Remote address, port and pairing code |
| Settings content width and navigation rail | `NikDesign` + `SettingsControlRow` / `SettingsSection` | Mobile, landscape, tablet and TV settings |
| Episode glass, focus tint and corners | `NikDesign` + `DiscoveryEpisodeTile` | Shared IPTV/TMDB/Torrent wide episode cards |
| Episode watch-status slot | `NikDesign.episodeStatusHeight` | Portrait episode cards |
| Library artwork and action geometry | `DiscoveryFavoritesHero` | Library feed and full saved collection |
| Library header-to-content focus entry | `RegisterLibraryBodyEntry` | Library feed and full saved collection |

Keep provider networking and actions outside the visual components. Reuse existing Home artwork/rail renderers rather than copying their drawing or scroll implementation. Native recycled rows and Compose pages should share geometry policy; do not replace the native renderer to achieve a styling change.

Keep adaptive layout decisions in the existing window policies (`usesDiscoveryPhoneLayout`, `usesShortWideLayout`) rather than checking device model names. Easy mode can retain its larger, labelled controls; it should reuse visual roles only where that preserves its accessibility.

A passive surface must not create focus targets, request focus or own navigation. The screen owns dismissal and focus return. Read composition locals unconditionally, and draw focused borders with the exact same shape and bounds as the surface. Check real D-pad entry, popup return and scrolling before accepting a styling change.

This is an incremental consolidation: legacy and player-specific dialogs have not all been migrated. Migrate them when touched, after comparing their contrast and focus behavior; do not globally replace every surface with one tint.
