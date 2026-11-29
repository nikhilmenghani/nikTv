# Stalker connection and playback comparison

Reviewed 2026-11-28 against the 0.6.46 application and the subsequent CI-only commit `7d36297d`.

The important changes were the configured device identity, migration of an existing saved default, and recovery of synced movie records. The normal Stalker handshake and playback-link protocol remain the same.

This repository is public. Actual account MACs, serials, activation codes, tokens and signed stream URLs belong in private configuration/device storage. The table references their authoritative configuration fields instead of publishing those values.

## Connection values and lifecycle

| Component | Previous implementation | Current implementation |
| --- | --- | --- |
| Portal base URL | Saved/default `NIKTV_DEFAULT_PORTAL_URL` | Same configured server for the verified identity update. Custom server URLs remain explicit. |
| Main Stalker API | `/stalker_portal/server/load.php`, with compatible fallback endpoints | Same API. A healthy login adds no public-root discovery request. |
| MAC sent in the `mac` cookie | Previous configured MAC, also retained by already-saved connections | `NIKTV_DEFAULT_MAC_ADDRESS` for an exact recognised previous default. The previous value is recorded in `NIKTV_STALKER_PREVIOUS_IDENTITIES[*].macAddress`. |
| Serial sent as `sn` during `get_profile` | Previous configured serial | `NIKTV_DEFAULT_SERIAL_NUMBER`. The recognised prior serial is recorded in the matching migration entry's `serialNumber`. |
| Recognition of an old default | Updating the remote defaults did not replace a saved connection | Exact previous URL/MAC/serial matching. A custom connection sharing the same server is insufficient to qualify. |
| Authentication | `stb/handshake` obtains a token, followed by `stb/get_profile` | Same two-request healthy protocol, using the updated device credentials. Tokens come from the provider; they are not copied from Cast4k. |
| Saved session | A saved session could be reused while its old credentials were renewed | A session whose credentials differ from the current configured connection is rejected before reuse. |
| Home launch | Remembered viewer/portal and cached content can open without visiting setup | Same user flow. Entering Home is not a manual sign-in step. The upgrade configuration check is bounded, and the changed identity requires fresh authentication. |
| Library identity | Catalog/history keys included the original MAC | The original device-local storage identity is retained while the network uses the updated MAC. History, favorites, profile access, category preferences and remembered destination keep their keys. |
| MAG headers/device metrics | NikTV's existing MAG200 User-Agent and MAG424 X-User-Agent; metrics derived by its device-identity helper | Same accepted header policy. Device metrics use the current registered MAC/serial inputs. The Cast4k MAG250 header policy was not copied. |
| Private configuration cache | Credential schema 4 refreshed defaults on upgrade | Schema 5 includes exact previous identities and retains prior configured tuples in encrypted history for later rotations. |

The actual previous/current account values are available in private `myenv/.env`: compare the matching `NIKTV_STALKER_PREVIOUS_IDENTITIES` tuple with the current `NIKTV_DEFAULT_*` values. The old library key is not the MAC sent in current network authentication.

## Profile-code terminology

| Term | Role |
| --- | --- |
| Cast4k reseller/profile discovery input | Input to Cast4k's setup/discovery service. It is distinct from a viewing-profile name and a Stalker playback request. |
| Generated Cast4k device profile code | Provider-issued activation code. NikTV's optional import uses its own app/device identity and may require provider approval or the supported sharing process. The observed already-activated code returned HTTP 400 `DEVICE_MISMATCH`. |
| NikTV viewing profile | Local/synced viewing identity and preferences, such as a family member's profile. It is not the server's Stalker login. |
| Normal NikTV Stalker browsing/playback | Uses the configured portal, registered MAC/serial and provider-issued Stalker token. It does not send the reseller input or generated activation code. |

The optional setup flow is described in [profile-code setup compatibility](cast4k-profile-code-setup.md). It calls `mobile/validate-code`, optionally `mobile/profile-urls`, and explicitly registers a chosen portal through `mobile/register-device`. Ordinary browsing/playback does not invoke those activation endpoints.

## Movies, series and Live TV links

| Content/path | Previous implementation | Current implementation |
| --- | --- | --- |
| Ordinary provider movie | Fetch VOD file details, choose a file command, request `create_link` with `type=vod` | Same flow. |
| Synced movie without a private command | Search the full display title to recover the provider command first; a title decorated with a category could fail to match | A saved numeric provider ID is enough to request VOD details by `movie_id` and category. The selected file command then goes to `create_link`; no title search is needed first. |
| Series episode | Resolve the selected series/season/episode file, then `create_link` with `type=vod` and `series=<episode number>` | Same file-selection flow with the current authenticated connection. |
| Live TV | Channel command goes to `create_link` with `type=itv` | Same flow with the current authenticated connection. |
| Final Stalker stream URL | Returned by the provider in `js.cmd`, with player prefixes removed as needed | Still returned dynamically by the provider. No permanent signed/IP-bound stream URL is published in GitHub viewing sync. |
| Xtream | Existing username/password and stream-ID URL builder | Unchanged by this Stalker migration. Its catalogue/search path is reviewed separately. |

Playback URLs and activation/device tokens are not substitutes for durable media IDs. Sync retains the provider/media references needed to obtain a fresh link and strips private commands/URLs. See [saved-default upgrade verification](stalker-default-upgrade.md) for the Poco migration and synced-movie playback checks.

## Source entry points

- `RemoteCredentials.currentStalkerConnection`, `configuredStalkerConnection`, and `ProfileStore.sessionFor`: default recognition and session invalidation.
- `NikTvViewModel.localFirstSession`, `withAutomaticSessionRetry`, and `resolvePlayback`: startup, renewal and playback ownership.
- `StalkerPortalClient.authenticate`, `vodRoot`, and `resolvePlayback`: actual authentication and link requests.
- `PortalProfile.cacheKey` and `ProfileStore`'s local connection identity: preservation of library/navigation keys.

For request efficiency and the current Cast4k search comparison, see [search request audit](search-request-audit.md).
