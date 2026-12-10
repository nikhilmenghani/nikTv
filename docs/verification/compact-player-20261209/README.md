# Compact player and browsing follow-up — December 9, 2026

## Changes

- Picture editing stays in the same compact, undimmed corner overlay as its picker. Mode choices have equal widths, adjustment tracks reuse the player seekbar painting, and focus never changes track/thumb geometry. Cancel/Save have equal heights and stay outside the scrolling body.
- Speed, player selection, subtitles, Intro and Gestures use compact shared controls. Close is reachable, selected status is neutral, header controls have separate outlines, and switch/dismiss backgrounds match their rounded shapes. Adjustment values scale with the chosen text size.
- Playback errors use one compact recovery panel shared by regular/Sports ExoPlayer and VLC. Technical output is behind Details; actions share equal sizes. Busy Reauthenticate retains its node and rejects repeated activation. Details remembers child-window D-pad use and returns to its persistent origin.
- Series Watch trailer and Info are in More. Cast uses the full sheet width, and actor credits have a compact neutral header. Delayed actor credits cannot reclaim focus after header navigation.
- Wide browsing menus scroll away from the page top through the normal content route. No Back shortcut was added. The normal menu glass is darker to separate it from poster text.
- Provider preview windows retain their last valid provider anchor when a public Genres/Providers row enters view. Empty out-of-window demand exits before loading state changes, preventing the terminal provider skeleton loop without extra requests.

## Auto player gap

Fire TV reported `PARSING_CONTAINER_UNSUPPORTED` / `NoDeclaredBrand`; the user confirmed VLC could play the same video while the preference was Auto. The previous recovery path was restricted to live decoder/startup failures, so this VOD container classification could not reach it.

The shared policy now allows one Media3-to-VLC handoff per attempt for unsupported container/manifest errors when VLC is compatible. It preserves the Auto preference, URL, headers, queue, resume position and current play/pause intent. HTTP/authentication/rate-limit errors, malformed-data errors, explicit engine selections, DRM, offline Media3 policy and incompatible split-audio/header/custom-source paths do not enter this handoff. It does not request a new provider link or authentication session. The media engine naturally reads the same stream again.

Review also found Sports stored play intent below its engine branch, so a pause made after startup could be lost during handoff. That state now survives engine replacement.

## Validation

Targeted device checks use isolated regression packages with synthetic profiles, fixed metadata and silent loopback video. Stable/Dev app data is preserved. Unit tests run in Gradle offline mode with a loopback-only Java network guard; external DNS and sockets are denied. Source credentials and release workflow preflight checks passed.

The combined latest outcomes in `results.json` record **41 passing Poco methods and 43 passing tablet methods**, plus **8 passing offline unit tests**. Two wide-provider detail methods are not applicable to the Poco fixture and are explicitly retained as such; they passed on tablet. The totals count methods, so the single production-player method that loops four regular/Sports engine combinations is not counted four times. Superseded failures remain in the local raw runs, including measurements taken during native sheet/system-bar entry and a VLC fixture that incorrectly required a playing-frame counter for a paused still. Those harness fixes retain strict clock, focus, layout and callback assertions. The touch-to-D-pad Details regression exposed an unfinished Retry entry and child/parent input ownership that required production fixes. Its final immediate-Down assertion also needed native-window readiness in the test: a retained accessibility focus flag alone can become visible before Android returns input ownership. With an active parent window and active Compose Details focus, one Down reaches Retry in touch and remote cases; no focus-group trap was removed.

Fire TV has not been navigated, installed or used for playback retests during this batch. Its original screenshots are before evidence, not proof of the updated layout. The pending Fire TV audit and new follow-ups remain in [the pending checklist](../firetv-navigation-20261209/PENDING.md). Local fixture results do not certify every live provider stream or Fire TV codec variant.

## Screenshots

| Original Fire TV observation | Updated tablet production controls in local fixtures |
| --- | --- |
| ![Original picture editor](before-picture-firetv.png) | ![Compact picture editor](after-picture-tablet.png) |
| ![Original speed sheet](before-speed-firetv.png) | ![Compact speed sheet](after-speed-tablet.png) |
| ![Original playback error](before-error-firetv.png) | ![Compact recovery panel](after-error-tablet.png) |

![Phone picture editor](after-picture-phone.png)

![Compact subtitle controls](after-subtitles-tablet.png)

![Neutral player choices](after-player-tablet.png)

![Inset dismiss and shared switch spacing](after-gestures-tablet.png)
