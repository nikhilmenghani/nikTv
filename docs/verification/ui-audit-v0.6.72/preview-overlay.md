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

The before captures below are layout fixtures showing the old Video resize sheet, not a provider stream. The updated tablet and Poco captures come from the `verified-tablet` and `verified-poco` runs; the Fire TV capture comes from `final-firetv`. They include corner alignment and inactive-window action styling. They show each device's normal fixture configuration: four choices across on tablet/TV and two columns on the portrait phone. Fit is selected in the before captures; the test previews Fill in the after captures. The actual mobile player is also checked in landscape through the production-player tests.

The fixture renders the production picker composables over a plain background. It verifies bounds and navigation but cannot establish codec or provider playback behavior. The attachment/window/input fixes are covered separately by device tests; a still screenshot alone cannot prove a flash-free focus transition.

| Device | Before | After |
| --- | --- | --- |
| Xiaomi Pad 5 | [Old resize sheet](tablet-video-before.png) | [Compact corner preview](tablet-video-after.png) |
| Poco X3 Pro | [Old resize sheet](poco-video-before.png) | [Compact phone preview](poco-video-after.png) |
| Fire TV | No matching old-popup capture | [Compact corner preview](firetv-video-after.png) |

After originals: `D:/workspace/artifacts/clean-ui/verified-tablet/3-PlayerPreviewOverlayDeviceTest/compact-preview-resize-shared.png`, `verified-poco/1-PlayerPreviewOverlayDeviceTest/compact-preview-resize-shared.png`, and `final-firetv/0-PlayerPreviewOverlayDeviceTest/compact-preview-resize-shared.png` under the same artifact root. Separate `-narrow` captures cover 280 dp/1.3-font-scale stress cases without overwriting these normal-layout images.

[Picture mode over the actual Fire TV player](firetv-player-picture-after.png) shows the regular Media3 route with a silent local colour-bar clip. This is a production screen rendered by the regression application, with synthetic title/profile data. It is not a content-provider playback sample.

Separate production-route tests render the actual regular and Sports player screens with silent local media. `PlaybackEngineFixtureTest.bottomSettingsUseRealIptvAndSportsPlayersAcrossEngines` covers Settings entry, nested Picture settings, Back, selected-mode focus and dock stability in regular/Sports Media3 and VLC. `PlayerVisualOptionsTest` covers preview, persistence and cancellation through actual player controls. These local-media checks do not contact content providers.

`PlayerPreviewOverlayDeviceTest` covers selected entry, adjacent choices, unchanged focused/unfocused bounds, direct Back restoration, footer reachability, 280 dp/larger-font layouts, the right-edge position and outside-tap dismissal. `ActionButtonFocusShapeDeviceTest` also checks touch-to-D-pad styling and a real undimmed modal handoff: the underlying logical target stays focused, its white frame hides, and Back restores the same visible frame and bounds without focusing another action.

| Device | Preview checks | Action shape/input/window checks |
| --- | --- | --- |
| Xiaomi Pad 5 | 5 passed | 4 passed |
| Poco X3 Pro | 5 passed | 4 passed |
| Fire TV | 5 passed | Exact TV focus/shape tests passed; phone-capability comparison is inapplicable |

Earlier Fire TV automation needed to connect before launching the fixture; late connection returned an empty accessibility tree. Subsequent runs establish initial focus before opening the preview and pass. The opt-in audit listener also restores physical rotation after each case, avoiding viewport contamination from sensorless TV rotation tests. See the main audit report and result manifest for the final per-method outcomes.
