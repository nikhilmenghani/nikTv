# FlixQuest Live

A separate, profile-enabled portal using NikTV’s existing live channel browser, D-pad controls and native player. Enable **FlixQuest Live** in profile setup; it then appears in the profile/portal menu and can be the profile’s starting portal. Its favourites, playlists, availability flags and playback settings use the `flixquest_live` storage namespace, separate from Sports, Playfy and IPTV.

## Source paths

- **Awash:** FlixQuest `/api/v2/dlhd/channels`, `/epg` and channel `/embeds`. Embed resolution happens on the Android device. The browser reads the page’s own SRC/EDGE/CHANNEL configuration and page ticket; an app-owned loopback relay requests/renews playlist tokens, opens sealed AES-CTR playlist lines, rewrites HLS resources, and unwraps transport segments before handing them to the existing native player. No scraper-issued playback URL is reused. Relay resources and browser views are released when leaving the channel or clearing its model.
- **Abay:** FlixQuest `/api/v2/ntv/channels` and channel `/stream`, preserving playback headers and format. Phoenix relays are omitted, matching FliXtended. Stream URLs are requested again on every channel opening/retry and are not persisted.
- **Ganga:** FliXtended’s bundled curated M3U, parsed with stable channel IDs, logos, groups and user-agent headers. HLS and raw TS remain distinct.
- **Kaveri:** operator configuration, sports channels, rolling event list and per-channel/event link files. The file envelope is decoded; supplied DASH/HLS links, request headers and ClearKey configuration pass into NikTV’s existing player support.

Feeds have independent catalogue failures; a failed feed does not hide the others. Live guide loading is optional and never blocks browsing channels. Channel identity includes its source to prevent favourite collisions. Network and transport decoding run off the UI thread; live URLs/tokens are never written to profile preferences.

## Validation

Focused fixture tests cover catalogue parsing, format/header propagation, retained identities, fresh stream resolution, source failure isolation, Kaveri file/event contracts, sealed playlists and wrapped segments. A loopback-only relay fixture covers playlist signing, resource rewriting and TS delivery. `FlixQuestLiveDeviceTest` requires explicit `allowLiveProviders=true` and runs only on Dev/regression applications; it is not release validation.

## Provenance

Protocols and the Ganga playlist were ported from the local FliXtended project’s `live_tv_source.dart`, `ntv_service.dart`, `ganga_service.dart`, `kaveri_service.dart`, `daddylive_service.dart`, `dlhd_browser_session.dart` and `dlhd_playback_proxy.dart`. That project is GPL-3.0; its license is retained in `third-party/FliXtended-GPL-3.0.txt`. No FliXtended analytics, advertising or account services were added.

## Tablet check — 2026-12-02

Debug build installed on the connected Xiaomi Pad 5. Fifteen focused unit tests pass, including selected-profile preference registration. The actual profile-menu entry, source list, first/last D-pad card focus, Ganga channel selection and native player path were exercised. Relaunch restores the FlixQuest Live portal.

- Ganga: 342 channels parsed; India Today rendered video both in the opt-in smoke test and through the production UI. DD India did not render in the earlier sample; the bundled catalogue is not a guarantee that every upstream is online.
- Kaveri: 93 channels loaded; TNT Sports rendered video through the native player.
- Abay: the tested stream lookup failed. A separate request to the same FlixQuest stream API returned Cloudflare HTTP 502; playback is not verified.
- Awash: 799 channels loaded. ABC USA did not reach video playback. The direct token endpoint rejected the request with HTTP 403, and the browser preparation path also failed, including with a mounted WebView. The relay passes synthetic transport tests, but real Awash playback remains unverified and needs further work.

No release was published; the stable application was not replaced. Pre-existing parallel work on alternate sources, playback and account sync was preserved.

## Live Events crash fix — 2026-12-02

The tablet crash at 17:17 was a Compose duplicate-item-key exception (`fql-awash-MDA`) while scrolling Live Events. Multiple programmes shared channel `00`; event rows incorrectly used channel identity as event identity. Events now carry an opaque, stable occurrence identity together with the upstream channel identity. Distinct programmes on the same channel remain separate; exact duplicate feed rows are removed. The route retains its channel so saved events still resolve after a cold start, without first loading the guide. Kaveri events reusing a link file follow the same rule.

Twelve focused repository tests pass, including same-channel events, missing upstream event IDs, repeated feed rows, reorder stability and cold event resolution.

Device verification: installed the fresh APK built in the isolated `niktv-live-crash-check` checkout after checking that BuildConfig, NikTvApplication and FlixQuestLiveRepository are defined in its DEX files. FlixQuest Live launched, loaded 114 events, and survived one horizontal and five vertical fling checks. The crash buffer contains no NikTV crash after the final install at 17:32:44. Existing profile data was preserved. Shared build output interference required rebuilding independently; use the isolated APK for this check, not the incomplete intermediate packages.
