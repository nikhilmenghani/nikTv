# Hidden Admin access

Hold the NikTV logo on Who's watching for 20 seconds to open Admin authentication. This hidden entry is available in Dev and release builds. First setup is performed in Dev: the bootstrap PIN opens setup for a separate Admin PIN, which cannot be the shared override. Release builds require that configured PIN. Its salted verifier syncs through the private account index; the Admin session stays local. Done, leaving the chooser or backgrounding the app clears the grant. Regular chooser entries load existing people and do not expose profile creation or management menus.

Admin can create, rename and delete people, edit their existing profile setup options, set individual portal access and set/reset/view profile PINs. Portal permissions and profile records use their existing GitHub outboxes. The admin session itself is never synced.

## PIN representation

Unlock verification continues using a salted PBKDF2 verifier. At the account owner's explicit request, newly set/reset profile PINs also store an `adminPinValue` copy in the same private synced profile record. Anyone with read access to the GitHub data repository can read that copy. It is not encrypted or presented as a strong security boundary. Only authenticated Admin shows the copy in the app. Old hash-only profiles require one reset before Admin can read the new PIN.

The verifier and copy are updated atomically. Normal profile edits preserve the current pair, legacy resets clear stale copies, and sync only restores a missing copy from a record with the same verifier. Admin validates the copy against the hash before displaying it, without accepting the universal override for this comparison. No PIN values are written to diagnostic logs.

## Profile visibility and viewing-data sync

Dev and release choosers both show only existing profiles enabled on this device. Syncing a new profile record does not automatically show it, and ordinary selection never enables a hidden profile or changes its sync opt-in. Admin can enable the profiles this device should show and sync. An explicitly empty selection stays empty; the chooser directs the user to the administrator instead of offering Add/Delete or an enable shortcut. Previously enabled profiles are preserved.

Profile creation and deletion remain behind authenticated Admin access. The ordinary chooser's save/delete callbacks also require a valid Admin grant. Selecting an enabled profile retains its existing PIN/unlock flow. The Admin screen can list all synced profiles for management, independently of the ordinary chooser's visibility filter.

## PIN UI

A shared in-app 3-by-4 numeric keypad handles unlock, setup, confirmation, parental prompts and Admin. PIN slots select the active input without opening a system keyboard; Next changes to confirmation and OK submits a complete PIN. Physical number keys and D-pad both work. This removes IME close/reopen and Fire TV Next-action dependence.

## Configuration-only sync

Admin edits request an independent configuration upload, including in Dev pull-only mode. This uploads profile and account configuration without enabling viewing-history upload or changing the device sync mode. A new device checks the private account index before allowing first-time Admin setup.

## Visibility regression validation — 3 December 2026

The release-only discovery bypass was removed. The same enabled-existing-profile filter now serves every build, loading requires an enabled profile, and selection no longer changes sync opt-in. The ordinary chooser's management callbacks additionally require Admin authorization. No existing visibility selections or profile records were rewritten.

39 targeted offline unit tests passed (`AdminProfileAccessTest`, `UserSyncStoreTest`). The isolated `AdminProfilesDeviceTest#enabledChooserDoesNotExposeOtherProfilesOrManagement` passed on tablet and Poco: only enabled profiles appear, D-pad opens the existing profile, long-press exposes no management actions, and an empty enabled set offers no Add action. Samsung stable was observed without replacing its installed release; the corrected behavior needs a future release update there.
