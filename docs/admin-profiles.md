# Debug Admin profile

NikTV Dev shows an Admin tile on Who's watching. PIN 2564 unlocks a device-local admin session; Done or leaving the chooser clears it. Release builds never offer or authorize this session. Regular chooser entries load existing people and do not expose profile creation or management menus.

Admin can create, rename and delete people, edit their existing profile setup options, set individual portal access and set/reset/view profile PINs. Portal permissions and profile records use their existing GitHub outboxes. The admin session itself is never synced.

## PIN representation

Unlock verification continues using a salted PBKDF2 verifier. At the account owner's explicit request, newly set/reset profile PINs also store an `adminPinValue` copy in the same private synced profile record. Anyone with read access to the GitHub data repository can read that copy. It is not encrypted or presented as a strong security boundary. Only authenticated debug Admin shows the copy in the app. Old hash-only profiles require one reset before Admin can read the new PIN.

The verifier and copy are updated atomically. Normal profile edits preserve the current pair, legacy resets clear stale copies, and sync only restores a missing copy from a record with the same verifier. Admin validates the copy against the hash before displaying it, without accepting the universal override for this comparison. No PIN values are written to diagnostic logs.

## Release profile discovery and viewing-data sync

Release choosers list all existing synced profile records, including profiles newly created through Admin on another device. This does not enable their histories. Opening a registered person opts only that chosen profile into this device's viewing-data sync; other profiles remain unchanged. An explicit empty selection keeps every history disabled until a person is opened. This fallback never creates a new viewing profile. Dev retains its administrator-controlled local profile visibility.

## PIN UI

A shared in-app 3-by-4 numeric keypad handles unlock, setup, confirmation, parental prompts and Admin. PIN slots select the active input without opening a system keyboard; Next changes to confirmation and OK submits a complete PIN. Physical number keys and D-pad both work. This removes IME close/reopen and Fire TV Next-action dependence.
