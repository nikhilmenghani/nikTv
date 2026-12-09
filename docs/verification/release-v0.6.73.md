# v0.6.73 verification

This release includes the three-device UI audit documented in [the full report](ui-audit-v0.6.72/README.md).

- Device-level Modern menu search switch for inline menu search or the legacy dedicated page.
- Compact, undimmed video-size and picture preview popups with adaptive actions.
- Stable focus styling, attachment/window-aware entry, Fire TV action focusability, and direct search/tab return.
- Floating-keyboard Back, IME action submission, matched hardware activation, and subtitle-search touch fixes.
- Shared My List progress indexing and asynchronous, on-demand backup activity decoding.

181 applicable device checks passed across physical Fire TV (54), Xiaomi Pad 5 (61) and Poco X3 Pro (66). Two inapplicable fixture cases remain explicitly annotated in the audit manifest. Fire TV rapid-tab navigation passed three consecutive repeat runs. Thirteen targeted unit tests, debug build and debug lint passed locally. Installed Dev builds retained the existing setup on all three devices; temporary regression apps were removed afterward.

No confirmed production defects from this audit remain open. Verification limits include external provider availability, independent MPV codec coverage, and every possible source/device combination. These are coverage limits rather than identified defects.

Publication remains gated by full unit tests in a loopback-only network namespace, debug/release lint and signed standard/Fire TV APK builds. Device playback tests and content-provider requests are excluded from deployment validation.
