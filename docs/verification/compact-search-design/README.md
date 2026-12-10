# Compact search design — 9 December 2026

Shared IPTV search now places mobile type tabs and the category icon on one row. A selected category appears beneath the strip when needed. Recent searches use a grouped list with 52dp standard / 56dp Easy rows, small history icons and separate 48dp remove targets. Type/category details appear only for non-default scopes. Touch hides directional focus chrome, and the history heading has explicit readable contrast.

The editor and submit geometry, history persistence, provider-request policy and search data pipeline are unchanged. The category picker now recognises keyboard/D-pad mode inside its native sheet, so selected-category entry and Back do not fall into touch editing. Torrent/Sports use their own search screens and do not expose this IPTV history component.

## Validation

Six targeted device cases passed on each of Poco and tablet (12 total): standard portrait touch, Easy portrait touch, real landscape D-pad history/category navigation, asynchronous recent deletion through the production search screen, editor/submit geometry across typing/loading, and type filters in phone/TV/short-wide configurations. All use local fixtures; no content-provider requests are made. See [results](results.json).

Baseline compactness failures reproduce the larger old rows. Initial follow-up tests caught an expanded Android touch target exceeding a short landscape row; rows now reserve the complete 48dp target. Test entry was corrected to use the active modern/legacy history path and establish remote mode before showing its fixture. Focus assertions now compare the nearest actionable owner, so a focused history row does not falsely count as focus on its nested X.

## Before and after

These screenshots render production search components using local test history rather than personal data.

| Device | Before | After |
| --- | --- | --- |
| Poco portrait | ![Before](poco-before.png) | ![After](poco-after.png) |
| Tablet portrait | ![Before](tablet-before.png) | ![After](tablet-after.png) |
