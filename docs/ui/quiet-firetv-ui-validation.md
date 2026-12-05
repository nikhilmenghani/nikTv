# Quiet Fire TV UI validation

Validated on 2026-12-05 using Fire TV AFTKRT, Android API 30, ARMv7. These checks used the isolated `com.nikhil.niktv.regression` package and a private 1920 × 1080 virtual display. The stable and Dev apps were not launched, navigated, updated, or modified.

## Physical state and test scope

Before, during, and after the runs, the physical display remained noninteractive. Power was sampled every 100 ms during each fixture and checked using `dumpsys power` between runs:

```text
mWakefulness=Asleep
mHalInteractiveModeEnabled=false
mLastSleepReason=hdmi
Display Power: state=OFF
STREAM_MUSIC Muted: true
streamVolume:0
```

No Activity, wake command, physical input injection, permission prompt, or media playback was used. D-pad events went directly to the private Compose root; Back used that Presentation's local dispatcher. The private window remained nonfocusable to the system and could not create a new default-display window. Collection data was synthetic and injected; the Torrent fixture bypassed Home metadata fetches, and the checks made no content-provider requests.

## Results

These are combined results from targeted reruns, rather than a claim that a single full foreground Fire TV suite passed.

| Fixture | Result and actual coverage |
| --- | --- |
| IPTV TMDB collection | Passed. All 12 sampled entry frames kept Sort & filter focused. The real pager received the applied Newest query, prefetched page 2 once, and appended while retaining the visible focused tile and its vertical position. |
| Torrent TMDB collection | Passed with the real collection screen and injected ViewModel source. Query ownership, 12 stable toolbar frames, automatic page append, one request per page, and a visible stable focus anchor were checked. AndroidView skeletons used the real private Compose Owner. Native window entry focus was not simulated for this fixture. |
| Provider collection | **Partially checked; visible append anchor explicitly skipped.** Toolbar ownership, all 12 focus frames, and the applied query were checked. The private host then reported the focused tile with empty bounds. JUnit marks this unsupported; equal empty rectangles cannot count as proof of visible focus preservation. |
| Player settings ribbon | Passed. Opening retained Settings, Left entered the adjacent final setting, all 11 compact actions were reachable, and local Back returned directly to Settings. The transport dock's bounds stayed fixed. This uses real shared controls with synthetic actions, not a playing video. |
| Shared settings rows | Passed. D-pad traversed picker, editor and switch; activating the switch retained usable navigation. Rows aligned without overlap, and directional focus made zero keyboard-show requests. Native picker/editor windows were not opened. |
| Native modal sheets and real IME | **Explicitly skipped.** Fire OS rejects Material application Dialog windows from a private Presentation without an Activity application-window token (`WindowManager.BadTokenException`). No Activity/default-display/wake fallback was attempted. |

The valid checks therefore cover four complete fixture cases plus two explicitly unsupported cases. The provider case also has the limited successful checks described above. Real foreground sheet selection, nested native Back/IME handoff, HDMI presentation timing, and every Fire TV window transition remain outside this no-wake validation.

## Evidence and interpretation

Local evidence is stored in `D:/workspace/artifacts/collection-paging/firetv/`:

- `quiet-collection-final-tests.log`: successful IPTV/Torrent query and append checks; the original bundled provider anchor result must be read with the limitation above.
- `quiet-provider-scope-tests.log`: the final separate provider case with the explicit unsupported-anchor assumption.
- `quiet-final-tests.log`: unchanged settings/ribbon passes and native-modal skip from the preceding full class run.
- `before-state.json` and `final-state.json`: physical sleep/mute state.
- `quiet-tmdb-*-query.png`, `quiet-tmdb-*-appended.png`, `quiet-player-ribbon.png`, and `quiet-settings-controls.png`: private framebuffer captures, not physical-screen screenshots.

Earlier apparent toolbar failures were traced to the test requesting the previous portal's identically labelled node before deferred `setContent` replacement. Current fixtures require a unique portal title and the new composition's SideEffect before input. A separate early append assertion sampled an unfinished user-directed smooth move; the response now stays gated until focused labels and bounds are stable across rendered frames. These harness findings are distinct from the defensive production initial-focus cancellation/latest-state fixes reviewed in the same change.

Private screenshot readback is asynchronous and does not establish physical transition smoothness. Native foreground tests on the other connected devices supply the complementary window/IME coverage; they must be reported separately.

After evidence was pulled, only `com.nikhil.niktv.regression.test` and `com.nikhil.niktv.regression` were uninstalled to recover storage. Stable `com.nikhil.niktv` and Dev `com.nikhil.niktv.debug` remained installed. The final power/audio check still showed Asleep, display OFF and music muted at zero.

## Reproduction

Build/install the isolated ARMv7 regression app and its test APK, leave Fire TV already asleep and muted, then run:

```text
adb -s <fire-tv> shell am instrument -w -r -e quietVirtualDisplay true -e class com.nikhil.niktv.ui.QuietTvCollectionSheetsDeviceTest com.nikhil.niktv.regression.test/androidx.test.runner.AndroidJUnitRunner
```

The class contains separate provider, IPTV, Torrent, player-ribbon, settings-row and native-window-scope cases. Without the explicit opt-in or an already sleeping physical device, quiet fixtures skip rather than wake the TV.
