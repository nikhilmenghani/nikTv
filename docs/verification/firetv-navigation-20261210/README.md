# Fire TV navigation follow-up — December 10, 2026

The interrupted Fire TV audit is complete. Latest results contain **108 passed checks and one tablet-only assumption skip**, with no unresolved failures or missing planned methods. Poco and tablet each passed their 26 affected regression checks. [The compact evidence manifest](evidence.json) retains every method's status history and raw-log reference.

| Scope | Passed | Not applicable | Failed / missing |
| --- | ---: | ---: | ---: |
| Previously pending 68 checks | 67 | 1 | 0 / 0 |
| Current 94-method execution plan | 93 | 1 | 0 / 0 |
| Additional follow-up methods | 15 | 0 | 0 / 0 |
| Total unique Fire TV methods | **108** | **1** | **0 / 0** |
| Poco affected checks | 26 | 0 | 0 / 0 |
| Tablet affected checks | 26 | 0 | 0 / 0 |
| Offline unit checks | 14 | 0 | 0 / 0 |

These are latest results per unique method across scoped builds and targeted reruns, including an audio-clock diagnostic. They are not one full-suite run on a single final APK. The 188 Fire TV attempts include earlier failures; 34 methods required a subsequent correction or rerun. Raw instrumentation status was cross-checked for all 188 Fire TV attempts and 52 portable results across 116 logs. The earlier 53-check baseline remains historical and is not added to this total.

The separately authorized [tablet Stalker Live TV investigation](../stalker-live-20261210/README.md) sampled five channels, with no sustained spontaneous stutter reproduced. The longest channel sample lasted 9 minutes 24 seconds; a deliberate long pause caused an expired live window that recovered in approximately 353 ms without reauthentication. All playback remained muted, so audible synchronization and an hours-long soak are outside those results.

The single skip is `MatchNavigationAuditDeviceTest#tabletSeriesTwoColumnMatchesReturnThroughHeaderAndUseSeriesCallback`: its `smallestScreenWidthDp >= 600` assumption intentionally excludes this native Fire TV layout.

## Production changes validated

- **Guide isolation (`640752b4`):** automatic selected-channel guide enrichment cannot reauthenticate or consume foreground-reserved request capacity. Channel identity priority, full fallback, manual recovery and spacing after sent cancellations remain intact. This prevents metadata recovery from interfering with working playback; it does not establish that guide requests caused the earlier stutter.
- **Player focus (`4f26b235`):** IPTV and Sports Media3/VLC share one opening handoff. Real control focus or navigation consumes the entry; pending Play/Pause requests cannot steal Settings focus, and returning from a modal cannot rearm them. Tests cover paused Settings → Left, embedded channel retention, real video-entry handoff, Back layers and error recovery. MPV uses the shared Media3 controls.
- **Settings windows (`1b44555e`):** selected picker entry belongs to the actual sheet window, and return targets the original control. Native IME Back hides the keyboard while retaining the editor instead of moving to Done.
- **Remote controls (`2ad792ea`):** compact LAN controls and their footer have reciprocal D-pad routes.

The matrix also validates the previously implemented compact picture/speed/caption/intro/player-choice overlays, stable adjustment geometry, series More/Cast/Related sheets, provider row loading and scrolling headers.

## Test corrections distinguished from app defects

Merged secondary text on a parent settings row was being mistaken for the selected child option. Native traces showed that the first arrow arrived before the child window owned input. Readiness now requires the primary label, RadioButton role and active native Compose focus. Strict immediate first-key and reopening checks remain; no settling delay or extra screenshot hides the transition. The speculative picker viewport and acknowledgment changes were removed; `InitialFocusEntry` retained its established policy.

Other corrections use live Compose focus on older Fire OS, runtime TV options, the current More/season dropdown routes, and the actual compact error-control adjacency. Embedded fixtures acknowledge their new browse-dismiss revision before sending Down. Paused VLC readiness requires a genuinely painted fixture frame and the correct domain's native session evidence; live VLC runs with clock advancement. An unopened or black paused live source is not accepted as success.

## Scope and limits

Fire OS was awake with CEC disabled and music muted while the physical TV stayed off. Fixtures used local loopback media and fake metadata, without provider calls. The 14 unit checks ran with Gradle offline mode and the loopback-only network guard: seven opening-focus, two initial-entry and five selected-guide policy tests passed.

The inactive HDMI audio sink stalled an audiovisual fixture at clock 0 / one frame, while its video-only equivalent advanced about 10 seconds / 244 frames; AudioFlinger reported buffer timeouts. TV control tests therefore explicitly opt into `headlessVideoOnly=true`. Normal audiovisual defaults remain unchanged. This verifies video/navigation/control intent, not audible HDMI output, A/V synchronization, provider availability or an uninterrupted multi-hour provider session.

## Final builds and device state

| Artifact | SHA-256 |
| --- | --- |
| Regression ARM32 | `86f057d1c973ea9ae01995a82c1dc8cdbb2025680c1a7c9aead32409591fb5cd` |
| Regression ARM64 | `1dcc1720640652c846fb27c5c2d4687c031333a4b0769b571dcd17af1df614a1` |
| Final Fire TV tests (I) | `7569ba61147cd49227e4399fa544ab4c66308a1c9839248e1a82bbb6dfa00cb6` |
| Portable tests (G) | `1129515052138c732986b2e7995137b91f0e39a62647019c48bcbbe0c77660f3` |
| Dev ARM32 | `df3e4118c0ad0afb676cf90620e65a0196f0ddd90b11d7ac9b7a3e6b8b5f7550` |
| Dev ARM64 | `51f4d81f37939bbcd54f54a6b06f985977b48d674cd73c9b4f74ddf03f5c9ca9` |

Regression ABI variants have identical DEX. The frozen Dev source manifest verifies equivalence to main `2ad792ea`, with test reliability commit `45e7661c`; its build-start HEAD records `4f26b235`.
The final I test APK was also used for Poco's corrected landscape-host long-form fixture; all assertions were retained.

Current ARM32 Dev was installed on Fire TV with saved data preserved. Only the disposable regression packages were removed. Dev was not launched over the active LAN after installation, avoiding a provider request. Fire TV was restored to **Asleep / display OFF / music muted**, then original CEC `1` was restored and HDMI control verified enabled. Native components were tested through the isolated regression app; final Dev entry smoke on Fire TV is not claimed.

Both portable devices have the verified ARM64 Dev installed with data preserved. With no default network, Poco opened cached Torrent Home in portrait; tablet opened cached IPTV Home in landscape with Continue Watching populated. Neither recorded a fatal exception. Tablet Right → Movies and Left → Home were checked without activation; Poco's bounded arrows reached profile focus only, so broader portrait navigation is not claimed. Dev was stopped before restoring original radios/orientation; disposable packages were removed and music left muted at speaker volume zero. These are bounded offline startup checks, not full online playback or completed-render timing measurements.

Raw local artifacts are under `D:/workspace/artifacts/clean-ui/`; consolidation, portable summaries, build manifests and final state are under `D:/workspace/artifacts/`. These raw logs/screenshots stay outside Git. [The December 9 manifest](../firetv-navigation-20261209/pending-firetv.json) and [observations](../firetv-navigation-20261209/PLAYER-OBSERVATIONS.md) retain the interrupted audit history.
