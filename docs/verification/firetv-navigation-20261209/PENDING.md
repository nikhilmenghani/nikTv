# Historical pending Fire TV checks — December 9, 2026

**Completed follow-up:** [December 10 verification](../firetv-navigation-20261210/README.md) resolves the 68 interrupted checks: 67 passed and one tablet-only assumption skip. The full follow-up has 108 passed unique Fire TV methods, one skip and no missing checks. Current Dev installation and final screen-off/muted restoration are recorded there.

Everything below is the preserved December 9 snapshot, including the instructions and pending counts that applied when the user stopped that audit. It is not a current work queue.

Stopped at the user’s request on December 9, 2026. Do not send keys, install, wake or start tests until the user says Fire TV is free. Stable and Dev setup have been preserved.

53 distinct checks passed (24 initial-baseline checks and 29 on the updated test build). **68 checks remain**, including 7 isolated retests. The phases and raw failures remain separate in [the manifest](pending-firetv.json).

## Resume order

1. Confirm Fire TV is free, connected and authorized. Preserve user app data; keep playback silent.
2. Build/install the current Dev and regression APKs. The final Dev APK built during this audit has not been installed on Fire TV; its installed Dev still predates the three navigation fixes. Rebuild if source has changed.
3. Rerun the seven failed methods below individually with the corrected tests, using the actual native/Compose focus owner on Fire OS. Do not mark a Fire TV failure resolved from a phone/tablet pass.
4. Complete the never-finished methods from the JSON. Start with the interrupted SearchLayout group, then continue the scheduled search, episodes, source choices, filters, player/split, ordering, update/remote and offline controls.
5. Remove the disposable regression/test packages after testing; they were left installed when Fire TV use was stopped.
6. Recheck the three fixed paths on Fire TV, capture focused/unfocused screenshots and a short transition trace, and perform a final cached Dev portal tour. No provider playback/search requests are required for fixture tests.

## Isolated retests

- `com.nikhil.niktv.ui.PlaybackEngineFixtureTest#bottomSettingsUseRealIptvAndSportsPlayersAcrossEngines`
- `com.nikhil.niktv.ui.ActorControlsDeviceTest#quickSortsStaySynchronizedAndActorInfoLoadsOnlyOnDemand`
- `com.nikhil.niktv.ui.AdminProfilesDeviceTest#regularSettingsAllowVisibilityAndPortalConfigurationWithoutAdmin`
- `com.nikhil.niktv.ui.AdminProfilesDeviceTest#enabledChooserDoesNotExposeOtherProfilesOrManagement`
- `com.nikhil.niktv.ui.AdminProfilesDeviceTest#regularChooserHasOnlyLoadingAndAdminPinOpensTheManagementPanel`
- `com.nikhil.niktv.ui.AdminProfilesDeviceTest#managingScrolledProfileReturnsToItsOwnRowWithoutHeaderFocus`
- `com.nikhil.niktv.ui.ProfilePinDeviceTest#ownerPinAndOverrideWorkButWrongPinCannotAuthorizeDeletion`

The actor test now uses native Up/OK in the sort picker. Admin tests use the hidden-logo entry, coherent key timestamps, current settings labels and settled scrolling. Player settings assertions now read actual Compose focus on Fire OS. The deletion PIN test waits for the attached keypad and retains explicit Unlock confirmation. These test corrections still need their Fire TV reruns.

## Fix verification still required

- Admin editor → original profile and exact viewport, including rename/reorder. Passed on Poco/tablet; Fire TV test corrected after a pre-settled viewport comparison failed.
- Delayed actor credits → retain Info/biography focus. New delayed-credit case passed on Fire TV; rerun the complete actor sort/Info route after the test correction.
- Split channel picker → original category on Back/Categories, missing category fallback. All three new Fire TV regressions passed; include it in the final Dev route tour.

The intentionally stopped SearchLayout process reports “Process crashed” in its raw log. This is the audit force-stop, not a diagnosed production crash. The stopped audit does not certify the remaining Fire TV paths. Publication of the user-authorized fixes is tracked separately.


## Subsequent compact-player batch

The original 68-method count above is the historical interrupted audit, not a count of the additional batch. The manifest now separately lists the new compact overlay, error recovery, Auto-to-VLC, scrolling-header and series-More checks. They are being validated on Poco/tablet; Fire TV remains pending and must not be disturbed for a retest or installation while the user is using it. All new playback fixtures are silent loopback video and must not contact content providers.
