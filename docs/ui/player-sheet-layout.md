# Player choice-sheet layout

The sheet migration exposed two shared layout problems. Player focus chrome used `requiredSizeIn` after explicitly sized choices and scaled the focused drawing by 10%. This let the drawing exceed its row and overlap adjacent presets. A new modal sheet window also revealed Android system bars above the immersive player. The resulting navigation-bar inset lifted the underlying dock (68 pixels on the test tablet; 62 pixels on Poco landscape).

`TileOptionsSheet` now captures the owning window's hidden system bars and applies that policy to the sheet window before layout. It does not change the owning Activity's policy on dismissal. Nested sheets inherit the same behavior. Ordinary non-fullscreen windows retain their existing visible bars.

Player focus chrome respects measured constraints and does not scale inside a shared sheet. Focus still uses the same rounded border and selected state. Speed presets have explicit 48dp rows. The Sports focus helper delegates to the regular player's implementation, so fixes apply to both. ExoPlayer, Flow/MPV and VLC use these shared choice surfaces, including Torrent and split-view callers.

The option checks also found a separate Back handoff bug with a floating cricket score: the transparent video focus target was absent while controls were visible. Back tried to focus the absent target and then removed the focused control, allowing the badge to become a fallback. Regular and Sports player hosts now keep that target mounted while showing controls. The cricket regression verifies return to transport, hiding controls without selecting the badge, and explicit Up entry into the badge.

## Validation

- Local-data geometry checks on Xiaomi Pad 5 and Poco X3 Pro in short landscape record every dock layout event through sheet opening and closing, not only the settled position. They verify choice separation, remote movement, Back and direct origin focus.
- Choice surfaces: resize, picture, Sports picture, engine, source quality, speed, decoder, audio, subtitles, gestures, playback information, intro timing, programme summary and full guide.
- Actual-player checks cover ExoPlayer/VLC visual preview/save/cancel, audio/speed, settings-ribbon navigation, quality selection, regular/Sports gestures and timeout, captions, and regular ExoPlayer/Sports VLC cricket navigation with intercepted data.
- No IPTV/content-provider calls are required for these tests. The tablet remains muted; Fire TV is untouched.

Final results: all fourteen sheet variants passed on both devices with unchanged dock rectangles and no resize-choice intersection. Five actual-player option checks passed on tablet, regular/Sports gesture checks passed on Poco, and the strengthened cricket tests passed for regular Media3 and Sports VLC. Included-caption loading/switching/seeking/off/return also passed on tablet. Debug lint passed. These player changes follow the published v0.6.63 collection-controls release and are not included in that tag.
