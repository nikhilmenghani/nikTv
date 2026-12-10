# Fire TV D-pad navigation audit — December 9, 2026

## Status and evidence

**Resume checklist:** [PENDING.md](PENDING.md), with [the exact pending methods](pending-firetv.json). Fire TV remains off limits until the user says it is free.

This audit exercises current production controls on the connected Fire TV with an isolated regression application. Tests use synthetic profiles, fixed metadata, intercepted/loopback services and silent local video. Stable and Dev user data are not test fixtures and must remain intact.

**Interrupted at the user’s request.** The user instructed us not to interrupt Fire TV, so the runner and regression process were stopped. No remaining Fire TV test is marked passed or complete. The counts below are the recorded results at that stop, not a completed audit.

| Evidence stage | Completed method results | Passed | Failed | Meaning |
| --- | ---: | ---: | ---: | --- |
| Baseline before the three focus fixes | 24 | 24 | 0 | Prior-code coverage, retained separately |
| Updated-code partial run | 36 | 29 | 7 | Individual completed entries in `methods.json` |

The next SearchLayout group started but has no completed method result. Its log ends with a terminated regression process; treat it as interrupted, not as a pass or an independently established app crash.

The delayed-credit regression, short actor biography and all three new split-picker return/recovery methods passed in this partial run. Failures remain recorded for actor sort activation, four admin cases (including editor-return viewport geometry), the player settings-picker return, and the profile-deletion PIN action. They must be investigated/retested before claiming those paths are validated. The actor sort test’s stale accessibility-click step has since been replaced with native Up/OK, but that modified test has not been rerun on Fire TV here.

A consolidated partial-result manifest and any supplementary device results may be added separately. They must retain the distinction between prior-code passes, updated-code passes, failures and interrupted/not-run methods.

Local evidence locations:

- Baseline: `D:/workspace/artifacts/clean-ui/firetv-dpad-dec09-baseline/results.json` and its individual logs/screenshots.
- Updated-code run: `D:/workspace/artifacts/clean-ui/firetv-dpad-dec09-final/`. Grouped results must be interpreted per individual method through `methods.json` when available, rather than counting a grouped invocation as one test.
- Scheduled groups: `D:/workspace/artifacts/firetv-dpad-final-groups.json`.

## Implemented focus fixes — validation incomplete

1. **Admin profile editor return.** The profile list now retains its lazy-list state and a Manage target keyed by the profile UUID outside the editor branch. Closing or saving the editor restores the edited row after it is placed; renaming can reveal that same UUID at its new position. The page no longer restarts at Add profile. The regression opens a scrolled profile, returns through the editor and checks both the originating target and the absence of intermediate header focus.
2. **Late actor credits.** Header navigation and Info activation retire the one-time initial poster-entry request. That request also rechecks the retired state after waiting for layout. Cached/fresh credits cannot take focus from Info or its biography sheet. The regression publishes cached credits after native Right reaches Info, publishes fresh credits inside the biography sheet, then checks return to Info and immediate Left to Back without a later poster jump.
3. **Split-view channel-picker return.** Returning from channels through Back or Categories restores the selected category row and its retained viewport. Category targets use stable IDs; layout/window readiness owns entry instead of a competing Close request. When the former category no longer exists, entry falls back to the reachable Close control. Reopening the category list does not repeat the channel lookup merely to restore focus.

## Coverage matrix

The following describes the scheduled coverage. The run was interrupted, so this table is not a record of all these checks passing or even completing on updated code. Consult the partial method results for actual outcomes.

| Page/control family | Scheduled navigation and recovery checks | Main test families |
| --- | --- | --- |
| Portal menu, Home and tab entry | Header traversal, selected-tab activation, rapid switches, retained details, late rows and simulated provider outage | `NavigationAudit`, `ProfileNavigation`, `TorrentHomeScrollFocus`, `SportsHub` |
| Search | Modern/legacy presentation, editor/IME activation, Enter submission, Back return, retained result details and shared portal geometry | `SearchLayout`, `SearchPresentation`, `TorrentSearchFocus`, `MovieSearchDetails` |
| My List and storage | Hero/rails, item menu, removal cancellation, Back, storage controls and restricted cleanup | `LibraryStorageNavigationAudit`, `CompactSettings` |
| Live TV categories and channels | Filter entry/return, long subcategory grids, programme updates, channel type settings, list/grid queue and pin order | `LiveChannelSubcategory`, `LiveCategoryFilterNavigation`, `PlayerQueueNavigation`, `DisplayOrdering` |
| Full TMDB collections | Nested sort/filter choices, Apply/Back return, delayed pages, terminal empty pages and applied options in IPTV/Torrent routes | `TmdbBrowseControls` |
| Series and episodes | Continue Watching entry, list/grid persistence, delayed insert/metadata refresh and episode menu return | `SeriesEpisodeNavigation`, `SeriesEpisodeRefreshFocus`, `TorrentEpisodeControls` |
| Cast, actors and related titles | Full-width Cast sheet, child credits/biography, compact actor header, filtering, first activation and Back to selected content | `SeriesExtrasSheet`, `ActorControls`, `ProviderRelatedNavigation`, `DiscoveryCastEpisodeNavigation` |
| Movie/details matching | Description present/absent, compact action traversal, related/cast paths and provider-match selection | `ProviderRelatedNavigation`, `MatchNavigationAudit` |
| Source choices | Late-ready results, server selection without autoplay, explicit manual Play, direct MovieBox menu, torrent source/episode actions and quality entry | `SourceReadyFocus`, `ManualAlternateSourceMenu`, `DirectMovieBoxMenu`, `TorrentSourceSheet`, `PortalQualityDialog` |
| Regular and Sports players | Media3/VLC controls, single Back unwind, settings row, adjacent tools, fixed dock, captions, picture/size preview and decoder selection | `PlaybackEngineFixture`, `PlayerSheetLayout`, `PlayerPreviewOverlay`, `SubtitleSelectionNavigation`, `VideoDecoderControls` |
| Player media lists | Deep list/grid traversal, current-item entry, retry/layout controls, viewport retention and close/return | `PlayerEpisodeQueue`, `PlayerQueueNavigation`, `VideoDecoderControls` |
| Split view | Active-pane settings, seeking/countdown isolation, saved combinations, replacement/removal, picker category return and missing-category recovery | `MultiPlayback`, `MultiPlaybackPickerNavigation` |
| Profiles, PIN and admin | Visible profiles, portal permissions, PIN entry/retry, late password state, admin entry and scrolled editor return | `ProfilePin`, `ProfileSettingsDpad`, `AdminProfiles`, `ProfileCodeSetup` |
| Settings | All five top-level destinations, nested pickers, source settings, long forms, explicit account actions and Back | `NavigationAudit`, `CompactSettings` |
| Shared sheets and focus chrome | Balanced layouts, scrolling, touch-to-D-pad handoff, matching button bounds, one active focus frame and delayed attachment | `AdaptiveSheetActions`, `TileActionSheet`, `ActionButtonFocusShape`, `TvActionFocusability`, `InitialFocusAttachment` |
| Update and device controls | Mandatory-update retry/install actions and connected remote-control button order | `MandatoryUpdateNavigation`, `LanPlaybackDesign` |
| Offline download recovery | Damaged/missing download menu, explicit Redownload action and return to its origin | `OfflineRedownloadMenu` |

## Test compatibility and limits

Actor-header tests were updated for the intentionally compact actor name/status labels. API-33-only accessibility cache clearing is guarded in the offline-redownload and quality-picker tests so Fire OS/API 30 can run them. These are test compatibility changes, not relaxed focus requirements.

Fire OS can retain stale virtual accessibility focus after Compose redraws. Where necessary, diagnose the actual active native/Compose focus owner and follow real directional/OK/Back input; do not classify a stale accessibility flag alone as an app routing defect. Focus-event or frame-history checks establish intermediate-focus behavior only in the scenarios that record it. A final screenshot or final-focus assertion alone does not prove every transition is flash-free.

The suite covers production page/control families through local fixtures and selected production route entry paths. It does not exhaust every profile setting combination, catalogue size, Android system file picker, external player or device/codec variant. Media3/VLC checks do not imply independent MPV coverage. Hardware playback here uses local fixtures; no live subscription content is needed for the navigation assertions.

No result in this audit certifies remote IPTV authentication, provider availability, streaming-server quality, real MovieBox/torrent search results or GitHub/network sync. Broad navigation coverage and targeted regressions improve confidence; they are not a zero-bug guarantee. This audit does not itself authorize or create a release.

## Other-device follow-ups after Fire TV stopped

The Admin scrolled/renamed return, late actor loading, actor sorting, split-category return and real player-settings cases passed on tablet. Poco also passed the revised deletion-PIN, existing-viewer activation and regular profile-settings cases. Raw outcomes, including superseded fixture failures, are kept in [other-device-followups.json](other-device-followups.json). These results do not close the pending Fire TV retests.


## Approved follow-up batch

The user subsequently authorized the compact player controls, top-only darkened menus, terminal provider-preview loading fix and Auto-to-VLC unsupported-container recovery, while keeping Fire TV undisturbed. The [compact-player report](../compact-player-20261209/README.md) records the updated Poco/tablet method results, local-only playback evidence and before/after screenshots. Those results do not replace this audit's pending Fire TV methods.
