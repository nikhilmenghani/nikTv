# Player overlay observations — December 9, 2026

**Completed follow-up:** the approved compact overlays and affected navigation paths have now been checked on Fire TV, Poco and tablet. See [December 10 verification](../firetv-navigation-20261210/README.md) for final results, actual fixes, corrected fixture assumptions and screen-off audio limitations. Fire TV's final Dev was installed and its asleep/muted state restored.

The original status and numbered observations below are preserved historical evidence; references to pending tests or authorization describe the December 9 pause, not current outstanding work.

Status: the user approved this batch and the shared controls have been updated. Targeted Poco/tablet validation passed; see [the final compact-player report](../compact-player-20261209/README.md). Fire TV retests remain pending. These Fire TV screenshots record the original observations; no Fire TV navigation, installation or playback test is authorized while it is in use. Final outcomes and remaining device checks are recorded separately.

1. Picture editor opens as a separate large sheet instead of staying in the compact overlay that opened it. Keep preview video visible.
2. Picture slider red track changes size during Up/Down focus movement. Source changes thumb width from 6 dp to 10 dp on wide layouts; focus must not change track geometry or values.
3. Reuse the player seekbar visual language for picture adjustment bars: slim track, restrained value marker and stable geometry. Keep the overlay compact and put a horizontal divider above its action buttons.
4. Current Playback speed screen: oversized preset buttons arranged in three rows; large panel covers much of the video and player dock. The bottom adjustment slider has a thick red track, dots and tall thumb, inconsistent with the player seekbar. The approved fix uses compact presets and the shared stable adjustment track.

Current speed screenshot: D:/workspace/artifacts/firetv-player-observation-current.png
Picture before/Down/Up: D:/workspace/artifacts/firetv-picture-before-keys.png, firetv-picture-down.png, firetv-picture-up.png. Only Up/Down were sent for that requested observation; speed screen was captured without navigation.

5. User-confirmed Playback speed D-pad defect: the Close (X) button cannot be reached. Fix its directional paths from the preset grid/adjustment controls and verify Close/Back return to the originating player control without a focus shift.
6. User requests compact speed preset buttons and a smaller sheet: it should not occupy half the screen. Keep distinct touch/D-pad targets and use available width without oversized cells. Implemented in the shared speed sheet; targeted navigation checks cover the compact choices and Close.

7. Subtitles sheet: Online and Close buttons are nearly touching; add a consistent gap and keep both focus outlines separate.
8. Subtitles sheet: Off unnecessarily spans the full sheet width. Use a compact control and reduce the panel width/empty space, particularly when no embedded/downloaded tracks exist. Keep actual track lists scrollable when populated.
Screenshot: D:/workspace/artifacts/firetv-caption-observation-current.png. Captured without navigation. Implemented in the shared subtitle sheet; device validation is tracked separately.

9. User reports the same header-action spacing issue after opening Online subtitles: Tracks is too close to Close. Apply consistent compact header controls and spacing to both the tracks and online-search views. This is user-reported; no additional device navigation was performed for this note.

10. Intro timing: the focused Automatically skip intro row has a square gray background/shadow outside its rounded focus outline. Match background, clipping, indication and focus border to one shape and exact bounds; verify focus and press states without detached rectangular corners. Screenshot: D:/workspace/artifacts/firetv-focused-shadow-observation.png. Captured without navigation.
11. User requests compact Intro timing layout: reduce oversized fields/scope and footer buttons, excessive width and spacing; preserve readable labels, time entry, Mark start/end, scope selection, toggle and separate reachable Close/Save actions. Implemented in the shared intro sheet; device validation is tracked separately.

12. Choose player: Current: Auto is bright red although it describes a normal selection, making it look like a warning/error. Use neutral secondary status text or a restrained selected-state badge, aligned with the header’s typography and spacing. Preserve distinct selected versus D-pad-focused states. Screenshot: D:/workspace/artifacts/firetv-auto-observation.png; no navigation sent. Implemented with neutral status text and compact equal-width choices.

13. Gestures sheet: focused top-right dismiss X has its upper focus outline/background clipped flat. Reserve sufficient inset for the full focused bounds or remove focus scaling; keep one rounded outline with matching clipping and background. Check the shared dismiss control across player sheets. Screenshot: D:/workspace/artifacts/firetv-dismiss-clipping-observation.png, captured without navigation. Implemented with the shared non-scaling dismiss control.

14. Approved spacing reference: Gestures → focused Channels and episodes row. Its rounded frame leaves comfortable, balanced inset around text and switch. Apply the same internal spacing/shape treatment to Intro timing → Automatically skip intro, whose border currently hugs the switch and label. Match padding rather than adding unnecessary height/description. Reference: D:/workspace/artifacts/firetv-switch-spacing-reference.png. Captured without navigation.


## Additional approved findings

15. Series detail Watch trailer and Info belong in More; remove the remaining inline wide-series Description button while retaining its menu action and direct return focus.
16. Wide browsing menus belong at the page top and scroll away with the content. Do not introduce a Back shortcut or quick-menu path. Darken the normal menu glass so background poster lettering does not compete with its labels.
17. A last provider preview rail (`HINDI | ENGLISH DUBB MOVIES`) could remain a skeleton after a public Genre/Providers row became the viewport anchor. Preserve the last valid provider window and treat out-of-window demand as a no-op before toggling loading. Regression tests use local fixtures only.
18. The playback failure panel is oversized and exposes a long technical error by default. Use a compact shared recovery panel, equal-width actions and an optional Details sheet.
19. Fire TV reported unsupported container / `NoDeclaredBrand`; the user confirmed the same video plays in VLC while Auto remained on ExoPlayer's error screen. Add one compatible Auto-to-VLC handoff per playback attempt, preserving position, play/pause intent, URL/headers and Auto preference. Authentication, HTTP errors and explicit player choices retain their existing paths. Tests inject the error over silent loopback video rather than replaying the user's IPTV stream.
20. Picture mode choices must have equal button widths, including long labels, and retain stable focus/slider/footer geometry.
