# Media tile action menus

The visible category/submenu presentation has been reverted. Media tiles now show all applicable actions directly in one compact, adaptive bottom sheet. See the [seven-sheet menu inventory](media-action-menu-inventory.md) for every affected entrypoint, current labels and conditional actions.

`TileMenuAction` groups remain an internal way for callers to organize capabilities; `flatTileMenuActions` recursively renders only leaves. The old visible groups (Sources, Downloads, Details & discover, My List & progress and Manage tile) do not create menu pages or appear as headings. Existing portal callbacks and availability rules are preserved.

The current source actions are **Search from another source**, **Search MovieBox**, **Play from another source** and **Search torrent files**, where supported. Search from another source receives initial directional focus. Entering or navigating the sheet never starts a source lookup or autoplay; selecting a leaf explicitly performs its action.

Back and Close dismiss the sheet directly and return to the originating tile. Wide layouts use balanced adaptive columns; portrait phones use one. The bounded body scrolls without dragging, minimizing or dismissing the host, while the header stays accessible. Touch does not show remote focus chrome.

## Historical grouped-layout validation

The checks below describe the earlier grouped implementation introduced in `a24c87c9`; they are not execution evidence for the restored flat layout. The current regression methods are documented in the [inventory](media-action-menu-inventory.md#scope-and-checks).

- Two focused offline unit tests passed; debug lint passed.
- Nine targeted tablet instrumentation methods passed, including category/window identity, Back restoration, source isolation, prefetch pause/cancel/resume/redownload, metadata versus download routing, balanced layouts, actual episode-card long press and return to a scrolled Home tile.
- Two core category methods passed on Poco. The fixtures exercised portrait, mobile landscape, tablet and TV configuration branches. Actual Fire TV was not used.
- Device cases used local callbacks and isolated regression packages. Unit/build checks used Gradle offline mode and the loopback-only network guard.

Historical raw evidence: `D:/workspace/artifacts/clean-ui/categorized-menu-final-tablet-20261210`, `categorized-menu-return-tablet-20261210`, and `categorized-menu-poco-20261210`. APK identities/hashes are under `D:/workspace/artifacts/categorized-tile-actions-20261210`.
