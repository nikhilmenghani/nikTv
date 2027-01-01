# MovieBox alternate source

MovieBox uses the existing playback-source picker, progress indicators, quality ordering and preferred-source handling for subsequent episodes. It is one provider with five internal API mirror hosts, rather than five independently searchable sources.

The adapter searches the public catalogue for a matching title, type and year and resolves its MovieBox subject ID. Series season records can share that ID. The resource request and returned rows must match the requested season and episode. A guest session requests resolution-specific resources. API credentials never become media request headers. The resolver rejects protected manifests, previews, upgrade notices, ambiguous titles and unrelated episodes.

MovieBox can return a 480p file for a 1080p request and advertise other resolutions separately in `collectionResolutions`. Those entries describe a collection, so individual episodes can differ. NikTV checks up to two higher guest-accessible resolutions in descending order, reusing the session and exact episode parameters. If the requested episode has a 1080p entry but every matching 1080p link is blank, NikTV checks just the best advertised lower tier before playback discovery. An explicitly preferred higher resolution still gets checked first when advertised. Each page must match the selected title and each file must match the episode. All pages share a limit of four small MP4 byte-range checks. Only verified files appear in Quality.

If the best direct file is below 1080p or a higher preferred resolution, NikTV allows up to four seconds to check the playback response for better MP4 and DASH options. If the resource list has no playable file, playback discovery uses the remaining shared lookup budget. Full-length MP4 candidates must identify a single resolution and pass the same byte-range check, sharing the four-probe limit with resource files. Short upgrade clips are excluded.

For DASH, NikTV honors the manifest URL supplied for the authorized CDN folder, including filenames such as `index_web.mpd`. When the URL is absent, the default is `index.mpd` in that folder. A higher video height in the manifest puts that stream first while retaining the direct choices. An unavailable, protected or lower-quality adaptive stream leaves the verified files intact. These checks cannot provide a resolution that the provider withholds.

When the public website catalogue omits the requested title, the adapter searches the signed guest catalogue once on the first configured API host. The same strict title/type/year checks apply, and the guest session is reused for playback resources rather than logging in again. This fixes The Avengers (2012), which the website search omitted despite its availability in the guest catalogue.

Recognized trailing quality annotations such as `[CAM]`, `[WEB-DL]` and `[1080p]` are removed for catalogue and resource-title comparison. Other bracketed text, different titles, wrong years and ambiguous identities remain protected. Explicit series premiere years are retained when building alternate targets. If a source remains ambiguous and a trusted TMDB ID is known, only then is its exact TMDB detail fetched for the missing year; successful year lookups are cached for six hours across episodes. No IPTV request is involved. These shared rules address Ramayana's quality-tagged catalogue title and the separate 1994/2002 Friends records without title-specific overrides.

Source options → Search MovieBox opens a catalogue sheet with artwork, year and media type. Searches run on explicit submission, not typing. Choosing a title stores its MovieBox reference for this viewer/portal/library title; subsequent episodes request that reference directly with their exact season/episode, without repeating the title search. Reset this tile clears the stored reference and source caches, including the active player's reference for subsequent requests, while retaining watch progress and My List. Only catalogue metadata is retained: poster URLs, guest tokens and playback links are excluded from the persisted reference.

The important compatibility header is `X-Client-Build`, included both separately and in `X-Client-Info`. Omitting it can produce HTTP 200 and plausible movie metadata while every stream points to the same 23-second **app-update notice**. This is not evidence that guest playback is limited to a preview. The implemented guest flow does not send `isVip=true`, rewrite membership responses or use an existing account token.

## Native playback quality

Quality in NikTV lists playable streams returned for this title and episode. A collection may advertise HD even when the guest response supplies no HD file and its DASH manifest contains only a 480p track. A metadata label alone cannot enable higher resolution.

MovieBox playback stays inside NikTV. The picker requires no separate MovieBox app.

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

Set `movieBoxPath=catalogue` alongside that opt-in to exercise Search MovieBox and select the exact title and year before resolving playback. Compare the available formats and heights in `MOVIEBOX_OPTIONS` with the decoded video height in `MOVIEBOX_SMOKE`. An adaptive stream can play below its maximum resolution.

Verified on Samsung SM-S948W on 2026-12-06: all eight fixture tests passed; the opted-in device check passed for both titles with decoded video, duration over 50 minutes, and additional rendered frames after seeking to 60 seconds. The isolated debug APK was installed with app data preserved. Device verification covered direct MP4 playback; DASH cookie/manifest handling has fixture coverage and a successful full-length live manifest probe.

Verified on Poco X3 Pro (M2102J20SI) on 2026-12-06 using the GitHub configuration path with no embedded key: Inception reported 8,888,320 ms and Breaking Bad S1E1 reported 3,501,779 ms. Both decoded video and rendered additional frames after seeking to 60 seconds. The headless smoke test joins the application's asynchronous configuration bootstrap before requesting sources.

The Avengers (2012) was additionally verified on Samsung on 2026-12-06 with `movieBoxSmoke=true` and `movieBoxTitle=avengers`: 8,574,967 ms duration, decoded 1080p video and additional rendered frames after seeking to 60 seconds. Ten offline adapter fixtures passed, including guest-catalogue fallback, session reuse and rejection of wrong-year/ambiguous matches. This opt-in functional check is separate from deployment validation.

Further opt-in Samsung checks passed for Ramayana: Rise of a Legend (2026), 10,642,534 ms duration and decoded 800p video, and Friends S5:E10, 1,333,058 ms and decoded 540p video. Both rendered additional frames after a seek to 60 seconds. These are the actual decoded dimensions; a provider quality label does not necessarily equal the encoded picture height.
