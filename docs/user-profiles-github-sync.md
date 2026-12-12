# User profiles and GitHub account sync

## Identity and navigation

The GitHub numeric account ID is the account boundary. A token identifies that account; it is not an account identifier or an encryption password. User profiles have permanent UUIDs, editable names/avatar/colors, and a stable `GENERAL` or `KIDS` type. Portals are separate content connections. Sports and Offline are destinations, not authentication types.

Fresh startup is GitHub account → token validation → private repository setup and initial sync → user profiles → that person's portals → content. A successful empty-account initialization creates Family and Kids once. Their UUIDs derive deterministically from the numeric account ID and the default profile type, so simultaneous initialization converges. A retained account marker and profile tombstones prevent recreating deleted defaults. Existing accounts keep their profiles. Kids currently has **no content restrictions**.

Later launches restore the locally remembered account/person and that person's last destination without waiting for network sync. A cached portal session opens Home while provider authentication renews in the background. The account gate starts GitHub sync independently on IO. Fresh installations still require successful token setup first. Missing/deleted remembered profiles fall back to the tile chooser; missing/unconfigured portals fall back to portal selection. Invalid/revoked credentials require reconnect and preserve local data.

Home has separate compact profile and portal controls. The profile control opens the centred avatar tile grid; tapping selects a person and resumes that person's last-used portal, while long-press, remote Menu/hold, or accessibility Manage opens identity management. The dedicated editor changes name/avatar/colour and confirms deletion across devices. The portal control opens the preconfigured Stalker, Xtream, and Sports tiles directly. Offline, GitHub account, backup import, and portal configuration tiles are absent from that screen; an unavailable preconfigured connection shows a useful message instead of opening an editor. Successfully switching portals updates only that person's locally remembered destination for their next selection or app launch. Settings and token rotation remain on the GitHub account screen; Home Settings also provides Sync now and sync status. Disconnect removes authentication on this device.

Who's watching? provides Offline downloads alongside profile management. With multiple people, it asks whose local downloads to open; with one person, it opens that library directly. This path selects and warms local profile storage, cancels pending portal work, and opens Downloads before reading or authenticating a portal. It does not replace the last-used portal or upload data. Previously initialized accounts can explicitly choose Use cached profiles even when GitHub reconnect is required; fresh failed setup still cannot bypass initialization. GitHub account access remains on this person screen. Full snapshot restore remains separate from normal launch/manual merge sync.

New GitHub sync commit messages include manufacturer/model, Android version, NikTV version, and the existing random eight-character installation ID. Metadata is captured on IO for the immutable transport. It contains no location, user-entered room labels, MAC/serial/Android hardware IDs, or authentication secrets. No location permission or lookup is added. Record schemas and logical revisions are unchanged; unchanged data still produces no upload or extra commit.

Skip-intro episode/season start/end values and auto-skip use stable logical-portal/content keys and portable per-key profile preferences. Imported changes refresh an open player without replacing an unsaved timing draft. IPTV and Sports controls timeouts, plus the enabled/minute/episode thresholds for Are you still watching?, are portable per person; a running playback-session countdown and hardware/player engine choices stay local. Legacy timer settings migrate missing values only into the original account's live Family profile after remote merge; remote values and deletion records win. Other people/accounts start with their own defaults. Watch history and progress merge per record on launch/manual sync and when an episode starts or changes.

Offline files, local paths, download availability, and recording ownership remain device-only. The person library includes that person's downloads across portals. New recordings capture account/profile before starting; older unassigned recordings stay hidden until explicitly imported into a person from Downloads. Recording listing/deletion cannot expose another person's/account's files. Opening the library does not change the remembered portal. Tablet/TV headers have separate right-side glass tiles for Portals and Profile; mobile keeps its existing compact header.

Adding a user profile uses two steps: identity/layout/device visibility, then portals and profile preferences. **Create & open** saves the selected portal assignments and access together, reuses device-owned connection credentials, and opens the chosen starting portal. **Set up later** creates an enabled local profile without portals. Viewing history and offline listings start empty; another person's data is never copied or imported automatically. Profiles arriving through sync remain disabled locally until explicitly enabled.

**Manage profiles** includes disabled profiles and opens the same setup form. It provides layout, device visibility/sync, one switch per portal, starting portal, Xtream language/interest/sports preferences, playback quality, pinch-to-zoom and parental controls. Parental changes still require the device PIN. Portal choices come from all device connections, independently of the profile currently watching. Switching a portal off removes its assignment for the edited person and retains shared device credentials for other people. Profile metadata, assignments and portable/local preferences commit in one Room transaction. Cancelling the form does not save it.

Existing device viewing data can only be assigned with the explicit import action. Personal UI streams are bound to their captured account/profile so a late emission cannot refill a different person's screen. **Delete profile** requires across-devices confirmation; cancelling preserves the profile. Deletion retains sync tombstones and does not remove other people's records or physically erase downloaded media.

## Repository and token capabilities

`GET /user` resolves the authenticated numeric ID and login. The application discovers or creates `<login>/niktv-data`, requires private visibility, resolves its actual default branch, and validates the application marker and owner ID. It refuses an unrelated existing repository or an unsupported schema. Bootstrap can resume an interrupted app-created repository with only its initial README. No public fallback exists.

GitHub permissions differ:

| Operation | Classic PAT | Fine-grained PAT |
| --- | --- | --- |
| Authenticate with `GET /user` | A valid token; additional user scopes are unnecessary for numeric ID/login | No additional permissions |
| Create a private repository | `repo` | Administration write or Repository creation write, with resource-owner/repository access that permits creation |
| Read and sync existing data | `repo` | Repository access to `niktv-data`, Contents read and write |

Connection verifies Contents write by creating an unreferenced constant Git blob; it does not alter user files. A fine-grained token restricted to selected existing repositories may require creating the repository first and then granting it access, or replacing the token after creation. SSO/organization policies can require authorization independently of these permissions.

Version 2 uses the same Contents read/write capability for [Git tree creation](https://docs.github.com/en/rest/git/trees#create-a-tree), [commit creation](https://docs.github.com/en/rest/git/commits#create-a-commit), and [fast-forward reference updates](https://docs.github.com/en/rest/git/refs#update-a-reference). Profile files and their index are published in one commit; routine publication uses three content-generating requests, with existing pacing and rate-limit backoff.

References checked during implementation: [repository creation](https://docs.github.com/en/rest/repos/repos?apiVersion=2026-03-10#create-a-repository-for-the-authenticated-user), [contents access](https://docs.github.com/en/rest/repos/contents?apiVersion=2026-03-10), [authenticated user](https://docs.github.com/en/rest/users/users?apiVersion=2026-03-10#get-the-authenticated-user), and [rate-limit/backoff guidance](https://docs.github.com/en/rest/using-the-rest-api/best-practices-for-using-the-rest-api).

The development provisioning utility `tools/provision-sync-repository.py` reads `g_token` case-insensitively from project/user Gradle properties into memory. It emits only repository metadata. Runtime account authentication never consults this property, `BuildConfig.LOCAL_GITHUB_TOKEN`, a shared backup token, or remote configuration. The APK's local GitHub token field is always empty.

## Version 2 wire format and version 1 migration

The repository contains:

```text
README.md
manifest.json
account.json
profiles/<profile-uuid>/account.json
```

`manifest.json` contains `application: "niktv"`, `schemaVersion: 2`, the numeric `accountId` as a string, and `dataFile: "account.json"`.

`account.json` is a small index containing the application/schema/account header, account-wide records, profile identity/deletion records, and a `profileFiles` map from permanent profile UUID to Git blob SHA. Viewing history, progress, portal associations, favourites, series and preferences live in that person's `profiles/<UUID>/account.json`, with the same header plus `profileId`. Even a new empty profile has a data file. A record contains:

| Field | Meaning |
| --- | --- |
| `accountId`, `profileId` | Account and person ownership; account records use an empty profile ID |
| `collection` | `account`, `profile`, `portals`, `progress`, `history`, `favorites`, `series`, or `preferences` |
| `recordId` | Stable identity within that person and collection |
| `payload` | JSON string with profile metadata, a portable portal association, or a typed preference entry |
| `generation` | Delete/re-add generation; absent in early v1 documents means zero |
| `revision` | Account-local Lamport counter advanced after observing remote revisions |
| `deviceId`, `mutationId` | Random installation ID and unique mutation ID used for deterministic ordering and exact acknowledgments |
| `deleted` | Retained deletion record |

Under **Settings → Profiles & portals**, choose a person and turn on **Show and sync on this device**. The account index carries the roster and the Git SHA of each profile file. Routine sync downloads viewing data for enabled people. A device with no enabled people can load the roster without downloading anyone’s history. Enabling another person includes them on the next sync.

Explicitly managing a disabled person can read that person’s file to retrieve their configuration. Pending portal or managed preference changes include that file in the next merge, preserving its cloud viewing data. A rename or PIN change lives in the roster. A pending profile deletion includes the target file so cloud-only records can be marked deleted. An explicit Dev pull from the chooser reads the roster, while a pull from a selected profile reads that person’s data.

Reads use one Git commit. The account-isolated 8 MiB in-memory cache can reuse a verified index at the same commit and profile files with unchanged SHAs. A cold sync downloads only its requested partitions. If a selected person’s file changes, its next transfer still contains their whole file. Each upload keeps the existing Git SHA for skipped profiles. Changed files and the updated index become visible in one fast-forward commit. If another device publishes first, NikTV fetches the new head and merges again.

In the three-profile fixture in `ProfilePartitionSyncTest`, fetching all three profile files transferred 18,201 response-body bytes. Selecting one transferred 6,067 bytes. Repeating the same selection at an unchanged commit transferred zero profile-file bytes. These counts exclude the account index, HTTP headers and connection setup.

Version 1 account snapshots are read and migrated without changing UUIDs or record identities. The manifest, small index and per-profile files switch to version 2 in the same commit; interruption leaves version 1 readable. Earlier apps reject the version 2 manifest and preserve their queued local changes until upgraded. Upgrade all devices before allowing a new build to migrate the repository. Payload entries retain legacy preference names. Unknown properties are tolerated in a supported schema; newer schemas block all writes. Each file is limited to 16 MiB with an actionable error, never truncation.

## Merge, durability, deletion, and retry

Overlapping launch, playback and profile-save requests for the same account share a sync job. A change arriving during an active pass schedules a follow-up to pick up late edits. A GitHub retry delay sets the earliest retry time. Permanent data errors leave changes queued for repair.

Room stores records, local projections, local portal mappings, and an outbox. A viewing change and its queued mutation commit in the same transaction. Writes are local first. Sync fetches remote data, merges per record, and uploads only when the resulting document differs. A SHA conflict causes a fresh fetch/merge and at most four upload attempts. An interrupted successful upload is safe to retry because mutation IDs and per-record ordering are idempotent.

Ordering is generation, logical revision, device ID, then mutation ID. Ordinary stale edits cannot beat a known deletion merely because their unrelated logical counter is larger. Deletion increments the generation; an explicit re-add after observing deletion advances it again. Deleted user profile UUIDs cannot be edited back into existence. Rewind, restart, completion, and mark-unwatched are explicit progress actions, rather than maximum-position merges. Removing history/favourites produces tombstones scoped to the selected account/person.

Tombstones and the defaults-initialized marker are retained indefinitely in versions 1 and 2. There is no unsafe time-based pruning. Older devices can rejoin after upgrading and merge retained deletions; an intentional re-add must observe the deletion first. Future compaction requires a new protocol with an epoch/full-resync rule. The per-file 16 MiB cap bounds this retention strategy.

Only mutations included in the successful captured snapshot, or proved superseded by a downloaded winner, are acknowledged. Mutations arriving while an upload is in flight remain queued. A process interruption preserves the transaction and queue. One mutex serializes sync, connect, rotation, and disconnect on a device; each HTTP transport captures one token/account. Work requests carry the account ID and are canceled/ignored on account changes.

GitHub sync runs at launch/foreground, through explicit Sync now, after a series episode is recorded in watch history, and approximately every three minutes while playback progress changes (plus initial connection). Completion, rewind, and restart progress actions also request an immediate IO sync after local persistence. Episode changes publish the new last-played episode even before its first progress tick, together with any already-persisted completion updates. This account-captured IO job survives navigation; other devices receive it on their next launch/manual sync. Viewing/profile changes save locally and queue durably; navigating, selecting profiles, and pausing/stopping playback do not initiate or await sync. Series starts/episode changes initiate sync without awaiting the network. Devices exchange changes on their next launch or manual sync. Legacy periodic/playback jobs are cancelled or ignored. WorkManager retries only transient failures from an explicitly started sync, with connected-network constraints and exponential backoff. GitHub Retry-After and primary rate-limit reset times are persisted and honored. Credentials/permission failures require reconnect. Transport errors expose safe status messages, not response bodies, signed URLs, or tokens.

Network, merge, and preference decoding run off the UI thread. Before composing a viewer destination, the gate warms that person's portable/local preference snapshots on IO; synchronous getters then read typed immutable memory snapshots. Committed storage edits refresh those snapshots under the edit lock, and queued Room invalidations requery current data rather than publishing stale query results. Activity recreation can reuse live account state without waiting for a network-held sync mutex. Explicit preference `commit()` retains its existing synchronous local durability contract; the performance checks cover cached reads and navigation rather than claiming a universal zero-jank guarantee.

## Content and configuration portability

Logical portal IDs are UUIDs independent of editable labels and credentials. Built-in Stalker/Xtream connections supplied by the existing private-configuration mechanism have deterministic per-account IDs. Custom connections receive random UUIDs. On another device, use **Map portals on this device** on the user profiles screen to explicitly map a synced association to an already configured local connection. Unmapped remote records remain stored until mapping is available.

Content identity uses logical portal ID, catalog type, provider ID, and, for episodes, series identity/season/episode/provider episode ID. New playback keys use `progress-v3`. Titles never match unrelated content. Verified provider TMDB IDs remain metadata; this phase does not automatically merge viewing state across different portals. Legacy title/command-derived progress keys remain local and readable, and are not uploaded as shared identity.

Portal passwords, MAC/serial credentials, authentication sessions, resolved URLs, request headers, and image/provider URLs are excluded from sync payloads. Refresh the provider catalog on a new device to obtain its own current commands and artwork. Local metadata can be retained while merging sanitized remote records. Existing encrypted device/private-configuration and Settings flows supply portal and Sports credentials; user sync never treats a shared configuration token as its account identity. No new token-derived credential encryption key exists. Custom portal credentials are configured locally on each device, so there is no hidden portable-secret key to transfer.

Tokens use a dedicated Android Keystore AES-256-GCM key with authenticated context and app-private preferences. Android application backup is disabled. Tokens are excluded from account JSON and ordinary profile sync. Future full backup exports also omit GitHub tokens, cached `G_TOKEN` values, and the backup passphrase; old imports remain compatible. Full backup/restore is a separate operation: formats 1 and 2 remain importable, format 3 adds account records, per-person local preference rows, and portal mappings. GitHub full-backup uploads require an explicit strong encryption passphrase because full backups include portal credentials. A second device needs that user-supplied backup passphrase to decrypt a full backup; GitHub token rotation does not affect it.

Downloaded files, catalog caches, local portal mappings, active selections, player/hardware settings, and authentication sessions stay local. Offline's visible download list is person-scoped. Playback captures an immutable account/person scope before asynchronous loading; later progress callbacks use that scope even after switching people.

The account can carry a secret-free `configuration-reference` record with the owner/repository/path of its existing private configuration. Another device can use its entered account token to read that reference through the existing encrypted private-configuration mechanism, when its permissions allow access. Otherwise, configure that connection in Settings. Private configuration caches and backup connection settings are isolated by numeric account ID. Replacing an account token rotates a matching local configuration-token copy; independently entered configuration credentials remain independent.

Browsing preferences include pins, collections, hidden sections/layouts, preferred watch providers, channel availability, player browsing columns, content-specific intro timings, and Sports browsing/favourites. These use per-key portable mutations; hardware tuning remains local. The `LocalViewingOwner` boundary and owner-qualified view-model keys carry the same person through browse/search/recommendation/playback/offline destinations, providing the context for future profile policy without applying restrictions now.

## Migration

An empty account with pre-existing local viewing data imports that data into deterministic Family, while Kids starts empty. The Room migration marker makes the import idempotent; legacy serialized portal fields and local credentials are preserved. When remote profiles already exist, local viewing data is not guessed into one of them: the chooser offers an explicit confirmed import into a selected person. A full backup with another account's user records is rejected before restoring those records.

## Validation and limits

See `docs/verification/user-profiles-github-sync.md` for commands and observed results, including authenticated tablet/Poco replica validation. No release is published. Runtime authentication remains local and protected; development tokens are never embedded in APKs.

During concurrent viewing, episode progress records remain independent and sync never changes the active player. An unsent local history/progress/series edit takes precedence over a conflicting remote viewing edit of the same deletion generation: it receives a new logical revision above the downloaded revision in the same Room transaction as its outbox entry. Already acknowledged cached records do not receive this preference. Deletions and newer deletion generations retain authority. Each active series refreshes its last-played history on the progress upload interval. The single Continue Watching episode therefore follows the device that most recently successfully publishes its pending viewing activity; it can alternate while two devices watch the same series. A receiving device still fetches on launch/manual sync (or its own active playback interval). Abrupt power loss cannot send a final update; the last successful interval is available remotely and remaining durable updates upload when the device next runs.

Parental-control viewing privacy: history for provider-flagged protected media, protected categories, or existing parental-control labels stays device-local, independent of whether the parental PIN is currently unlocked or controls are enabled. Associated playback/recommendation progress is excluded from sync and future full backup exports. Local classification keys are account/profile/device-scoped and never exported. Merge retains this device's private history/progress, does not import recognized protected history from another device, and converts previously uploaded recognized viewing rows into empty deletion markers. Older Git commits and already-existing backup files are not rewritten; category-only records require the corresponding locally known portal/category mapping for classification. Old app versions should be upgraded on all devices.
