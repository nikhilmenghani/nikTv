# Compact video preview

Video resize and Picture mode now share a compact, undimmed preview dialog. It sits at the bottom-right of the available window, up to 440 dp wide, so the effect on the video remains visible. Other player choices keep their existing sheets. This intentional exception is recorded in [the popup audit](../../ui/popup-presentation-audit.md#live-video-preview-exception).

## Scope and source

- Baseline: main `b75a2fd6` (v0.6.72).
- Shared presentation: `b385f56f`; narrow-window footer: `9795affa`; exact focus bounds: `183aff8e`; explicit corner alignment and outside-tap dismissal: `7fbec92a`.
- Shared action chrome also follows the active window and input mode (`8adb77ce`). A retained underlying focus target no longer draws a second white frame behind the modal; touch does not draw a remote frame. This changes styling without clearing or moving focus.
- The regular and Sports player screens use the same resize and picture controls, including their Media3/MPV and VLC routes. Split view retains its existing direct Fit/Fill/Zoom action rather than opening another size sheet.
- Save/Apply persists a choice; Skip, Back and an outside tap discard its preview. The content can scroll inside the height cap while the footer remains reachable. At 280 dp with larger text, Picture mode places Settings above equally sized Skip/Apply buttons without replacing their focus nodes.
- The device-level Modern menu search switch has no dependency on player presentation, video sizing or player preferences. No text editor or IME is introduced by these preview controls.

## Evidence and limits

The before captures below are layout fixtures showing the old Video resize sheet, not a provider stream. After captures use the shared resize fixture from build `5a6f2e9a48ad62cc1ae47b975ad0bce66dcd41f5`, including corner alignment and inactive-window action styling. They show each device's normal configuration: four choices across on tablet and two columns on the portrait phone. Fit is selected in the before captures; the test previews Fill in the after captures.

The fixture renders the production picker composables over a plain background. It verifies bounds and navigation but cannot establish codec or provider playback behavior. The later native-window attachment fix (`55b1d756`, completed in `bf7bd1f4`) changes entry readiness rather than this presentation; these images are not presented as validation of that later fix.

| Device | Before | After |
| --- | --- | --- |
| Xiaomi Pad 5 | [Old resize sheet](tablet-video-before.png) | [Compact corner preview](tablet-video-after.png) |
| Poco X3 Pro | [Old resize sheet](poco-video-before.png) | [Compact phone preview](poco-video-after.png) |

After originals: `D:/workspace/artifacts/clean-ui/focus-tablet/1-PlayerPreviewOverlayDeviceTest/compact-preview-resize-shared.png` and the corresponding `focus-poco` path. Separate `-narrow` captures cover 280 dp/1.3-font-scale stress cases without overwriting these normal-layout images.

Separate production-route tests render the actual regular and Sports player screens with silent local media. `PlaybackEngineFixtureTest.bottomSettingsUseRealIptvAndSportsPlayersAcrossEngines` covers Settings entry, nested Picture settings, Back, selected-mode focus and dock stability in regular/Sports Media3 and VLC. `PlayerVisualOptionsTest` covers preview, persistence and cancellation through actual player controls. These local-media checks do not contact content providers.

`PlayerPreviewOverlayDeviceTest` covers selected entry, adjacent choices, unchanged focused/unfocused bounds, direct Back restoration, footer reachability, 280 dp/larger-font layouts, the right-edge position and outside-tap dismissal. `ActionButtonFocusShapeDeviceTest` also checks touch-to-D-pad styling and a real undimmed modal handoff: the underlying logical target stays focused, its white frame hides, and Back restores the same visible frame and bounds without focusing another action.

| Build `5a6f2e9a` | Preview checks | Action shape/input/window checks |
| --- | --- | --- |
| Xiaomi Pad 5 | 5 passed | 4 passed |
| Poco X3 Pro | 5 passed | 4 passed |
| Fire TV | Rerun pending | Rerun pending |

Fire TV's earlier fixture runs could not establish initial Origin focus before opening a preview. Its automation connection/window-entry diagnostics and reruns remain in progress. This is not a verified production-player failure or a Fire TV pass. See the main audit report for subsequent build and device results.
