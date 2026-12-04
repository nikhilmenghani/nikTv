# Shared portal menu verification — 2026-11-27

Scope: wide IPTV, Torrent, Sports, Playfy and Highlights menus, including mobile landscape. Portrait navigation keeps its existing layout.

The wide portals now share the IPTV menu shell, inline search position, stable header width, vertical options icon and explicit horizontal focus targets. Closing search clears its query and returns directly to Search. Keyboard dismissal keeps the editor open; the next Back closes search. An activation ticket prevents returning from details from reopening the keyboard. Live native IME visibility avoids stale insets retained by a moved Compose owner.

## Device checks

- Pad 5: the targeted IPTV search geometry/focus test and shared-portal menu test passed. Actual Torrent and Sports search opened the keyboard without moving the artwork.
- Poco X3 Pro: both targeted menu tests passed separately. Actual landscape Torrent and Sports menus were traversed in both directions; search submission, keyboard dismissal, close/reopen, Sports tab selection and portrait Back behavior were captured. Original automatic rotation was restored.
- Fire TV: actual Torrent, Sports and Playfy headers were traversed; floating-keyboard opening, query submission, keyboard Back, search close/reopen, options return and portal switching were captured without starting playback.

Local screenshots are retained under `D:/workspace/artifacts/menu-release-checks/`; they are not packaged with the app.

## Home hero correction

Torrent's recycled wide hero reserved the compact IPTV Home frame but rendered the larger noncompact hero on TV. Text consumed the action row's remaining height, reducing its buttons to thin strips. Rendering the same compact hero as IPTV preserves the frame and full-height controls, including long titles. Fire TV screenshots confirmed restored Open, add and carousel button geometry.

The same check exposed a separate shared-action focus reset. Conditional composition-local reads in the color argument produced different sibling groups on focused/unfocused paths; the runtime removed the inner Surface layout and returned focus to Open. The fix reads those locals unconditionally and passes pure styling values. The original clickable Surface, styling and navigation remain intact. The original tablet regression now passes full button-height checks and both directions through all four hero controls.

Final Fire TV traversal confirms Open → add → previous → next and the reverse retain focus with correctly aligned rounded borders. Captures: `firetv-hero-final-shapes/02-20.png` through `08-21.png`. No playback was started. Both tablet menu/search regressions and the Poco shared-menu regression passed again after this shared-control fix.

## Automated checks

- The affected 28 unit tests passed using the same private-configuration opt-out flags as CI.
- Targeted hero frame and recycled-position unit tests passed.
- Final debug lint passed (`build/menu-release-final-lint.log`, 2m54s).
- Source credential scan and release-pipeline prerequisite checks passed.

The full release CI matrix remains the publication gate. These menu checks do not claim playback, provider availability or unrelated screens were retested.

## Anchored search expansion
Back and Search remain mounted and keep their icon bounds while the remaining menu area reveals the query. The query and attached IPTV results use clipped reveals instead of translated layers. Attached query/results outlines share open edges to form one outer frame; standalone portal search retains a closed menu outline. Targeted shared-portal and IPTV search layout tests cover fixed icon geometry, original menu width, D-pad and keyboard handling, and direct return focus. Android accessibility-expanded touch bounds are measured separately from visible icon geometry.

Tablet Dev verification: captured before/after screenshots and a 5-second opening recording (menu-fixed-transition.mp4), inspected sampled header frames, and confirmed Back/Search remain anchored while the query reveals. The joined results frame has continuous outer edges. Both targeted SearchLayoutDeviceTest scenarios passed; no provider query was submitted during this visual check.

## Retained background scene
Wide IPTV Search is now a sibling overlay above the continuously mounted browse scene, rather than a replacement route that reconstructs an underlay. The presentation snapshot is never written back to live application state; closing reveals current live data again. The background retains its original route, remembered image/scroll owners and measured header space, consumes keyboard insets, and is excluded from focus/accessibility while covered. Hero rotation pauses while covered. A provider-free device regression checks one scene mount, zero disposals, retained scroll and bounds across Search/IME opening and closing, plus the existing menu/query D-pad and focus-return paths.

Installed Dev verification on tablet: recorded Search opening over the Live TV category hub (retained-opening.mp4), reviewed before/during/after frames, and compared the uncovered 1000x600 background region. Before/after SSIM was 1.000000; category tiles and controls remained at their original positions while the overlay and keyboard opened. The targeted retained-scene device test passed in 7.997s.

## Single-phase menu handoff
Removed the separate delayed menu-return fade. The menu remains mounted under the inline query and uses the inverse of the same 160ms reveal progress, so closing Search reveals menu items during the retract rather than waiting for a second animation. Inactive menu targets are excluded from focus and accessibility. Shared portal navigation uses the same open/close timing and retains the query until retraction completes. Targeted IPTV retained-scene/focus and shared-portal layout tests passed (2 tests, 16.457s).

Tablet Dev recording comparison: menu-lag-before.mp4 shows a blank interval after query retraction before menu restoration; menu-handoff-after.mp4 and sampled 20fps closing frames show menu restoration during the handoff, without that separate blank phase. Back/Search icon positions remain anchored. Updated Dev APK installed on tablet.

## Visible crossfade refinement
The final transition uses a 220ms linear crossfade, replacing the earlier wipe/160ms handoff. IPTV reveal starts after the inline header is placed so mount work cannot consume the animation before it is visible. The outgoing menu retains its selected-tab appearance until the fade finishes. Query opacity increases as menu opacity decreases; Back/Search stay outside both fading layers. Targeted navigation tests passed (2 tests, 16.072s). On-tablet Dev recording menu-crossfade.mp4, sampled at 20fps, shows intermediate dimmed menu labels/incoming query on opening and the reverse on closing. Updated Dev build installed on tablet.
