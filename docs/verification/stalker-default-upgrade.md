# Saved Stalker default upgrade

Related: [connection and playback comparison](stalker-connection-comparison.md), [search/authentication request audit](search-request-audit.md).

The 0.6.44 configuration refresh updated private defaults while keeping existing saved connections unchanged. A device could therefore open cached Home content and renew authentication with its obsolete saved MAC/serial.

The follow-up migration matches only exact previous URL/MAC/serial tuples from private configuration. The currently registered identity replaces those credentials; a device-local storage identity retains the old history, favorites, profile assignment, category preferences, offline download and remembered destination keys. Custom connections sharing the same server are not migrated. Migration metadata remains device-local and is excluded from portable sync records.

Cached sessions must match the current credentials before reuse. Both startup and playback wait for the bounded upgrade configuration refresh, then authenticate with the current defaults. A configuration/account switch invalidates the outstanding operation. Unavailable GitHub access preserves cached configuration and credentials; the upgrade wait is limited to eight seconds and HTTP cancellation closes the request. The old credential tuple is retained in encrypted configuration history for later rotations, including devices that skip an app update.

The Poco check also exposed a separate Continue Watching failure: synced movie records retain provider IDs/categories but omit private commands. Recovering the command by searching the full decorated title failed for RRR. Movies with a numeric provider ID now request VOD file details by that ID before creating a fresh playback link, avoiding the title search. Episodes and live channels keep their respective resolution paths.

## Targeted evidence

- All 43 targeted local unit/integration checks passed across the affected suites. They cover exact identity matching, custom and Xtream preservation, stable history keys, JSON compatibility, repeat/future migrations, configured/default deduplication, cached-session invalidation, store ordering, session ownership, cancellable requests and command-free movie detail resolution.
- On Poco X3 Pro, an obsolete local saved session was installed for the existing saved Stalker connection. Production startup opened the remembered viewer/portal, obtained a fresh session using the migrated identity, and preserved history/favorites and the number of saved connections. No deliberately invalid authentication request was sent to the provider.
- The production Continue Watching action played the existing synced **RRR (Hindi)** movie, whose command was absent. The final device regression verified fresh player progress and at least three seconds of continuous advancement, excluding a resume seek as evidence. Two captured frames showed different scenes. This check passed in 19.769 seconds. Playback was muted and stopped afterward; the final Dev APK remains installed on Poco.
- The real-provider check is opt-in via `ConfiguredStalkerUpgradeDeviceTest` with `realProviderPlayback=true`. Account-specific identities and tokens are held only in private configuration/device artifacts.

This verifies the observed upgrade and saved-movie paths on Poco Dev. It does not establish the exact cause of Samsung's earlier release-build error while that device is disconnected.

## Provider request scope

Release CI runs unit tests, lint and builds, with local GitHub/cricket provisioning disabled for validation. It does not execute opted-in Android device playback tests. The IPTV protocol unit tests use intercepted responses or loopback servers. Live device authentication, catalogue lookup and streaming consume the provider's normal request budget and can contribute to HTTP 429; keep these separate, targeted and infrequent. No further live requests are needed after this successful check.

Both release workflows use `ci-unit-diagnostics.sh`. It preloads Gradle/Robolectric runtime dependencies without executing tests or loading application code, stops the warmup daemon to release caches before crossing network namespaces, then starts a fresh Gradle process in a Linux network namespace with loopback only and Gradle offline mode. A fail-closed check verifies local sockets work and external destinations have no route before tests start. Publication still requires those tests and lint to pass. Artifact/dependency downloads and GitHub publication remain outside the isolated test process. No device instrumentation is invoked by deployment.

The first 0.6.45 deployment attempt confirmed that the network guard blocked external access, but stopped before tests because the warmup Gradle daemon held its journal lock across the namespace boundary. The 0.6.46 CI handoff explicitly stops that daemon; the guard remains unchanged.

0.6.46 passed every required release gate, including unit tests with the external-network guard confirmed in the log, and was published. A separate cold-cache diagnostic exposed Robolectric's downloader retaining non-daemon worker threads after SDK preparation. A CI-only follow-up owns/closes those workers, tests their lifecycle without HTTP, and extends diagnostic triggers to the guard/preloader files. It changes no published app code or release tag.
