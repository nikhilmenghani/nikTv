# v0.6.74 verification

This release includes the [split-view, sheet and mobile follow-up](post-v0.6.73-followup/README.md) and the [compact search redesign](compact-search-design/README.md).

- Split view rejects stale preparation callbacks after cancellation/close, prepares paused panes without autoplay, saves progress for every on-demand pane and recovers capacity after temporary memory pressure. Devices with at most 2 GB RAM use a conservative two-pane limit.
- All shared bottom sheets retain touch scrolling and overscroll without dragging, minimizing or swipe dismissal. Explicit Close, Back and permitted outside taps remain available.
- Mobile search no longer has an unpainted action gap, and mobile series details omit the redundant profile avatar.
- IPTV search uses a single mobile filter row and compact recent history, with separate 48dp remove targets, useful scope labels and touch-aware focus styling. The category picker recognises D-pad input inside its native window.

Local verification includes 57 split-view device checks across Fire TV, tablet and Poco; 13 targeted split-view unit tests; 24 sheet touch checks across both orientations on tablet and Poco; mobile header/search regressions; and 12 final compact-search touch/D-pad checks on tablet and Poco. Debug assembly and lint passed. Reports include test scope, corrections, before/after screenshots and coverage limits.

Publication is gated by the full unit suite in a loopback-only network namespace, debug/release lint, signed standard and Fire TV APK builds, package/version identity checks and the complete four-APK asset set. Deployment does not run device playback tests or contact content providers.
