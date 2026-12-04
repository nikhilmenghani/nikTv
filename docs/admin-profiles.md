# Hidden Admin access

Hold the NikTV logo on Who's watching for 20 seconds to open Admin authentication. This hidden entry is available in Dev and release builds. First setup is performed in Dev: the bootstrap PIN opens setup for a separate Admin PIN, which cannot be the shared override. Release builds require that configured PIN. Its salted verifier syncs through the private account index; the Admin session stays local. Done, leaving the chooser or backgrounding the app clears the grant. Regular chooser entries load existing people and do not expose profile creation or management menus.

Only Admin can create or delete viewing profiles and view/reset profile PINs. Regular users can enable/disable existing profiles on this device and configure their existing profile and portal settings through Settings; Admin can configure those same settings too. Portal permissions and profile records use their existing GitHub outboxes. The admin session itself is never synced.

## PIN representation

Unlock verification continues using a salted PBKDF2 verifier. At the account owner's explicit request, newly set/reset profile PINs also store an `adminPinValue` copy in the same private synced profile record. Anyone with read access to the GitHub data repository can read that copy. It is not encrypted or presented as a strong security boundary. Only authenticated Admin shows the copy in the app. Old hash-only profiles require one reset before Admin can read the new PIN.

The verifier and copy are updated atomically. Normal profile edits preserve the current pair, legacy resets clear stale copies, and sync only restores a missing copy from a record with the same verifier. Admin validates the copy against the hash before displaying it, without accepting the universal override for this comparison. No PIN values are written to diagnostic logs.

## Profile visibility and viewing-data sync

Dev and release choosers both show only existing profiles enabled on this device. Syncing a new profile record does not automatically show it, and ordinary selection never enables a hidden profile or changes its sync opt-in. Users and Admin can enable the profiles this device should show and sync from Settings → Profiles & portals. An explicitly empty selection stays empty; the chooser directs the user to Settings and does not offer Add/Delete. Previously enabled profiles are preserved.

Profile creation and deletion remain behind authenticated Admin access. Existing-profile saves are available to regular users; new-profile saves and delete callbacks require a valid Admin grant. Ordinary saves cannot change the target profile ID or recreate a deleted profile. Selecting an enabled profile retains its existing PIN/unlock flow. The Admin screen can list all synced profiles for management, independently of the ordinary chooser's visibility filter.

## PIN UI

A shared in-app 3-by-4 numeric keypad handles unlock, setup, confirmation, parental prompts and Admin. PIN slots select the active input without opening a system keyboard; Next changes to confirmation and OK submits a complete PIN. Physical number keys and D-pad both work. This removes IME close/reopen and Fire TV Next-action dependence.

## Configuration-only sync

Admin edits request an independent configuration upload, including in Dev pull-only mode. This uploads profile and account configuration without enabling viewing-history upload or changing the device sync mode. A new device checks the private account index before allowing first-time Admin setup.

## Visibility regression validation — 3 December 2026

The release-only discovery bypass was removed. The same enabled-existing-profile filter now serves every build, loading requires an enabled profile, and selection no longer changes sync opt-in. The ordinary chooser's management callbacks additionally require Admin authorization. No existing visibility selections or profile records were rewritten.

39 targeted offline unit tests passed (`AdminProfileAccessTest`, `UserSyncStoreTest`). The isolated `AdminProfilesDeviceTest#enabledChooserDoesNotExposeOtherProfilesOrManagement` passed on tablet and Poco: only enabled profiles appear, D-pad opens the existing profile, long-press exposes no management actions, and an empty enabled set offers no Add action. Samsung stable was observed without replacing its installed release; the corrected behavior needs a future release update there.

## User configuration access — 3 December 2026

The earlier blanket Admin gate on Settings was too broad. Profiles & portals, existing-profile editors and shared portal connection settings are available without Admin authentication on phone, tablet, TV and phone landscape. Profile creation and deletion stay Admin-only; no public Add/Delete viewing-profile actions were restored. Profile access and configuration retain their existing GitHub outboxes; Show and sync remains a device-local opt-in. Admin configuration uploads remain independent of viewing-history sync.

Validation for restored user settings: 70 targeted permission/store/sync unit tests passed. The production Settings screen was exercised on Xiaomi tablet and Poco without an Admin grant: enable/disable an existing profile, toggle Sports access, open and save the existing-profile editor, and open shared portal connections. Both D-pad runs passed. The chooser still omits Add/Delete profile controls. Focused screenshots are in `D:/workspace/artifacts/user-profile-settings`. These changes have not been included in a new release yet.
