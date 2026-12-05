# Settings organization and presentation audit

Reviewed the settings routes, their child screens and profile setup editor. The five familiar top-level categories remain; no saved setting or sync schema changes.

| Category | Pages and controls retained |
| --- | --- |
| Playback | Engine, player media browser, default season, still-watching limits; Compatibility → audio failure recovery |
| Display & controls | On-screen D-pad (phone), system/manual brightness, app brightness, orientation, screen-awake behavior |
| Profiles & portals | Per-device profile visibility/sync, profile settings, shared portal connections, active connection, private configuration, pairing |
| Profile settings | Edit profile, Easy/Standard layout, show/sync locally, assigned IPTV portals, Sports and individual sources, Torrents, Xtream content, parental controls, prefetch and gestures |
| Profile setup editor | Name/avatar, layout, portals and starting portal, language/content/sports policy, preferred quality, gestures, sensitive-content policy |
| Content preferences | Languages, dubbed content, interests, devotional interests, reviewed kids sources, sports, replays, unclassified/new categories, per-category exceptions, save/preview |
| Parental controls | Protection, sensitive-category visibility, PIN-protected changes and relock interval |
| Connection | Portal/session/device information, automatic session renewal, reauthentication and connection diagnostics |
| Library & backup | Local catalog preference, catalog updates, Search & refresh, profile/portal storage, Back up & restore |
| Catalog updates | Portal selector, scan progress/resume/retry/check/full refresh, schedule, media-type updates and catalog tools |
| Search & refresh | Automatic provider search, Torrent sources, optional background notifications, cache age, initial category size |
| Torrent sources | MyTorrentClub base/backup URLs, explicit save and restore defaults (moved out of App & updates) |
| Storage | Profile/portal selectors; downloaded, recorded and streamed files; shared caches; active-stream protection and confirmed cleanup |
| Back up & restore | Device export/import, backup destination, backup activity |
| Backup destination | Local/GitHub mode, device name, repository/account/token/password, schedule, explicit save |
| App & updates | Startup check, manual check, download/install/recovery, old APK cleanup, installer/enforcement preferences, account/profile actions |
| Private configuration & pairing | Repository credentials, configuration sync/status, nearby/remote/encrypted-file pairing and approvals |

## Changes

- One bounded content column aligns the page title, section headings, standard controls and older action rows.
- Category cards on phones now include the same icons used by the wide-screen rail.
- Section titles that were previously ignored are displayed when they distinguish groups. Profile portal and gesture headings use one shared heading component.
- Shared rows use consistent padding and typography; values align right on wider screens and appear below labels on narrow screens. Legacy rows move action areas beneath labels on narrow screens instead of squeezing text offscreen.
- Row surfaces inherit their section's tint; switches follow the app's red accent. Focus uses the same rounded shape as the visible control.
- Search behavior, cache refresh and torrent source configuration are grouped under Library rather than mixing source URLs with software updates.
- Removed the duplicate Library-level Backup activity shortcut; the action remains under Back up & restore.

## Deliberately retained / not exposed

- No functional setting was removed solely because it is advanced. Session renewal, parental controls, sync, backup encryption and storage protections still have active callers.
- Catalog cloud backup/transfer routes remain gated by the existing availability flag; this redesign does not expose disabled cloud features or remove their migration support.
- Destructive confirmations and PIN entry remain centered. Choice/edit sheets retain the shared bottom-sheet implementation.
- Persistence remains with the existing owners: device preferences stay local; existing profile preferences retain their established GitHub sync behavior.

## Validation

Device checks use the isolated regression application and synthetic portal data. They never activate reauthentication, catalog scans, backups, updates or destructive actions against real services. See the accompanying device results for the tested route, picker, editor, nested Back, focus and viewport scenarios.

### Verified device scenarios (2026-12-04)

- Xiaomi Pad 5: selected-value picker and nested Back (TV presentation); backup routes/account actions; D-pad category/picker/switch traversal; source settings nested Back; long-form scrolling and explicit text editing; restricted-storage cleanup navigation; Xtream content editing in tablet and TV presentation (8 scenarios).
- Poco X3 Pro: 320dp category menu and Back; 360dp backup/editor flow; enlarged-font menu/picker; two mobile-landscape viewport checks; profile row traversal/setup protection (2 scenarios); landscape Xtream content editing (8 scenarios).
- Six SettingsNavigation unit tests passed with the loopback-only test guard. Artwork recovery has its separately recorded 20-test validation.
- Initial fixture failures exposed stale category labels, assumptions that no fixture profiles existed, and centered-popup viewport assumptions after the bottom-sheet migration. Tests now navigate actual mounted controls and scroll below-fold choices before checking them. No assertions about persistence or D-pad reachability were removed.
- Final Debug lint passed with the unchanged source. Source-credential and release-isolation checks also passed (zero credential findings).
- Production Dev entry was also checked offline: IPTV menu → Settings → Library & backup → Search & refresh → Torrent sources on tablet, and Who’s watching → Settings on Poco. Both devices’ original network states were restored afterward; Fire TV was untouched.
