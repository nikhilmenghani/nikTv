# Profile-code setup compatibility

Implemented from the local Fire TV Cast4k 3.0.3 (version code 69) APK inspected on 2026-11-28.
APK SHA-256: `576c4af53886c1d7e47d8c2c17ec68ad87beaef210f09f5646c542c516342dd1`.

## Evidence and scope

- `Cast4kProApiService.validateCode`, DTO `J5.l0`, and caller `K5.P.a` establish the validation request.
- `Cast4kProApiService.getProfileUrls`, interceptor `H5.b`, and caller `K5.F` establish the device-token portal-list request.
- `Cast4kProApiService.registerDevice`, `J5.M`, `K5.H.a`, and `r3.f.invokeSuspend` establish registration of the selected portal using the issued token. `profile_name` is the canonical provider code, not the NikTV viewing-profile name.
- `J5.l`, `J5.k0`, `J5.D`, `J5.o`, and `w3.i.g` establish the response envelope, canonical code, custom/default portal precedence and default selection.
- `I4.B.invokeSuspend` case 2, `O5.p.b`, and `G5.g` establish public-root redirect discovery and replacement of scheme/host/port while keeping the API path.
- Initial live Cast4k attempts returned HTTP 429. After the cooldown cleared, the bounded live check below established successful Stalker authentication and playback, while code import remained subject to the code service's device binding.

## NikTV entry and request budget

Open the shared Stalker connection editor, choose **Use a Cast4k profile code**, enter the provider code and select **Load provider portals**.

1. One explicit POST to `https://cast4k.cc/api/v1/mobile/validate-code` with code, registered MAC/serial, NikTV version, manufacturer/model, `ANDROID`, and NikTV's Android device ID.
2. Prefer returned `customerPortalUrls` / `customProfileUrls`, then `portalUrls`. If there are no usable portal rows, make one GET to `mobile/profile-urls` using the newly issued `X-Device-Token`. There is no GET if validation already includes usable URLs.
3. Show all returned portals for explicit selection. Selection makes one `mobile/register-device` POST using the issued token, canonical code, selected portal URL and the same device identity. Original-device setup uses `is_original_device=true`, `is_shared_device=false`; importing shared-device QR credentials is outside this flow. Registration must succeed before updating the editable form. Re-selecting the same portal after success uses the local result. Only the existing Save/Connect action commits the local connection.
4. Saved connections use NikTV's existing Stalker handshake, profile and playback-link flow. Browsing/playback never revalidates the code or contacts the code service.

No Cast4k private token, embedded app key or app-scoped identity is copied. The code service's device token is ephemeral and is never logged or synced. Existing saved MAC/serial values are retained. Provider device approval can still be required.

## Failure handling

- Automatic activation retries and redirects are disabled. Device tokens cannot follow a redirect to another origin.
- HTTP 429 stops immediately. Numeric and HTTP-date `Retry-After` values are respected, including values over a day. When absent, use a 60-second local cooldown. Persist the cooldown locally across reopening the editor; this does not automatically retry when it expires.
- Rejected, expired, device-mismatched or revoked activation does not select/save a portal or bypass binding.
- Invalid JSON, HTML/Cloudflare responses and unexpected status codes do not become an "expired Stalker session" message in this setup flow.
- In-flight setup is cancelled when the identity changes or the editor exits. A response for an edited code cannot update the form.
- Healthy Stalker authentication does not add a public-root probe. After a first 401/403/404, one bounded redirect discovery is allowed (five requests maximum, five seconds total, loop detection, no credentials). If the origin moved, retain the requested API path and retry there. Persist the successful endpoint through the existing endpoint cache. Unchanged 401/403 denials stop instead of trying every candidate PHP path. HTTP 429 skips/stops redirect discovery and sets the normal portal cooldown.

## Targeted verification

- `ProfileCodeClientTest`: validation payload, token use, canonical/custom/default portals, one-time portal registration, unsafe/duplicate rows, denied/invalid responses, numeric/date cooldown and persistence.
- `StalkerPortalOriginResolverTest`: scheme/host/port migration, API-path preservation, credential-free probes, loops, rate limits and failures.
- `StalkerConnectionMigrationTest`: production authentication with fake HTTP responses; healthy request count, migration handoff, denial and cooldown.
- `ProfileCodeSetupDeviceTest`: production connection editor with a fake backend; explicit D-pad activation, loading focus, portal selection and explicit Save.

The isolated tablet test passed D-pad code entry, loading focus, explicit registration/selection and Save; focused screenshots were inspected. This does not establish frame-by-frame focus-transition behavior on Fire TV.

## Subsequent live Fire TV check (2026-11-28 local / 2026-11-29 UTC)

A bounded pass-through trace captured the actual Stalker HTTP exchange from Cast4k, then NikTV Dev. HTTPS remained encrypted; this trace does not expose the Cast4k code service's request/response bodies.

- Both used the configured Stalker endpoint. The observed MAC and serial differed from the old NikTV connection; account-specific values are retained only in private configuration and local trace artifacts.
- After saving the verified MAC/serial as a new local Dev connection, NikTV's handshake, get_profile and category requests returned HTTP 200. The successful Dev connection was opened under Nikhil. The older saved connection was retained.
- HBO ZONE HD played in NikTV Dev. Two visibly different video frames were captured; system media volume remained zero/muted. Playback was then stopped.
- The initial optional profile-code validation attempt returned HTTP 400 before the serial correction. After installing the updated diagnostic build, one explicit request with the verified MAC and serial returned HTTP 400 with `DEVICE_MISMATCH: Code is already activated on another device`. No retry, portal registration or binding bypass followed. Direct Stalker playback works; importing this already-bound generated code requires the provider's device approval or supported sharing process.
- HTTP failure handling retains a bounded, sanitized server error reason and phase. The private default URL/MAC/serial were updated separately in `myenv` and read back successfully; credential schema 4 requests a refresh on upgrade. Explicitly saved local connections are retained rather than silently overwritten.
- The trace exposed a Fire OS cleanup issue: deleting legacy proxy settings alone can leave the effective proxy applied. Explicitly setting `http_proxy=:0` before restoring absent keys cleared it. The direct playback test passed after that cleanup; all original proxy keys and reverse mappings were restored afterward.
- Final local verification: all 21 targeted client, redirect, authentication-migration and cancellation tests passed. The staged source credential scan and release-workflow guards passed.
