# Tablet Stalker live playback audit — December 10, 2026

## Scope and provenance

Muted, explicitly authorized live playback on Xiaomi Pad 5, Nikhil profile, Stalker portal. Existing Dev data, credentials and watch history were retained. The installed Dev baseline is the v0.6.75 production source (`9815f78f` + `22fa57ad`, installed by the parent agent at 23:19 December 9); Android package metadata uses the normal `0.1.0-dev` / versionCode 1 naming. This was a separate live investigation, not deployment validation.

Before opening content, the tablet was Awake and speaker music volume was muted, index 0/25. The stored provider cooldown had expired more than three days earlier. No refresh, provider search or programme/guide button was deliberately activated. Only the tablet was controlled; no Fire TV interaction was performed by this agent.

## Observations

| Sample | Engine / actual feed | Observed result |
| --- | --- | --- |
| STAR PLUS HD | Initial saved VLC choice; hardware AVC | Approximately 25 fps, 372–379 rendered frames per 15-second health interval, 0 lost frames and no sampled buffering during the opening observation. |
| SONY TV HD | Auto → Media3, `c2.qti.avc.decoder` | Approximately two minutes elapsed, with 105 seconds of retained healthy samples: 2,625 rendered frames, 0 dropped, suppression 0, approximately 12–18 seconds buffered. The channel changed during player-selector setup, so the Auto figures must not be attributed to STAR PLUS HD. |
| MARVEL | Auto → Media3; AVC 1920×1080, 25 fps | Approximately 2½ minutes; 3,743 rendered frames / 0 dropped at the last sample. Approximately 12.5–18 seconds buffered. Six-second segments normally loaded in roughly 0.24–0.58 seconds. No post-start buffering/error observed. |
| WILLOW CRICKET 4K | Auto → Media3; actual AVC 1280×720, approximately 30 fps | 9 minutes 24 seconds including the lifecycle checks below. No dropped frames or spontaneous refetch. Ordinary playback maintained roughly 12–22 seconds of buffer. Ninety-three retained segment-load samples ranged from 135–486 ms for roughly 6.006 seconds of media. |
| ASTRO CRICKET FHD.. | Media Next; Auto → Media3, AVC 1920×1080 at 50 fps | Correct next channel opened and reached READY in approximately half a second. First approximately 45 seconds: 2,232 rendered / 0 dropped, approximately 12–15 seconds buffered. |

All Auto samples used the Qualcomm hardware AVC decoder `c2.qti.avc.decoder`. No source-format failure requiring a VLC comparison occurred during the Auto samples.

## Lifecycle and recovery

- A five-second Home → existing task resume cycle preserved Willow video and the active session. Subsequent frame counters continued advancing with 0 drops; a screenshot confirmed visible cricket video after resuming.
- Dedicated media Pause and Play keys changed the visible transport to Play and back to Pause. The inspected pause lasted approximately 27 seconds, including evidence capture.
- Approximately 31 seconds after that deliberate pause ended, the paused-behind live window expired. Media3 reported `BEHIND_LIVE_WINDOW` (1002); its buffered tail fell to about 710 ms. Existing recovery reopened the current playlist at its default live position and reached READY approximately 353 ms later.
- That recovery did not authenticate or request a fresh `create_link`. It did not recur during the remaining uninterrupted playback. Post-recovery rendered frame counters again advanced at approximately 30 fps with 0 drops.
- Media Next moved from Willow to Astro correctly. Playback was then stopped on the Cricket category screen. Speaker output remained muted/index 0. Auto was retained temporarily for the pending build comparison; the final verified-build handoff below restores the initial VLC preference.

The only reproduced interruption was the bounded recovery after the intentionally long pause. Sustained spontaneous stutter was not reproduced in this session. Audible A/V synchronization was not assessed because volume remained zero. These samples do not establish hours-long stability or exclude an intermittent provider/network problem.

## Resource and provider request evidence

App PSS was approximately 439 MiB at an early cricket sample and 443 MiB later; this small difference is not a sustained memory-growth measurement. One CPU snapshot showed approximately 15% app CPU and 8.2% total system CPU; it is a snapshot, not a controlled benchmark.

The retained diagnostic timeline contains 61 events, all recorded HTTP responses 200, with no 429/cooldown event:

| Request action | Count |
| --- | ---: |
| create_link | 5 |
| handshake | 1 |
| get_profile | 1 |
| get_ordered_list | 12 |
| get_short_epg | 2 |
| get_epg_info | 2 |
| get_simple_data_table | 2 |

The missing-guide channels used two three-endpoint guide fallback chains. The cached Willow guide did not cause an EPG request during its long sample. Source audit by the other agent confirmed that selected-channel playback can request guide information automatically, whereas browse-card programme loading is manual; there is no stored per-profile programme-auto flag to inspect. The chains are therefore recorded as current behavior, not attributed as the cause of lag.

Offline source review explained repeated category-page requests: the player has a one-page speculative cache with a 60-second lifetime. Hindi page 6 was repeated more than two minutes apart, and Cricket page 5 was repeated approximately 9 minutes 26 seconds apart. Both exceeded that lifetime. These samples show ordinary expiry rather than an immediate request loop; they do not establish a cause of stutter.

## Verified build comparison and final state

An initial additional Dev comparison is **excluded from updated-source validation** because its APK output path was ambiguous. Only the following rerun is attributed to the updated picker and passive-guide code.

The parent explicitly rebuilt with `regressionBuild=false` and `fireTvApk=true`, checked the Gradle artifact-location output and `output-metadata.json` (`com.nikhil.niktv.debug`), and the tablet received that exact APK with `adb install -r`. Its SHA256 is `7FA9E9F557DC70A5DDA9E1898B31F92347B40D32BA73CDDCE922720ACD1EE1A2`, size 205,555,759 bytes, modified December 10 at 02:07:03 EST. No app data was cleared.

The same cached Willow feed played in Auto for approximately 2 minutes 55 seconds after READY: hardware `c2.qti.avc.decoder`, AVC 1280×720 at approximately 30 fps, 4,929 rendered / 0 dropped at the final retained sample, suppression 0 and approximately 12.6–22.2 seconds buffered. No post-start rebuffer or error was observed. Its provider timeline contains one `create_link` (HTTP 200, 269 ms) and one background `get_ordered_list` page 5 (HTTP 200, 475 ms); no EPG, authentication or 429 event occurred during this comparison.

After measurement, playback was paused and the saved engine was changed back to its **initial VLC preference**. The real player UI exposed `Player: VLC` and `Play`, confirming the handoff retained pause intent. Playback was then exited. Final state: Stalker → Cricket category, tablet idle, speaker muted/index 0/25, saved profile/data retained, VLC restored.

## Preventive guide fixes versus the reported stutter

`SelectedLiveGuidePolicyTest` passed all **5 offline tests**, with 0 failures/errors and intercepted responses only. They verify that passive selected-channel guide denial cannot authenticate or consume foreground capacity; explicit manual refresh retains authentication recovery; normal guide fallback and published programme reuse remain; and cancellation charges an attempt only once a request was actually sent, with replay spacing preserved without blocking another channel.

These guide safeguards are preventive request/authentication fixes. This live session did not reproduce the reported spontaneous stutter, so it does **not** establish that optional guide calls caused that issue or that the preventive fixes eliminate every possible cause. The longest unchanged-channel sample was approximately nine minutes, with a deliberate background/resume and long pause; it is a bounded check rather than an hours-long soak or an assessment of audible A/V synchronization.

## Local evidence

- [Hindi baseline health](hindi-baseline.log), [English baseline health](english-baseline.log), [Willow and Astro baseline health](cricket-baseline.log), [verified Dev health](verified-dev.log).
- [Whitelisted request timeline](provider-requests.json) separates baseline and verified Dev requests.
- [Verified APK identity/hash](verified-apk.json).
- [Visible cricket video after background/resume](cricket-after-resume.png).

Health logs retain decoder/state/frame/buffer evidence and a small segment-load sample. Provider metadata omits endpoints, response bodies, MAC addresses, credentials, stream URLs and tokens. The first unattributed comparison is excluded from these committed health logs and updated-source conclusions.
