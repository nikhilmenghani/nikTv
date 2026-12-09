# UI and navigation audit

Base: clean main at `b75a2fd6` (v0.6.72), checked against `origin/main`. Audit date: December 9, 2026. Devices: Fire TV (Fire OS/API 30), Xiaomi Pad 5 and Poco X3 Pro. Stable app data is preserved. Automated navigation and playback controls use a separate regression application with synthetic profiles, loopback providers and silent local media.

## User-visible changes

- Settings → Device & display → **Modern menu search** chooses inline menu search or the legacy dedicated search page. The choice belongs to the device. Portrait phones already use their dedicated search UI.
- Video sizing and picture preview use a compact, undimmed corner popup so the video remains visible. Other player choices retain the shared sheets.
- Shared focus entry waits for window and layout readiness. Modern search closes keyboard and editor together on Back and returns directly to Search. Category/episode search handles Fire TV's floating keyboard.
- Easy cards and shared search/clickable controls read composition locals consistently across focus redraws; focus chrome follows input mode.
- My List shares progress indexing; backup activity decoding runs on IO and is observed only while its viewer is open.

The modern-search switch defaults on and belongs to the device. Turning it off opens a dedicated search page from the wide header. The shared header applies this choice to IPTV, Sports and Torrent/public-source routes. Portrait phones and Easy layouts retain their dedicated search presentation. Search request policy, portal credentials and profile permissions are separate settings.

The preview popup keeps the video undimmed, stays in the lower-right corner and caps its width at 440 dp. Save/Apply keeps the preview; Skip, Back or an outside tap discards it. A constrained window scrolls its content while retaining its action buttons. See [before/after screenshots and scope](preview-overlay.md).

## Change boundaries

The implementation is split into small commits. Main feature entry commits are listed here; subsequent fixes and regressions remain separate commits in the same history.

| Area | Entry commit | Reason |
| --- | --- | --- |
| Modern/legacy search choice | `6a55e0d2` | Allow either wide-header search presentation without changing provider policy. |
| Compact video preview | `b385f56f` | Leave the video visible while choosing size or picture settings. |
| Shared focus composition | `6edb5c23`, `281ef0d4` | Keep the focused layout node stable during styling redraws. |
| Window/attachment focus entry | `a99f9f73`, `bf7bd1f4` | Enter the intended control only after its actual window and layout are ready. |
| TV action focusability | `6389c93d` | Keep shared buttons reachable when Fire OS reports touch input. |
| IME activation and dismissal | `43f8b9bd`, `ca90a8f8`, `16f8c232`, `02526701` | Prevent keyboard reopening and restore the originating search control directly. |
| Library and Sports entry | `0e420d69`, `dda6aa36`, `749f7420`, `e1236c7b` | Keep tab entry and explicit return destinations distinct. |
| My List rendering | `c90d99c7` | Reuse a screen-level progress index across cards. |
| Backup activity viewer | `81453cd3` | Decode on IO and observe only while the viewer is open. |

## Validation approach

Test initial entry, first/last items, horizontal/vertical navigation, touch-to-D-pad changes, popup close/return, keyboard Back and late data publication. Preserve strict focus history and geometry checks. Run failed cases independently after resetting only the disposable regression package to distinguish state contamination and obsolete expected labels from production defects.

Actual Dev entry and native remote checks supplement fixtures. A successful fixture does not prove content-provider availability, all codecs or every possible profile/device combination. No release or zero-bug claim is implied by this audit.

Coverage includes shared IPTV Stalker/Xtream presentation, unified Sports source/menu routes and Torrent/public-source navigation; modern/legacy search, local typing and IME submission; Home/My List rails; live-category filters and refreshed catalogues; episode list/grid and delayed inserts; selected-season entry; source-choice menus; profile/PIN/admin controls; settings sections; captions; player settings and Back unwinding; and split-view queue/settings/seek isolation. Short-window, landscape, larger-font and touch-to-D-pad cases complement the normal tablet/TV layouts.

Actual regular and Sports player screens are exercised with Media3 and VLC and silent local clips. Shared preview components also serve the MPV route; this audit does not claim independent MPV codec coverage or external-player compatibility for every source.

Fire OS can draw the correct focus frame while retaining an older virtual accessibility tree. For affected controls, tests use fresh rendered focus geometry or the actual Compose/native owner, followed by native key navigation and activation. A stale accessibility flag alone is not treated as evidence of a production routing failure. Assertions still reject an intermediate Back/Home/other-tab focus event where that transition is covered.

The opt-in audit listener connects automation before launching its fixtures and restores physical display rotation afterward. This matters on sensorless Fire TV: an earlier global-rotation test left it in a portrait viewport. That contaminated layout evidence was discarded and the affected paths rerun in the natural TV window.

## Final results

The latest completed outcome for each applicable device/method is recorded in [device-results.json](device-results.json). This consolidates targeted reruns after fixes; it is not a claim that every test ran in one clean full-suite invocation.

| Device | Applicable device checks passed | Inapplicable fixture cases | Remaining applicable failures |
| --- | ---: | ---: | ---: |
| Fire TV | 54 | 1 | 0 |
| Xiaomi Pad 5 | 61 | 0 | 0 |
| Poco X3 Pro | 66 | 1 | 0 |
| Total | 181 | 2 | 0 |

Fire TV's rapid production-tab switch/outage/Back case additionally passed three consecutive repeat runs with native/Compose focus diagnostics. The retained-search navigation case then passed on all three devices. Episode title/metadata changes and multiple inserts preserve the actually selected native episode on Fire TV; source assertions also reject detachment or intermediate Back focus in that scenario.

The two exceptions are explicit: the phone-to-TV proportion comparison cannot emulate phone hardware on an actual TV; a tablet-only source-settings fixture was mistakenly scheduled on portrait Poco. The phone's six MobileSettings checks and the actual TV focus/shape checks pass. The raw skip/failure outcomes remain in the manifest with N/A annotations rather than being relabelled as passes.

All 13 targeted unit tests passed: progress lookup (5), asynchronous backup activity (4), initial focus entry (2) and search preferences (2). `assembleDebug`, `assembleDebugAndroidTest` and `lintDebug` passed. Automated tests use local fixtures/loopback and Gradle offline mode; the audit does not stress or benchmark real IPTV authentication servers.

## Installed Dev build

The final production tree is `162b224e68779e17a5145f5e1ef119c64d007eb3` (last production change `749f7420`). Later commits change tests and documentation only. [dev-build.json](dev-build.json) records the source commit, APK sizes and SHA-256 hashes. The arm64 Dev APK was installed with `install -r` on tablet and Poco, and the armv7 Dev APK on Fire TV. No app/profile data was cleared. Stable NikTV was untouched.

Settled Home captures from the installed Dev app: [Fire TV](firetv-dev-home.png), [tablet](tablet-dev-home.png), [Poco](poco-dev-home.png). These use the existing saved setup and are separate from the synthetic navigation fixtures. Hero titles differ because the app rotates its artwork; they are not a controlled before/after visual comparison.

Installation receipts: [Fire TV](firetv-installation.json), [tablet](tablet-installation.json), [Poco](poco-installation.json). All three Dev processes were running without a fatal exception logged for their current PID at the final check. The disposable regression application and instrumentation APK were then removed from each device. Fire TV's original rotation (0), auto-rotation setting (1) and Simple TV launcher accessibility service were verified restored. No provider playback was started in the installed Dev app.

The audit leaves the existing modern-search default enabled. To try legacy search, open **Settings → Device & display → Modern menu search** and turn it off. This is a presentation preference local to each device.

## Evidence

- [Rendering measurements](performance.md)
- [Rendering metrics](performance-metrics.json)
- [Compact video preview before and after](preview-overlay.md)
- [Tablet modern search](tablet-search-modern.png) and [legacy search page](tablet-search-legacy.png), captured from real-window fixtures with the production controls.
- [Fire TV Home baseline](firetv-before.png), captured before the audit. This is context, not a matching before image for the preview popup.

Raw logs and additional screenshots remain under `D:/workspace/artifacts/clean-ui/`; the result manifest gives each relative log path. Build logs are under `D:/workspace/artifacts/ui-audit-*.log`. No release was created for this audit.
