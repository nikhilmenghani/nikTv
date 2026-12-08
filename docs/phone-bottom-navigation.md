# Phone bottom navigation

The reference is the installed Stremio Android app observed on Samsung on
2026-12-07. The captured Home frame shows a full-width transparent-to-black
bottom fade, evenly spaced icon/label pairs, a purple active icon, a white active
label and muted outlined inactive icons. It has no floating glass container or
selected-tab background. The device capture and REA evidence are retained under
`D:/workspace/artifacts/stremio-bottom-nav-reference/`.

`PortalPhoneDock` and `PortalPhoneNavigationItem` share this presentation across
discovery, torrents, sports and Easy navigation. Existing destinations and actions
are retained. NikTV uses its red accent for the active icon, per the requested
adaptation of the purple reference. A transparent-to-black scrim begins 24dp
above the controls, darkens behind the icons and reaches black near the labels.
This keeps the artwork-backed fade while reducing brightness differences across
tabs. The scrim covers the navigation inset where the phone host passes it to the dock.
Directional focus adds a single outline using the item's own shape;
touch selection only changes the icon/label styling. Portals returns focus to its
trigger, including hosts that do not supply an external requester.

Tablet/TV top navigation is unchanged. `PhoneBottomNavigationDeviceTest` checks
the production torrent phone dock with local data and the shared dock at wider
constraints. It exercises touch selection, keyboard movement, stable target bounds
and return from the Portals picker without contacting playback sources.
