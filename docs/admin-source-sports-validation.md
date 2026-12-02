# Admin, source playback and Sports validation

- 150 affected offline unit tests passed: PIN copies/verifiers, burst entry, account isolation, configuration sync for disabled viewers, early-HD/deadline/manual cancellation, alternate progress, episode return mapping and Sports permissions.
- Tablet: Admin/PIN7, Sports2, episode refresh1, source popup1, bulk-sort/return/search1, tile sheet1, readonly profile regressions2 passed. Poco: corresponding13 current UI scenarios passed. Synthetic catalogues/accounts/local state were used; these tests made no content-provider requests.
- The source popup uses strict rendered Compose bounds. Android accessibility touch bounds expand from40dp to48dp depending on adjacent controls; that is not a visible button resize. Tablet before/after rendered bounds were identical.
- Minified release smoke on Poco retained saved setup and showed the existing-profile chooser with no Admin or Add/Create/Manage entry. Wi-Fi/data were temporarily disabled for this inspection, then restored; the smoke app was stopped before restoring networking.
- Fire TV remained Asleep/DisplayOFF and media volume was set to0. Its window cannot grant UI focus while asleep. No real-TV visual/D-pad pass is claimed; the quiet fixture requires an interactive window and never wakes one. Tablet TV-layout D-pad tests cover the shared controls, but do not establish actual Fire OS visible transitions.
- New/reset readable PIN copies are intentionally private GitHub profile data; see admin-profiles.md. Legacy hash-only PINs need one reset before Admin can view them.
- Release CI retains loopback-only unit-test isolation, parallel lint/build jobs and provider-free validation.
