# MovieBox alternate source

MovieBox uses the existing playback-source picker, progress indicators, quality ordering and preferred-source handling for subsequent episodes. It is one provider with five internal API mirror hosts, rather than five independently searchable sources.

The adapter searches the public catalogue for a matching title/type/year and resolves its MovieBox subject ID. Series season records can share that ID; the native resource request and returned rows must match the requested season and episode. A signed guest session then requests resolution-specific resources. Direct MP4 links are checked with a small byte-range request; signed DASH manifests provide a fallback. API credentials never become media request headers. Unsupported protected manifests, previews, upgrade notices, ambiguous titles and unrelated episodes are rejected. Time, request, response-size and cancellation limits come from the shared alternate-source resolver.

The important compatibility header is `X-Client-Build`, included both separately and in `X-Client-Info`. Omitting it can produce HTTP 200 and plausible movie metadata while every stream points to the same 23-second **app-update notice**. This is not evidence that guest playback is limited to a preview. The implemented guest flow does not send `isVip=true`, rewrite membership responses or use an existing account token.

## GitHub provisioning

Release builds read `NIKTV_MOVIEBOX_SIGNING_KEY` from the connected account's private configuration repository (`myenv/.env` by default), through `RemoteCredentials`, exactly like the other provider keys. The value is cached encrypted under Android Keystore and scoped to that GitHub account. Configuration schema 7 requests a refresh on upgrade, including development installations that cached schema 6 before the key was provisioned. MovieBox becomes available after configuration is loaded; source availability is evaluated dynamically rather than captured when the process starts. Disconnecting or switching accounts removes the previous account's key from use.

The client key and GitHub token are absent from release BuildConfig. A release installation needs its existing GitHub configuration connection; publishing an APK does not require injecting the MovieBox key into CI.

## Optional local debug fallback

The client signing value stays outside Git. Supply one of:

- `MOVIEBOX_SIGNING_KEY` in the build environment;
- Gradle property `movieBoxSigningKey`;
- ignored file `.local-secrets/moviebox.properties`, with `signingKey=<base64 client signing value>`.

Builds without remote configuration or a debug fallback omit MovieBox from the picker and Auto search. Synced configuration takes precedence over a debug fallback. Local Samsung verification uses the client value from the user-provided installed APK; it is not an account credential. No value is logged or included in the fixture tests.

## Verification

Fixture tests cover request signing (including UTF-8 body lengths and canonical queries), identity, episode selection, quality ordering, upgrade-notice rejection, DASH cookie propagation, protected manifests and mirror/redirect behavior. They do not contact providers.

`MovieBoxPlaybackDeviceTest` is an explicitly opted-in functional provider check (`movieBoxSmoke=true`). It resolves Inception (2010) and Breaking Bad S1E1 through the production resolver, renders native video with Media3, verifies full duration and renders after a seek beyond 60 seconds. It never clears profiles, touches watch history or changes preferred players. Do not run it as part of release/deployment validation.

Verified on Samsung SM-S948W on 2026-12-06: all eight fixture tests passed; the opted-in device check passed for both titles with decoded video, duration over 50 minutes, and additional rendered frames after seeking to 60 seconds. The isolated debug APK was installed with app data preserved. Device verification covered direct MP4 playback; DASH cookie/manifest handling has fixture coverage and a successful full-length live manifest probe.

Verified on Poco X3 Pro (M2102J20SI) on 2026-12-06 using the GitHub configuration path with no embedded key: Inception reported 8,888,320 ms and Breaking Bad S1E1 reported 3,501,779 ms. Both decoded video and rendered additional frames after seeking to 60 seconds. The headless smoke test joins the application's asynchronous configuration bootstrap before requesting sources.
