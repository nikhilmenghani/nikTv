# Media tile action categories

Media tiles share `CategorizedTileActionSheet` and typed `TileMenuAction` nodes. Actions keep their existing portal callbacks; categories do not inspect translated labels or execute callbacks to discover capabilities.

| Root action | Contents when available |
| --- | --- |
| Play | Existing direct playback action |
| Play from another source | Manual alternate-server lookup, torrent lookup, MovieBox, explicit Play best available |
| Downloads | Download for later, matching next-episode pause/resume/cancel/redownload, native offline removal |
| Details & discover | Open details/series, description, trailer, related media |
| My List & progress | Add/remove favorite, pin/unpin, watched/unwatched |
| Manage tile | Metadata/poster lookup, IPTV version/matches/programme refresh, availability flag, reset, clear/remove history |

Only supported actions and nonempty groups appear. This reorganizes existing capabilities; it does not add a torrent-search bridge to portals which do not already expose one. Explicit Play best available preserves the automatic playback route. Entering a category never starts a source lookup; manual lookup still requires selecting its source.

Submenus replace the contents of the same sheet window. Back pops one level and enters the originating category; root Back and Close dismiss the menu. Close always dismisses the whole menu. Stable node IDs own focus targets independently of changing labels and download state. The shared one-shot entry helper selects Sources at the root and the first enabled child on entry; touch uses selected styling without directional focus chrome. Body scrolling retains the shared sheet's no-drag-dismiss policy.

Wide layouts use at most two balanced columns, portrait phones one. The viewport reserves enough room for the largest group, capped at 90% of the screen, so a smaller submenu does not move the sheet's top edge. Long groups scroll inside the fixed header.

## Validation

- Two focused offline unit tests passed; debug lint passed.
- Nine targeted tablet instrumentation methods passed, including category/window identity, Back restoration, source isolation, prefetch pause/cancel/resume/redownload, metadata versus download routing, balanced layouts, actual episode-card long press and return to a scrolled Home tile.
- Two core category methods passed on Poco. The fixtures exercised portrait, mobile landscape, tablet and TV configuration branches. Actual Fire TV was not used.
- Device cases use local callbacks and isolated regression packages. Unit/build checks used Gradle offline mode and the loopback-only network guard.

Local raw evidence: `D:/workspace/artifacts/clean-ui/categorized-menu-final-tablet-20261210`, `categorized-menu-return-tablet-20261210`, and `categorized-menu-poco-20261210`. APK identities/hashes are under `D:/workspace/artifacts/categorized-tile-actions-20261210/`.
