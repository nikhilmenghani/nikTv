# Picture comfort and player polish

## Picture controls

Default remains unfiltered. Recommended presets avoid raising black levels with a white overlay. Movie uses 6% warmth and 5% dimming; Natural 3% warmth; Bedroom 12% warmth and 25% dimming; Night light 20% warmth and 45% dimming. Standard and Bright room are neutral; use the display brightness control for a bright room. The app brightness floor is now 1%, subject to the device display hardware.

Blue light filter is an optional 0–100% warm amber overlay, off by default. It shares the existing overlay rendering path across player engines, without changing VLC SurfaceView/subtitle composition. It is not a calibrated display color-temperature or hardware blue-channel control. Dimming remains the final layer and can reach black. New values use the existing device preference backup path.

Preset schema 3 migrates untouched built-ins to these recommendations and retains saved edits, renamed presets and Custom. Explicit reset restores the recommendations. Tests cover migration, persistence, clamps, backup/restore, native color output and navigating every picture slider.

## Shared player and portal controls

Player settings icons show a non-focusable glass helper after 900 ms of stationary directional focus. Leaving the control or pressing a key hides the helper immediately. Touch does not show it, and the controls keep their size.

Fixed phone header actions use continuous neutral translucent glass rather than sampling a scrolling hero whose boundary could create a hard horizontal split. Hero/detail glass remains artwork-aware. The full programme guide uses the available sheet width, with equally aligned programme rows and footer.

## Search keyboard ownership

On a full search page or header search, Back while editing ends keyboard editing only. Query, result surface and the mounted query target remain available. A subsequent Back closes search directly to its Search origin. Explicit Close still dismisses search. Shared portal and production IPTV search regressions exercise the native IME, retained query, reactivation and selecting a result using local fixtures. Transient episode/category editor close policies are unchanged.

## Validation

Provider-free regression builds use the loopback-only Gradle network guard. Native fixtures run on tablet and Poco with muted audio; Fire TV is not interrupted. Evidence and logs are staged under `D:/workspace/artifacts`. Debug lint and focused preference unit tests supplement native keyboard, D-pad, geometry and rendering checks. The release workflow separately gates publication on all unit tests and Debug/Release lint.

## Settings alignment

Settings uses the app's dark blue-charcoal sheet palette and restrained red search accent. Settings pages follow the Settings → App updates typography baseline; settings row titles, values and search controls use the app's semantic text styles rather than the previous enlarged 18–42sp variants. Native focus frames and switch outlines are gated by active window and directional input. Logical focus is retained during touch without painting a remote outline; selection styling remains independent. Focus frames use the component shape, and grouped rows reserve padding for the outline.
