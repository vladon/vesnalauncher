# Observations — Vesna Launcher release comparison

Installed on the research Pixel (55021JEBF03248) from the GitHub release
`v0.4.3` (2026-11-20). Purpose: the feature-state baseline against the Nova
findings and the Vesna specifications. Vesna runs as a foreground activity;
Nova remains the system HOME (comparison-only install).

## OBS-VESNA-001 — v0.4.3 feature baseline

- Date / Env: 2026-11-20 17:33 / ENV-1 (the Pixel, Vesna 0.4.3 over Nova)
- UI surface (single-container design): a workspace/app-list page with the
  search pill (grid icon + more button) and a 4-icon dock; a popup menu
  (Vesna settings / Set wallpaper / Default launcher / Add home page); a
  ONE-PAGE settings screen: Default launcher button, Theme
  (System/Light/Dark), Show app names toggle, MIT license + GitHub link.
- Feature state vs the researched areas:
  - Card system (conditions, schedules, provider cards, builder): NOT YET
    PRESENT.
  - Drawer groups / smart folders: NOT YET PRESENT.
  - Settings search field: absent; search-state reset was not applicable.
  - Widget placement: not yet observed in this pass.
- Settings opened on the single root page, without a search field or
  keyboard. This did not verify the full R-SETT-112 contract.
- The spec requirements (CARDS-100..105, DRAWER-106) are the design target
  for future releases; 0.4.3 predates them.
- Evidence: EVI-CARDS-001 (vesna-first-launch, vesna-explore-1,
  vesna-settings, vesna-settings-btm)
- Confidence: Observed

## OBS-VESNA-002 — v0.4.8 follow-up

- Upgraded the research Pixel in place from 0.4.3 to the
  [GitHub release v0.4.8](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.8).
  The APK matched the published SHA-256; Vesna launched and Nova remained
  the system HOME.
- Observed on the Pixel: opening settings from Vesna's menu showed the
  Default launcher, Appearance, and About directory, with an empty,
  unfocused search field. Searching for `theme` returned the Theme control
  under Appearance. The first Back preserved the query and results; the
  second cleared the query and restored the directory.
- Force-stop check on the Pixel: with `theme` entered, the search field
  focused, and the keyboard visible, force-stopped Vesna. The process
  exited. After a cold launch and reopening settings from the menu, the
  full directory returned with an empty, unfocused field and no keyboard.
- Evidence: adb UI dumps before and after, input-method state, and
  `am start -W` reporting `LaunchState: COLD`. Confidence: observed.
- Direct links on the Pixel: Android resolved unscoped browsable `VIEW`
  intents for `vesna://settings/`, `/default-launcher`, `/appearance`,
  and `/about` to Vesna. UI dumps confirmed the expected page for each
  link, with no keyboard. Appearance was tested from a cold start; the
  other three links were opened while Settings was already running.
- Drawer cancellation on the Pixel: at stock display density the app grid
  fit on screen. At a temporary density of 560 dpi, held the AICore tile
  for one second, injected `ACTION_CANCEL`, then swiped upward. UI dumps
  showed the drawer stayed open and the top visible row moved from
  AICore/Calculator to Files/Find Hub. Restored the stock 420 dpi.
- The [release diff](https://github.com/vladon/vesnalauncher/compare/v0.4.3...v0.4.8)
  showed no implementation of cards, smart folders, or the card builder.
  Those acceptance scenarios remain untested.

## Comparison: Nova 8.9.9 vs Vesna releases

| Researched area | Nova 8.9.9 | Vesna 0.4.3 | Vesna 0.4.8 | Spec requirement |
|---|---|---|---|---|
| Card conditions render gate | Decorative; expiry is silent | No cards | No implementation found | Enforce conditions and surface expiry (NT-CARDS-01/02) |
| Met-later surface promise | Never surfaced | Not applicable | Not applicable | Enqueue within one refresh (NT-CARDS-03) |
| Manual-location fallback | Promised but absent | Not applicable | Not applicable | Only promise reachable surfaces (NT-CARDS-04) |
| Scheduled location go-live | Did not render at activation | Not applicable | Not applicable | Surface at go-live (NT-CARDS-03; CARDS-105) |
| Calendar connect gate | Runtime grant ignored | No Calendar card | No implementation found | One-step enable (NT-CARDS-06) |
| Smart folders | Off until enabled per folder | No smart folders | No implementation found | Master toggle and first-run choice (NT-DRAWER-01/02) |
| Empty generated folders | Unlabeled icons | Not applicable | Not applicable | Do not render empty groups (NT-DRAWER-03) |
| Builder save gating | Disabled Save; silent persistence | No builder | No implementation found | Explain disabled Save and define save behavior (NT-CARDS-10/11) |
| Hidden defaults | Activate on with a pre-attached ineffective condition | Not applicable | Not applicable | No hidden defaults (NT-CARDS-12) |
| Settings state hygiene | Focused search survives force-stop | Single page; no search | Clean directory after force-stop; two-step Back and all four direct links verified | R-SETT-112 partially verified |

## OBS-VESNA-003 — Workspace gesture comparison on the Pixel

| Gesture | Nova 8.9.9, current bindings | Vesna 0.4.8 |
|---|---|---|
| Swipe up from mid-screen (y=1500→700) | Opened at 120 and 250 ms; stayed collapsed at 270, 290, 310, 330, 500 and 800 ms | Opened at 120, 250, 270, 290, 310, 330 and 500 ms; stayed closed at 800 ms |
| Swipe up from lower screen (y=1950→850) | Opened at 120, 250, 330, 500 and 800 ms | Opened at all five durations |
| Swipe down from mid-screen on Home (y=700→1500) | Opened Android's notification shade | Stayed on Home |
| Double-tap between icons | No visible action | No visible action |
| Swipe left from the workspace interior | No visible change | No visible change |
| Swipe right from the workspace interior | Opened the Nova Now panel (Search apps, Nova AI) | No visible change |

- Existing [Nova gesture observations](gestures.md) document that a
  configured Quick Settings action can preempt drawer opening. No Nova
  bindings were changed in this pass. Vesna 0.4.8 wires workspace swipe-up
  directly to drawer opening; the settings directory has no gesture
  assignment page. These checks do not cover the full GESTURE-112 contract.
- The horizontal swipes started at x=850 and x=230 respectively, at
  y=1150. Vesna's release code routes horizontal swipes to page navigation;
  no page transition was observed on the original single-page layout.
  See the multi-page follow-up below.
- Evidence: adb UI dumps for the initial vertical checks and focused
  Android window for the notification shade; retained screenshots and
  UI dumps in `EVI-VESNA-003` for the lower Vesna swipe, double-tap, and
  horizontal checks. Confidence: observed for the listed test conditions.
- Mid-screen Nova retest: three swipes from (520,1500) to (520,700) at
  330 ms, without changing bindings. All three left `apps_view` at
  `[0,1992][1080,2424]`, the same bounds as before the swipes. See
  `EVI-VESNA-003/nova-mid-recheck-*`.
- Speed follow-up: Nova's live Gestures & inputs page showed **Swipe up →
  App drawer**; the binding was not changed. For the same 800 px path,
  starting with the drawer verifiably collapsed, 120 and 250 ms opened it;
  500 and 800 ms did not. Speed affected these trials, but the earlier
  positive result had no recorded duration, and no exact threshold was
  established. Evidence:
  `EVI-VESNA-003/nova-live-gesture-binding-*`, `nova-controlled-*`, and
  `nova-final-*` in the same evidence directory.
- Speed matrix follow-up: both trajectories used x=520 and started with
  the drawer verified closed; `EVI-VESNA-003/matrix-*-before.xml` and
  `matrix-*-after.xml` retain the UI observations. These are sampled
  durations, not measured thresholds. The lower path was also longer
  (1100 px vs 800 px), so this test does not isolate the starting zone.
- Equal-length follow-up: the lower path (x=520, y=1950→1150) was
  800 px, matching the mid-screen path. At the shared durations
  (120, 250, 330, 500, 800 ms), each launcher gave the same result
  from both starting positions: Nova opened at 120 and 250 ms;
  Vesna opened at 120, 250, 330, and 500 ms. Both stayed closed
  at 800 ms. This does not establish zone independence for other paths.
- Finer mid-screen sampling: Nova opened at 255, 260, and 265 ms
  (270 ms stayed closed in the previous pass). Vesna opened at
  550, 600, and 650 ms; it stayed closed at 700 and 750 ms.
  These are observed brackets, not exact thresholds.
- Evidence: `EVI-VESNA-003/equal-*-before.xml` and
  `equal-*-after.xml`; the drawer was verified closed before each swipe.
- Repeated 800 px mid-screen trials: Nova opened at 265 ms in 3/3
  attempts and stayed closed at 270 ms in 3/3, alternating durations.
  Vesna opened at 660 ms and stayed closed at 670, 680, and 690 ms
  (one attempt per duration).
- With a 1100 px swipe from mid-screen (x=520, y=1500→400),
  both launchers opened at 120, 250, 330, 500, and 800 ms, matching
  the 1100 px lower path at those durations.
- Evidence: `EVI-VESNA-003/refine-*.xml`, including the closed-drawer
  starting state and outcome for every trial.
- Vesna 800 px repeat: alternating durations from the same mid-screen
  start, 660 ms opened in 3/3 trials and 670 ms stayed closed in 3/3.
- At 1100 px from mid-screen, Nova still opened the drawer at 900, 1000,
  1200, 1500, 2000, 3000, and 5000 ms; no cutoff was observed. Vesna
  opened at 900 ms, opened the workspace menu instead at 925 ms, and
  did not open the drawer at 1000, 1200, 1500, or 2000 ms. These are
  sampled outcomes, not exact thresholds.
- Evidence: `EVI-VESNA-003/slow-*.xml` and `long-*.xml`.
- Alternating 1100 px trials: Vesna showed the workspace menu instead
  of the drawer in 3/3 trials at 900 ms and 3/3 at 925 ms. The
  earlier drawer opening at 900 ms was not reproduced. See
  `EVI-VESNA-003/endurance-vesna-*`.
- Nova opened the drawer at 6000, 10000, 15000, and 20000 ms on that
  same path; no cutoff was observed through 20 seconds.
  See `EVI-VESNA-003/endurance-nova-*`.
- Vesna multi-page check: after adding a temporary empty page, a
  rightward swipe moved from page 2 to 1, and a leftward swipe moved
  from page 1 back to 2. Removed the empty page and verified that
  the single-page controls returned. See `EVI-VESNA-003/pages-*`.

## OBS-VESNA-004 — Vesna 0.4.10 slow swipes and page boundaries

- Upgraded the Pixel to GitHub release v0.4.10 in place after checking
  the published APK SHA-256. `adb dumpsys package` confirmed
  `versionName=0.4.10` before testing. Nova remained the system HOME.
- Replayed the 1100 px swipe from (520,1500) to (520,400). Vesna opened
  the workspace menu instead of the drawer at every tested duration:
  800 ms (1/1), 825/850/875 ms (3/3 each), 900 ms (2/2), and
  925 ms (1/1). The slow-swipe acceptance scenario still fails.
- Nova 8.9.9 opened Widgets, not the app drawer, at 22, 24, 25, and
  40 seconds on the same path (one trial each). It previously opened
  the drawer at 20 seconds. These samples do not establish an exact cutoff.
- With two Vesna Home pages, swipes from x=100 to x=980 and vice versa
  at y=1150 switched pages toward the interior. Outward swipes kept
  page 1 or page 2 selected as appropriate; there was no wraparound.
  Removed the temporary empty page and verified the single-page layout.
- Evidence: `EVI-VESNA-003/latest-nova-*`, `latest2-*`, and
  `latest-pages-*` / `latest-first-*` / `latest-last-*`. Confidence:
  observed for these paths and durations.
- Narrow-range replay on the same path: Nova opened Widgets at 20.5,
  21, and 21.5 seconds (2/2 each); Vesna opened the workspace menu
  at 725, 750, and 775 ms (2/2 each). The drawer never opened in
  these repeats. Evidence: `EVI-VESNA-003/narrow-*.xml`.
- Alternating Nova replay: 20 s opened the drawer in 3/3 trials;
  20.5 s opened it in 1/3 and showed Widgets in 2/3. Combined with
  the prior replay, 20.5 s opened the drawer in 1/5 and Widgets in
  4/5; it is not a deterministic cutoff.
- Vesna 0.4.10 opened the workspace menu at 665, 685, and 705 ms
  (2/2 each), never the drawer. Both launchers used the same 1100 px
  trajectory. Evidence: `EVI-VESNA-003/repeat-*.xml`.
- Two-page replay: horizontal two-pointer streams in both directions,
  with the second pointer added before motion or during the swipe,
  left the selected page unchanged in all four timed trials. Single-
  finger controls switched pages in both directions. An earlier
  synchronous two-pointer replay opened the workspace menu; its
  timing was not controlled. Removed the temporary page and verified
  the single-page layout. Evidence: `EVI-VESNA-003/two-fast-*`,
  `two-right-022210.*`, and `two-restored-*`.

## OBS-VESNA-005 — Vesna 0.4.12 gesture follow-up

- On the same 1100 px mid-screen path, Vesna 0.4.10 opened the
  workspace menu at 525, 575, 625, and 650 ms (2/2 each).
- Upgraded from GitHub after checking the APK digest. The installed
  package reported `versionName=0.4.12`. The menu still opened
  instead of the drawer at 525, 575, 625, 650, 665, 750, 900, and
  925 ms (one trial each); NT-GESTURE-03 remains open.
- Nova opened Widgets at 20.1 s and the drawer at 20.25 and 20.4 s
  (one trial each). These outcomes do not establish a stable cutoff.
- On the 0.4.12 two-page workspace, eight timed two-finger swipes
  (both directions, second pointer before or during motion) neither
  changed the selected page nor opened the menu. Single-finger
  controls changed pages in both directions. Removed the temporary
  page, verified the single-page layout, and returned to Nova.
- Evidence: `EVI-VESNA-003/v412-*.xml` and `v412-two-*.png`.

## OBS-VESNA-006 — Nova 9.0.1 gesture retest

- Updated Nova in place through Google Play on the research Pixel.
  Android reported `versionName=90100 (9.0.1)`; the live binding
  remained Swipe up → App drawer.
- On the 800 px mid-screen path, the drawer opened at 120, 250, 265,
  270, 330, and 500 ms, but not at 800 ms. On the 800 px lower
  path it opened at 250, 330, and 800 ms.
- On the 1100 px mid-screen path, the drawer stayed closed at
  800 ms; at 20 and 20.5 s the Android notification shade appeared,
  not the drawer. One trial per duration; no threshold inferred.
- Double-tap and leftward swipe left Home unchanged; rightward
  swipe opened Nova Now.
- Evidence: `EVI-VESNA-003/nova901-*.xml`. Confidence: observed.

## OBS-VESNA-007 — Nova 9.0.1 repeats and Vesna 0.4.13

- Nova 9.0.1 opened the drawer on all three 1100 px mid-screen
  swipes at 800 ms, unlike the earlier single closed result.
  At 800 px from the same start, 550, 650, and 750 ms stayed
  closed in both attempts each. See `EVI-VESNA-003/v413-nova*`.
- Upgraded Vesna to the GitHub release v0.4.13; the APK SHA-256
  matched and `versionName=0.4.13` was confirmed. On the same
  1100 px path, 665, 800, and 925 ms opened the workspace menu
  instead of the drawer in both attempts each. NT-GESTURE-03
  remains reproducible. See `EVI-VESNA-003/v413-vesna*`.

## OBS-VESNA-008 — Nova 9.0.1 cards and smart folders

- Settings still showed the same six built-ins as 8.9.9: Media
  controls, AccuWeather, Games, Photos, Screenshots, and Map locations.
  The Add control remained available. Nova Now search for `weather`
  rendered an AccuWeather card, as on 8.9.9. Save, scheduling, and
  condition enforcement were not retested.
- All seven smart folders enabled during the 8.9.9 research still
  rendered after the update. Unlike the prior unlabeled empty icons,
  the 9.0.1 drawer exposed names for Food, Games, and Shopping, with
  zero items each. The per-folder enable default was not retested
  on a fresh installation; no folder settings were changed.
- Evidence: `EVI-VESNA-003/nova901-cards-full-*`, `nova901-weather-query-*`,
  `nova901-groups-*`, `nova901-drawer-visible-*`, and
  `nova901-folder-scroll-*`. Confidence: observed for the checked surfaces.

## OBS-VESNA-009 — Vesna 0.4.14 and Nova 9.0.1 card persistence

- The GitHub Vesna APK matched the published SHA-256 and the Pixel
  reported `versionName=0.4.14`. On the 1100 px mid-screen path,
  665, 800, and 925 ms each opened the workspace menu instead of the
  drawer in 2/2 trials. NT-GESTURE-03 still reproduces.
- In Nova 9.0.1, tapping Save with only the name `VesnaSaveQA` left
  the builder open. After adding a Calculator action and a Saturday-only
  time condition, Save returned to Cards. Reopening the saved card
  confirmed both the action and the condition persisted.
- On Sunday, outside the saved Saturday time window, searching
  `VesnaSaveQA` in Nova Now still displayed the card and Calculator
  action. The condition did not gate that search result. Other condition
  types, active-window transitions, and plain-drawer surfacing were not
  retested. The temporary card was deleted.
- Evidence: `EVI-VESNA-003/v414-*`, `nova901-save-*`,
  `nova901-card-inactive-render-*`, and `nova901-saved-saturday-condition-*`.

## OBS-VESNA-010 — Nova 9.0.1 fresh smart-folder defaults

- Installed the Play-delivered Nova 9.0.1 APK and Prime companion
  on an isolated Android 16/API 36 emulator (`emulator-5580`), without
  restoring Nova settings. Android reported `versionName=90100 (9.0.1)`.
- The master Smart Folders switch started ON. Each of the seven
  generated folders (Entertainment, Finance, Food, Games, Shopping,
  Social, Travel) offered **Enable** in its own menu, not Disable.
  Thus all seven were individually off on the fresh profile, even
  though the master switch was on. No folder was toggled.
- This agrees with the Nova 8.9.9 per-folder behavior and is distinct
  from the upgrade case where previously enabled folders remained
  visible (OBS-VESNA-008).
- Evidence: `EVI-VESNA-003/nova901-isolated-fresh-1-*`,
  `nova901-isolated-groups-*`, and `nova901-isolated-default-*`.
  Confidence: observed.

## OBS-VESNA-011 — Nova 9.0.1 condition and plain-drawer follow-up

- A disposable custom card with a Calculator action and a Wi-Fi rule
  for a network other than the connected network still appeared on a
  matching Nova Now search. Reopening confirmed the Wi-Fi rule persisted.
- With Wi-Fi removed and only a 15-minute weather-change rule attached,
  the card still appeared on matching search and the rule persisted.
  No weather transition was independently observed or induced, so this
  does not establish whether that rule gates rendering.
- Bluetooth was permission-gated (`BLUETOOTH_CONNECT` not granted).
  No permission was changed and connected/disconnected rendering was
  not tested.
- With only an active Sunday time window attached, the card was not
  visible in query-free drawer browsing (four captures while scrolling),
  but its exact-name search still showed the card and action. Removed
  the disposable card; existing cards were not edited.
- Evidence: `EVI-VESNA-003/nova901-wifi-inactive-render-*`,
  `nova901-wifi-persisted-*`, `nova901-weather-*`, `nova901-active-*`,
  and `nova901-otherconditions-deleted-*`. Confidence: observed.

## OBS-VESNA-012 — Nova 9.0.1 master switch resets per-folder state

- On the upgraded Pixel, all seven smart folders were visible before
  turning off the master switch. None appeared in the query-free drawer
  with the switch OFF. Turning it ON again did not restore them:
  each folder menu offered Enable, not Disable.
- Re-enabled all seven individually and verified all seven were again
  visible in the drawer. Left the master switch ON, as before.
- Evidence: `EVI-VESNA-003/nova901-active-plain-drawer-*`,
  `nova901-master-off-*`, `nova901-master-restored-*`,
  `nova901-master-reset-*`, and `nova901-master-final-drawer-*`.
  Confidence: observed on the upgraded profile.

## OBS-VESNA-013 — Vesna 0.4.15 and Nova drawer search

- Verified the GitHub APK digest and installed `versionName=0.4.15`
  on the Pixel. The 1100 px mid-screen upward swipe opened the Vesna
  workspace menu instead of the drawer at 665, 800, and 925 ms (2/2
  each). NT-GESTURE-03 still reproduces.
- In Nova 9.0.1, opened the full app drawer, tapped its own Search apps
  field, and entered the exact name of a disposable card. The result
  showed the card name, Edit button, and Calculator action within
  `apps_view`. This is distinct from query-free browsing, where the
  earlier active-window card did not surface (OBS-VESNA-011).
- Tapping Bluetooth connection in the builder opened Android's
  permission prompt. Dismissed it without granting access; the
  permission stayed denied and the Pixel reported zero bonded devices.
  Connection-triggered rendering was not tested. Deleted the test card.
- Evidence: `EVI-VESNA-003/v415-*`, `nova901-exact-*` and
  `nova901-bt-*`. Confidence: observed for the checked paths.

## OBS-VESNA-014 — Vesna 0.4.16 and Nova 9.0.1 follow-up

- Vesna 0.4.16: verified the GitHub APK digest and installed version.
  On the 1100 px mid-screen path, 665, 800, and 925 ms opened the
  workspace menu rather than the drawer in 2/2 trials each. See
  `EVI-VESNA-003/v416-*.xml`; NT-GESTURE-03 still reproduces.
- Nova drawer search: a disposable `VesnaPrefixQuartz` card with a
  Calculator action appeared for the prefix `VesnaPre`, suffix `Quartz`,
  and full name; it did not appear for `VesnaNoMatch`. Each positive
  result showed the card and its Edit control. Verified that the test
  card was removed. See `EVI-VESNA-003/nova901-partial-*`.
- Nova smart folders: all seven appeared before and after force-stop
  and relaunch, with identical member counts. The process was absent
  after force-stop and relaunched with a new PID. No folder setting
  changed. This differs from the master OFF→ON reset in OBS-VESNA-012.
  See `EVI-VESNA-003/nova901-restart-*`.
- Bluetooth feasibility: Android Emulator 37.2.13 with an isolated API
  36 AVD reported Bluetooth ON and active discovery. The scan found
  no available peer, and the other isolated instances did not provide
  a usable second ADB target. Bluetooth support is present; pairing,
  connection changes, and the Nova trigger remain unverified. See
  `EVI-VESNA-003/emulator-bt-discovery-*`.

## OBS-VESNA-015 — Smart folders survive an Android reboot on API 35

- On an isolated writable Android 15 AVD (`emulator-5588`), installed
  Nova 9.0.1 (90100) and Prime, then enabled all seven generated
  folders. All seven rendered before the reboot.
- Rebooted the Android guest; the kernel boot ID changed and
  `sys.boot_completed` returned `1`. Opened Nova and used the drawer's
  grid button to verify the full drawer. All seven folders were visible
  without re-enabling any of them; folder names and member counts
  matched the pre-reboot UI dump exactly.
- Evidence: `EVI-VESNA-003/reboot-api35-before-130526.*` and
  `reboot-api35-after-grid-130635.*`. Confidence: observed on the
  Android 15 emulator; physical-device reboot persistence unverified.

## OBS-VESNA-016 — App icon versus system Home

- User-reported: opening Nova from its app icon opens a usable Nova
  workspace even when another launcher is the system Home. Opening
  Vesna from its icon instead leads to settings.
- The [Vesna v0.4.44 release manifest](https://github.com/vladon/vesnalauncher/blob/v0.4.44/app/src/main/AndroidManifest.xml)
  confirms that Android's ordinary app entry resolves to Settings,
  whereas the system Home entry resolves to the workspace. Directly
  opening the Vesna workspace alongside Nova as system Home already
  worked in OBS-VESNA-001; that direct launch did not exercise the
  app-icon path.
- Confidence: Nova app-icon behavior is user-reported; Vesna routing
  is verified from the release manifest. No new device test was run.

## OBS-VESNA-017 — Home and drawer comparison coverage gaps

The prior comparison emphasized cards, smart folders, and gestures. It
did not carry these already-seen Nova controls through to a comparison
of the released Vesna configuration surfaces:

| Nova control | Existing Nova evidence | Vesna v0.4.44 release evidence | Remaining behavioral check |
|---|---|---|---|
| Workspace grid size | Grid-size picker observed (OBS-SETT-002; HOME-002) | Fixed 4×5 workspace documented in engineering backlog CAND-206; no grid preference in Settings | Resize a populated grid and trace displaced items, then restart |
| Lock workspace editing | Lock control inventoried (OBS-SETT-002; HOME-013) | No corresponding control in Settings or the Home options menu | Check drag, removal, widget placement and ordinary app launch with lock on |
| Auto-place newly installed apps | Separate New apps control inventoried (OBS-SETT-002) | No corresponding control in Settings or the Home options menu | Install a disposable app with the control on and off; check drawer and workspace separately |
| Drawer layout mode | Style selector and horizontal-scroll section inventoried (OBS-SETT-003; DRAWER-003) | Drawer uses a responsive vertical grid; no mode selector in Settings | Switch modes and check app ordering, paging and search |
| Alphabetical fast scroll | Fast-scroll control inventoried (OBS-SETT-003; DRAWER-006) | No corresponding control in released Settings | Drag the thumb across app sections; verify target section and search interaction |

- Release references: [SettingsPage and SettingsScreen](https://github.com/vladon/vesnalauncher/tree/v0.4.44/app/src/main/java/dev/vladon/vesna/launcher/settings),
  [HomeActivity](https://github.com/vladon/vesnalauncher/blob/v0.4.44/app/src/main/java/dev/vladon/vesna/launcher/ui/HomeActivity.kt),
  [DrawerView](https://github.com/vladon/vesnalauncher/blob/v0.4.44/app/src/main/java/dev/vladon/vesna/launcher/ui/DrawerView.kt),
  and [engineering backlog](https://github.com/vladon/vesnalauncher/blob/v0.4.44/docs/engineering/BACKLOG.md).
- Confidence: Nova inventory plus released Vesna source and documentation;
  the listed end-to-end behavior is not newly verified. This is not a
  claim of exhaustive parity coverage.

## OBS-VESNA-018 — Workspace editing lock in Nova 9.0.1

- Android 15, isolated `emulator-5588`; Nova 9.0.1 Prime. The switch is
  in the advanced workspace settings. With the lock off, dragging a
  mail shortcut moved it to an empty cell. Its menu offered removal,
  shortcut editing, widget access and application details. Moved the
  shortcut back before testing the lock.
- With the lock on, the same drag left the shortcut in its original
  cell. The menu still offered application details but no editing or
  widget actions. Holding empty space reported that editing was
  locked instead of opening customization. A tap still launched the app.
- Restored the original OFF setting. Dock, folder, widget-mutation
  and restart behavior were not tested in this pass.
- Evidence: `EVI-VESNA-003/nova901-lock-*`; app launch confirmed by
  the foreground activity. Confidence: observed. Implementation handoff:
  [Vesna issue #103](https://github.com/vladon/vesnalauncher/issues/103).

## OBS-VESNA-019 — Workspace and drawer parity checks on Android 15

- Nova 9.0.1 Prime: reduced a populated workspace from a 6-row,
  5-column grid to 4×4. Three existing shortcuts moved into valid cells
  on the first row and retained those positions after stopping and
  restarting Nova. Widgets, a fully occupied grid, and overflow were
  not tested. Evidence: `EVI-VESNA-003/parity-grid-*`.
- Nova's new-app shortcut preference was tested off and on. Installing
  a disposable APK through ADB did not place a shortcut on the visible
  workspace in either case; the enabled-case app was found by drawer
  search. This does not verify Nova's behavior for store-driven installs.
  Removed the fixture. Evidence:
  `EVI-VESNA-003/parity-autoplace-*`.
- Vesna v0.4.45: verified the APK digest and installed version. Tapped
  the ordinary Vesna icon while Pixel Launcher was system Home. The
  foreground activity was Vesna Settings, not the workspace, and the
  system Home did not change. Issue #101 still reproduces. Evidence:
  `EVI-VESNA-003/parity-vesna045-icon-result-*`.
- Nova's drawer style selector offered a vertical grid, single-column
  list, and horizontal grid. The single-column view displayed one
  labeled entry per row. With 52 synthetic app entries installed, a
  horizontal swipe moved from an early to a later alphabetic page;
  searching still returned the installed maps app. Evidence:
  `EVI-VESNA-003/parity-drawer-list-grid-*` and `parity-horizontal-*`.
- In the single-column drawer with an empty query and keyboard hidden,
  dragging the right-hand thumb moved from early entries to V–Z. The
  thumb showed the letter P partway through. A text query returned
  matching app results without the thumb. Evidence:
  `EVI-VESNA-003/parity-fast-populated-settled-*`, `parity-fast-during.png`,
  `parity-fast-after-extended-*`, and `parity-fast-filtered-results-*`.
- Environment: isolated `emulator-5588`, Android 15. Confidence:
  observed for the exercised paths only. Physical phone untouched.

## OBS-VESNA-020 — Additional gaps against Vesna 0.4.46

These comparisons combine existing black-box Nova evidence with Vesna's
released source. The icon launch, drawer entry, and search were also
exercised on an isolated Android 15 AVD with Nova 9.0.1 as system Home.

| Area | Nova reference | Vesna 0.4.46 | Verification boundary |
|---|---|---|---|
| Drawer entry and suggestions | With auto-keyboard enabled, the drawer focused search and showed the keyboard and frequently used app predictions (OBS-DRAWER-001). | On the AVD, opening Vesna's drawer left the keyboard hidden and showed the app grid, without a prediction row. No preference for auto-opening the keyboard was found. | Nova setting-OFF comparison and prediction ranking not verified. |
| Search beyond installed apps | A drawer query showed installed apps, external search providers and web suggestions (OBS-DRAWER-002); the AVD reproduced this with an app-name query. | The released drawer filters installed apps; a nonmatching query on the AVD showed only a no-results state. | Provider launch/consent and offline behavior are separate checks. |
| Shortcut actions in the workspace icon menu | Nova exposed app-provided actions with a drag affordance, plus access to widgets and shortcut editing (OBS-HOME-003). | Vesna's workspace menu offers docking, moving between pages, removal and app details, but not those app actions or entry points. | The Nova menu affordances were observed; edit, widget and dragged-action outcomes were not verified in that observation. |
| Dock configuration | Independent enablement, slot count, pages and appearance controls were inventoried (OBS-DOCK-001). | Released dock capacity is tied to the four workspace columns; no equivalent dock settings surface was found. | Multi-page dock navigation and state persistence are not inferred from Nova's controls. |
| User-managed layout transfer | Nova created a user-selected backup file and restored an earlier layout after confirmation, removing later additions (OBS-BACKUP-002/004). | Vesna offers no in-app export or restore. ENG-106 already tracks backup policy; its draft covers Android device transfer rather than in-app files. | Existing policy gap, not a new implementation ticket or a claim that platform backup cannot run. |

- Vesna references: [drawer implementation](https://github.com/vladon/vesnalauncher/blob/v0.4.46/app/src/main/java/dev/vladon/vesna/launcher/ui/DrawerView.kt),
  [workspace menus](https://github.com/vladon/vesnalauncher/blob/v0.4.46/app/src/main/java/dev/vladon/vesna/launcher/ui/HomeActivity.kt),
  [dock geometry](https://github.com/vladon/vesnalauncher/blob/v0.4.46/app/src/main/java/dev/vladon/vesna/launcher/workspace/GridCanvas.kt),
  [settings surfaces](https://github.com/vladon/vesnalauncher/tree/v0.4.46/app/src/main/java/dev/vladon/vesna/launcher/settings),
  and [backup policy draft](https://github.com/vladon/vesnalauncher/blob/v0.4.46/docs/adr/0002-backup-and-privacy.md).
- The app-icon gap from OBS-VESNA-016/019 did not reproduce in the
  signed Vesna 0.4.46 APK. Tapping its result in Nova's drawer opened
  the Vesna workspace; its drawer launched Clock; pressing system Home
  returned to Nova. In-app Settings and the deep links were not part of
  this replay. Evidence: `EVI-VESNA-003/parity046-*.xml`.

## OBS-VESNA-021 — Shortcut actions, dock pages, and drawer visibility

- Nova 9.0.1 Prime on the isolated Android 15 AVD: the mail app's
  workspace context menu offered its app action, an app-scoped widget
  picker, and a shortcut editor with label and per-icon swipe options.
  Tapping the app action opened the mail app's initial setup, so the
  compose screen was not verified. Dragging the action from the menu
  did place it as a standalone workspace shortcut. No mail was sent.
- With two dock pages configured, a horizontal swipe on the dock
  switched from the original five favorites to an empty second page,
  without changing the workspace. Moved the test shortcut to page two:
  both pages kept separate contents. A process restart landed on
  page one, but the pinned action was still on page two. Removed the
  test pin. Infinite scrolling and page-position preference variants
  were not exercised.
- Hiding Chrome in Nova kept the package enabled and its dock favorite
  intact. The app was absent between Camera and Clock in alphabetical
  drawer browsing, but exact-name search still returned it. Restored
  the visibility setting. This is a browsing filter, not access control.
  Vesna 0.4.46 has no matching settings control (NT-DRAWER-09, #119).
- Release triage: [v0.4.47](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.47)
  carries the #101 app-icon fix from PR #104, already replayed on
  v0.4.46 (OBS-VESNA-020). The release changed APK packaging for
  F-Droid compatibility, not launcher behavior. Workspace lock #103
  is closed and [PR #105](https://github.com/vladon/vesnalauncher/pull/105)
  is merged, but its merge commit `c13d2fb0d` is one commit beyond
  the v0.4.47 tag `e4f460839`, so the released APK does not include it.
  #106–109, #112–116 and #119 remain open. Vesna v0.4.47 was checked
  against GitHub tags and issue states, not replayed on the emulator.
- Evidence: `EVI-VESNA-003/nova901-shortcut-*`, `nova901-dock-*`,
  and `nova901-hidden-*`. Confidence: observed for these emulator paths.

## OBS-VESNA-022 — Vesna main lock, Nova dock wrap and drawer menus

- Vesna `main` at `33f6cbc69a8ddc6b88338d5839e909aea14c0c88`,
  debug 0.4.48 (version code 53), built and installed on the isolated
  Android 15 `VesnaIssue103_QA` AVD. Enabling the workspace lock left
  all 19 placement rows unchanged under a staged Contacts drag.
  With the lock off the same drag moved Contacts from cell 0 to 10;
  the reverse drag restored the original rows.
- When locked, the workspace, dock, and drawer app menus retained
  application details but omitted placement actions. The folder opened
  without rename/remove controls, Home options omitted page creation,
  and holding empty space showed lock feedback. A normal Gmail tap
  still launched the app. The enabled switch survived a process restart.
  Restored the off setting; system Home was unchanged. This is an
  emulator replay of #103, not a widget or full accessibility sweep.
- Nova 9.0.1 Prime, on a separate Android 15 AVD: configured three
  distinguishable dock pages. With wrap off, a right swipe on page one
  stayed on page one and a left swipe on page three stayed on page
  three. With wrap on, the same gestures crossed the boundary in both
  directions. The workspace did not change. Restored two pages and
  wrap off. The wrap preference was not tested across a restart.
- Long-pressing Gmail in Nova's alphabetical drawer exposed its
  compose action, widget and shortcut-editor entry points, app
  information, and drawer hiding. Tapping the compose action reached
  Gmail's initial setup; composing itself was not verified. Dragging
  from this drawer menu was not replayed.
- New comparison gap: long-pressing the same app in Nova's prediction
  row offered per-item dismissal instead of drawer hiding. Dismissal
  removed Gmail from predictions, including after a Nova restart,
  while it remained in the alphabetical drawer. The Vesna drawer
  build tested here has no prediction row or corresponding action.
  This refines [#112](https://github.com/vladon/vesnalauncher/issues/112);
  the regular drawer menu complements #114 and #119.
- Evidence: `EVI-VESNA-003/parity22-vesna-*`, `parity22-nova-wrap-*`,
  and `parity22-nova-drawer-*`. Confidence: observed for these paths.

## OBS-VESNA-023 — Signed v0.4.48 lock and hidden-app persistence

- [Vesna v0.4.48](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.48)
  (code 53, tag `33f6cbc69a8ddc6b88338d5839e909aea14c0c88`)
  includes #103 via PR #105 (`c13d2fb0`). Verified GitHub's asset digest,
  verified the APK signer against v0.4.46, and updated the isolated
  Android 15 `Nova_Reboot_API35` research AVD from signed v0.4.46.
  No debug APK was used for this replay.
- In the release APK, a staged drag left Contacts in place when locked;
  the resulting menu offered app information but no placement actions.
  After a process restart the switch remained on and tapping Gmail
  reached the app. Turning off the lock allowed the same drag to move
  Contacts. Restored the shortcut position and the original off setting.
  This confirms the tested release path, not every main-build assertion.
- Nova stayed at 9.0.1 Prime (90100). The publisher's direct stable and
  beta links returned older versions; the Play listing did not expose an
  exact version and the independently indexed 9.0.0 was older. No newer
  trusted APK was verified for this fixture.
- On the same AVD, both unlocked launchers started with Chrome in the
  drawer and pinned in the dock. Nova's alphabetical item menu could
  hide Chrome. After force-stop and reopening Nova, Chrome was still
  absent between Camera and Clock, its dock pin remained, and tapping
  its exact-name search result opened Chrome's initial setup. Unhiding
  via settings, backing out, and reopening restored the alphabetical
  entry, including after another restart. On Vesna v0.4.48 the same
  drawer item offered pinning and app information, but no hiding action
  (#119). A settings exit is part of the confirmed restore path; a
  force-stop directly from the checkbox screen did not retain the change.
- System Home remained Nova. Evidence: `EVI-VESNA-003/parity23-*`.
  Confidence: observed on one Android 15 AVD; no physical-device run.

## OBS-VESNA-024 — Pin an app action directly from the drawer

- On the same Android 15 research AVD, both launchers had an ordinary
  Gmail pin on the workspace and no separate compose shortcut. Nova
  9.0.1 Prime (90100): long-press the Gmail row in the alphabetical
  drawer, then drag its compose action from the menu to the workspace.
  The drawer closed and a distinct action shortcut appeared alongside
  the existing Gmail pin.
- The action shortcut survived a Nova process restart. Tapping it
  launched Gmail's initial setup; the actual compose screen was not
  verified. Removed the action shortcut and confirmed the ordinary
  Gmail pin remained after another restart.
- In signed Vesna 0.4.48 (53), the equivalent unlocked drawer menu
  offered ordinary app pinning and app information, but no app action
  to drag. Follow-up for #114; placement of ordinary app icons is a
  separate behavior.
- Evidence: `EVI-VESNA-003/parity24-*`. Confidence: observed for Gmail
  on this AVD; no other app or dock drop tested.

## OBS-VESNA-025 — Keyboard and predictions are independent on drawer entry

- Same Android 15 research AVD, Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.48 (53). Used the same upward workspace swipe
  on both launchers, starting with no query or keyboard visible.
- Nova's keyboard setting off left the search field unfocused and
  the IME hidden on swipe, with app and shortcut predictions still
  visible. Tapping the workspace search affordance instead opened
  focused search with the IME, even with that setting off.
- Turning off app predictions removed the app row without removing
  the shortcut row. With both prediction options off, enabling the
  keyboard setting still focused search and opened the IME on swipe.
  A typed Gmail query still produced an app result. Restored all
  three original on settings.
- The same swipe in Vesna opened an unfocused app grid with no IME
  or prediction rows. Tapping search and typing Gmail still found
  the app. This refines #112; ranking was not measured.
- Evidence: `EVI-VESNA-003/parity25-*`. Confidence: observed for the
  tested entry routes and switch combinations.

## OBS-VESNA-026 — Fast scroll verified in signed Vesna v0.4.49

- Started on the Android 15 research AVD with 52 disposable A–Z
  entries. The full Nova 9.0.1 Prime (90100) drawer exposed its
  fast scroller; signed Vesna v0.4.48 (53) had no fast-scroll
  control on the same fixture. Nova's jump and letter behavior
  were already observed in OBS-VESNA-019.
- During this cycle #123 merged into `main` at
  `4516dc6b3eeea58b28e65dfa379501821cb8fc60`. On a separate owned
  Android 15 AVD, the [CI debug artifact](https://github.com/vladon/vesnalauncher/actions/runs/45077360823)
  from that SHA jumped to a viewport containing Z, showed a live
  letter, and hid the control for a Gmail query. This was not yet
  evidence about the signed release.
- After publication, verified the v0.4.49 asset digest and signer
  continuity and upgraded the first AVD between runs. The release
  tag resolves to the same merge, and the installed APK reported
  v0.4.49 (54). Dragging down reached Z and dragging up returned to
  A, with each target letter visible while held. Typing Gmail
  hid the scroller without blocking the result; clearing the
  query restored the control without reopening the drawer.
- Removed the disposable package from the release AVD. On the
  resulting short unfiltered list, the rail was absent. System
  Home stayed Nova. Verified #109 in the signed release; RTL,
  enlarged text and accessibility actions were not independently
  replayed here.
- Evidence: `EVI-VESNA-003/parity25-{vesna-fast-baseline,nova-fast,release049}-*`
  and `parity26-main-*`. Confidence: observed on Android 15.

## OBS-VESNA-027 — Horizontal drawer position across search and reopen

- Nova 9.0.1 Prime (90100) and signed Vesna v0.4.49 (54) on the same
  Android 15 research AVD with 52 disposable A–Z entries. Nova's
  starting List style was changed to Horizontal for this run.
- In Nova, page two contained a distinct set of fixture entries.
  Searching there found a fixture that was visible on page one,
  not page two. Clearing the query and dismissing the IME, without
  leaving the drawer, restored exactly the tested page-two fixture
  set. Closing and reopening the drawer started on page one.
- Restarting Nova while page two was visible also started on
  page one, while the selected Horizontal style persisted.
  Searching for Maps from the first page found and launched the
  app even though its icon was not on that page.
- In Vesna, the same horizontal swipe left the visible fixture
  set unchanged; a vertical swipe changed it. Drawer search
  found and launched Maps. No alternate style was found on
  the visible Settings pages. Restored Nova's initial List
  style and confirmed it was retained. Follow-up for #108.
- Evidence: `EVI-VESNA-003/parity27-*`. Confidence: observed
  for this style, fixture and the tested close/reopen routes.

## OBS-VESNA-028 — Drawer provider hands the query to Maps

- On the same Android 15 research AVD, opened drawer search in
  Nova 9.0.1 Prime (90100) and typed the public place name
  Golden Gate Bridge. The results offered a Maps provider.
- Tapping that provider opened Google Maps. After skipping its
  sign-in prompt, Maps showed the same query in its search bar and
  the matching place result. No account or permission was added.
- Signed Vesna v0.4.49 (54) showed no matching local apps for the
  same query and offered no Maps provider. A plain Maps app-name
  search launched the installed app in OBS-VESNA-027.
- This confirms a provider handoff for #113, not offline behavior,
  network opt-out, or other provider destinations. No launcher
  setting was changed for this case.
- Evidence: `EVI-VESNA-003/parity27-{nova,vesna}-provider-*`.
  Confidence: observed for one provider and one synthetic query.

## OBS-VESNA-029 — Dock capacity reduction preserves an overflow pin

- On the Android 15 research AVD, Nova 9.0.1 Prime (90100) had two
  dock pages, five slots per page, five pins on page one, and an
  empty second page. Reduced the slot count to four without
  changing the page count.
- The first four pins widened to fill the dock. The fifth pin
  was not visible on either dock page. The workspace icon
  positions did not change. After restarting Nova, the dock
  still showed four pins. Restoring five slots brought the fifth
  pin back in its original position without repinning it.
- On the same AVD, signed Vesna v0.4.49 (54) showed its four
  existing dock pins. Settings search found descriptions that
  mentioned the dock, but no slot-count control to run the
  same capacity change. Follow-up for #115.
- Evidence: `EVI-VESNA-003/parity29-{nova,vesna}-dock-*`.
  Confidence: observed for a reduction by one and an empty
  second page; no claim about larger reductions or adding
  pins while the capacity is reduced.

## OBS-VESNA-030 — Signed v0.4.50 hides apps; prefix search differs from Nova

- On the Android 15 research AVD, the signed Vesna v0.4.49 (54)
  baseline had Chrome in its drawer and dock, with no hide action
  in the drawer menu. Nova 9.0.1 Prime (90100) was unchanged.
- [PR #125](https://github.com/vladon/vesnalauncher/pull/125) merged
  at `4d3c30621f8a2e283f0aaeb3e98b2c78d3a5b8f6`. The signed
  [v0.4.50](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.50)
  tag pointed to that commit. Verified the official asset digest
  and prior release signer, then upgraded the research AVD between
  runs. Installed version: 0.4.50 (55).
- Hiding Chrome via Vesna's drawer settings removed it from the
  alphabetical grid after a process restart. Its existing dock
  pin stayed in place and launched Chrome. Entering the prefix
  `Chro` in the drawer returned no app; entering `Chrome` returned
  and launched Chrome. Unhiding restored it in the grid after
  another restart.
- Nova still returned the hidden app itself for both the same
  prefix and the full name, not just a web suggestion. This is a
  difference from Vesna's documented full-name-only policy, not
  a failure of #119. Restored both hide settings; no other profile
  or entry with a duplicate label was tested.
- Evidence: `EVI-VESNA-003/parity29-{nova-hidden,vesna-hidden-baseline,vesna050}-*`.
  Confidence: observed in the installed, signed release.

## OBS-VESNA-031 — Offline drawer search and web-suggestion opt-out

- On one Android 15 research AVD: Nova 9.0.1 Prime (90100)
  and signed Vesna v0.4.50 (55), no launcher update during the
  run. With Nova's original Google suggestion source and a
  connected default network, the public query Lake Baikal
  displayed web suggestions and external provider buttons.
- Enabled airplane mode and disabled Wi-Fi and mobile data
  on the AVD; Android reported no active default network
  before and after the test. Nova showed no web suggestions
  for the same query or for a fresh non-app query, but still
  exposed its external provider buttons. Vesna's same
  non-app query showed only the local no-match result.
  Both launchers still found and opened the installed Clock.
- Restored connectivity. With Nova's suggestion source set
  to None, the same online query showed no web suggestions,
  while provider buttons and local Clock search still worked.
  Restored Google and the web suggestions returned. Original
  radio settings and system Home were preserved.
- Follow-up for #113: this verifies UI behavior, not whether
  Nova sends network requests with suggestions set to None.
  External provider launches while offline were not tested.
- Evidence: `EVI-VESNA-003/parity31-*`. Confidence: observed
  on this fixture with test queries and no active default
  network during the offline pass.

## OBS-VESNA-032 — Workspace overflow goes to the next page

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.50 (55). On Nova, started with three existing
  shortcuts and added two identifiable disposable shortcuts
  to the bottom-right of a 4×4 workspace.
- Reduced the workspace to 2×2. Four shortcuts filled the
  original page, and a left swipe revealed the fifth alone
  on the next page. All five appeared exactly once across
  the two inspected pages. The division and positions
  survived a Nova process restart.
- Restoring 4×4 returned all five to their original page and
  bounds, with no manual repinning. Removed the disposable
  package; verified the original three shortcut positions
  and dock pins. In Vesna, Settings search for grid returned
  no control to run the same resize. Follow-up for #106.
- Widget migration was not tested: the widget placement
  prompted for access and was cancelled without granting it.
- Evidence: `EVI-VESNA-003/parity32-*`. Confidence: observed
  for five shortcuts shrinking from 4×4 to 2×2 and back.

## OBS-VESNA-033 — Backup restore cancel and invalid-file controls

- On the Android 15 research AVD, Nova 9.0.1 Prime (90100)
  exported a backup through the system picker to Downloads.
  Moved an existing Gmail shortcut to another cell as a
  positive marker, leaving the dock unchanged.
- Selecting the valid backup opened the replacement confirmation.
  Cancelling kept the moved Gmail shortcut and all dock pins.
  Selecting a disposable plain-text file with the backup suffix
  returned to settings without replacement; the moved shortcut
  and dock pins still matched. No transient error wording was
  captured. The valid backup was not opened or parsed by the test.
- As a positive control, selected the same valid backup and
  confirmed replacement. The original shortcut and dock positions
  returned and survived a Nova process restart. Removed both
  local test files; nothing was shared.
- In signed Vesna v0.4.50 (55), Settings search for backup,
  restore, and export exposed no equivalent manual route.
  Android-managed backup or transfer is outside this test.
  Follow-up for #116, not a backup-policy decision.
- Evidence: `EVI-VESNA-003/parity33-*`. Confidence: observed for
  one valid file and one malformed file on the research AVD.

## OBS-VESNA-034 — Restore keeps a placeholder for an absent app

- On the Android 15 research AVD, Nova 9.0.1 Prime (90100)
  exported a layout containing a disposable app shortcut.
  Uninstalled that package and moved Gmail as a marker; the
  disposable shortcut was no longer visible before restore.
- Confirmed restore from the valid file while the package
  was still absent. Gmail returned to its saved position.
  The disposable shortcut reappeared at its saved position
  with a visually distinct ring and remained after restarting
  Nova, although Android still reported no installed package.
- Reinstalled the same fixture. The ring cleared without
  moving or repinning the shortcut; its menu opened Android's
  app-details screen for the reinstalled package.
- Removed the fixture and local backup and verified the
  original workspace and dock. No share or store-based
  reinstall was exercised. Signed Vesna v0.4.50 (55) has
  no equivalent manual restore route in the matched fixture
  (OBS-VESNA-033), so no Vesna import behavior is inferred.
- Evidence: `EVI-VESNA-003/parity34-*` and
  `parity33-cycle34-restore-missing-*`. Confidence: observed
  for a single absent, later sideloaded app. Follow-up for #116.

## OBS-VESNA-035 — Signed v0.4.51 drawer modes and list-position difference

- Compared on Android 15 with 52 disposable A–Z entries. Nova
  9.0.1 Prime (90100) in single-column list mode found an item
  outside the visible rows; clearing the search and dismissing
  the IME returned to the same visible rows. Signed Vesna
  v0.4.50 (55) had no layout selector and the matching lateral
  swipe did not change its vertical grid viewport.
- [PR #126](https://github.com/vladon/vesnalauncher/pull/126)
  merged at `1b1f93c6b8813929739436b6f11032a36f5e4c2f`. The
  [CI debug artifact](https://github.com/vladon/vesnalauncher/actions/runs/45083411982)
  passed vertical list scrolling, cross-page search, page return
  on clear, and first-page entry after process restart on a
  separate owned AVD. This was not the release APK.
- [Signed v0.4.51](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.51)
  (56) points to the same commit. Verified the asset digest and
  signer, then upgraded the matched AVD between runs. The list
  scrolled in one column, and a search result opened Clock.
  Horizontal mode found a page-one item from page two; clearing
  returned page two. Closing/reopening or restarting from page
  two returned page one without changing the mode.
- List-only comparison gap: clearing the query in Vesna's
  vertical list returned the viewport to the first row, unlike
  Nova. Confirmed with two queries for initially off-screen
  items; in the second run it happened before dismissing the IME.
  The horizontal clear behavior still met #108. Restored the
  original Vesna grid and removed the fixture from the release AVD.
- Evidence: `EVI-VESNA-003/parity34-nova-list-*`,
  `parity34-vesna050-layout-*`, `parity35-release051-*`, and
  `parity36-main-*`. Confidence: observed for the tested gestures
  and queries. RTL, scaling and accessibility were not replayed.

## OBS-VESNA-036 — Disabling the dock retains both pages of pins

- On an Android 15 research AVD, Nova 9.0.1 Prime (90100)
  started with five ordinary pins on dock page one. Placed
  a disposable app pin on the normally empty page two.
- Turned off the dock in settings. The dock and its attached
  search affordance disappeared; workspace rows used more
  vertical space. This presentation survived a process
  restart. An upward swipe from the lower workspace still
  opened the app drawer.
- Re-enabled the dock. Both pages and their exact pin bounds
  returned without repinning, along with the search affordance
  and original workspace positions. Removed the disposable
  app and verified the original five pins and empty second page.
- Signed Vesna v0.4.51 (56) displayed four dock pins on this
  AVD. Searching its settings for dock surfaced descriptions,
  not an independent enable switch. Follow-up for #115.
- Evidence: `EVI-VESNA-003/parity37-*`. Confidence: observed
  for a dock-linked search bar and the tested two-page layout.
  Gesture-toggle and position-memory settings were not exercised.

## OBS-VESNA-037 — Dock gesture, automatic close, and restart state

- On Android 15, Nova 9.0.1 Prime (90100), left the research
  dock enabled with two identifiable pages. Temporarily enabled
  overlay and assigned a downward workspace swipe to toggle it.
- The swipe hid and showed the dock and its attached search bar
  without moving the workspace icons. Starting on page two, the
  same-process hide/show returned page two both with dock position
  memory off and with it on.
- Cold process restart from a visible page two showed page one
  with either memory setting; restarting from a hidden dock left
  it hidden in both cases. The tested paths did not distinguish
  the memory setting; other triggers were not tested.
- With automatic close off, launching Gmail from the workspace
  and returning Home left the dock visible. With it on, the same
  action returned to a hidden dock. Restored the original bindings,
  switches, visible dock, and pins; removed the disposable app.
- Signed Vesna v0.4.51 (56) had no dock gesture in Settings search.
  Follow-up for #115. Evidence: `EVI-VESNA-003/parity38-*` on the
  owned AVD; no physical device or other gesture route exercised.

## OBS-VESNA-038 — Signed Vesna release adds opt-in Home placement

- On an owned Android 15 AVD, installed the same disposable,
  launchable APK while Vesna Home was visible and unlocked.
  Signed Vesna v0.4.51 (56) and the default-off v0.4.52 (57)
  both exposed it in the drawer without placing a Home shortcut.
- In v0.4.52, Settings search `new apps` found **Add new apps to
  Home**, off by default. With it on, a fresh install added exactly
  one Home shortcut, which stayed in the same cell after an
  `adb install -r` replacement and a cold launcher restart. It
  also appeared in the drawer.
- Fresh installs with the setting on but the workspace locked, or
  with the Vesna process stopped, were still discoverable in the
  drawer and did not add a Home shortcut. Reset both preferences,
  removed the fixture, and matched the original Home layout.
- [PR #127](https://github.com/vladon/vesnalauncher/pull/127)
  merged at `f1f785c3478280300c91dd9a6fbeb7e3881695bd`, the
  commit of the published v0.4.52 tag. Verified the GitHub release
  asset digest and installed it as an update over signed v0.4.51.
  Evidence: `EVI-VESNA-003/parity39-*`; independent verification
  for #107.
- Nova 9.0.1 Prime (90100) did not pin an ADB install in the
  earlier run (OBS-VESNA-019). A positive store/installer path in
  Nova, and full or secondary selected pages in this Vesna
  release, were not tested here.

## OBS-VESNA-039 — Auto-placement stays on the selected page

- Signed Vesna v0.4.52 (57), tag at
  `f1f785c3478280300c91dd9a6fbeb7e3881695bd`, on the Android 15
  research AVD; auto-placement on and workspace unlocked.
- Added a blank second page through **Home options → Add home
  page**. With page two selected, a fresh install created one
  shortcut in its upper-left cell. Page one had no test shortcut.
- Uninstalled the fixture and filled all 20 cells on page one
  while leaving page two empty. With the full page selected, a
  fresh install changed none of its cells. The app appeared in
  the drawer, page two stayed empty, and no third page was added.
- Restored the original emulator snapshot and checked the
  layout, preferences and removal of both disposable packages.
  Evidence: `EVI-VESNA-003/parity39-vesna052-*page*` and
  `parity39-vesna052-full-primary-*`. Follow-up for #107; no
  new Nova installer run.

## OBS-VESNA-040 — Landscape dock placement and rotation

- Owned Android 15 AVD, Nova 9.0.1 Prime (90100) and signed Vesna
  v0.4.52 (57). Compared the same two emulated sensor orientations
  with Android rotation unlocked. Neither launcher was reinstalled.
- With **Look & feel → Allow Home screen rotation** enabled, Nova
  rotated to 2400×1080. Its five dock pins and attached search
  pill formed vertical columns at the left edge in one orientation
  and at the right edge in the other. With the preference off,
  the same sensor rotation left Nova at 1080×2400 in portrait.
- With its original settings, Vesna rotated to 2400×1080 in both
  orientations. The four dock pins stayed in a horizontal bottom
  row and kept their left-to-right order. The Camera dock pin
  opened Camera from both launchers in the first landscape
  orientation. Returning upright restored the portrait layouts.
- Restored the original rotation preference and AVD state.
  Evidence: `EVI-VESNA-003/parity41-*`. Follow-up for #115;
  multipage dock navigation in landscape was not established.
- Nova store-install auto-placement remains untested: neither a
  Play Store launcher activity nor the market details link
  resolved on this AVD.

## OBS-VESNA-041 — Dropping one dock pin onto another

- Owned Android 15 AVD, Nova 9.0.1 Prime (90100) and signed Vesna
  v0.4.52 (57). With the dock visible in portrait, long-pressed
  Camera, dragged it onto the adjacent Chrome dock pin, paused
  over the target, and released. Both shortcuts were regular app
  pins, not folders.
- Nova used Chrome's slot for a two-item folder containing Chrome
  and Camera. A cold launcher restart kept the folder in that
  slot and both app entries were still present on reopen.
- In Vesna the same drop exchanged Camera and Chrome's dock slots;
  no folder was created, and the new pin order survived a cold
  restart. The same gesture on the workspace (Files onto Gmail)
  did create a folder. After moving Camera to the workspace and
  verifying the compacted dock's last slot was empty, dragging
  that workspace folder to the empty slot left it on the
  workspace with both entries still present.
- Restored both original layouts. Evidence: `EVI-VESNA-003/parity42-*`;
  follow-up for #115. Only the tested drag paths were exercised.

## OBS-VESNA-042 — Editing a workspace shortcut label

- Owned Android 15 AVD, Nova 9.0.1 Prime (90100) and signed Vesna
  v0.4.52 (57). Both started with an ordinary Gmail pin on Home.
- In Nova, long-press Gmail → **Edit** exposes the app label.
  Editing it and tapping **Done** renamed the pin in place. The
  label survived a cold launcher restart, the renamed pin still
  launched Gmail, and drawer search still listed the app as Gmail.
- In a separate edit, pressing Back first hid the keyboard. A
  second Back closed the editor and **kept** the edited label,
  including after a cold restart; Back was not a cancel path.
- The same Home long-press in Vesna showed Add to dock, Remove
  from workspace and App info, with no label editor. This check
  did not exercise custom icons or per-icon gestures.
- Restored the original Gmail label. Evidence:
  `EVI-VESNA-003/parity43-*`; follow-up for #114.

## OBS-VESNA-043 — An edge folder through grid shrink and expansion

- On the owned Android 15 AVD, Nova 9.0.1 Prime (90100) had four
  shortcuts across the top row and a folder containing Gmail and
  Nova Settings in the bottom-right cell of a 4×4 workspace.
- Shrinking to 2×2 left the folder on page one, moved one of the
  ordinary shortcuts to page two, and kept all five top-level
  items reachable. The 2×2 setting and the folder's position
  survived a cold restart, and the folder still opened to both
  members. Expanding to 4×4 restored all five original cells and
  the folder still contained both entries.
- Restored the original Nova workspace and removed the fixture.
  In signed Vesna v0.4.52 (57), Settings search for `grid` still
  returned no results. This is the signed pre-fix baseline, not
  a test of merged PR #128. Widget migration was not exercised.
- Evidence: `EVI-VESNA-003/parity44-*`. Follow-up for #106.

## OBS-VESNA-044 — Signed Vesna grid resize independently verified

- On the owned Android 15 AVD, updated signed v0.4.52 (57) in
  place to the official v0.4.53 APK (58). Verified the release
  asset SHA-256 and the same signing certificate as v0.4.52.
  The v0.4.53 tag resolves to PR #128's merge commit
  `90e8cb3e7aff6fa91fe69f467de1356b0f7387f6`. All 17 existing
  workspace shortcuts and the dock retained their positions.
- Settings search for `grid` opened **Workspace grid**, showing
  4 columns × 5 rows. Selecting 2×2 and pressing **Cancel** left
  both the dimensions and the layout unchanged.
- Merged Files and Gmail into a folder and moved it to the
  bottom-right cell on the otherwise populated page. Applying
  2×2 spread the 16 top-level items across four pages (four each),
  with the folder on page four. Checked every page for missing or
  duplicated items, the unchanged dock, and both folder members.
  The layout and folder membership persisted after a cold start.
- Returning to 4×5 left the same items on each of the four pages;
  it did not reconstruct the previous one-page arrangement. Nova
  restored original cells in its separate five-item 4×4 fixture
  (OBS-VESNA-043); the fixture density and starting size differ.
- Restored the original layout and kept v0.4.53 installed.
  `EVI-VESNA-003/parity45-*`; independent device verification for
  #106. The eight-page cap was not replayed. Widget migration was
  not tested: the stock Nova widget drop reached Android's
  widget-data consent, which was declined.

## OBS-VESNA-045 — Matched grid geometry still yields different overflow

- Android 15 research AVD, Nova 9.0.1 Prime (90100, OBS-VESNA-043)
  and signed Vesna v0.4.53 (58, PR #128). Matched the 4×4 starting
  geometry: four ordinary shortcuts across row one, a two-app
  folder at row four/column four, and no other workspace pages.
  The app names and original dock contents differed.
- On 2×2, Nova kept the folder on page one and put one ordinary
  shortcut on page two. Vesna kept all four ordinary shortcuts
  on page one and put the folder on page two. Vesna's five
  top-level items and page assignments survived a cold restart;
  the folder reopened to Files and Gmail and the dock was unchanged.
- Returning to 4×4 restored the original five cells in Nova.
  Vesna retained both pages, with the folder at the top left of
  page two and both members intact. No items disappeared.
- Restored the original layout. Vesna evidence:
  `EVI-VESNA-003/parity46-*` and `parity45-cycle46-*`; Nova
  reference: `parity44-*`. Follow-up for #106. This case does
  not cover widgets or the eight-page limit.

## OBS-VESNA-046 — Per-icon swipe and tap use separate actions

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.53 (58), each with an ordinary Gmail pin on Home.
- In Nova, long-press Gmail → **Edit → Swipe up → Apps → Clock**
  → **Done**. A tap still opened Gmail. After a cold launcher
  restart the editor still showed the Clock binding, and a short
  upward swipe from the rendered Gmail icon opened Clock.
  The same swipe from a blank cell did not open Clock.
- Cleared the binding to **None**, restarted Nova, and verified
  that the same upward swipe on Gmail no longer opened Clock.
- In Vesna, the same short swipe left Home unchanged and tapping
  Gmail opened Gmail. The matching long-press menu had no icon
  editor or per-icon swipe entry.
- Gesture used for the paired positive/control trials: about
  130 px in 110 ms at 1080×2400, starting on the glyph, not the
  label. Restored the original binding and layouts. Evidence:
  `EVI-VESNA-003/parity47-*`; follow-up for #114. Swipe down and
  custom icon selection were not exercised.

## OBS-VESNA-047 — Dock pages swipe vertically in Nova landscape

- On the owned Android 15 AVD, Nova 9.0.1 Prime (90100) had five
  pins on dock page one and one identifiable test pin on page two.
  In portrait, horizontal swipes reached page two and returned.
- Enabled **Allow Home screen rotation**. In both landscape
  orientations, a downward swipe along the side dock opened page
  two, and an upward swipe over its pin returned to page one.
  The visible workspace icons kept their bounds throughout.
  Horizontal strokes from the left-side dock on page two did not
  switch the dock page.
- Signed Vesna v0.4.53 (58) kept four pins in the bottom row in
  landscape. Swiping left or right along that row left it and the
  workspace unchanged. Settings search for `dock` found other
  settings that mention the dock, but no dock paging control.
- Restored the rotation setting, portrait orientation and both
  layouts; removed the disposable pin and verified the second
  Nova dock page was empty again. Evidence:
  `EVI-VESNA-003/parity48-*`; follow-up for #115.

## OBS-VESNA-048 — Selected dock page carries across workspace pages

- Android 15 research AVD in portrait, Nova 9.0.1 Prime (90100)
  and signed Vesna v0.4.53 (58). Each had two workspace pages
  distinguished by their pins. Nova had two dock pages, with
  five regular pins on page one and one test pin on page two.
- In Nova, with dock page two selected, workspace swipes
  2→1→2 changed the workspace while keeping the same dock pin
  and bounds. On workspace page two, a dock swipe selected
  dock page one without moving the workspace. Workspace swipes
  2→1→2 then kept all five first-page dock pins and bounds.
  The active dock page was shared, not stored per workspace page.
- On Vesna, the same workspace swipes changed the visible page
  (confirmed by page labels and the test pin), while the four
  dock pins kept their order and bounds. No dock paging was used.
- The original layouts and package state were restored. This
  tests in-session paging, not dock position memory on restart.
  Evidence: `EVI-VESNA-003/parity49-*`; follow-up for #115.

## OBS-VESNA-049 — A built-in icon override is local to the Home shortcut

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.53 (58). Both had an ordinary Gmail shortcut on Home.
- In Nova, long-press Gmail → **Edit** → tap the icon preview
  → **Built-in** → select the pink mail icon → **Done**.
  The new artwork survived a cold launcher restart. The label
  and cell were unchanged, and tapping the pin still opened Gmail.
  The Gmail icon in the drawer search result was unchanged.
- The standard Gmail thumbnail under **Common** brought the
  original artwork back. The pre-test checkpoint and both
  launcher layouts were restored and checked.
- Vesna's matching Gmail Home menu showed Add to dock, Remove
  from workspace and App info, with no per-shortcut icon editor.
  No gallery import or installable icon pack was tested.
- Evidence: `EVI-VESNA-003/parity50-*`; follow-up for #114.

## OBS-VESNA-050 — A fresh app appeared in predictions after restart

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.53 (58). Pinned the same disposable app, **Nova
  Install Fixture**, to each launcher's Home. Used a fresh package
  rather than Gmail, which had been dismissed in an earlier
  prediction-menu test (OBS-VESNA-022).
- Opened each drawer by swiping up from Home with no query.
  In Nova, the fresh app was absent before launch; the five-app
  row remained unchanged after one and six verified launches
  from Home. After a cold Nova restart, the next drawer opening
  showed the fixture first in that row, replacing Chrome in the
  five visible entries.
- In Vesna, the drawer still began with the same alphabetical
  app grid after one and six verified Home launches and after
  a cold restart. No suggestion row appeared, and exact search
  still found the fixture.
- This run shows a delayed change, not a ranking formula or a
  requirement to restart. Restored both layouts and the prior
  Nova row, and removed the fixture. Evidence:
  `EVI-VESNA-003/parity51-*`; follow-up for #112.

## OBS-VESNA-051 — Signed Vesna opens and pins a native Clock action

- On the owned Android 15 AVD, placed an ordinary Google Clock pin
  on each workspace. Nova 9.0.1 Prime (90100) exposed **Create new
  timer** on long-press. Tapping the action opened Timer's keypad.
  Dragging the action made a separate pin; after a cold Nova restart
  that pin opened the keypad even with Clock last left on Alarm.
- Signed Vesna v0.4.53 (58) had no timer action in the matched menu.
  After finishing that baseline, installed signed v0.4.54 (59)
  over v0.4.53. The release digest and signer continuity checked;
  the tag resolves to PR #129's merge
  `c6b34cad27ad3c41cf17d92eaa72b72d5d85ec58`. The workspace and dock
  positions survived the update.
- With Nova still Android Home, v0.4.54 offered **Edit name** but
  did not list Clock's actions. Selecting Vesna as Home on this AVD
  exposed **New timer → Open / Add to Home**. Open reached the real
  Timer keypad. Add to Home created a separate pin; re-adding it
  did not duplicate it. No alarm or timer was started.
- **Cancel** discarded a draft name. **Save** renamed the pin
  `Timer QA` in place, and it still opened the same Timer keypad
  after a cold Vesna restart. With layout lock on, the menu retained
  **Open**, but not **Add to Home** or **Edit name**.
- Removed the temporary pins, restored the unlocked layout and Nova
  as Android Home, and kept signed v0.4.54. Widgets, action
  discovery from the drawer, and launcher-role loss after pinning
  were not replayed. Evidence: `EVI-VESNA-003/parity52-*`;
  independent device verification for #114.

## OBS-VESNA-052 — Drawer action discovery and launch after Home-role loss

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59), each tested as Android Home for discovery.
  Long-pressing Clock in Nova's drawer search results offered
  **Create new timer** and opened the native Timer keypad.
- In Vesna, Clock's menu offered Add to workspace, Add to dock and
  App info, but no publisher actions. The same was true in the
  unfiltered drawer. Adding the ordinary Clock pin to Home and
  long-pressing it exposed **New timer**, so the publisher and
  Home-role prerequisite were both present.
- Pinned **New timer** from Vesna's Home menu, left Clock on Alarm,
  and returned the Android Home role to Nova. Cold-starting Vesna
  from its app entry retained the pin; the ordinary Clock menu
  stopped listing **New timer**. Tapping the existing action pin
  still switched Clock from Alarm to the Timer keypad.
- No timer was started. Restored the original layouts and Nova
  as Android Home. Evidence: `EVI-VESNA-003/parity53-*` and the
  Nova search setup `parity50-cycle53-*`; follow-up for #114.

## OBS-VESNA-053 — Vesna name edits distinguish Back, Save and Reset

- On the Android 15 research AVD, signed Vesna v0.4.54 (59) had
  an ordinary Gmail Home pin matching the Nova 9.0.1 Prime
  (90100) reference in OBS-VESNA-042. Nova remained Android Home
  during the Vesna replay; the editor was still available.
- In Vesna, long-press Gmail → **Edit name**, type a draft, then
  press Back twice. The first Back left the editor open; the
  second dismissed it and discarded the draft. The original
  name was still present after restart. In the Nova reference,
  the equivalent Back sequence kept the edit.
- **Save** renamed the existing pin in the same cell. The
  alias survived restart and still opened Gmail. Drawer search
  found `Gmail` and returned no matches for the Home alias.
- **Reset** closed the editor and immediately restored `Gmail`
  without an additional Save. Restart confirmed the original
  layout and label; no changes to Nova were needed.
- Evidence: `EVI-VESNA-003/parity54-*` and draft-entry captures
  under `parity52-cycle54-*`. Follow-up for #114.

## OBS-VESNA-054 — The 2×2 resize boundary is 32 workspace items

- On the owned Android 15 AVD, signed Vesna v0.4.54 (59) used a
  4×5 grid. From the original 17 workspace pins, added ordinary
  Clock pins through the drawer and created a second page.
  Before shrinking, verified 33 items: 20 on page one and 13
  on page two. The four dock pins were not part of the count.
- Selecting 2×2 and pressing **Apply** showed “This grid is too
  small for your layout. Choose more columns or rows.” The
  applied size stayed 4×5. After closing the dialog and cold
  restarting Vesna, both pages and all 33 original cells from
  the staged layout matched their pre-attempt state.
- Removed only one of the added Clock pins and retried 2×2.
  Vesna accepted it. Browsed all eight pages: four distinct
  cells per page, all 32 expected pins including the deliberate
  repeated Clock pins, and the same four dock pins. After
  restarting, the eight-page count and the visible page held.
- Restored the original 17-pin layout. This verifies Vesna's
  capacity and atomic rejection for #106 / PR #128 on the
  signed build, not a Nova capacity limit. Evidence:
  `EVI-VESNA-003/parity55-*` and `parity45-cycle55-*`.

## OBS-VESNA-055 — Manual restore retains a renamed native action

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59). In Nova, pinned Clock's **Create new
  timer** action as a separate Home shortcut and renamed it
  `Backup Timer QA`, keeping the ordinary Clock pin alongside.
- Exported a completed local `.novabackup` through the system
  picker. Removed just the action pin and verified it was
  absent. Selected that file and accepted **Overwrite current
  layout?**. The restored shortcut kept the saved cell, the
  custom visible label and the publisher action description.
- Opened Clock on Alarm, cold-started Nova, and tapped the
  restored shortcut. It opened the native Timer keypad rather
  than the last-used Alarm screen. No timer was started.
- Vesna Settings searches for `backup`, `restore` and `export`
  exposed no manual file route. No Vesna restore or Android-
  managed transfer behavior is inferred from this.
- Restored both original layouts and removed the test files.
  Observed only the backup UI and file metadata, not its
  contents. Evidence: `EVI-VESNA-003/parity56-*` and
  `parity33-cycle56-*`; follow-up for #116.

## OBS-VESNA-056 — Nova hands a Maps query off while offline

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59). Enabled airplane mode and disabled Wi-Fi
  and mobile data; Android showed no active default network.
- Used the same fresh place query, `Plaza Mayor Lima QA 5726`,
  in both launchers. Vesna showed no matching apps and no
  provider action. A separate search for `Maps` still opened
  the installed app but did not pass the place query.
- Nova's **Google Maps** provider opened the installed Maps
  app and populated its search field with the exact query.
  Maps showed “Looks like you're offline” and asked for a
  connection to search the area. Android still had no active
  default network after the handoff.
- This verifies local handoff, not remote results, network
  transmission or behavior of other providers. Restored the
  original radios and layouts. Evidence: `EVI-VESNA-003/parity57-*`
  and `parity31-*cycle57-*`; follow-up for #113.

## OBS-VESNA-057 — Workspace folder removal and the chosen cell

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59). In each, dropped Photos onto Gmail,
  then Files onto the closed folder. Opening it showed all
  three members and Files was no longer a top-level pin.
- In Nova, dragging Files out of the open folder placed it
  in the selected empty Home cell and left a two-member folder.
  Dragging Photos out next dissolved it, leaving Gmail in
  the former folder cell.
- In Vesna, the corresponding hold-and-drag opened the member
  menu rather than moving Files to the chosen cell. **Remove
  from folder** returned members to Home automatically. In a
  control, removing Photos first put it into the earlier
  vacancy left by Files, not Photos' original cell.
- Removing the penultimate member through the Vesna menu
  dissolved the folder. Gmail remained in its former cell and
  both extracted apps were present after a cold restart.
- Restored both layouts. Evidence: `EVI-VESNA-003/parity58-*`.
  Workspace drag-out gap tracked in #130; paging and reordering
  inside an open folder were not tested here.

## OBS-VESNA-058 — Reordering members inside a workspace folder

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59). Both started with the same visual reading
  order: Files, Gmail, Photos. Held Photos and dragged it over
  Files, releasing inside the same open folder.
- Nova inserted Photos first, shifting Files and Gmail in order.
  The new order survived closing the folder, reopening it, and
  cold-starting the launcher.
- Vesna opened the Photos member menu. Dismissing it, reopening
  the folder, and cold-starting all left the original order and
  all three members intact.
- Restored both initial layouts. Evidence:
  `EVI-VESNA-003/parity58-cycle59-*`. Internal ordering is
  tracked in #131, separate from drag-out (#130). Multi-page
  behavior was not exercised.

## OBS-VESNA-059 — Whole folder removal and member pins

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59). Both used a closed Home folder with
  Gmail, Photos and Files and available workspace cells.
- Nova's **Remove** hid the folder and all three Home pins.
  Each app remained searchable in the drawer. In a second
  run, **Undo** restored the exact folder cell and the three
  members in the original order.
- Vesna's **Remove folder** instead returned all three pins
  to Home and removed only the folder. The ungrouped layout
  persisted after cold start. This matches the existing
  ungroup behavior described in PRs #5 and #6.
- Both original layouts restored. Evidence:
  `EVI-VESNA-003/parity60-*`. One-action unpin tracked in
  #132; packed-grid removal was not tested.

## OBS-VESNA-060 — Folder overflow and scroll direction

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59). Matched folders contained the same twelve
  apps. Tested at 520×890 pixels, 420 dpi (about 198×339 dp)
  and 200% text.
- Nova's Horizontal direction showed three pages of four
  members. A vertical swipe did not change pages; a further
  horizontal swipe on the last page stayed there, and reversing
  direction returned to page two. Selecting Vertical in Nova's
  Folders settings changed the active swipe axis while retaining
  the same three groups.
- Vesna showed all twelve by vertical scrolling. Horizontal
  swipe did not advance the list. The last row was fully visible
  at the settled bottom, and Rename folder and Remove folder
  remained in place across scrolling. Settings search for
  `folder` exposed layout lock and app-name visibility, not
  a folder direction preference.
- Restored both layouts, display and text size, and Nova's
  original Horizontal setting. Evidence: `EVI-VESNA-003/parity61-*`.
  Optional direction parity: #133. Compact vertical overflow
  worked on this release, consistent with PRs #55 and #71.

## OBS-VESNA-061 — Batch addition to an existing folder

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59). Each started with Gmail and Photos in a
  Home folder and no top-level Home pins for Contacts and Drive.
- In Nova, long-pressed the closed folder and opened **Select
  apps**. Staged two selections. BACK kept both original members
  and added neither app. Repeated the selection and tapped
  **Save**: both apps joined the folder and survived cold start.
- Vesna's closed-folder menu and open-folder actions showed
  rename and removal, not a batch selector. Dragging Contacts
  from the drawer directly onto the closed folder committed it
  immediately. Reopening the drawer and dragging Drive added
  the second app. Both persisted after cold start.
- Restored both layouts. Evidence: `EVI-VESNA-003/parity62-*`.
  Batch addition and cancellation tracked in #134. This did not
  test duplicate members, removing apps with the selector, or
  sorting.

## OBS-VESNA-062 — One-action alphabetical folder sort

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59). Both Home folders started with the same
  nonalphabetical visual order: Gmail, Photos, Files.
- Long-pressed Nova's closed folder and tapped **Sort**. It
  applied without another prompt. Reopening the folder showed
  Files, Gmail, Photos in the same folder cell with the same
  membership; the new order survived a cold restart.
- Vesna's closed-folder menu and open-folder actions offered
  rename and removal, not sorting. Settings search for `sort`
  found no match. The original nonalphabetical order survived
  a cold restart.
- Restored both layouts. Evidence: `EVI-VESNA-003/parity63-*`.
  The one-action sort is tracked in #135, separate from manual
  in-folder drag reorder (#131).

## OBS-VESNA-063 — Swipe-down arbitration in the app drawer list

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59), single-column vertical list in both,
  blank query and keyboard hidden. Nova had its existing drawer
  groups/predictions; the comparison used each list's own top
  and a visibly scrolled position.
- In both, a mid-list downward swipe from (530,1120) to
  (530,1850) over 440 ms moved back toward earlier rows without
  dismissing the drawer. Starting at the top, the same gesture
  left the drawer open with the same rows.
- Starting at the top, a downward swipe from (530,810) to
  (530,1710) over 280 ms closed both drawers and restored the
  same Home and dock layouts. Two gesture samples do not
  establish a velocity or distance threshold.
- No difference in these cases. Grid, horizontal pages, and
  keyboard-visible dismissal were not compared in this run.
  Restored Vesna's original grid setting and both layouts.
  Evidence: `EVI-VESNA-003/parity64-*`.

## OBS-VESNA-064 — Drawer return after launching an app

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.54 (59). Each was the system Home during its own
  run. Used the single-column list with a blank query and
  hidden keyboard, scrolled it, opened Clock from its normal
  row, and pressed Android BACK from Clock's main screen.
- With Nova's **Automatically close** off, BACK returned to
  the same visible drawer rows. Enabling the option under
  App drawer → Advanced made BACK return directly to Home.
  **Remember position** stayed off in both Nova trials.
- Vesna returned to the drawer with the same visible rows
  and their original bounds. The tested App drawer settings
  and `automatically close` settings search did not offer the
  optional Home-return mode.
- Restored the original Home role, both layouts, Nova's
  disabled auto-close, and Vesna's grid. Evidence:
  `EVI-VESNA-003/parity65-*`. Optional drawer auto-close is
  tracked in #137, separate from dock auto-close (#115).
  Search-result launches and other drawer layouts were not tested.

## OBS-VESNA-065 — Signed v0.4.55 folder drag regression

- [PR #136](https://github.com/vladon/vesnalauncher/pull/136)
  merged at `c3d466f65fafe456737fe81f6bc7c565d92a1f73`. The
  [v0.4.55 release tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.55)
  points to that commit. Independently downloaded the public
  APK, matched SHA-256
  `9a0406dc85c25dcbe5565371922308f2ea71d1ea1ddac1e6cee4fc9f14aae60b`
  and the v0.4.54 signer, installed on the Android 15 research
  AVD, and checked installed version 0.4.55 (60).
- Recreated the unlocked Files/Gmail/Photos folder of
  OBS-VESNA-057. Dropping Files on the occupied Contacts
  cell or cancelling a visible preview over an empty cell
  left the folder open without changes to membership or
  Home. Stationary long-press still showed member removal
  and App info; layout lock blocked extraction, leaving only
  App info in the member menu.
- Unlocked, Files landed in the chosen cell centred at
  (927,1772), leaving Gmail/Photos in the folder. Photos
  then landed at (409,1772); Gmail occupied the former
  folder cell (927,336). Other pins did not move. The final
  layout survived a cold launcher start.
- This closes the tested signed-release gap against Nova
  9.0.1 Prime from OBS-VESNA-057. It does not verify
  in-folder reorder, cross-page drag, or other window sizes.
  Restored both layouts and the original lock state, leaving
  v0.4.55 installed. Evidence: `EVI-VESNA-003/parity66-*`.
  [Independent result in #130](https://github.com/vladon/vesnalauncher/issues/130#issuecomment-7090925697).

## OBS-VESNA-066 — Internal folder drop after the drag-out fix

- With the signed v0.4.55 (60) APK on the Android 15 research
  AVD, replayed the internal drag from OBS-VESNA-058 because
  PR #136 changed how a folder member enters drag mode.
- Started with Files, Gmail, Photos in that reading order.
  Held Photos, moved horizontally over Files, and released
  within the original open folder's bounds. The new release
  briefly revealed Home during the gesture, then reopened
  the folder. It did not open the old member menu on this
  gesture, and it did not reorder or extract Photos.
- Both the original Home layout and the three members in
  their original order were present after a cold restart.
  Nova's insertion in OBS-VESNA-058 remains unmatched on
  this path. Exact-cell drag-out remains a separate passing
  case in OBS-VESNA-065.
- Restored original layouts and kept v0.4.55 installed.
  Evidence: `EVI-VESNA-003/parity67-*`.
  [Follow-up in #131](https://github.com/vladon/vesnalauncher/issues/131#issuecomment-7090974852).

## OBS-VESNA-067 — Edge drag from a folder to an existing Home page

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.55 (60). Both had Files, Gmail and Photos in a
  page-one folder, and a Drive marker on page two. The
  lower-right cell was vacant on both pages.
- Held Files in the open folder, moved to the right edge,
  dwelled for about 1.5 seconds, and released over the
  lower-right cell. Nova showed Drive on page two behind
  the still-open folder during the drag. After dismissing the
  folder window, Files occupied the chosen page-two cell.
- Vesna stayed on page one and put Files in its lower-right
  cell. Page two still contained only Drive. The two other
  members stayed in the original folder in both launchers,
  and the page assignments survived cold starts.
- An ordinary-pin control created a second page via edge
  drag in Nova. The equivalent edge dwell in Vesna moved
  the pin on page one both with and without a pre-existing
  neighbor; the Vesna test page was added via Home options.
- Restored the original one-page layouts and docks. Evidence:
  `EVI-VESNA-003/parity68-*`. Existing-page drag routing is
  tracked in #139, separate from the passing same-page
  exact-cell extraction in #130.

## OBS-VESNA-068 — Back from an active app drawer query

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.55 (60). Each was system Home during its run.
  With the vertical drawer list selected, focused the search
  field, typed `Clock`, and verified the keyboard was visible.
- In both launchers the first Android BACK hid the keyboard
  while leaving `Clock` in the focused field and keeping its
  result visible. The second BACK closed the drawer to the
  same Home page and dock. Neither showed a blank browse
  list as an intermediate step.
- Nova behaved the same when opened by a swipe from Home
  rather than by tapping the Home search icon.
- Identical behavior in this case; no issue filed. Restored
  Vesna's original grid, Nova as system Home, and both
  layouts. Evidence: `EVI-VESNA-003/parity69-*`.

## OBS-VESNA-069 — Signed v0.4.56 drawer auto-close

- [PR #138](https://github.com/vladon/vesnalauncher/pull/138)
  merged at `922dbac5795c415bb96fc924f8da2fbfad14d31e`.
  The [v0.4.56 release tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.56)
  points to that commit. Verified public APK SHA-256
  `09f22a1d798298a1ad348e6970dbb9202eba04f06cbeedb073a36af3e136ba28`
  and the same APK signer as v0.4.55. Upgraded the
  Android 15 research AVD in place and checked 0.4.56 (61).
- As system Home, Vesna defaulted to auto-close off. On
  Home page two, opening Clock from the scrolled app list
  and pressing BACK restored the same rows and bounds.
- Settings search for `automatically close` found the new
  switch. After enabling it, opening Clock from the same
  list returned directly to Home page two on BACK. A cold
  launcher restart produced a new PID and retained both
  the switch and the selected page.
- With auto-close enabled, pressing Enter on the Clock
  search result opened Clock and BACK returned to Home
  page two in both signed Vesna v0.4.56 and Nova 9.0.1
  Prime (90100). Each was default Home for its own run.
- Restored both original layouts, default Nova, Vesna's
  grid, and both switches off; kept v0.4.56 installed.
  Evidence: `EVI-VESNA-003/parity70-*`,
  `parity65-cycle70-*`, and `parity69-cycle70-*`.
  Grid/pager launch cases and launch failure were outside
  this independent replay. [Result in #137](https://github.com/vladon/vesnalauncher/issues/137#issuecomment-7091328895).

## OBS-VESNA-070 — Signed v0.4.56 auto-close in the grid and pager

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.56 (61). Each was system Home for
  its runs. Expanded OBS-VESNA-069 to ordinary browse
  launches in the vertical grid and the first page of
  the horizontal drawer, with no query and IME hidden.
- In both layouts and launchers, tapped the normal Clock
  tile, not the dock or predictions. With auto-close off,
  BACK from Clock returned to the drawer and the same
  Clock tile. With it on, BACK returned directly to the
  original Home with the drawer closed.
- Restored Nova List, Vesna Vertical grid, both auto-close
  switches off, the original Home role, and both layouts.
  Evidence: `EVI-VESNA-003/parity71-*`, `parity65-cycle71-*`,
  and `parity70-cycle71-*`. No second drawer page or failed
  launch was exercised.
  [Additional result in #137](https://github.com/vladon/vesnalauncher/issues/137#issuecomment-7091492246).

## OBS-VESNA-071 — Drawer position after system Home and reopen

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.56 (61). Each was system Home during
  its trials. Both used the single-column app list, no query
  or IME, with auto-close off. Disabled Nova's Show Keyboard
  so opening the drawer did not enter search.
- Scrolled away from the top, launched Clock from its normal
  row, pressed system HOME, then explicitly reopened the
  drawer. Nova with **Remember position** off returned to
  its original top rows. Switching it on preserved the
  pre-launch visible rows and their bounds on reopening.
- Vesna reset to its original top rows. The tested drawer
  settings and `remember position` settings search did not
  expose the optional retention behavior.
- Distinct from BACK into a drawer that stayed open (#137),
  restoring position upon clearing a query (#108), and dock
  memory (#115). Other drawer layouts, screen-off and process
  persistence of the offset were not tested. Filed #141.
- Restored both layouts, system Home, Nova's Show Keyboard
  and Remember position, and Vesna's original grid. Evidence:
  `EVI-VESNA-003/parity72-*`, `parity65-cycle72-*`,
  `parity70-cycle72-*`, and `parity71-cycle72-*`.

## OBS-VESNA-072 — Signed v0.4.57 in-folder reorder

- [PR #140](https://github.com/vladon/vesnalauncher/pull/140)
  merged at `701c65db61396bb392f153a4ad7887cf7cd5522b`.
  The [v0.4.57 release tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.57)
  points to that commit. Matched the public APK SHA-256
  `f5d1928ca59feca37842fd4e81d9f745ef30dc6ecc552882e72de8cf7c3584a3`
  and the v0.4.56 signer. Installed signed v0.4.57 (62) on
  the independent Android 15 research AVD.
- Started with Files, Gmail, Photos in both Nova 9.0.1
  Prime (90100) and Vesna. Moving Photos over Files
  produced Photos, Files, Gmail; moving it to the last
  position restored the original sequence. In both
  directions, the intervening members shifted rather than
  swapping, with all three still in the folder.
- In Vesna, cancelling a live internal drag and repeating a
  drag with layout lock on both kept the prior order. A
  stationary long-press still opened the member menu. The
  changed order survived folder reopen and cold launch,
  without any Home pin changing.
- Moving Files outside the panel still placed it in the
  chosen empty cell (927,1772), as in #130. Photos and Gmail
  stayed in the folder in that order; both persisted across
  another cold launcher start.
- Restored both layouts and unlock state, leaving v0.4.57
  installed. Evidence: `EVI-VESNA-003/parity73-*` and
  `parity66-cycle73-*`. Overflow, RTL, and another Home
  page were outside this independent replay.
  [Result in #131](https://github.com/vladon/vesnalauncher/issues/131#issuecomment-7091728287).

## OBS-VESNA-073 — Offscreen reorder in a compact folder

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.57 (62). Matched all twelve items and
  their initial order. Set both to 520×890 px at 420 dpi
  (about 198×339 dp) with 200% text. Contacts started at
  rank one; YT Music was initially offscreen at the end.
- Dragged Contacts toward the right edge of Nova's folder
  and the bottom edge of Vesna's. Without lifting, reached
  the last page in Nova and the bottom of the list in Vesna.
  Released at the last rank. Both inserted Contacts last and
  preserved the other eleven members' relative order. Cold
  launches confirmed all twelve ranks; no Contacts pin was
  created on Home.
- In separate cancelled trials, both still showed Contacts
  first when reopened. Immediately after cancel, Vesna kept
  the folder open at the far end; Nova dismissed it to Home.
- Restored the display, font scale, original layouts,
  and default Nova. Kept v0.4.57 installed. Evidence:
  `EVI-VESNA-003/parity74-*`.
  [Follow-up in #131](https://github.com/vladon/vesnalauncher/issues/131#issuecomment-7091858726).
  This did not test RTL or crossing Home pages while dragging.

## OBS-VESNA-074 — Signed v0.4.58 sorts by the visible label

- [PR #142](https://github.com/vladon/vesnalauncher/pull/142)
  merged at `0c4f408383542b0c40511ce6e1579c137a4a020e`.
  The [v0.4.58 release tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.58)
  points to that commit. Verified public APK SHA-256
  `dd473b100143ee86b10e10458462d0350c8fb350247c5c6e55c7a9f7d710a12b`
  and the same signer as v0.4.57. Installed signed v0.4.58
  (63) on the independent Android 15 research AVD.
- Renamed the Gmail Home pin to `Zulu QA`. In Nova 9.0.1
  Prime (90100) and signed Vesna v0.4.57/58, prepared the
  same visible order: Zulu QA, Photos, Files. v0.4.57 kept
  the custom name but had no sort in the tested menu.
- Opening the folder or dismissing its menu on v0.4.58
  did not change order. Choosing **Sort alphabetically**
  produced Files, Photos, Zulu QA, matching Nova's **Sort**.
  Using the original Gmail label would have placed it
  before Photos. The custom label, folder cell, unrelated
  pins and sorted order were preserved after cold start.
- Moving the renamed pin first afterward persisted on
  reopening without implicit sort. With layout lock on,
  the closed-folder sort action was unavailable and the
  manually chosen order remained.
- Restored both original layouts, labels and lock state;
  kept v0.4.58 installed. Evidence: `EVI-VESNA-003/parity75-*`
  and `parity66-cycle75-*`. Ties, locale-specific collation,
  RTL, and keyboard operation were outside this replay.
  [Result in #135](https://github.com/vladon/vesnalauncher/issues/135#issuecomment-7092040787).

## OBS-VESNA-075 — Stable sort for equal folder labels

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.58 (63). Renamed separate Gmail and
  Photos pins to the identical visible label `Twin QA`,
  then put them in a Home folder with Files. Verified the
  identities from the distinct app icons, not the label.
- In both, sorting Photos → Gmail → Files yielded
  Files → Photos → Gmail. Sorting the opposite input
  Gmail → Photos → Files yielded Files → Gmail → Photos.
  Sort preserved the pre-existing relative order of the
  equal labels rather than using the native app names.
- Both custom labels, member identities, the folder cell,
  and the second sorted order survived cold starts.
  Restored both original layouts and labels. Evidence:
  `EVI-VESNA-003/parity76-*`.
  [Follow-up in #135](https://github.com/vladon/vesnalauncher/issues/135#issuecomment-7092156729).
  Case and accent collation and RTL were not exercised.

## OBS-VESNA-076 — Whole folder removal on a packed Home page

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.58 (63). Each had one 2×2 Home page
  with all four cells occupied: Contacts, Drive, Google,
  and a folder containing Files, Gmail and Photos.
- Nova **Remove** unpinned the folder and all three
  members even with no spare cells. The other pins stayed
  put and survived restart. In a separate timed trial,
  **Undo** restored the exact folder cell, membership and
  original order.
- Vesna **Remove folder** refused with “Not enough room
  on this page” and kept both Home and folder unchanged.
  After freeing exactly two cells, the same command
  ungrouped all three members onto the page, including
  the former folder cell. Google stayed in its own cell;
  the ungrouped result survived cold start.
- This supports a separate unpin action, not a change
  to the existing capacity safeguard. Restored both
  original grids, layouts and docks.
  Evidence: `EVI-VESNA-003/parity77-*` and `parity45-cycle77-*`.
  [Follow-up in #132](https://github.com/vladon/vesnalauncher/issues/132#issuecomment-7092378192).

## OBS-VESNA-077 — Signed v0.4.59 remembers the vertical drawer after Home

- [PR #143](https://github.com/vladon/vesnalauncher/pull/143)
  merged at `1323070deea48d2f32aa2bdcf77d60cf401c6f60`;
  the [v0.4.59](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.59)
  tag points to the same commit. Independently installed the
  public release (64), not a local `main` build. APK SHA-256:
  `b924689015bef518a404b7764b59669bda99bea4630f2dc596e4869a5c8b6e84`;
  the v2 signer matched v0.4.58.
- Android 15 research AVD, gesture navigation, Vesna as Home,
  single-column **Vertical list**, auto-close off, no query or IME.
  After scrolling, opening Clock from its normal row, pressing
  Android Home and reopening the drawer, **Remember position**
  off (untouched default) returned to the original top rows.
  On restored all 12 visible rows at their original bounds,
  matching the Nova 9.0.1 Prime comparison in OBS-VESNA-071.
  Home and dock placements were unchanged.
- Back closed the restored drawer; its next opening showed
  Calendar first, matching the original top viewport (the
  restored viewport had Chrome first). In a separate run,
  replacing the Vesna process after Clock → Home discarded
  the pending offset, but the preference remained enabled.
  Other navigation modes, search and grid/pager behavior
  were not independently rerun here.
- Restored the vertical grid, the original drawer preferences
  and Nova as system Home. Verified both Home layouts and docks;
  Vesna v0.4.59 remained installed.
- Evidence: `EVI-VESNA-003/parity78-*`, `parity70-cycle78-*`
  and `release-0.4.59`.
  [Independent result in #141](https://github.com/vladon/vesnalauncher/issues/141#issuecomment-7092515174).

## OBS-VESNA-078 — Folder sorting with mixed-case labels

- Android 15 research AVD, `en-US`, Nova 9.0.1 Prime (90100)
  and signed Vesna v0.4.59 (64; APK identity in OBS-VESNA-077).
  Renamed the Gmail and Photos pins to `alpha` and `Beta`,
  respectively, and used an unchanged `Files` pin.
- Both Home folders began in the order `Files`, `alpha`, `Beta`.
  Nova **Sort** and Vesna **Sort alphabetically** both produced
  `alpha`, `Beta`, `Files`. Lowercase `alpha` sorted before
  uppercase `Beta`; the two commands do not simply sort by
  character code. The folder cell and unrelated Home pins did
  not move.
- Restored the original labels, workspace and docks in both
  launchers. This trial did not establish accent ordering or RTL.
  Evidence: `EVI-VESNA-003/parity79-*`.

## OBS-VESNA-079 — Global adaptive icon shape

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and signed
  Vesna v0.4.59 (64). Compared standard Home pins and the
  unfiltered single-column app list with Calendar visible.
- Nova **Look & feel → Icon style → Rounded square** changed
  the actual Photos and Gmail masks on Home, Chrome in the
  dock, and Calendar in the list. Rounded-square Home and dock
  icons survived a launcher restart. Returning to **Round
  (Default)** restored the previous appearance without moving
  Home or dock items.
- Vesna **Appearance** exposed theme and app names. Settings
  searches for `icon`, `shape`, and `icon style` returned no
  results. No equivalent global shape control surfaced on the
  tested public settings paths. This is not a per-pin artwork
  override (OBS-VESNA-049) or an icon pack comparison.
- Restored the original Nova shape and Vesna drawer grid;
  both layouts and docks were unchanged. Evidence:
  `EVI-VESNA-003/parity80-*` and `parity70-cycle80-*`.
  [Issue #144](https://github.com/vladon/vesnalauncher/issues/144).

## OBS-VESNA-080 — Desktop and drawer icon sizes

- Android 15 research AVD, Nova 9.0.1 Prime (90100)
  and signed Vesna v0.4.59 (64). Compared an ordinary Gmail
  Home pin and Calendar in the unfiltered vertical app list.
- Nova started with **Match desktop size** on and both sizes
  at 125%. Changing only **Home screen → Icon size** to 100%
  changed both surfaces: the sampled Gmail white mask went
  from 144 to 114 px wide and Calendar's colored artwork from
  88 to 70 px in 1080×2400 captures.
- Disabling **Match desktop size** revealed the separately
  saved 125% drawer setting. Calendar returned to 88 px,
  while Gmail stayed at 114 px. Relinking and restoring 125%
  returned both measurements and Home/dock geometry to baseline.
- The Vesna **Home screen** and **App drawer** settings had
  no equivalent size control. Searches for `icon size` and
  `scale` returned no results. Dock sizing and adaptive icon
  shape are separate. No layout changes were made to Vesna.
- Evidence: `EVI-VESNA-003/parity81-*`, `parity70-cycle81-*`,
  and the matched Vesna list from `parity80-vesna-vertical-list-calendar`.
  [Issue #146](https://github.com/vladon/vesnalauncher/issues/146).

## OBS-VESNA-081 — Signed v0.4.60 batch addition to a Home folder

- [PR #145](https://github.com/vladon/vesnalauncher/pull/145)
  merged at `f7aeecfff8ee2557a0047d7c2188a5a184cc3ba3`.
  The [v0.4.60](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.60)
  tag points to that commit. Independently verified the public
  signed APK (65), not a local `main` build. SHA-256:
  `b558e40da154530d5cb4e11365a95d4bfc5332a3b6225ac8f3b5e01b4f8ec557`;
  v2 signer matched v0.4.59.
- Android 15 research AVD. Prepared the Gmail/Photos folder
  from OBS-VESNA-061 on signed v0.4.59, where **Add apps** was
  absent. Upgrading in place preserved its exact cell, both
  members, and unrelated Home and dock pins. In Nova 9.0.1
  Prime (90100), on-screen **Navigate up** in **Select apps**
  also discarded the Contacts/Drive draft, in addition to the
  Android Back result in OBS-VESNA-061.
- On signed v0.4.60, selecting Contacts and Drive enabled
  **Add**; explicit **Cancel** and Android **Back** each
  kept just the two original members and cleared the draft.
  One **Add** kept Gmail and Photos in order, appended both
  choices and preserved the cell and surrounding pins. The
  same four members survived a cold launcher restart.
- A normal drawer drag appended Files without moving its
  existing Home pin. With workspace lock on, the closed-folder
  hold reported “Workspace layout is locked” and exposed no
  **Add apps** action.
- Evidence: `EVI-VESNA-003/parity82-*`, `parity66-cycle82-*`
  and `release-0.4.60`.
  [Independent result in #134](https://github.com/vladon/vesnalauncher/issues/134#issuecomment-7093214586).

## OBS-VESNA-082 — Drawer memory with auto-close enabled

- Android 15 research AVD, gesture navigation, each launcher
  system Home for its trial. Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.59 (64) / v0.4.60 (65). Single-column
  app list, no query or keyboard. Both auto-close and
  **Remember position** were on.
- Scrolled off the top, opened Clock from its ordinary row,
  pressed Android Home while Clock was foreground, and opened
  the list again. With Nova smart folders and frequently used
  rows off, Nova kept the exact offset and visible rows. With
  those extra sections on, Nova reopened at an intermediate
  position, not the top and not the exact prior rows.
- Both signed Vesna versions returned to their original top
  rows. On signed v0.4.60, disabling only auto-close restored
  the exact offset after the same Clock → Android Home flow.
  This does not change the auto-close-off result in OBS-VESNA-077.
- Restored both original workspaces, docks and drawer settings,
  the Vesna workspace lock, and Nova as system Home. Verified
  Vesna v0.4.60 remained installed.
- Evidence: `EVI-VESNA-003/parity82-combo-*` and
  `parity78-combo-*`. [Issue #147](https://github.com/vladon/vesnalauncher/issues/147).

## OBS-VESNA-083 — Accent ordering in an English Home folder

- Android 15 research AVD, `en-US`, Nova 9.0.1 Prime (90100)
  and signed Vesna v0.4.60 (65; APK identity in OBS-VESNA-081).
  Used three labels: Gmail → `eclair`, Photos → `éclair`
  (precomposed U+00E9), and unchanged `Files`.
- Tested two matching inputs in each launcher: `Files`,
  `éclair`, `eclair`; then `Files`, `eclair`, `éclair`.
  Nova **Sort** and Vesna **Sort alphabetically** returned
  `eclair`, `éclair`, `Files` from both inputs. In this case
  the accent pair did not behave as an exact tie. The folder
  cell and unrelated Home pins were unchanged.
- Restored both workspaces, docks and original labels. Other
  locales, combining-mark normalization and RTL were not
  covered by this trial. Evidence: `EVI-VESNA-003/parity83-*`.
  [Follow-up in #135](https://github.com/vladon/vesnalauncher/issues/135#issuecomment-7093413844).

## OBS-VESNA-084 — Folder rank and sort under RTL

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.60 (65). In `en-US`, both had a
  two-member Home folder with custom labels `Zulu` on
  the left and `Alpha` on the right. Switched Android
  to Arabic (Egypt), verified `ar-EG` and RTL, and
  reopened the same folders.
- Both now showed `Zulu` to the right of `Alpha`, retaining
  the original rank in RTL reading order. Dragging `Alpha`
  onto `Zulu` put `Alpha` first (right); the opposing drag
  restored the original rank.
- From that unsorted order, Nova's localized sort and
  Vesna **Sort alphabetically** put `Alpha` first (right)
  without moving the folder cell. Both retained the sorted
  order after a cold launcher restart in `ar-EG`.
- Restored Android to `en-US` with no Arabic entry, and
  both original workspaces and docks. RTL overflow,
  cross-page dragging and TalkBack were not covered.
  Evidence: `EVI-VESNA-003/parity84-*`.
  [Follow-up in #131](https://github.com/vladon/vesnalauncher/issues/131#issuecomment-7093561635).

## OBS-VESNA-085 — Signed v0.4.61 reaches an existing Home page during drag

- [PR #148](https://github.com/vladon/vesnalauncher/pull/148)
  and the [v0.4.61 tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.61)
  resolve to `005106deb1a9332ed9f471b5e2d549102c3ed6f0`.
  Tested the public signed APK (66), not a local `main` build:
  SHA-256 `76f8be4206665ad9ac072dcb723810780b92fb78d81d884a8af528a99a06ec1f`,
  with the same v2 signer as v0.4.60.
- Android 15 research AVD, Nova 9.0.1 Prime (90100). An
  ordinary Contacts pin in Nova previewed the pre-existing
  next page with Drive while the drag was held. Cancel left
  the original pin in its source cell even though the
  destination stayed visible. Releasing over a free cell
  moved Contacts. The earlier folder comparator is OBS-VESNA-067.
- On signed v0.4.60, the ordinary Contacts edge-hold stayed
  on page one. Upgrading the same fixture in place preserved
  both pages and the Files/Gmail/Photos folder. On v0.4.61 the
  visible Drive marker confirmed page-two preview before
  release for both Contacts and Files. They landed in the
  third and fourth cells of page two's bottom row respectively.
  Drive and the original folder cell did not move; Gmail and
  Photos retained order. Both exact pages survived a cold start.
- Android CANCEL and dropping on the occupied Drive cell each
  preserved both pages for both sources. The failed folder
  drops returned to the open folder with unchanged members.
  Workspace lock blocked folder-member page preview and movement.
  An unlocked same-page drop still placed Gmail exactly and
  dissolved the two-member folder to Photos in its former cell.
- Restored both original one-page layouts, docks and unlocked
  fixture. Kept v0.4.61 installed. RTL and nonexistent-page
  edge behavior were not independently tested on this release.
  Evidence: `EVI-VESNA-003/parity85-*` and `release-0.4.61`.
  [Independent result in #139](https://github.com/vladon/vesnalauncher/issues/139#issuecomment-7093817077).

## OBS-VESNA-086 — Widget catalog search and empty state

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.60 (65) / v0.4.61 (66), unlocked Home.
- In Nova, long-press empty Home and expand **Widgets**.
  `Clock` filtered to the Clock provider; expanding it
  showed named previews and size labels (e.g. **Analog**,
  **3 × 2**). `zzOneNoWidgetQA` showed “No widgets or
  shortcuts found.” Clearing restored the unfiltered catalog.
- Neither tested Vesna release exposed a catalog via **Home
  options** or Settings search for `widget`. On v0.4.60 the
  empty-space menu and Clock dock menu offered no widget entry.
  This is a gap in browsing and discovery, not a placement
  or permission test.
- Browsing and dismissal left both layouts and docks unchanged.
  No widget was selected for binding. Evidence:
  `EVI-VESNA-003/parity85-widget-*`.
  [Issue #149](https://github.com/vladon/vesnalauncher/issues/149).

## OBS-VESNA-087 — RTL edge drag with and without a neighbor

- Android 15 research AVD, Android system language Arabic
  (Egypt), confirmed `ar-EG` and RTL. Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.61 (66) used two unlocked
  Home pages and a four-column, five-row grid.
- From logical page two, holding Drive at the **physical
  right** edge showed the Contacts marker on logical page
  one while still held. Cancel preserved the source pin in
  both. A drop placed Drive in the chosen bottom-row cell
  on page one; in Vesna this placement persisted after a
  cold start.
- For the outer-edge comparison, logical page two contained
  Drive and Contacts in both. Holding Drive at the **physical
  left** edge, returning to its original cell coordinates
  and releasing created a third page in Nova. Contacts
  stayed on page two and Drive on page three after restart.
  Vesna kept exactly two pages and both original page-two
  cells, including after restart.
- Existing-neighbor RTL behavior is
  [verified in #139](https://github.com/vladon/vesnalauncher/issues/139#issuecomment-7094088125).
  On-demand creation is separate ([#151](https://github.com/vladon/vesnalauncher/issues/151));
  page auto-removal and folder-member drag in RTL were not
  independently tested here.
- Restored `en-US`, both original one-page layouts and docks.
  Evidence: `EVI-VESNA-003/parity86-*`.

## OBS-VESNA-088 — Home label visibility with a readable drawer list

- Android 15 research AVD, Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.61 (66), both in single-column app-list
  mode and initially showing names.
- Disabling Nova's **Home screen → Label** removed the
  visual Gmail and Photos labels on Home while retaining
  visible names such as Calendar in the unfiltered list.
- Disabling Vesna's **Appearance → Show app names** removed
  visible Home, dock and unfiltered list labels. Icon tiles
  and their accessible app names remained; the single-column
  list was a column of icons without visible names. The
  tested settings did not allow labels on the list while
  hiding them on Home.
- Restored both label switches, checked the original Home
  and dock items, and completed this run before installing
  v0.4.62. Evidence: `EVI-VESNA-003/parity87-*labels-*`.
  [Issue #152](https://github.com/vladon/vesnalauncher/issues/152).

## OBS-VESNA-089 — Signed v0.4.62 remembers the list with auto-close enabled

- [PR #150](https://github.com/vladon/vesnalauncher/pull/150)
  and the [v0.4.62 tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.62)
  point to `e7681cdbdb751a99f5b53170d204d14cdf813ac0`.
  Independently checked the signed release (67), not a
  local build. APK SHA-256:
  `84335769d268932385b4fb42e01299ea50d4b9b94551620fec10a6b38c01e2ed`;
  same v2 signer as v0.4.61.
- Android 15 research AVD, gesture navigation, Vesna as
  Android Home. With both switches on, signed v0.4.61 (66)
  still went back to the top in the unfiltered vertical list.
  Completed that run first; upgrading in place kept the
  switches, layout and dock.
- On v0.4.62, scrolling, tapping Clock's normal row, pressing
  Android Home and explicitly reopening restored all 12
  visible rows at their original bounds (Clock:
  `[0,489][954,657]`). This matches the plain Nova 9.0.1 Prime
  list in OBS-VESNA-082.
- Back from Clock left the drawer closed; its next opening was
  at the top. Launch from the filtered `Clock` query also
  reopened at the top with no query. Turning Remember position
  off returned to the top; enabling only Remember position
  retained exact bounds as before.
- Force-stopping after Clock → Home with a pending offset
  discarded it; both switches persisted in the new process.
  Restored the original viewport settings, labels, Home role
  and both layouts; v0.4.62 remained installed.
- Evidence: `EVI-VESNA-003/parity87-vesna-061-*`,
  `parity87-vesna-062-*`, `parity70-cycle87-*` and `release-0.4.62`.
  [Independent result in #147](https://github.com/vladon/vesnalauncher/issues/147#issuecomment-7094304067).

## OBS-VESNA-090 — Folder-member edge drag and dissolution in RTL

- Android 15 research AVD, system `ar-EG` in RTL, Nova 9.0.1
  Prime (90100) and signed Vesna v0.4.62 (67). Both had the
  same Files → Gmail → Photos rank order in a Home folder on
  logical page two, and a Contacts marker on logical page one.
- Holding Files at the physical **right** edge showed Contacts
  on page one before release in both. CANCEL kept both pages
  and the original three ranks. An occupied drop on Contacts
  in Vesna also kept both layouts and reopened the unchanged
  folder; the Nova occupied-cell case was not compared here.
- Dropping on the chosen empty bottom-row cell put Files on
  page one while Gmail and Photos stayed in the source folder
  at its original cell. The assignments and surviving order
  persisted in both after cold start.
- Then dragging Gmail from the two-member folder across the
  same edge left Photos as a regular pin in the original
  folder cell in both. Restored `en-US` and both original
  one-page layouts and docks.
- Evidence: `EVI-VESNA-003/parity88-*`.
  [Follow-up in #139](https://github.com/vladon/vesnalauncher/issues/139#issuecomment-7094554724).

## OBS-VESNA-091 — Last shortcut removal and empty-page cleanup

- Android 15 research AVD, `en-US`, Nova 9.0.1 Prime (90100)
  and signed Vesna v0.4.62 (67). Both had two unlocked pages
  of four columns by five rows. Page one was nonempty; page
  two held only a regular Drive pin in its bottom-left cell.
- In Nova, **Remove** left the blank second page reachable
  during the session even after the Undo bar disappeared.
  After a cold launcher restart, the outward swipe stayed on
  page one. In a separate timed trial, **Undo** restored Drive
  to the exact second-page cell and it survived restart.
- Vesna **Remove from workspace** left the blank “Home page
  2 of 2” reachable after restart. **Home options → Remove
  empty page** removed it manually, without changing the
  other remaining pins or the dock.
- This checks cleanup after explicit last-pin removal, not
  a never-populated page or emptying it through a drag.
  Restored both original layouts, grid settings and docks.
  Evidence: `EVI-VESNA-003/parity89-*`.
  [Issue #153](https://github.com/vladon/vesnalauncher/issues/153).

## OBS-VESNA-092 — Compact folder overflow in RTL

- Android 15 research AVD, system `ar-EG` in RTL, Nova 9.0.1
  Prime (90100) and signed Vesna v0.4.62 (67). Both had the
  same 12 folder members in the same saved order. The viewport
  was 520×890 px at 420 dpi (about 198×339 dp) with 200% text.
- With Nova's **Horizontal** direction, a physical rightward
  swipe advanced through three groups of four. Leftward
  swiping returned to the previous group. A vertical swipe
  did not advance; another rightward swipe on the last group
  stayed there. All members were reachable.
- In Vesna, the equivalent rightward swipe did not advance.
  Vertical scrolling reached all 12 in the saved RTL order.
  The final YouTube/YT Music row was fully inside the viewport;
  reverse scrolling worked. **Rename folder** and **Remove
  folder** stayed at the same bounds. This is a paging-option
  difference, not a loss of access to members.
- Restored `en-US`, 1080×2400 px, 420 dpi, 100% text, both
  layouts and docks. Verified Nova's original 4×4 Desktop
  grid in its picker after rollback.
  Evidence: `EVI-VESNA-003/parity90-*`.
  [Follow-up in #133](https://github.com/vladon/vesnalauncher/issues/133#issuecomment-7094935713).

## OBS-VESNA-093 — Signed Home label control

- Android 15 research AVD, `en-US`, 1080×2400 px at 420 dpi,
  100% text. Finished the signed v0.4.62 (67) control before
  upgrading in place to published v0.4.63 (68).
  [Release/tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.63):
  `ccf3d926978de877b3799aa83c87b58edbfcfecb`; APK SHA-256
  `08593de60aff3ca944eeed4f9987a18efd7e422277bf4431fb05efddcc13aa32`,
  with the same verified v2 signer as v0.4.62.
- The old global **Show app names** switch hid the Home,
  dock, unfiltered vertical list and folder labels on v0.4.62.
  The in-place upgrade preserved visible names and the layout
  with the new **Hide app names on Home** switch off.
- Turning on the new switch hid Files on Home and Calendar
  in the dock. Calendar still had visible text in the
  vertical list, as did Gmail and Photos inside the folder.
  Checked identical accessible names and clickable/focusable
  bounds, unchanged Home and dock positions, pixel-identical
  Files and Calendar artwork, and successful launches of
  Files from Home and Clock from the dock.
- The switch survived process termination and reopening.
  Global off still hid all four types of labels. Global on
  restored drawer and folder names without overriding the
  scoped choice; scoped off restored Home and dock names.
  This matches Nova's Home/list independence in OBS-VESNA-088.
- Removed the temporary folder and restored the original
  layouts and settings by snapshot rollback, then installed
  the verified v0.4.63 APK over the original state. Checked
  the saved layouts, both label settings and the Nova Home
  role. Evidence: `EVI-VESNA-003/parity91-62-*`,
  `parity91-63-*`, `release-0.4.63/`.
  [Independent verification in #152](https://github.com/vladon/vesnalauncher/issues/152#issuecomment-7095227180).

## OBS-VESNA-094 — Palette source independent of theme mode

- Same Android 15 AVD in system light mode. Nova 9.0.1 Prime
  (90100) offered **System**, **Local Wallpaper**, and
  **Custom** in Settings → Style → Palette. Opening the
  custom picker and canceling left **System** selected.
- Confirming the upper-left magenta swatch changed solid
  Settings title pixels from `#152e60` to `#581932` and
  nearby background pixels from `#fefbff` to `#fffbfa`,
  without changing **Mode → Follow system**. Switching
  back to **System** returned the sampled region exactly.
- In signed Vesna v0.4.62 (67) and v0.4.63 (68), Appearance
  showed **System / Light / Dark** and the global names
  switch, but no separate palette control. Searching
  settings for `palette` returned **No settings found**.
- Verified the original Nova palette after rollback.
  Wallpaper-derived colors, per-surface overrides, and
  icon packs were not exercised. Evidence:
  `EVI-VESNA-003/parity91-*color*`, `parity91-*palette*`.
  [Issue #155](https://github.com/vladon/vesnalauncher/issues/155).

## OBS-VESNA-095 — Installed icon pack on Home, dock and drawer

- Android 15 research AVD, `en-US`, Nova 9.0.1 Prime (90100)
  and signed Vesna v0.4.63 (68). Captured both without a
  pack, then installed official Arcticons Black 15.4.7 (1580),
  `com.donnnno.arcticons.light`, without opening the pack app.
  [Fixture](https://github.com/Arcticons-Team/Arcticons/releases/tag/15.4.7)
  APK SHA-256 `3cf9c829848a531a5d69ab5449e16b6c4be6caa7cc4e11b1744cc12a79c8b512`.
- Nova **Look & feel → Icon style → Icon theme** listed just
  **System** before installation, then also **Arcticons Black**.
  Selecting the pack replaced Gmail on Home, Chrome in the dock
  and Calendar in the unfiltered alphabetical list with outline
  artwork; Home and dock placements did not move. The pack was
  still selected after process restart and the two Home/dock
  icon centers matched their themed crops exactly. Selecting
  **System** restored those centers exactly while the pack
  was still installed.
- Vesna listed Arcticons Black as an ordinary app. The tested
  Home, dock, and drawer icons kept their system artwork.
  Appearance had no pack control and Settings search for
  `icon pack` said **No settings found**. Missing-match
  fallback and other icon pack formats were not tested.
- Rolled back the temporary install, verified the original
  Nova theme, grid, both Home/dock layouts and absence of
  the pack. Evidence: `EVI-VESNA-003/parity92-*`,
  `arcticons-15.4.7/`.
  [Issue #157](https://github.com/vladon/vesnalauncher/issues/157).

## OBS-VESNA-096 — Signed last-pin page cleanup

- Android 15 research AVD, `en-US`, 1080×2400 px at 420 dpi
  and 100% text. Prepared and verified four ordered pages
  under signed Vesna v0.4.63 (68), then upgraded in place to
  the published signed v0.4.64 (69).
  [Release/tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.64):
  `a3a59464b65dc57eb2a686200caf7c7d10e97a21`; APK SHA-256
  `4aa1732f05b0f143432477685d20664da506934ba29a2065eaf16d88865717e1`;
  same verified v2 signer as v0.4.63.
- Setup: original Home, Drive + Files, a manually added
  never-populated blank page, then Camera. Removing Files
  left page **2 of 4** and Drive in the same bounds.
  Removing Drive immediately pruned the second page and
  returned to **1 of 3**, with identical first-page pins
  and dock bounds. No Undo was offered. Nova's delayed
  cleanup and offered Undo are recorded in OBS-VESNA-091.
- After process termination and relaunch, the manual
  blank page was still reachable as page 2. Camera
  retained its exact cell on page 3. Removing Camera
  also pruned that now-empty last page immediately.
  The never-populated page remained and could separately
  be removed via **Remove empty page**. The test did not
  empty the primary page.
- Restored the original single-page layout, both docks and
  Nova's 4×4 grid; retained the verified v0.4.64 upgrade.
  Evidence: `EVI-VESNA-003/parity93-*first*`,
  `parity93-63-page-*`, `parity93-64-*`, `release-0.4.64/`.
  [Independent verification in #153](https://github.com/vladon/vesnalauncher/issues/153#issuecomment-7095711817).

## OBS-VESNA-097 — Drawer-only background color

- Android 15 research AVD, `en-US`, system light, Nova
  9.0.1 Prime (90100) and signed Vesna v0.4.64 (69).
  Both used their unfiltered vertical app list for this
  comparison.
- Nova's in-app update screen reported **Latest: 90100
  (9.0.1)**, matching the installed version. The legacy
  direct-download links still served 8.0.18 (stable) and
  8.1.1 (beta), so those links were not used to decide whether
  to update. Evidence: `parity94-nova-version-*`.
- Nova Settings → **Style → App drawer → Colors → Surface**
  allowed choosing a pale pink swatch while the global
  **Palette** remained **System** and **Mode** remained
  **Follow system**. Three points in the real drawer
  changed from `#fefbff` to `#fdd7fa`; Home and dock
  sample points and item positions were unchanged.
- The selected swatch and drawer color survived process
  restart. Choosing the original swatch exactly restored
  the sampled pixels.
- In Vesna, the App drawer settings exposed no background
  choice and Settings search for `drawer background`
  returned **No settings found**. Restored Vesna's original
  vertical grid and kept both Home and dock layouts.
- Text/accent colors, other surfaces, and opacity were
  not tested. Evidence: `EVI-VESNA-003/parity94-*`.
  [Issue #158](https://github.com/vladon/vesnalauncher/issues/158).

## OBS-VESNA-098 — Last pin on the only Home page

- Android 15 research AVD, `en-US`, Nova 9.0.1 Prime
  (90100) and published signed Vesna v0.4.64 (69).
  Each had just one 4×5 Home page, Gmail alone in the
  top-right cell, and its original dock.
  Nova's grid was still its default 4×4; see OBS-VESNA-107.
- Nova offered **Undo** for removal and put Gmail back in
  exactly the same cell. Removing it again without Undo
  left the empty primary page after process restart.
- Vesna kept the empty primary page immediately and after
  process restart. Its menu offered **Add home page** but
  not **Remove empty page**. No Undo was offered.
- In both, all dock placements stayed fixed, an outward
  swipe after restart did not expose another workspace page,
  and opening and closing the drawer returned to that
  empty Home. This covers the primary-page guard not
  exercised in OBS-VESNA-096.
- Restored both original sets of pins, both docks, and
  Nova's original 4×4 grid. Evidence: `EVI-VESNA-003/parity95-*`.
  [Follow-up in #153](https://github.com/vladon/vesnalauncher/issues/153#issuecomment-7096093071).

## OBS-VESNA-099 — Signed Home page creation at the outer edge

- Android 15 research AVD, 1080×2400 px at 420 dpi, 100%
  text. Nova 9.0.1 Prime (90100) and signed Vesna used
  matched 4×5 two-page fixtures: Gmail at bottom-left
  and Photos at top-right of page two in `en-US`.
  Nova's grid stayed at its default 4×4; see OBS-VESNA-107.
- Nova previewed an empty successor at the physical right
  edge. Cancel kept page two and both pins; a valid drop
  put Gmail in the chosen cell on page three. Photos and
  the dock stayed put, including after process restart.
  Vesna v0.4.64 (69) retained the occupied page while held.
- In-place upgrade to signed Vesna v0.4.65 (70):
  [release/tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.65)
  `82e7981d8b71ba2438d39ca49d7cc330a4d35a7a`, APK SHA-256
  `ea39f6c771209c4b1805f72dc9941d73e7ca74f50bc2fed01300e23d23386f57`,
  with the same verified v2 signer as v0.4.64.
- On v0.4.65 in LTR a held Gmail showed the blank
  successor. Cancel and release over the dock kept both
  pages, pins and dock unchanged. Releasing in the chosen
  cell created page three; all three layouts remained
  exact after process restart. The previous existing
  page was still previewable and accepted an exact drop.
- In Android system `ar-EG`, physical right previewed the
  previous page; physical left previewed a blank successor.
  Cancel was exact; a valid release put Gmail in the mirrored
  bottom-right cell of page three. Photos and the dock
  stayed fixed after process restart. This matches Nova's
  RTL direction from OBS-VESNA-087. Page cap, layout lock
  and action/folder sources were not exercised.
- Restored `en-US`, the original Home/dock layouts and
  Nova's 4×4 grid; kept the signed v0.4.65 update.
  Evidence: `EVI-VESNA-003/parity96-*`, `release-0.4.65/`.
  [Independent verification in #151](https://github.com/vladon/vesnalauncher/issues/151#issuecomment-7096324896).

## OBS-VESNA-100 — Folder member at the last workspace edge

- Android 15 research AVD, `en-US`, Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.65 (70). Each had one
  4×5 Home page, a top-right folder ordered Gmail → Photos,
  and a free bottom-right cell.
  Nova's grid stayed at its default 4×4; see OBS-VESNA-107.
- Held Gmail, moved out of the folder and dwelt at the
  physical right edge. Cancel preserved the exact source
  folder cell and member order, sole page, and dock in
  both launchers.
- Nova showed its add-page preview while Gmail was held.
  Releasing in the bottom-right cell put Gmail on a new
  page two. Photos became a regular pin in the original
  folder cell on page one. Both placements survived a
  process restart.
- Vesna stayed on the source page while held, then
  extracted Gmail into the same bottom-right cell on
  **page one**. Photos occupied the original folder cell.
  There was still only one page after process restart;
  the dock and other pins were unchanged. This is distinct
  from a regular pin (#151) or an existing neighbor (#139).
- Restored both original layouts and Nova's 4×4 grid.
  Evidence: `EVI-VESNA-003/parity97-*`.
  [Issue #160](https://github.com/vladon/vesnalauncher/issues/160).

## OBS-VESNA-101 — Outer edge at the eight-page cap

- Android 15 research AVD, `en-US`, Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.65 (70). Each used
  a 4×5 tail page with Clock at top-left and Gmail
  at bottom-right.
  Nova's grid stayed at its default 4×4; see OBS-VESNA-107.
- In Vesna, the right edge at **7 of 7** previewed the
  eighth page; release put Gmail in its chosen bottom-right
  cell and left Clock in place on page seven. At **8 of 8**
  the same outward gesture did not show a successor. Clock,
  Gmail and the dock stayed in place on the same-cell drop.
  **Add home page** was absent at the cap. Cold restart
  preserved the page count and both final-page cells.
- Nova accepted the same drop from its eighth page onto a
  ninth. Eight distinct previous-page swipes led back to
  the first page, with a stationary Clock marker on each
  intermediate page. This proves at least nine pages, not
  Nova's maximum. Vesna's existing cap is preserved as intended.
- Restored both original single-page layouts, docks, and
  the Nova 4×4 grid. Evidence: `EVI-VESNA-003/parity98-*`.
  [Cap verification in #151](https://github.com/vladon/vesnalauncher/issues/151#issuecomment-7096855113).

## OBS-VESNA-102 — Signed whole-folder unpin and Undo

- Android 15 research AVD, `en-US`, 1080×2400 px at 420 dpi.
  Prepared a 2×2 page with `Release QA` (Files → Gmail →
  Photos) and three other pins; a separate Gmail pin was on
  another page. Signed v0.4.65 (70) only offered **Remove
  folder** and refused because there was no room to ungroup.
- Upgraded in place to published signed v0.4.66 (71).
  [Release/tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.66)
  `bbb2c7e2b8eaad49e0072e7d557c55981cb3b6e0`, APK SHA-256
  `4377b2acff17717f2e89245870dec8e18982b3658ec176edecbd75a77c3b4518`;
  same verified v2 signer as v0.4.65.
- **Ungroup folder** and **Remove folder and shortcuts**
  were separate. Ungroup retained its full-page capacity
  guard, and with space kept both pins in a separate
  control. Lock hid both editing actions; unlocking restored them.
- The new action unpinned the packed folder and offered
  **Undo**. Undo restored the exact folder title, cell and
  member order; after process restart all five pages and the
  dock had their exact original placements for this fixture.
- Removing without Undo survived another restart. Only
  the target folder was absent; the separate Gmail, other
  pins and dock stayed put. Files, Gmail and Photos remained
  installed and visible in the drawer. This matches Nova's
  packed-page unpin and Undo in OBS-VESNA-076.
- Restored original layouts, grids and unlocked state;
  kept the signed v0.4.66 update.
  Evidence: `EVI-VESNA-003/parity99-*`, `release-0.4.66/`.
  [Independent verification in #132](https://github.com/vladon/vesnalauncher/issues/132#issuecomment-7097087961).

## OBS-VESNA-103 — Folder Undo after the original cell is occupied

- Android 15 research AVD, `en-US`, Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.66 (71). Both 4×5 Home
  grids had Gmail → Photos in a top-right folder and
  Drive in the second column. Android **Time to take
  action** was temporarily set to 30 seconds for both.
  Nova's grid stayed at its default 4×4; see OBS-VESNA-107.
- In Vesna, removed the folder and moved Drive into the
  original cell while Undo was still visible. Tapping
  Undo showed **Folder not restored. Its original spot is
  no longer available.** Drive stayed in the new cell;
  the folder did not reappear elsewhere, and unrelated
  pins and the dock were unchanged. Restart kept this result.
- In Nova, the initial no-edit frame still showed Undo
  3.33 seconds after Remove. In a separate measured run,
  moving Drive took about 2.0 seconds and the 3.01-second
  post-move frame no longer showed Undo. Drive occupied
  the former folder cell and survived restart. An Undo
  tap with that cell occupied was not observed in Nova.
- Restored the original timeout, grids, layouts and docks.
  Evidence: `EVI-VESNA-003/parity100-*`.
  [Follow-up in #132](https://github.com/vladon/vesnalauncher/issues/132#issuecomment-7097341299).

## OBS-VESNA-104 — Whole folder drag to an existing page

- Android 15 research AVD, system Arabic (Egypt) in actual
  RTL, 4×5 workspace. In Nova 9.0.1 Prime (90100) and both
  signed Vesna v0.4.66 (71) and v0.4.67 (72), page one had
  a closed Gmail → Photos folder; page two had Files at
  physical bottom-left and a free cell beside it.
  Nova's grid stayed at its default 4×4; see OBS-VESNA-107.
- Holding the whole folder at the physical left edge in Nova
  previewed the existing page with Files. Drop put the folder
  beside the marker; its two members stayed in order.
- In Vesna, both releases kept page one visible while held.
  Drop moved the folder to the chosen screen cell on **page
  one**, retaining both members. Files still occupied its
  exact cell on page two and dock locations were unchanged.
  This is not the individual member route fixed in #160.
- LTR and whole-folder creation of a new page were not
  compared in this pass. Evidence: `EVI-VESNA-003/parity101-*whole-folder*`.
  [Issue #163](https://github.com/vladon/vesnalauncher/issues/163)
  and [signed-release confirmation](https://github.com/vladon/vesnalauncher/issues/163#issuecomment-7097779694).

## OBS-VESNA-105 — Signed folder-member edge append

- Android 15 research AVD, 1080×2400 at 420 dpi, 100% text,
  4×5 Home. Nova 9.0.1 Prime (90100) and signed Vesna
  v0.4.66 (71) started the RTL run with a single-page
  Files → Gmail → Photos folder. Nova used the physical left
  edge to put Files on page two. v0.4.66 stayed on page one
  and extracted it into the same screen cell there.
  Nova's grid was its default 4×4; see OBS-VESNA-107.
- Upgraded in place to signed v0.4.67 (72).
  [Release/tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.67)
  `4c3ee82a5b08ef2df1c5b1e2a0325c12e1bce67b`; APK SHA-256
  `a52594cc9cf21474f00fbf32735ff08e1b43f8667227d995bb901c8d37d7b9ea`,
  with the same verified v2 signer as v0.4.66.
- In actual `ar-EG`, the held left edge now showed a blank
  successor. Cancel and a release over the dock reopened
  the original ordered folder and kept one page. Valid drop
  placed Files in the selected bottom-left cell of page two.
  Gmail → Photos remained in the original folder cell.
- Both page layouts, member order and dock survived cold
  restart. Dropping Gmail onto Files on the now-existing
  neighbor reopened the unchanged folder and moved nothing.
- In a separate `en-US` two-member Gmail → Photos fixture,
  the right edge previewed page two; cancel kept the exact
  order and one page. Valid drop placed Gmail bottom-right
  on page two, leaving Photos in the former folder cell.
  Both placements and the dock survived restart, matching
  Nova's LTR result from OBS-VESNA-100.
- Restored original locale, grid, layouts and docks; kept
  the signed v0.4.67 update. Keyboard, compact screens and
  the page cap were not exercised in this pass.
  Evidence: `EVI-VESNA-003/parity101-*`, `release-0.4.67/`.
  [Independent verification in #160](https://github.com/vladon/vesnalauncher/issues/160#issuecomment-7097791450).

## OBS-VESNA-106 — Signed whole-folder drag to an existing page

- Android 15 research AVD, `en-US`, 1080×2400 px at 420 dpi,
  100% text. Both launchers used a real 4×5 grid, confirmed
  on Nova's workspace (353 px rows). Page one held a closed
  folder named **Work** (Gmail → Photos) at top-right; page
  two held Files at bottom-left with a free cell beside it.
- v0.4.67 (71) kept page one visible while the folder was
  held at the right edge, and the drop landed on page one.
  Nova 9.0.1 Prime (90100) showed page two while held and
  placed the folder beside Files with name and order intact.
  That placement and the dock survived a launcher restart.
- In-place upgrade to published signed v0.4.68 (73).
  [Release/tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.68)
  `6bb25b6e86cf91382e554e7d36aa571f7323310b`, APK SHA-256
  `1e418386bb72aa5f7cfa56ade7616f08529d316e92ecc6047c379e9563be0fa6`,
  with the same verified v2 signer as v0.4.67.
- On v0.4.68 the held folder showed page two. Cancel and a
  release onto Files each kept every page and the dock
  exactly. A valid drop put **Work** beside Files with
  Gmail → Photos unchanged, and page one lost the folder.
  All of this survived process restart. An outward drag from
  the last page added nothing, and a left-edge drag back
  returned the folder to its original cell.
- After switching the system to `ar-EG`, cancel was again
  exact and the physical left edge moved **Work** beside the
  mirrored Files cell on page two, with the same order after
  restart.
- Nova in the same fixture: a cancelled cross-page drag left
  Nova on the previewed neighbor while the folder kept its
  source cell, and dropping the folder onto an occupied cell
  pushed the occupant (Nova Settings) to the next free cell
  instead of refusing. A short drag along the top row to
  x=1058 did not switch pages in Nova; moving lower first did.
- Reverted the grid and restored every layout through the
  public UI, checked against the pre-test captures. The
  original snapshot could not be loaded under the current
  emulator renderer. Evidence: `EVI-VESNA-003/parity106-*`,
  `release-0.4.68/`.
  [Independent verification in #163](https://github.com/vladon/vesnalauncher/issues/163#issuecomment-7101663076).

## OBS-VESNA-107 — Correction: Nova grid in earlier runs

- Several earlier entries describe Nova 9.0.1 Prime (90100)
  as using a 4×5 grid. The Desktop grid dialog did show 4×5
  after the step, but the saved captures prove the workspace
  kept its default four rows: item boxes were 441 px tall, as
  in the 4×4 layout. A real five-row grid gives 353 px rows,
  as in OBS-VESNA-087 and 090 and again in OBS-VESNA-106.
- Affected: OBS-VESNA-098, 099, 100, 101, 103, 104 and 105.
  OBS-VESNA-087, 090 and 091 used a real 4×5 Nova grid.
  Vesna was 4×5 throughout. The compared cells were the same
  screen cells (top-right folder or pin, bottom-left or
  bottom-right targets, the adjacent cell), so the recorded
  behaviors are not withdrawn; "matched 4×5" overstated the
  setup for Nova. Why the dialog change did not reach the
  workspace was not determined.
- Correction comments were left in #153, #151, #132, #160
  and #163. Later runs confirm the grid from the workspace
  geometry after OK and after a launcher restart.
- Evidence: box heights in `EVI-VESNA-003/parity95-*`,
  `parity96-*`, `parity97-*`, `parity98-*`, `parity100-*`
  and `parity101-*`, versus `parity86-*`, `parity88-*`,
  `parity89-*` and `parity106-*`.

## OBS-VESNA-108 — Icon pack fallback and removal in Nova

- Android 15 research AVD, `en-US`, Nova 9.0.1 Prime (90100)
  with official Arcticons Black 15.4.7 (1580) installed and
  selected as the Icon theme. Signed Vesna v0.4.68 (73) was
  present and still offers no pack selector (OBS-VESNA-095).
- Apps covered by the pack showed its artwork in the drawer,
  on Home and in the dock. **Vesna Launcher**, which the pack
  does not cover, kept its own full-colour icon in all three
  places: its centre pixel stayed green on Home and white in
  the dock while neighbouring icons were dark pack artwork.
  The drawer's app-action chips (Gmail's Compose and the Nova
  Settings entry) also kept their original artwork.
- After uninstalling the pack while it was selected, Nova
  kept the drawn pack icons on Home and in the dock until its
  process restarted. After the restart every surface showed
  the apps' normal artwork. The **Icon theme** row still named
  the removed pack; the chooser offered only **System**, and
  choosing it cleared the name.
- These are reference facts for #157's decision on unmatched
  icons and removed packs, not a Vesna comparison. Restored
  through the loadable baseline snapshot and re-checked both
  layouts, both docks and the System theme.
  Evidence: `EVI-VESNA-003/parity107-*`.
  [Follow-up in #157](https://github.com/vladon/vesnalauncher/issues/157#issuecomment-7102057099).

## OBS-VESNA-109 — Whole folder dragged past the last page

- Android 15 research AVD, `en-US`, real 4×5 grids (Nova's
  row height checked on the workspace). Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.68 (73), each with a single
  Home page holding one closed Gmail → Photos folder at
  top-right.
- Holding the whole folder at the physical right edge in Nova
  showed a blank second page with the add-page **+**.
  Releasing at the top-right coordinates placed the folder on
  the new page two; the other pin stayed on page one. Both
  pages survived a launcher restart.
- In Vesna, page one stayed visible while the folder was held.
  Releasing kept the folder in its original cell on the single
  page, with every other pin and the dock unchanged. PR #164
  deliberately excluded page creation for whole folders.
- Cancel and the page cap were not exercised for this case.
  Restored through the loadable baseline snapshot and re-checked
  both layouts, both docks and the 4×4 Nova grid.
  Evidence: `EVI-VESNA-003/parity109-*`.
  [Issue #167](https://github.com/vladon/vesnalauncher/issues/167).

## OBS-VESNA-110 — Drops onto occupied cells

- Android 15 research AVD, `en-US`, real 4×5 grids (Nova's
  row height checked on the workspace). Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.68 (73).
- **App onto an app, same page:** both created a two-app
  folder at the target cell (Vesna: Drive onto Files; Nova:
  Photos onto Gmail).
- **App onto an app, another page:** Drive was dragged from
  page one to the right edge and released on Files on page
  two. Nova created a folder with Drive and Files at the
  Files cell, and page one lost Drive. Vesna previewed page
  two while held but created nothing: Drive stayed in its
  original cell and both pages were unchanged.
- **Closed folder onto an app, same page:** Nova placed the
  folder in the occupied cell and moved the app to the free
  cell the folder had left. Vesna refused; folder, app and
  dock stayed exactly as before. The cross-page variant
  behaved the same way in OBS-VESNA-106.
- The two refusals are what #139 and #163 specified, so they
  are scope questions rather than regressions. Restart
  persistence of Nova's cross-page folder was not exercised.
  Restored through the loadable baseline snapshot and
  re-checked both layouts, both docks and the 4×4 Nova grid.
  Evidence: `EVI-VESNA-003/parity110-*`.
  [Issue #168](https://github.com/vladon/vesnalauncher/issues/168)
  and [#169](https://github.com/vladon/vesnalauncher/issues/169).

## OBS-VESNA-111 — Shortcut dropped onto a folder on another page

- Same Android 15 research AVD, real 4×5 grids, Nova 9.0.1
  Prime (90100) and signed Vesna v0.4.68 (73). Page two held
  a closed folder with Drive and Files at top-left; page one
  held Photos.
- Photos was dragged from page one to the right edge and
  released on the folder.
- Nova added Photos as the third member and opened the folder
  with Files, Drive and Photos in that order; page one lost
  Photos and the dock was unchanged.
- Vesna showed page two while Photos was held, then refused:
  it returned to page one, Photos stayed in its cell, and the
  folder kept its two members.
- On the same page Vesna does add a dropped app to a folder
  (OBS-VESNA-097). Restored through the loadable baseline
  snapshot and re-checked both layouts, both docks and the
  4×4 Nova grid. Evidence: `EVI-VESNA-003/parity111-*`.
  [New fact in #168](https://github.com/vladon/vesnalauncher/issues/168#issuecomment-7106555120).

## OBS-VESNA-112 — Slow upward swipe on signed v0.4.68

- Android 15 research AVD, `en-US`, gesture navigation,
  1080×2400 px at 420 dpi. Nova 9.0.1 Prime (90100) and
  signed Vesna v0.4.68 (73). Both started with the drawer
  closed from the same two empty bottom-row cells; each
  swipe was one continuous gesture of 1100 px or 400 px,
  repeated from both cells.
- **1100 px in 500, 665, 800 or 925 ms:** Vesna opened the
  workspace menu in 11 of 11 trials and never the drawer.
  Nova opened the drawer in 11 of 11.
- **400 px in 800 ms:** Vesna opened the menu in 3 of 3;
  Nova opened neither surface in 3 of 3.
- **Controls:** the long swipe in 300 ms opened the drawer
  for Vesna (2 of 2) and for Nova (7 of 8). At 390 ms Nova
  opened it in 3 of 4, and each miss opened nothing. The
  short swipe in 150 ms opened the drawer for Vesna (2 of 2)
  and nothing for Nova (3 of 3). A stationary hold opened the
  workspace menu in Vesna and the Widgets sheet in Nova.
- This is NT-GESTURE-03 again, last recorded on v0.4.16
  (OBS-VESNA-014). The slow swipes pass touch slop in their
  first frames, so movement should cancel the pending long
  press. The timings describe the repro, not product
  thresholds. No setting was changed.
  Evidence: `EVI-VESNA-003/parity112-*`.
  [Issue #170](https://github.com/vladon/vesnalauncher/issues/170).

## OBS-VESNA-113 — Uninstalled app with three pins

- Android 15 research AVD, `en-US`. Nova 9.0.1 Prime (90100)
  and signed Vesna v0.4.68 (73). Official Arcticons Black
  15.4.7 (1580) was installed and pinned three times in each
  launcher: on Home, in the dock and inside a two-app folder.
- Right after uninstalling, both launchers had removed all
  three pins. The folder kept its other two members in their
  cells, every other pin and dock slot was unchanged, and the
  app no longer appeared in the drawer. A launcher restart
  changed nothing.
- Side facts from building the fixture. With its four dock
  slots full, Vesna's **Add to dock** added nothing and showed
  the toast **The dock is full**; after one pin was removed it
  added the app in the free slot. Nova, with five dock pins,
  put a sixth app dropped from the drawer on a second dock
  page, and a swipe across the dock returned to the first page.
- In Nova a drop from the drawer onto a folder displaced the
  folder instead of adding the app; dragging an existing Home
  pin onto the folder added it.
- Restored through the loadable baseline snapshot and
  re-checked both layouts, both docks and the 4×4 Nova grid.
  Evidence: `EVI-VESNA-003/parity114-*`.
  [Dock facts in #115](https://github.com/vladon/vesnalauncher/issues/115#issuecomment-7107839244)
  and [unavailable-shortcut input in #116](https://github.com/vladon/vesnalauncher/issues/116#issuecomment-7107839768).

## OBS-VESNA-114 — Signed whole-folder page append

- Android 15 research AVD, real 4×5 grids, 1080×2400 px at
  420 dpi, 100% text. In-place upgrade from signed v0.4.68 to
  published signed v0.4.69 (74).
  [Release/tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.69)
  `2b2bcc0deb5580423cdafa9a4c247e4b0c6fe213`, APK SHA-256
  `e27b180b371a1603b2b51a046736dcd7b41c6a372ad340432ea7fad5dc5c6d1e`,
  with the same verified v2 signer as v0.4.68.
- **en-US:** a closed folder named **Work** (Gmail → Photos) was
  the test item on a single Home page. Held at the right edge,
  it showed a blank second page. Cancel and a release over the
  dock left one page and the exact layout. A valid release
  created page two with **Work** in the same cell; page one
  lost only the folder, and the name and member order were
  intact.
- Dragging the folder back through the left edge returned it
  to its original cell on page one and left page two empty, so
  the existing-neighbor route still works.
- **System `ar-EG`, RTL:** cancel at the physical left edge was
  exact. A valid release created page three with **Work** in
  the same physical cell and the same order.
- Both results were unchanged after a process restart. Nova
  9.0.1 Prime (90100) created a page in both directions as
  well, with the folder at the same coordinates (LTR in
  OBS-VESNA-109).
- The maintainer had closed #167 before this check. The
  eight-page cap and layout lock were not exercised.
  Reverted the locale and grid through the baseline snapshot,
  reinstalled v0.4.69 over the original state, and saved that
  state as the new loadable baseline.
  Evidence: `EVI-VESNA-003/parity115-*`, `release-0.4.69/`.
  [Independent verification in #167](https://github.com/vladon/vesnalauncher/issues/167#issuecomment-7108341615).

## OBS-VESNA-115 — Regressions on v0.4.69 and reinstall

- Android 15 research AVD, `en-US`, published signed Vesna
  v0.4.69 (74) and Nova 9.0.1 Prime (90100). Each open defect
  was replayed once on the new build.
- **Slow upward swipe (#170):** still reproduces. On the
  1100 px path the workspace menu opened in 3 of 3 trials at
  665 ms and in 1 of 1 at 925 ms. Added for symmetry with
  Nova, 390 ms opened the drawer in 3 of 3, as did the 300 ms
  control (1 of 1). On this path the menu appears from
  somewhere between 390 and 665 ms.
- **Shortcut onto an app on another page (#168):** still
  refused. Drive stayed in its original cell and both pages
  were unchanged.
- **Reinstall after uninstall:** with the app pinned on Home
  and in the dock, uninstalling removed both pins in each
  launcher, as in OBS-VESNA-113. Reinstalling the same APK
  did not bring either pin back, neither at once nor after a
  launcher restart. An unavailable shortcut therefore only
  comes from a saved layout.
- Restored through the loadable baseline snapshot and
  re-checked both layouts, both docks and the 4×4 Nova grid.
  Evidence: `EVI-VESNA-003/parity116-*`.
  [#170](https://github.com/vladon/vesnalauncher/issues/170#issuecomment-7108816589),
  [#168](https://github.com/vladon/vesnalauncher/issues/168#issuecomment-7108817240)
  and [#116](https://github.com/vladon/vesnalauncher/issues/116#issuecomment-7108817872).

## OBS-VESNA-116 — Home label typography in Nova

- Android 15 research AVD, `en-US`, dark wallpaper, 1080×2400
  px at 420 dpi. Nova 9.0.1 Prime (90100) and signed Vesna
  v0.4.69 (73). The measured label was Nova Settings; its ink
  was 184 px wide before any change.
- **Nova, Home screen → Label:** **Size** is a six-step slider
  (158 px at the smallest step). **Font** offers Normal,
  Medium, Condensed (the default) and Light; Normal measured
  176 px at the smallest size. At the largest size with
  Normal the label was 216 px and was cut to "Nova Setti…",
  because **Single line** was on. **Shadow** and
  **Single line** are separate checkboxes. Icons did not
  change.
- **Nova, Style → Home screen → Text:** five tone swatches, a
  custom color option and a **Minimum contrast** slider
  (40Δ by default). The fifth tone turned the label ink from
  white to gray (255,255,255 → 145,145,145).
- **Vesna:** Settings search for `font`, `shadow`, `text size`
  and `text color` returned **No settings found**. Searching
  for `label` or `name` finds only the show/hide switches.
- Every Nova change was restored. The check returned to the
  first tone, Minimum contrast stayed 40Δ, and the Home
  screen was pixel-identical to the pre-test capture.
  Evidence: `EVI-VESNA-003/parity117-*`.
  [Issue #173](https://github.com/vladon/vesnalauncher/issues/173)
  and [text tones in #155](https://github.com/vladon/vesnalauncher/issues/155#issuecomment-7109519114).

## OBS-VESNA-117 — Background controls and transparency

- Android 15 research AVD, `en-US`. Nova 9.0.1 Prime (90100)
  and signed Vesna v0.4.70 (75). No setting was changed in
  Nova; only its settings pages were read.
- **Nova app drawer surface:** Style → App drawer → Surface
  shows a grid of system-palette tones and a grid of opaque
  **Fixed colors**, with separate Surface, Text and Accent
  tabs. That page has no transparency control.
- **Nova dock background:** Home screen → Dock → Dock
  background has an on/off switch, **Draw behind navigation
  bar**, **Padding**, and a corner-radius slider with a shape
  dropdown for each corner. The page ends there.
- **Vesna:** Settings search for `transparent`, `opacity`,
  `dock background`, `corner`, `radius`, `animation` and
  `transition` returned **No settings found**.
- Transparency is therefore not a confirmed difference:
  neither launcher offered a control in the explored pages.
  The dock background shape is a Nova-only control, left as a
  reference fact in #115. Nova's transition and animation
  rows were only seen, not exercised.
- Both Home layouts were unchanged afterwards.
  Evidence: `EVI-VESNA-003/parity118-*`.
  [Dock background fact in #115](https://github.com/vladon/vesnalauncher/issues/115#issuecomment-7110009865).

## OBS-VESNA-118 — Signed v0.4.70 slow upward swipe

- Android 15 research AVD, `en-US`, gesture navigation,
  1080×2400 px at 420 dpi. In-place upgrade from signed
  v0.4.69 to published signed v0.4.70 (75).
  [Release/tag](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.70)
  `013cef2924a3a47ec0c9c13d0f4be180a9ef5883`, APK SHA-256
  `dedcc3a0a7a651991a6b01327c8ba1d7bd3f64e9065bb5b24d2d7a6803a539c5`,
  with the same verified v2 signer as v0.4.69.
- Same trajectories and starting cells as OBS-VESNA-112; each
  was repeated from both empty bottom-row cells.
- **1100 px in 500, 665, 800 or 925 ms:** the drawer opened in
  16 of 16 trials and the workspace menu never appeared. On
  v0.4.68 and v0.4.69 the menu had opened in every slow trial.
- **1100 px in 300 or 390 ms:** the drawer opened in 8 of 8
  trials.
- **400 px in 800 ms:** neither surface opened, in 4 of 4
  trials. **400 px in 150 ms:** the drawer opened in 2 of 2.
- **Stationary hold on an empty cell:** the workspace menu
  opened in 2 of 2 trials.
- **Tile long-press:** a plain hold on a Home shortcut still
  opened its own menu. A hold with the finger drifting 6–18 px
  also opened the shortcut menu and did not move the tile.
- Every criterion of AT-GESTURE-112.5 passed for the tested
  paths. Two-finger gestures and other screen sizes were not
  exercised. The maintainer's issue was still open at the
  time of this check. No layout changed; v0.4.70 was kept and
  saved as the new loadable baseline.
  Evidence: `EVI-VESNA-003/parity119-*`, `release-0.4.70/`.
  [Independent verification in #170](https://github.com/vladon/vesnalauncher/issues/170#issuecomment-7110009227).

## OBS-VESNA-119 — Page looping and page indicator

- Android 15 research AVD, `en-US`, two Home pages in each
  launcher with a single marker shortcut on the second page.
  Nova 9.0.1 Prime (90100) and signed Vesna v0.4.70 (75).
- **Outward swipes by default:** in both launchers a swipe
  away from the other page stayed on the same page, from the
  first page and from the last.
- **Nova, Home screen → Infinite scroll:** after switching it
  on, the outward swipe from the first page went to the last,
  and the outward swipe from the last page returned to the
  first. After switching it off again, the swipe stayed put.
- **Nova, Home screen → Page indicator:** the options are
  None, CIRCLE, DOT and LINE, with LINE selected by default.
  Right after a page swipe, LINE showed a thin line above the
  dock and None showed nothing.
- **Vesna:** the counter **Home page 1 of 2** or **Home page
  2 of 2**, with Previous and Next buttons, is always shown.
  Settings search for `infinite`, `indicator` and `loop`
  returned **No settings found**.
- Nova's transition and animation rows were only seen, not
  exercised. Restored through the loadable baseline snapshot:
  one page per launcher, Infinite scroll off, Page indicator
  LINE, both original layouts.
  Evidence: `EVI-VESNA-003/parity120-*`.
  [Issue #174](https://github.com/vladon/vesnalauncher/issues/174).

## OBS-VESNA-120 — Layout lock, page cap and emptied pages

- Android 15 research AVD, `en-US`, signed Vesna
  v0.4.70 (75) on a 4×5 grid and Nova 9.0.1 Prime
  (90100) on its default 4×4 grid. Each launcher
  had one closed folder that held Gmail → Photos.
  This closes the two acceptance points of #167
  that the earlier pass left open.
- **Vesna, layout lock on** (Settings › Home screen ›
  Lock workspace layout): the long-press on the
  closed folder showed **Workspace layout is
  locked**. The folder did not lift, the right edge
  previewed no page, and a release in the same cell
  or over an empty cell left the single page and
  every pin unchanged. With the lock off, the same
  hold showed **Home page 2 of 2**.
- **Vesna, page creation and cap:** seven
  consecutive outer-edge drops each showed
  **Home page n+1 of n+1** while held and moved the
  folder to the same cell of the new page. At
  **Home page 8 of 8** the outer edge previewed
  nothing, **Add home page** was absent from Home
  options, and the left edge still showed **Home
  page 7 of 8**. A cold restart kept the eight
  pages. A left-edge drag then moved the folder to
  the same cell on page 7.
- **Vesna, emptied pages:** pages 2 to 7 stayed in
  place as empty pages, also after the restart, and
  so did page 8 after the drag to page 7. Home
  options offered **Remove empty page** on them.
- **Nova, layout lock on** (Settings → Home screen
  → Advanced → Lock layout): the long-press opened a
  **Home screen is locked** sheet with a padlock and
  **Long press the padlock to allow changes to the
  home screen**, plus an **Automatically relock?**
  switch that was on. The folder did not move. The
  padlock was not pressed. A drag with a downward
  component while the sheet was up left the system
  notification shade open; the cause was not
  followed up.
- **Nova, page creation:** unlocked, eight
  consecutive outer-edge drops each showed the
  blank page and created a new page with the folder
  in the same cell. Nova has no eight-page cap on
  this path, as with shortcuts in 101.
- **Nova, emptied pages:** each page the folder
  left disappeared at once. After the eight drops
  two pages were left, and after a drag back to the
  first page the second page was gone.
- The folder kept its members in both launchers.
  Restored through the loadable baseline snapshot
  and checked both lock switches against their
  original frames.
- Evidence: `EVI-VESNA-003/parity121-*`.
  [#167 verification](https://github.com/vladon/vesnalauncher/issues/167#issuecomment-7111561732),
  [decision on emptied pages #176](https://github.com/vladon/vesnalauncher/issues/176),
  [unlock from the locked message #177](https://github.com/vladon/vesnalauncher/issues/177).

## OBS-VESNA-121 — Signed v0.4.71 keyboard on drawer open

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.71 (76), tag at PR #175 merge
  `a9708473331d374712df1f14bb27cb03a279ecc5`, APK
  SHA-256
  `84247477f27a6f5c9c3ecd6ecb1c920bede532e8e45d59da7176e1f2c70ea774`,
  with the same verified v2 signer as v0.4.70. It
  was installed in place over the restored original
  state, and both original layouts survived the
  upgrade. Nova 9.0.1 Prime (90100) is unchanged.
- **New setting:** Settings search for `keyboard`
  found **Vesna settings › App drawer › Show keyboard
  on open** ("Focus search and open the keyboard
  each time the app drawer opens.") under a
  **Search match** band. It was off by default.
- **Off:** an upward swipe on the workspace and the
  **Open app drawer** button both opened the drawer
  with the keyboard hidden and the search field
  unfocused.
- **On:** both entry points opened the drawer with
  the search field focused and the keyboard shown.
  Typing `se` left Settings and Voice Search. Back
  hid the keyboard first and closed the drawer
  second, with and without a typed query. The
  setting and the behaviour survived a force-stop.
- **Nova:** Settings → App drawer → **Show
  Keyboard** ("Immediately show keyboard when the
  drawer is opened") was on by default here. With
  it on, the swipe opened focused search with the
  keyboard, and Back acted the same way with an
  empty query. With it off, the swipe opened the
  drawer with the keyboard hidden and search
  unfocused.
- The two launchers differ only in the default:
  off in Vesna, on in Nova on this AVD.
- Not tested: an open drawer across recreation,
  Russian strings, Dark and compact RTL, and
  Nova's frequent-app predictions, which stay
  deferred by decision.
- Restored: the Vesna switch is pixel-identical to
  its default frame and Nova's to its pre-test
  frame. Saved `baseline_research_0.4.71`, proved
  that it loads, and deleted the 0.4.70 baseline.
  Evidence: `EVI-VESNA-003/parity122-*`,
  `release-0.4.71/`.
  [Independent verification in #112](https://github.com/vladon/vesnalauncher/issues/112#issuecomment-7111954487).

## OBS-VESNA-122 — Transition effect, wallpaper scrolling and a v0.4.71 regression check

- Android 15 research AVD, `en-US`, signed Vesna
  v0.4.71 (76) and Nova 9.0.1 Prime (90100)
  on its default 4×4 grid. Two Home pages in
  each launcher; the second one was blank in
  Vesna, which shows **Open Home options to
  customize this page** on it. Screen recordings
  were taken with `screenrecord` during the
  swipe.
- **Regression of #170 on v0.4.71,** whose only
  change touched the code that opens the drawer:
  1100 px swipes in 925 ms and in 665 ms, from
  both empty bottom-row cells, opened the drawer
  in 4 of 4 trials. 400 px in 800 ms opened
  neither surface, and a stationary hold opened
  the workspace menu.
- **Nova, page turn:** with the default effect
  the pages slide for about half a second. In a
  held 700 px drag the neighbouring page had
  already slid in by about 610 px. Settings →
  Home screen → **Transition effect** offers
  None, Simple (the default), Cube, Card stack,
  Tablet, Revolving door, Flip, Flip vertical and
  In and out. In recordings Cube turned the
  pages in perspective, and None gave a short
  slide with a still wallpaper. Returned to
  Simple and checked the radio button.
- **Vesna, page turn:** the page content does
  not follow the finger. After the same 700 px
  drag, still held, the page was unshifted and
  only the page indicator had moved. On release
  the next page appeared in a single frame; two
  recordings show no frame in between. Settings
  search for `transition`, `animation` and
  `effect` returned **No settings found**.
- **Nova, wallpaper:** with **Wallpaper
  scrolling** on, the default, the wallpaper on
  page 2 is shifted by **593 px** against page 1;
  two bands without icons match exactly at that
  shift. The options are On, Off and Reverse;
  with Off both pages show it at the same
  position. Returned to On; the row is
  pixel-identical to its pre-test frame.
- **Vesna, wallpaper:** the same position on
  both pages. The side margins, the band above
  the page controls and the dock area are
  pixel-identical. Settings search for
  `wallpaper` and `scroll` returned **No settings
  found**.
- Evidence: `EVI-VESNA-003/parity123-*`.
  [Transition effect #180](https://github.com/vladon/vesnalauncher/issues/180),
  [wallpaper scrolling #181](https://github.com/vladon/vesnalauncher/issues/181),
  [regression note in #170](https://github.com/vladon/vesnalauncher/issues/170#issuecomment-7112897485).

## OBS-VESNA-123 — Outward swipe on the first page opens Nova's drawer

- Same AVD, versions and settings as 122.
  Swipes started on empty cells or on a
  shortcut and ran for 600 to 700 px in 460 ms
  or 150 ms.
- **Nova:** on the first page a rightward swipe
  opens the app drawer, which slides in from the
  left while the page stays in place: 5 of 5
  trials with two pages and 2 of 2 with one
  page, including the trajectory used in 119. On
  the last page a leftward swipe did nothing, in
  2 of 2 trials. A leftward swipe inside the open
  drawer closed it.
- **Vesna:** on the first page a rightward swipe
  did nothing in 5 of 5 trials, with two pages
  and with one page, from empty cells and from
  the Settings shortcut. On the last page a
  leftward swipe did nothing, in 2 of 2 trials.
- **Errata for 119:** that pass read only the
  workspace nodes, which the dump also lists
  behind an open drawer. Its saved dump lists
  the drawer's nodes, so its first-page result
  for Nova is incomplete: the page did not
  wrap, but the drawer had opened. The looping
  and indicator results stand, and the fact was
  added to #174.
- Nova's gesture bindings on this AVD, read in
  Settings → Gestures & inputs: Home button →
  Nova Search, Swipe up → App drawer, Swipe down
  → Expand notifications, Two finger swipe up →
  Nova Settings, Two finger swipe down → Nova
  Search, Pinch in → Desktop previews, Pinch out
  → Recent apps; the rest is None, including
  Swipe left and Swipe right.
- The HOME intent returns Nova to its first
  page, so a helper that expects to stay on
  another page has to move there again.
- Restored both layouts through the baseline
  snapshot. Evidence: `EVI-VESNA-003/parity123-*`.
  [Issue #179](https://github.com/vladon/vesnalauncher/issues/179),
  [comment in #174](https://github.com/vladon/vesnalauncher/issues/174#issuecomment-7112896874).

## OBS-VESNA-124 — Signed v0.4.72 cross-page folder drops

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.72 (77), tag at PR #178
  merge `23caa4ee9d351730b718b203434ecae3675edcd3`,
  APK SHA-256
  `d872d81164f5a7792b3f9416721fa97c65f0d6c4547d07019364072ba28a3866`,
  with the same verified v2 signer as v0.4.71.
  Installed in place over the restored original
  state; both original layouts survived the
  upgrade. Nova 9.0.1 Prime (90100) was not
  re-run: its results are in 110/111 and the
  version is unchanged.
- **Empty-cell control:** Files dragged from
  page 1 through the right edge landed in the
  chosen top-left cell of page 2.
- **App onto an app:** Drive from page 1 was
  held at the right edge until **Home page 2 of
  2** appeared, then released on **Files**. A
  folder was created in the Files cell with
  Files, Drive in that order, and page 1 lost
  Drive.
- **App onto a folder:** Photos from page 1 was
  released on that closed folder and became the
  third member after Files and Drive.
- **Cancel and invalid release:** Android
  CANCEL and a release over the dock on the
  previewed page each returned to page 1 with
  Contacts in its cell and both pages unchanged.
- **Restart:** after a force-stop and relaunch
  the folder still held Files, Drive, Photos.
  The other pins and the dock were unchanged.
- **Regressions on the same build:** a closed
  folder dragged from page 2 onto an occupied
  cell of page 1 is still refused, and the
  folder stays on page 2 (#169 path). A closed
  folder dragged past the outer edge of the
  last page still created page 3 with the folder
  in the same cell (#167).
- **Remaining difference:** after the cross-page
  drop onto a folder Nova opens the folder;
  Vesna leaves it closed.
- Restored and installed again on the original
  state. Saved `baseline_research_0.4.72`,
  proved that it loads, and deleted the 0.4.71
  baseline. Evidence: `EVI-VESNA-003/parity124-*`,
  `release-0.4.72/`.
  [Independent verification in #168](https://github.com/vladon/vesnalauncher/issues/168#issuecomment-7113172553).

## OBS-VESNA-125 — Two-finger gestures and page management

- Android 15 research AVD, `en-US`, gesture
  navigation, default settings. Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.72 (77). Vesna
  v0.4.73 was published during this run; its
  single commit touches only the icon sizes.
- **Two-finger input:** the AVD image is a
  userdebug build, so `adb root` allowed writing
  to the first `virtio_input_multi_touch` device.
  Each SYN batch was written with one `printf`
  to the node, as 24-byte input_event records. A
  kernel event log showed gestures of 0.19 to
  0.45 s, and the pointer-location overlay showed
  two fingers at the intended coordinates.
  `adb root` was undone afterwards.
- **Nova, one finger:** a swipe down on an empty
  cell opened the notification shade. A double
  tap did nothing.
- **Nova, two fingers:** a swipe up opened Nova
  Settings. Fingers moving apart, bound to Recent
  apps, opened the **Enable Accessibility
  Service** dialog; it was cancelled. Fingers
  moving together, bound to Desktop previews,
  opened the same customize screen as a
  long-press, with the Widgets sheet. No page
  overview appeared in seven trials, horizontal
  and diagonal, lasting 0.22 to 0.34 s, with one
  page and with two. A two-finger tap did
  nothing. The long-press timeout on this AVD is
  400 ms, so the fastest trial ran under it.
- **Vesna:** a swipe down, a double tap, a
  two-finger swipe up and both pinch directions
  did nothing. Settings search for `gesture` and
  `swipe` returned **No settings found**.
- **Re-checked on signed v0.4.73 (78)** with
  three pages, a marker on the middle one: the
  pinch-in and a 600 px two-finger swipe stayed
  on the middle page, while the same 600 px
  swipe with one finger reached the next page.
  Two-finger input is ignored rather than
  treated as a one-finger swipe. **Go to
  page…**, the Home options entries and **Move
  to position 3** behaved as above on the new
  build.
- **Nova, edit mode:** the house button at the
  top of each page is outlined on ordinary pages
  and filled on the Home page. After a tap on
  page 2, Nova started on page 2 after a
  restart; a tap on page 1 restored the old
  start page. A swipe past the last page shows a
  **+** button. Tapping it added a blank page
  that was still there after a restart. No
  control to remove a blank page was found in
  edit mode.
- **Vesna pages:** **Add home page** creates the
  next page and selects it. **Go to page…**
  lists Page 1 to N, and choosing one shows it.
  **Reorder this page…** offers **Move to
  position** one step away. Page 1 has no
  reorder entry, and page 2 cannot move to
  position 1, so the first page is always the
  main one.
- **Helper pitfall:** on Nova's main page a
  second HOME intent opens Nova Search, as the
  Home button binding says. A helper that sends
  it after a restart has to press Back.
- Restored through the baseline snapshot.
  Evidence: `EVI-VESNA-003/parity125-*`.
  [Gestures #183](https://github.com/vladon/vesnalauncher/issues/183),
  [main page #184](https://github.com/vladon/vesnalauncher/issues/184).

## OBS-VESNA-126 — Signed v0.4.73 separate icon sizes

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.73 (78), tag at PR #182
  merge `00d7f63075b6594cfe846ae99695fd7355ed6e2a`,
  APK SHA-256
  `470a901cb59bf29348e3d211d175a6888fbc9aa2c1d1a5bf4ec1cd0e173d50ed`,
  with the same verified v2 signer as v0.4.72.
  Installed in place over the restored original
  state; both original layouts survived the
  upgrade. Nova 9.0.1 Prime (90100) was not
  re-run: its sizes are in 080 and the version is
  unchanged.
- **Settings:** Home screen → **Home icon size**
  ("App and folder artwork on Home. Cells, labels
  and shortcuts stay where they are.") is a
  six-step slider from 80% to 130%, 100% by
  default. App drawer → **Match Home icon size**
  ("The drawer uses the Home icon size. Turn off
  to choose its own size.") is on by default, and
  **Drawer icon size** ("App artwork in the
  drawer, kept for when it stops matching
  Home.") is disabled while matching. Settings
  search for `icon` found all three.
- Artwork was measured from screenshots as the
  bounding box inside a cell:

| State | Home artwork | Drawer grid |
|---|---|---|
| Default: Home 100%, Match on | 126 px | 126 px in 238 × 214 px tiles |
| Home 130%, Match on | 164 px | 164 px in 238 × 252 px tiles |
| Match off, drawer 80% | 164 px | 101 px in 238 × 214 px tiles |
| Home 110%, Match off | 139 px | 101 px |
| Match on again | 139 px | 139 px; the disabled slider still showed 80% |
| Match off again | 139 px | 101 px |
| After force-stop and relaunch | 139 px | 101 px |

- Home cells kept their 239 × 339 px bounds and
  the dock its 126 px artwork in every state; the
  whole dock band is pixel-identical between the
  100 %, 110 % and 130 % frames. The
  label sits lower under a larger artwork. The
  drawer tile height follows the artwork above
  100%; the release note does not mention this.
- Not exercised: the vertical list and
  horizontal pages layouts of the drawer, the
  other slider steps, and Dark or compact RTL.
- Restored Home 100%, drawer 100% and Match on;
  the Home frame equals the default frame. Saved
  `baseline_research_0.4.73`, proved that it
  loads, and deleted the 0.4.72 baseline.
  Evidence: `EVI-VESNA-003/parity126-*`,
  `release-0.4.73/`.
  [Independent verification in #146](https://github.com/vladon/vesnalauncher/issues/146#issuecomment-7114696573).

## OBS-VESNA-127 — Persistent search bar on Home

- Android 15 research AVD, `en-US`, gesture
  navigation, default settings. Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.73 (78) on a
  single Home page each.
- **Nova:** the workspace shows a persistent
  search bar below the dock: **Nova Search** at
  the left and the Assistant at the right. Tapping
  it opens a full-height search overlay with a
  search field, a predicted shortcuts row, an app
  grid and category rows. Typing `cal` filtered
  the apps to Calendar and offered Calendar
  actions and integration, a calculator
  microresult, and web suggestions with Google,
  Play Store, Wikipedia, Google Maps and YouTube.
  The first typed query was intercepted by the
  system stylus-handwriting dialog; the retype
  after tapping the field is the recorded result.
- **Nova, settings:** Settings → Search has
  **Desktop search bar**, **Drawer search bar**
  and **Nova Now search bar** toggles. The Desktop
  search bar page offers Placement (**Dock
  (Below icons)**, the default; also None, Widget,
  Dock (Above icons) and Persistent), Colors,
  Transparency, Shadow, Corner radius, Logo,
  Additional Actions, Weather and the Assistant
  icon. Further rows cover Contact card view, API
  integrations, Web suggestions (Google), Search
  More providers (Google, Play Store, Wikipedia,
  Google Maps, Spotify, YouTube), Nova AI in
  search and folder and shortcut search. Nothing
  was changed.
- **Vesna:** no persistent search bar on the
  workspace: the bottom controls are **Home
  options**, the page controls and **Open app
  drawer**. Search lives only inside the drawer.
  Settings search for `bar` returned **No settings
  found**; `search` offered only drawer rows.
- Restored through the baseline snapshot.
  Evidence: `EVI-VESNA-003/parity128-*`.
  [Issue #186](https://github.com/vladon/vesnalauncher/issues/186).

## OBS-VESNA-128 — Signed v0.4.74 icon shape setting

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.74 (79), tag at PR #185
  merge `10eecf41c423e27e56d9e639645be79af71ec143`,
  APK SHA-256
  `0e5fe328093214733a477c30126d7f3d3ca5265fe118591cb13811f0644f3c32`,
  with the same verified v2 signer as v0.4.73.
  Installed in place over the restored original
  state; both original layouts survived the
  upgrade. Nova 9.0.1 Prime (90100) was not
  re-run: its icon-shape handling is in 079 and
  the version is unchanged.
- **Settings:** Vesna settings → Appearance →
  **Icon shape** ("Mask for adaptive app icons on
  Home, in the dock, in the app drawer, and in
  folders. Other icons and work badges stay as
  they are."), with **System (default)** selected
  by default and **Rounded square** as the other
  choice. Settings search for `shape` finds it.
- Verified crops of Gmail on Home, Calendar in
  the dock and Calendar in the vertical drawer
  grid: System shows the circular mask everywhere;
  Rounded square changes all three to a rounded
  square with the artwork content and the 126 px
  bounding box unchanged. Home cells and the dock
  kept their bounds. Folders were not checked.
- After force-stop and relaunch the rounded square
  was still applied (the Home and drawer crops
  pixel-identical to the pre-restart rounded
  frames). Back on System the three crops equal
  the default frames again; the small crop
  difference behind the icon is the wallpaper.
- Nova's Look & feel offers many icon shapes;
  Vesna implements the two approved choices.
- Restored System (default). Saved
  `baseline_research_0.4.74`, proved that it
  loads, and deleted the 0.4.73 baseline.
  Evidence: `EVI-VESNA-003/parity128-*`,
  `release-0.4.74/`.
  [Independent verification in #144](https://github.com/vladon/vesnalauncher/issues/144#issuecomment-7115689678).

## OBS-VESNA-129 — Dock item management on v0.4.74

- Android 15 research AVD, `en-US`. Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.74 (79); the two
  interim releases changed only icon sizes and
  shapes. Docks: Vesna Calendar, Camera, Chrome,
  Clock; Nova Phone, Messages, Maps, Chrome,
  Camera. This fills the DOCK-004 gap of the
  inventory.
- **Reorder by drag:** dropping a Vesna dock pin
  on an adjacent dock pin swapped the two
  (Camera and Calendar), as in 041 on v0.4.52.
  Dropping a Nova dock pin on another dock pin
  made a two-item dock folder (041); reordering
  Nova dock pins without overlap was not
  exercised.
- **Remove:** Vesna shows no dock-pin menu while
  the finger is down; after release the menu
  offers **Remove from dock** and **App info**.
  Remove from dock deleted the Calendar shortcut
  from the dock and from the launcher (it did not
  move to the workspace) and the dock compacted to
  three pins. Nova's menu opens while the finger
  is down and offers Remove, App info and Edit;
  Remove removed Camera and the dock compacted to
  four pins.
- **Add:** Vesna's drawer item menu offers Add to
  workspace, **Add to dock** and App info; Add to
  dock appended Drive to the dock's free last
  slot (the dock had three pins after the
  removal). Nova's fifth slot, freed by the
  removal, took a Home shortcut dropped onto it.
- A dock long-press in Nova opens its menu while
  the finger is still down; Vesna's menu appears
  only after release.
- Restart persistence of these changes was not
  checked. The dock-add toast at full capacity is
  recorded in 113.
- Restored through the baseline snapshot.
  Evidence: `EVI-VESNA-003/parity129-*`.

## OBS-VESNA-130 — Dock icon size on v0.4.75

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.75 (80), tag at PR #187
  merge `cdfefd3f3e5d4717cbf7b3565870a8514aad0027`,
  APK SHA-256
  `4bee6637332506276a01cc99571d244687bcb7ec1a5cb6b6130b595a7522df97`,
  with the same verified v2 signer as v0.4.74.
  Installed in place over the restored original
  state; both original layouts survived the
  upgrade. Nova 9.0.1 Prime (90100) was not
  re-run: its dock icon size control is
  inventoried below and the version is unchanged.
- **Settings:** Home screen → **Dock icon size**
  ("Favorite app artwork in the dock. Pins keep
  their order; Home cells adjust so the dock
  stays below them."), a six-step slider from
  80% to 130% with 100% the default. Settings
  search for `icon` offered it together with the
  three icon-size settings of 126-era #146.
- **Default:** dock artwork 126 px in 265 × 214 px
  tiles.
- **130%:** dock artwork 164 px, the dock band
  grew and the workspace cells adjusted (a Home
  cell 332 px tall vs 339 px) so the dock stays
  below them. The Home artwork stayed 126 px and
  the pins kept their order.
- **80%:** dock artwork 101 px.
- **Restart:** after a force-stop and relaunch
  the 80% size was still applied; restoring 100%
  returned the 126 px artwork and the original
  339 px cell height.
- **Nova:** Settings → Home screen → Dock has a
  dock **Icon size** (125%) with **Match desktop
  size**, the same concept as Vesna's separate
  dock slider.
- Not exercised: the other slider steps, Dark and
  compact RTL.
- Restored 100%. Saved `baseline_research_0.4.75`,
  proved that it loads, and deleted the 0.4.74
  baseline. Evidence: `EVI-VESNA-003/parity129-*`,
  `release-0.4.75/`.
  [Stage 1 verification in #115](https://github.com/vladon/vesnalauncher/issues/115#issuecomment-7116536290).

## OBS-VESNA-131 — Home screen rotation

- Android 15 research AVD, `en-US`, gesture
  navigation, default settings. Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.75 (80). The
  device was forced to landscape (system
  auto-rotate off, user rotation set to 90°) and
  back.
- **Nova:** Settings → Look & feel → **Allow Home
  screen rotation** exists and is off by default.
  With it off, the forced landscape left the
  workspace portrait (1080 × 2400 kept). With it
  on, Nova rotated to landscape (2400 × 1080):
  the dock and search bar moved to the left edge,
  as in 040/047. Restored off.
- **Vesna:** the same forced landscape rotated the
  workspace to landscape (2400 × 1080): four to
  five pins per row, the page controls centred
  and the dock kept as a bottom row (as in 040).
  Settings search for `rotat` returned **No
  settings found**; no rotation control exists.
- **Difference:** Nova can lock the Home screen
  to portrait; Vesna follows the device
  orientation with no user control. Recorded in
  #189.
- Restored: Nova's toggle off, the system
  accelerometer rotation back to automatic and
  the user rotation to 0; both layouts equal the
  baselines. Evidence:
  `EVI-VESNA-003/parity129-*`.
  [Issue #189](https://github.com/vladon/vesnalauncher/issues/189).

## OBS-VESNA-132 — Show dock switch on v0.4.76

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.76 (81), tag at PR #188
  merge `5c45dca6bdda7530a32322aaf243f3fd6f80013f`,
  APK SHA-256
  `f7750a47739172de22854e9e0c40342b2eca5fcbad733250494cb488d2caf9b3`,
  with the same verified v2 signer as v0.4.75.
  Installed in place over the restored original
  state; both original layouts survived the
  upgrade. Nova 9.0.1 Prime (90100) was not
  re-run: its dock visibility gesture is in 037
  and the version is unchanged.
- **Setting found:** Settings search for `dock`
  offered **Vesna settings › Home screen › Show
  dock** ("Favorite apps at the bottom of Home. A
  hidden dock keeps its pins and returns with
  them."), on by default.
- **Hidden:** the dock disappeared, its space went
  back to Home (a workspace cell grew from 339 px
  to 566 px tall) and the bottom controls kept
  **Home options** and **Open app drawer**. The
  Home pin menu no longer offered **Add to dock**
  (Remove from workspace, Edit name and App info
  only).
- **Hidden across restart:** after a force-stop
  and relaunch the dock stayed hidden with the
  same expanded cells.
- **Re-shown:** the dock returned with the same
  four pins in the same order and the workspace
  cells restored to 339 px.
- Not exercised: drag behaviour toward the hidden
  dock area, Dark and compact RTL.
- Restored Show dock on; the workspace equals the
  default frame. Saved
  `baseline_research_0.4.76`, proved that it
  loads, and deleted the 0.4.75 baseline.
  Evidence: `EVI-VESNA-003/parity130-*`,
  `release-0.4.76/`.
  [Visibility verification in #115](https://github.com/vladon/vesnalauncher/issues/115#issuecomment-7117127934).

## OBS-VESNA-133 — Dock pin drag-swap not reproduced on v0.4.76

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.76 (81) on a fresh baseline_research_0.4.76
  load. The dock-pin drag-swap recorded in 041
  (v0.4.52) and re-confirmed on v0.4.74 earlier in
  this session did not reproduce.
- Four attempts to drop the Calendar dock pin on
  the adjacent Camera dock pin (DROP helper, a
  stepwise drag with 0.15 s gaps and a 0.4 s pause
  over the target, the same with a 0.9 s pause,
  and the same with a 0.9 s pause and a slow
  lift) all left the dock order unchanged
  (Calendar, Camera, Chrome, Clock). The workspace
  drag (Contacts onto Drive) still created a
  folder on the same build, so the injection path
  works.
- The dock-pin drag to the workspace still works
  too: Calendar was moved from the dock to an
  empty workspace cell (the dock compacted and the
  workspace grew the pin).
- The dock-pin menu (Remove from dock, App info)
  still appears after a long-press-and-release.
- Not determined whether this is a v0.4.76
  behaviour change or a drop-geometry sensitivity:
  the successful v0.4.74 swap used the same
  technique, but no controlled v0.4.74-vs-v0.4.76
  comparison was run. Untested: dropping closer to
  or further from the pin centre, pin order
  dependence, and the Nova dock-pin routes on
  v0.4.76.
- Restored through the baseline snapshot. Dock
  back to Calendar, Camera, Chrome, Clock.
  Evidence: `EVI-VESNA-003/parity131-*`.

## OBS-VESNA-134 — Drawer search empty state on v0.4.76

- Android 15 research AVD, `en-US`, gesture
  navigation, default settings. Nova 9.0.1 Prime
  (90100) and signed Vesna v0.4.76 (81).
- **Query with no matches:** typing `zzzz` in the
  drawer search field. Vesna shows the query with
  **No matching apps** centred below the field and
  nothing else. Nova shows the query with provider
  icons (Google, Play Store, Wikipedia, Google
  Maps, YouTube), web suggestions from Google
  (`zzzz zzzz zzzz word` etc.) and a **Home**
  button, with no local-app results.
- This is consistent with 028: Nova separates
  provider buttons from web suggestions while
  Vesna shows only a no-results state. The
  external providers and suggestions gap is
  tracked in #113.
  Restored both launchers to the baseline.
  Evidence: `EVI-VESNA-003/parity132-*`.

## OBS-VESNA-135 — Search actions on v0.4.77

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.77 (82), tag at PR #190
  merge `62d437c6bdda7530a32322aaf243f3fd6f80013f`,
  APK SHA-256
  `57991653f4f38af28bf7ff7653a604b9e3e36292ade07af9fa68327a2f8ae007`,
  with the same verified v2 signer as v0.4.76.
  Installed in place over the restored original
  state; both original layouts survived the
  upgrade. Nova 9.0.1 Prime (90100) was not
  re-run: its web suggestions are in 028 and the
  version is unchanged.
- **Setting found:** Settings search for
  `search action` offered **Vesna settings › App
  drawer › Search actions** ("When a search
  matches no apps, offer to hand the query to
  other apps. Nothing is sent while typing and
  the local search is unchanged."), off by
  default.
- **Off:** a no-match query showed **No matching
  apps** with no external suggestions.
- **On:** the same query showed three action rows
  below the no-results text: **Search the web**,
  **Search in Maps** and **Search in YouTube**.
  Tapping **Search the web** opened the Google
  search app with the query. Typing and results
  were unchanged while on.
- **Toggle:** switching back to off restored the
  no-results state.
- Not exercised: the Maps and YouTube action
  rows, Dark and compact RTL.
- Restored Search actions off; the workspace
  equals the default frame. Saved
  `baseline_research_0.4.77`, proved that it
  loads, and deleted the 0.4.76 baseline.
  Evidence: `EVI-VESNA-003/parity133-*`,
  `release-0.4.77/`.
  [Stage 1 verification in #113](https://github.com/vladon/vesnalauncher/issues/113#issuecomment-7117861015).

## OBS-VESNA-136 — Dock pin drag inserts at the target on v0.4.77

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.77 (82) on a fresh baseline load. This
  closes [OBS-VESNA-133](#obs-vesna-133--dock-pin-drag-swap-not-reproduced-on-v0476)
  for current builds: the "not reproduced" result
  there is explained by a hold-duration artifact
  — the `DROP` helper's 0.72 s hold does not lift
  a dock pin, while a hold of about 1.3 s with
  0.22 s move steps and a 0.9 s pause over the
  target reorders the dock on v0.4.77. OBS-133's
  build, v0.4.76, was not re-tested with the
  longer hold, so the explanation is unproven for
  that release.
- **Insert semantics.** A dock-pin drag released
  over another occupied dock tile removes the pin
  from its slot and inserts it at the target
  slot; the pins between shift one slot toward
  the source. Verified commits (slot positions):
  Camera 2→3 (Chrome shifted to 2), Calendar
  1→3 (Chrome→1, Camera→2), Calendar 3→2
  (Camera→3), Chrome 1→3, Clock 4→1, Clock 1→2,
  Clock 2→4. An adjacent drop exchanges two pins
  only, which is why the earlier sessions read it
  as "swap on drop"; a non-adjacent drop shows
  the shift.
- **Drop targeting.** A release beyond the last
  occupied tile resolves to the last occupied
  slot: with three pins, Camera released at
  x=937 committed at slot 3, while the same
  release with Chrome as the source (already the
  last pin) was a no-op. A release over the
  pin's own tile is a no-op. Live dumps taken
  during the hold read stale dock positions, so
  the release point decides, not the held dump.
- A free trailing slot is not a dock-internal
  target: with three pins, dragging the last pin
  to the free fourth slot left the order
  unchanged. From the workspace the free slot is
  honored: dragging Maps onto the free fourth
  slot landed it there (tile at x=805).
- **Full-dock rejection.** Dragging a workspace
  pin onto an occupied slot of the full 4-pin
  dock was rejected: the dock and the workspace
  stayed unchanged. No rejection message was
  caught in dumps taken about 0.7 s and 1.8 s
  after the release, so the message promised by
  the product README for a full dock was not
  observed (possibly a toast shorter than the
  dump cadence).
- **Persistence.** Remove from dock (menu)
  survived a force-stop and relaunch (Calendar
  stayed out; the dock compacted), and Add to
  dock from the drawer appended it to the free
  last slot. A dock reorder (Clock to slot 1)
  survived force-stop and relaunch too.
- Nova 9.0.1 comparison: Nova has no insert.
  Dropping a dock pin onto an occupied dock slot
  creates a folder (observed with Phone+Chrome
  and again with a 4-item folder), the same as
  drops from the workspace or an open folder
  popup. Nova does move a dock pin to a free
  slot (Chrome from slot 4 to the free slot 5
  after Camera was removed) and offers Remove in
  the dock-pin long-press menu. So on an
  occupied-slot drop Vesna reorders while Nova
  folders — Vesna's insert behaviour matches the
  product README's "drop onto a slot to insert
  it there".
- Both launchers were restored and verified
  positionally (the dock helper sorts by name, so
  an order check must compare bounds, not the
  name list). Evidence:
  `EVI-VESNA-003/parity135-*`.

## OBS-VESNA-137 — Curated palettes on v0.4.78

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.78 (83), main `e8804f43`
  (PR #155 merge), APK SHA-256
  `5156a8653f0adb753b8667514555f17d6ecef91379498201d4b4bf7dfe87be3a`,
  same verified v2 signer. Installed in place
  over the restored v0.4.77 original state; the
  Home, dock and drawer layouts survived the
  upgrade.
- **Setting:** Settings → Appearance shows a
  **Palette** section with three inline radio
  rows — **Vesna (default)**, **Ocean**,
  **Sunset** — between Icon shape and Show app
  names; Palette is a section header, not a
  sub-page. Vesna is selected out of the box.
- **Immediate switch.** Pixel probes on the
  Appearance page: the selected radio dot and
  the ON switch track follow the palette primary
  — Vesna green (73,103,46), Ocean blue
  (34,94,166), Sunset amber (144,72,2) — and the
  Settings surface follows the palette neutrals
  (249,250,239) / (246,250,255) / (253,248,246).
- **Surfaces outside Settings:** the drawer
  background and its search-field surface, and
  the Home floating Home options / drawer-entry
  buttons follow the palette; the dock's dark
  scrim over the wallpaper and the wallpaper
  itself are unaffected.
- **Independent of Theme:** with Sunset
  selected, Theme System → Dark kept Sunset
  selected and switched its primary to the
  dark-scheme amber (255,179,127) on a dark
  surface (22,19,17); System and Light restore
  the light-scheme values — one light and one
  dark scheme per palette, as the release note
  says.
- **Persistence:** Sunset survived force-stop
  and relaunch (radio still selected, colors
  unchanged); re-selecting Vesna restored every
  probed color.
- Nova 9.0.1 comparison: Look & feel offers
  **Palette: System** (System / Local Wallpaper
  / Custom — derived, not curated fixed pairs),
  **Mode: Follow system**, and per-surface color
  pages (Home screen, App drawer, Folders,
  Popup menu, Nova Now each with Surface / Text
  / Accent color). Vesna ships three curated
  whole-launcher palettes with per-palette
  Light/Dark schemes; per-surface overrides stay
  outside the scope [as filed in
  #155](https://github.com/vladon/vesnalauncher/issues/155).
  [Verification comment in
  #155](https://github.com/vladon/vesnalauncher/issues/155#issuecomment-7119194129).
- Restored palette Vesna and Theme System; the
  layout equals the baseline. Saved
  `baseline_research_0.4.78`, proved that it
  loads, and deleted the 0.4.77 baseline.
  Evidence: `EVI-VESNA-003/parity136-*`,
  `release-0.4.78/`.

## OBS-VESNA-138 — Drawer-only background choice on v0.4.79

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.79 (84), main `b9002a74`
  (PR #192 merge), APK SHA-256
  `2a6a83e97465aa93faadc4e1546a3880db028c2db3c9062c561354f7389f4f3f`,
  same verified v2 signer. Installed in place
  over the restored v0.4.78 original state; the
  Home, dock and drawer layouts survived the
  upgrade.
- **Setting:** Settings search `drawer
  background` jumps to **App drawer → Drawer
  background** ("Applies only to the app drawer.
  Home, the dock, and the global theme stay
  unchanged."), three inline radio rows —
  **Follow theme** (default, selected out of the
  box), **Rose**, **Sage**.
- Navigation gotcha: opening the App drawer page
  through the settings list lands it scrolled to
  the top (Drawer layout section first), so the
  row coordinates differ from the search jump; a
  fixed-coordinate tap missed and changed
  nothing. Use fresh bounds after every
  navigation.
- **Drawer-only.** Pixel probes on the empty
  drawer gutter: Follow theme (249,250,239) →
  Rose (254,247,253) → Sage (245,252,244) → back
  to Follow theme with an exact restore. The
  drawer search-field surface keeps its own
  (232,233,222), an app-artwork probe was
  unchanged, and the Home wallpaper, dock scrim
  and artwork probes were pixel-identical across
  all three choices.
- **Persistence:** Rose survived a force-stop
  and relaunch (drawer still (254,247,253), radio
  still Rose).
- **Dark theme:** with Rose selected, Theme
  Dark turns the drawer surface to a dark Rose
  variant (23,17,22) — the fixed backgrounds are
  contrast-checked in both themes.
- **Independent of the #155 palette:** with
  palette Ocean and drawer Rose, the drawer
  gutter stayed (254,247,253) while Home neutrals
  follow Ocean — the settings do not fight. The
  Home floating buttons likewise stayed
  palette-surfaced ((232,233,222) under both
  Follow theme and Rose), so the fixed drawer
  background does not leak onto Home controls.
- Nova 9.0.1 comparison: the same result is
  reached through Style → App drawer → Colors →
  Surface with system Material You swatches
  (arbitrary tones plus custom), while Vesna
  ships two curated fixed backgrounds plus
  Follow theme — narrower but pre-checked
  ([097](#obs-vesna-097--drawer-only-background-color);
  [verification comment in
  #158](https://github.com/vladon/vesnalauncher/issues/158#issuecomment-7119783213)).
- Restored Follow theme, palette Vesna and
  Theme System; the layout equals the baseline.
  Saved `baseline_research_0.4.79`, proved that
  it loads, and deleted the 0.4.78 baseline.
  Evidence: `EVI-VESNA-003/parity137-*`,
  `release-0.4.79/`.

## OBS-VESNA-139 — Search action rows and the dock drop-from-workspace on v0.4.79

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.79 (84) on the `baseline_research_0.4.79`
  snapshot. Nova 9.0.1 Prime (90100). This
  completes [OBS-135](#obs-vesna-135--search-actions-on-v0477)'s
  "Not exercised" rows.
- **Search in Maps** (with Search actions on and
  a no-match query): opens the Maps app
  (`com.google.android.apps.maps`) with the
  query in its search box and live suggestions.
  Returning takes two BACK presses (Maps consumes
  the first); the Vesna drawer keeps the query
  and the three action rows across the round
  trip.
- **Search in YouTube**: opened **Chrome**
  (`com.android.chrome`), which was on its
  first-run "Welcome to Chrome" screen — not the
  installed YouTube app
  (`com.google.android.youtube`). Platform
  diagnostics: both YouTube's `.UrlActivity` and
  Chrome's `IntentDispatcher` register as
  handlers for the youtube-results URL with
  `isDefault=true`, so a plain VIEW of that URL
  would be ambiguous (a chooser), while the
  observed action resolved straight to Chrome;
  the fired intent is not observable from the
  UI. Recorded as an observation, not a defect
  call.
- Nova comparison: with the same query, Nova's
  drawer shows the **Google Maps** provider
  icon; tapping it opens the Maps app with the
  query — the same target the Vesna Maps row
  reaches. Nova's drawer keeps the query in the
  overlay after returning.
- Search actions restored off (the default).
- **Dock:** the last untested drop path — a
  workspace pin (Maps) dropped onto an occupied
  dock slot while a trailing slot was free (dock
  Calendar/Camera/Chrome plus free slot 4) —
  **inserts** at the target slot: Maps took
  slot 2 and Camera/Chrome shifted one slot
  right, matching the product README's "drop
  onto a slot to insert it there"; with a full
  dock the same drop was rejected (136).
- Restored through the dock menus and drawer
  re-adds (Maps back to its original workspace
  cell, Clock appended to slot 4); both
  launchers verified positionally.
- **Incident.** Between the Nova probe and the
  final assertion the Vesna package disappeared
  from the device (`pm path` empty, dumpsys
  "Unable to find package", uptime about
  17 minutes, no reboot; no uninstall commands
  were run on this side). Recovered by loading
  `baseline_research_0.4.79`, which contains the
  app and its data; version, layouts and
  settings were re-verified afterwards. Cause
  unknown.
- Evidence: `EVI-VESNA-003/parity138-*`.

## OBS-VESNA-140 — Drawer icon size across drawer layouts on v0.4.79

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.79 (84) on the `baseline_research_0.4.79`
  snapshot. Completes the #146 picture: the
  Drawer icon size was only ever measured on the
  default Vertical grid.
- **Vertical grid** (Clock, DRAWERART):
  101 px at 80 %, 126 px at 100 %, 164 px at
  130 % — the known scale.
- **Vertical list**: 101 px at 80 %, 126 px at
  100 %, **138 px** at 130 % — the two lower
  steps match the grid, the top step does not
  (138 vs 164). The row height stayed 168 px at
  every size and the label moved beside the icon
  (ImageView left, TextView right), so cells and
  touch targets are unchanged; the 130 % cap
  looks like a fit-to-row limit on this layout.
- **Horizontal pages**: the AX icon viewport was
  101×101 at 80 % and 164×123 at 130 % — the
  height is capped by the page cell, so the
  visible artwork grows much less than in the
  grid; recorded as Partially Observed (the
  visible diameter reads about 96 px at 130 %
  from the screenshot, a pixel-level per-icon
  measurement was not taken).
- **Match Home icon size** (default on) keeps the
  drawer slider disabled while on — track drags
  are no-ops until it is turned off; the kept
  value shows in the label ("100%", "130%").
- Sliders note: a thumb drag must start inside
  the track — a drag starting at x≈1015 (5 px
  from the screen edge) fires the system back
  gesture instead.
- Restored: layout Vertical grid, Drawer icon
  size 100 %, Match Home icon size on (all three
  states verified), grid artwork back to
  126 px, both launchers equal to the baseline.
  Evidence: `EVI-VESNA-003/parity138-*`.

## OBS-VESNA-141 — Icon packs on v0.4.80

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.80 (85), main `edeaa956`
  (PR #193 merge), APK SHA-256
  `a65c96fd302a00c7b2dbe7dc7ec591f1b94dddd823abb56ad979455b6535baf9`,
  same verified v2 signer. Installed in place
  over the restored v0.4.79 original state; the
  layouts survived the upgrade. Fixture:
  official Arcticons Black 15.4.7
  (`com.donnnno.arcticons.light`), installed
  without opening it.
- **Discovery and selection:** Settings search
  `icon pack` jumps to **Appearance → Icon
  pack**; Arcticons Black is discovered and
  selectable; System (default) is selected out
  of the box.
- **Coverage.** With Arcticons selected: the
  Home Gmail artwork, the dock Chrome artwork
  and the drawer Calendar artwork all switch to
  the pack's outline art (pixel diffs against
  the pre-pack frames); the wallpaper, dock
  scrim, empty cells and dock gaps are
  pixel-identical; pin positions and the
  workspace set are unchanged.
- **Uncovered apps:** none found in this
  fixture — Arcticons covers every installed
  app on this AVD (SIM Toolkit changed too), so
  the "ordinary artwork when a pack has no
  match" case is untested, not passing.
- **Shape interaction:** Icon shape → Rounded
  square with the pack applied left the Gmail
  pack artwork pixel-identical — no shape mask
  on pack art, as the release note says.
- **Persistence:** the pack artwork survived a
  force-stop and relaunch pixel-identically.
- **System restore:** selecting System restored
  the original artwork to the exact pre-pack
  pixels while Arcticons remained installed.
- **Removed pack:** with Arcticons selected,
  uninstalling it removed the row from the
  picker; the stale pack artwork remained on
  screen until a force-stop and relaunch, after
  which Home and dock artwork fell back to the
  exact system pixels. The transient stale icons
  self-heal on restart.
- Folder coverage is a release-note claim only
  (untested, same caveat as #144's folder
  verification).
- **Snapshot-load note.** Loading
  `baseline_research_0.4.80` after the cycle, the
  SIM Toolkit pin was missing from the workspace
  and drawer: the snapshot boot starts the
  launcher while StkMain is still disabled (no
  ICC yet), the live package handler hides the
  pin, and once a real reboot initialized the
  ICC the pin reappeared at its original cell
  (the QA-003 keep-placement behaviour). Not a
  v0.4.80 regression — a boot-order race of the
  snapshot-load path; a normal reboot is clean.
- Nova 9.0.1 comparison stands as filed in
  [095](#obs-vesna-095--installed-icon-pack-on-home-dock-and-drawer)
  (Look & feel → Icon style → Icon theme).
  [Verification comment in
  #157](https://github.com/vladon/vesnalauncher/issues/157#issuecomment-7120822290).
- Restored: pack System, shape System, icon
  pack picker back to System (default) only;
  layouts equal to the baseline after a normal
  reboot. Saved `baseline_research_0.4.80`,
  proved that it loads, and deleted the 0.4.79
  baseline. Evidence:
  `EVI-VESNA-003/parity139-*`,
  `release-0.4.80/`.

## OBS-VESNA-142 — Drag toward the hidden dock area on v0.4.80

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.80 (85) on the `baseline_research_0.4.80`
  snapshot. Show dock is a **Home screen**
  setting (settings search `show dock`), not an
  App drawer one. Vesna-only: Nova has no
  hide-dock control to compare.
- With Show dock off, the workspace grid
  relayouts into the reclaimed space (cells grow
  from 339 to 399 px tall — pins shift, e.g.
  Maps [290,526] → [290,586]); this matches
  132's "Home gives the freed space back".
- Dragging a workspace pin (Maps) down over the
  hidden dock area: **no dock UI appears during
  the hold** — no placeholder, no dock bar, no
  dock-related nodes in the hold dump — and
  releasing there is a **no-op**: the pin stays
  in its (relaid) workspace cell. The hidden
  dock is not a drop target and does not
  surface while dragging.
- Side observation (known behaviour
  re-confirmed): a pin drag that reaches the
  screen's right edge previews **Home page 2 of
  2**; releasing with a cancel discards the
  preview page and returns the pin.
- Restored: Show dock on, the grid back to
  339 px cells, both launchers equal to the
  baseline. Evidence: `EVI-VESNA-003/parity140-*`.

## OBS-VESNA-143 — Launching from the drawer on v0.4.80

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.80 (85) on the
  `baseline_research_0.4.80` snapshot. Nova
  9.0.1 Prime (90100). Completes DRAWER-011.
- **Grid tap.** Tapping Clock in the drawer opens
  the Clock app (`com.google.android.deskclock`)
  on both launchers. After pressing HOME both
  show the workspace with the **drawer closed**
  (Vesna's `singleTask`/`onNewIntent` return), and
  reopening the drawer starts from the top
  (alphabetical grid; Vesna's Remember position is
  off by default, and Nova likewise shows the
  unfiltered list).
- **Search-result launch (Vesna).** Typing `clock`
  and tapping the result row opens the Clock app
  the same way; after HOME the workspace is
  baseline-identical and the drawer is closed.
- No differences between the launchers on this
  path. Restored: both launchers equal to the
  baseline. Evidence: `EVI-VESNA-003/parity140-*`.

## OBS-VESNA-144 — Rotation beyond Home on v0.4.80

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.80 (85) on the
  `baseline_research_0.4.80` snapshot. Nova
  9.0.1 Prime (90100), "Allow Home screen
  rotation" off (the default). Completes the
  remainder of HOME-014/SYS-006: 131 covered the
  Home surfaces only.
- Method: forced landscape
  (`accelerometer_rotation 0` + `user_rotation
  1`; verify the values stick — a put can be
  lost if read back too late) and
  `mCurrentRotation=ROTATION_90` in
  `dumpsys window` as the ground truth.
- **Vesna** (no rotation setting): Home, the app
  drawer and Vesna settings all rotate to
  [2400×1080]. The drawer keeps its grid and
  Search apps field in landscape.
- **Nova** (rotation toggle off): Home **and the
  app drawer stay portrait** — the lock covers
  both — while **Nova Settings rotates** to
  [2400×1080]: Nova's own settings activity is
  outside the Home-rotation lock. With the
  toggle on, Nova's home and drawer rotate
  ([2400×1080] both, re-verified in the same
  forced-landscape pass).
- Comparison summary: with the default Nova
  state the two launchers differ on the drawer —
  Vesna rotates it, Nova keeps it portrait —
  while both rotate their settings pages. Vesna
  offers no per-surface rotation control, which
  is already filed as #189 (Home orientation
  lock); the drawer-level difference is covered
  by the same request.
- Restored: Nova toggle off (functionally
  verified — forced landscape leaves Nova home
  portrait), `user_rotation 0`,
  `accelerometer_rotation 1`, both launchers
  equal to the baseline.
  Evidence: `EVI-VESNA-003/parity140-*`.

## OBS-VESNA-145 — Nova Search settings inventory on 9.0.1

- Android 15 research AVD, `en-US`. Nova 9.0.1
  Prime (90100). Fills the HOME-010 inventory:
  Settings root (Settings tab) → **Search**.
- **Rows observed** (top to bottom): a live
  **search preview** ("Nova", the Nova Launcher
  app result and a "Nova Launcher: Settings"
  shortcut); **Search with** — a provider icon
  row (Google, Play Store, Wikipedia, Google
  Maps, Spotify, YouTube); **Contact card view**
  ("Display contacts as card results with
  additional interaction options."); **API
  Integrations** ("Connect other apps and
  services to get more searchable links");
  **Web suggestions** (a dropdown, value
  **Google**, "The service to query when
  searching the web"); **Search More providers**
  ("Google, Play Store, Wikipedia, Google Maps,
  Spotify, YouTube"); **Nova AI in search**
  (dropdown, value **Tap to open**, "Choose how
  Nova AI appears in drawer search results");
  **Make shortcuts from my recent searches**
  (checkbox, on); **Private keyboard** (checkbox,
  on); **Layout → Mode: Immersive**; **Limit apps
  to one row** ("only show the first row of app
  results"); **Nova Microresults** ("Instant
  on-device calculations, unit conversions,
  direct links for package tracking numbers and
  more."); **Folders** ("Search for your Nova
  folders"); **Shortcut Search** ("Local
  on-device indexing of app shortcuts and
  contacts"); and per-surface entries **Desktop
  search bar**, **Drawer search bar**, **Nova Now
  search bar**.
- **State-change observation:** mid-inventory the
  five source rows (Contact card view, API
  Integrations, Web suggestions, Search More
  providers, Nova AI in search) and the Layout /
  Microresults / Folders / Shortcut Search rows
  disappeared from the page between two dumps,
  leaving only the preview, Search with, the two
  checkboxes and the three search-bar entries;
  scrolls did not bring them back and BACK left
  the page. No ANR; the process stayed idle. The
  trigger was not determined (the re-entered page
  renders a reduced variant), so the full list
  above stands as captured, and the collapsed
  variant is recorded as an observation.
- Vesna comparison: none of these controls exist
  (no providers, no AI, no microresults, no
  per-surface search bars) — the provider and
  persistent-bar gaps stay covered by #113 and
  #186; no new ticket.

## OBS-VESNA-146 — Dock capacity and two-page overflow on v0.4.81

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.81 (86), main `7c7387d6`
  (PR #194 merge), APK SHA-256
  `514eb103fe1b6801ca4e8e484c892462edc6b84933f5b5843c7e3e673055396d`,
  same verified v2 signer. Installed in place
  over the restored v0.4.80 original state; the
  layouts survived the upgrade. Completes #115
  stage 3.
- **Control:** Settings search `dock capacity` →
  **Home screen → Dock capacity** ("Favorite
  slots per dock page. Extra pins flow onto a
  second page in order; a reduction is rejected
  when it cannot hold every pin."), a 2–8 stop
  slider, default **4 slots**.
- **Dock-only geometry:** at 6 slots the four
  pins relayout into six ~176 px slots while the
  workspace is untouched; two drawer pins added
  via **Add to dock** took slots 5 and 6 on the
  same page (x = 10/186/362/539/716/893).
- **Overflow:** reducing to 4 slots flowed Maps
  and Gmail onto a **second dock page in order**
  (Maps at x=10, Gmail at 275); page 1 kept
  Calendar, Camera, Chrome, Clock.
- **Dock-only paging:** a horizontal swipe
  across the dock (900→150 at y=2220) flips dock
  pages and back; the workspace page stayed
  unchanged.
- **Reduction rejection:** with 6 pins, a slider
  move to 2 slots was rejected — the value
  stayed **4 slots** and a snackbar read **"Fewer
  slots cannot hold every pin"** (captured on
  screen).
- **Persistence:** after a force-stop and
  relaunch the capacity, the page-1 order and
  the page-2 overflow were intact; page-2 tiles
  measured the same 265 px width as page 1 at
  the default icon size.
- Not exercised: the 8-slot stop (2/4/6
  verified) and the Dock icon size on the
  overflow page beyond the tile-width equality.
- Nova comparison: Nova puts the overflow pin on
  a second dock page as well
  ([113](#obs-vesna-113--uninstalled-app-with-three-pins));
  Vesna adds the explicit per-page capacity
  slider Nova does not expose.
  [Stage 3 verification in
  #115](https://github.com/vladon/vesnalauncher/issues/115#issuecomment-7129600976).
- Restored: Maps and Gmail removed from dock
  page 2 via their menus; capacity left at 4;
  both launchers equal to the baseline. Saved
  `baseline_research_0.4.81`, proved that it
  loads (after the usual post-boot inset settle
  on the Nova bounds), and deleted the 0.4.80
  baseline. Evidence: `EVI-VESNA-003/parity141-*`,
  `release-0.4.81/`.
- **Follow-up (v0.4.81, later the same day):**
  the 8-slot stop was reached with a thumb drag
  (track taps at x≥1000 do not engage it — the
  value stayed 4; six slots relayout to ~132 px
  tiles). The 8→4 reduction with **6 pins** was
  re-exercised and behaves correctly: page 1
  kept Calendar, Camera, Chrome, Clock and Maps
  + Gmail flowed onto dock page 2 in order; no
  data loss. An earlier session state that
  looked like "the dock emptied and pins
  vanished" was self-inflicted stale-coordinate
  taps/drags on the home screen during a
  confused sequence, not a product bug.
  Evidence: `EVI-VESNA-003/parity141-*`
  (frames `p146-*`),
  `release-0.4.81/`.
- **Follow-up 2 (v0.4.82):** the Dock icon size on
  the overflow page was exercised at 130 % with
  6 pins at capacity 4 (4 on page 1, Maps + Gmail
  overflowing to page 2): dock **artwork measured
  163×163 px on both pages** while the slot width
  stayed 265 px — the icon size scales the
  artwork only, uniformly across dock pages.
  Identifying the right slider on a search-jump
  page requires the near-text check (three
  sliders: Dock capacity, Home icon size, Dock
  icon size sit on one page); an earlier "4
  slots"/"130 %" pair of reads was correct, but
  an intermediate dock re-capture misread the
  layout as capacity-8/100 % because a capacity
  tap earlier in the cycle had set 8 slots.
  Restored: Dock icon size 100 %, Maps and Gmail
  removed from dock page 2; both launchers equal
  to the baseline.
  Evidence: `EVI-VESNA-003/parity147-*`.

## OBS-VESNA-147 — Cold-start latency: black screen before icons on v0.4.81

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.81 (86) on the freshly loaded
  `baseline_research_0.4.81` snapshot; published
  signed v0.4.79 (84) on its own snapshot for
  comparison. Nova 9.0.1 Prime (90100).
  Reported by the product owner as "a cold start
  thinks for a long time before the desktop
  icons show".
- **Method:** `am force-stop`, then
  `am start -W -n dev.vladon.vesna.launcher/.ui.HomeActivity`,
  with full-screen screencap frames every
  ~1 s from launch; "settled" = the first frame
  identical to the final frame (screencap latency
  ~0.5–1 s, so settle times are upper bounds).
- **v0.4.81, freshly booted system (two runs):**
  `LaunchState: COLD, TotalTime: 1908 ms` and
  `1815 ms` (`Displayed +1s815ms`); the frame at
  2.1 s is a **fully black screen** (only the
  status-bar clock); the workspace with icons
  settled by **4.4 s** and **6.3 s**.
- **v0.4.79, freshly booted system (two runs):**
  `TotalTime: 1997 ms` / `1392 ms`; settled by
  **4.4 s** / **4.9 s** — comparable, so the
  latency is not a v0.4.80/81 regression.
- **Warm system (v0.4.81, after hours of
  uptime):** `TotalTime: 434 ms`
  (`Displayed +610ms`); settled by **1.7 s** /
  **2.4 s**. The cold-device penalty is the
  boot-time state, and the gap the reporter sees
  is the fresh-boot window.
- During the window the previous screen is
  either the previous home (warm start: Nova was
  visible at 1.3 s in one warm run) or a black
  screen (fresh boot).
- **Nova comparison (warm):** after the same
  force-stop/relaunch, Nova's workspace was
  settled by **0.95 s** (the first captured
  frame). A fresh-boot Nova number was not
  taken.
- **Follow-up (v0.4.82, normal `adb reboot`
  path):** on the same freshly rebooted system,
  force-stop/relaunch measured — **Nova 9.0.1:
  settled ≤ 0.91 s / 1.2 s**; **Vesna v0.4.82:
  TotalTime 370–490 ms, settled ≤ 2.11 s /
  2.14 s**. The fresh-reboot gap is ~2×
  (Nova ~1 s vs Vesna ~2.1 s); the earlier
  4.4–6.3 s numbers were snapshot-restore first
  boots (colder than a normal reboot).
- Related Vesna acceptance suggestion (for the
  implementer to size): from a force-stopped
  cold start on a freshly booted API 35
  emulator, the first launcher frame within
  ~1 s and the icon-complete workspace within
  ~2.5 s (measured: black ≥2 s and icons at
  4.4–6.3 s; warm 434 ms / 1.7–2.4 s).
- No launcher settings were changed. Restored:
  both launchers equal to the baseline.
  Evidence: `EVI-VESNA-003/parity140-*`
  (frames `p142-vcold*`, `p142-v481-run*`,
  `p142-v479-run*`).

## OBS-VESNA-148 — Icon pack inside folders and the persisted pack selection on v0.4.81

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.81 (86) on the
  `baseline_research_0.4.81` snapshot; fixture
  Arcticons Black 15.4.7 reinstalled (it had
  been removed in 141's cleanup). Completes the
  folder part of the #157 release-note claim.
- **Persisted selection.** The stored Icon pack
  preference survived the pack's uninstall:
  reinstalling Arcticons without touching
  Settings re-activated the pack artwork
  immediately (the radio read selected before
  any tap, and the Gmail home artwork differed
  from the system-art frame on the first
  capture). 141's "System restored" claim covered
  the visible fallback only — the stored
  selection had stayed on the removed pack.
  Behaviour is user-friendly (the choice is
  remembered), noted to correct the record.
- **Folder coverage verified.** A folder made by
  dropping Maps onto Gmail shows the pack's
  outline artwork on both members inside the
  open folder popup; the whole workspace around
  it is pack-styled as well. The closed folder's
  preview renders an Arcticons folder glyph
  (brown) instead of the default mini-grid.
- **Ungroup folder is the clean exit:** the
  folder popup exposes **Ungroup folder** and
  **Rename folder**; Ungroup dissolved the folder
  and returned Maps and Gmail to their exact
  baseline cells (`VHOME == baseline` with no
  manual repair; already inventoried as
  FOLDER-007 from the v0.4.5x era).
- Restored: Icon pack → System (the row is
  selectable again with the pack installed), the
  Gmail artwork returned to the exact pre-pack
  pixels, and Arcticons was uninstalled; both
  launchers equal to the baseline.
  Evidence: `EVI-VESNA-003/parity142-*`.

## OBS-VESNA-155 follow-up — Limit apps to one row on Nova 9.0.1

- Same environment (Nova 9.0.1 Prime,
  v0.4.82 cycle). Settings → Settings tab →
  search `limit apps` → **Limit apps to one
  row** (checkbox, checked by default):
  "For a better visual experience, only show
  the first row of app results."
- **Verified functional:** with the checkbox on,
  a drawer query `ca` renders Camera and
  Calendar on the **same y (309)** — one row of
  app results; the matched apps that would fill
  the second row are not shown. With the
  checkbox off, the full result grid renders
  (verified by toggling off and back on during
  the probe).
- Restore: checkbox left at its default (on).
- Vesna comparison for #183: Vesna's drawer
  search shows the full result grid with no
  row-limit control. A "limit to one row"
  toggle would match Nova's behavior.
  Evidence: `EVI-VESNA-003/parity147-*`.

## OBS-VESNA-149 — Nova Web suggestions service affects the drawer on 9.0.1

- Android 15 research AVD, `en-US`. Nova 9.0.1
  Prime (90100). Completes the functional part
  of the Search-settings inventory (145): the
  **Web suggestions** dropdown offers **None,
  DuckDuckGo, Google** (default Google) and is
  reachable through the settings search
  ("web suggestions" jumps straight to the row;
  note the settings root has two "Search"
  nodes — a search field at the top and the
  Search row lower down).
- **Service change reaches the drawer:** after
  selecting DuckDuckGo, a no-match drawer query
  ("zzzz") showed the **Search with provider row
  leading with DuckDuckGo** (DuckDuckGo, Google,
  Play Store, Wikipedia, Google Maps, YouTube —
  DuckDuckGo replaced Spotify's slot position)
  and the query suggestions changed set
  ("zzzz sound effect", "zzzzv", "zzzzx" vs
  Google's "zzzz sleep", "zzzz best").
- **Restore:** selecting Google returned the row
  to Google-first and kept DuckDuckGo as an
  added second icon (the used provider stays in
  the row). The drawer suggestions reverted to
  the Google-flavoured set.
- Vesna comparison: no web-suggestion service
  exists — covered by #113 (provider gap).
- Restored: Web suggestions = Google; both
  launchers equal to the baseline.
  Evidence: `EVI-VESNA-003/parity142-*`.

## OBS-VESNA-150 — Palette reaches the folder popup on v0.4.81

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.81 (86) on the
  `baseline_research_0.4.81` snapshot. Extends
  the #155 surface probes (137) to popups.
- A folder (Maps dropped onto Gmail) was opened
  under the Vesna palette and again under Ocean:
  the open-folder popup surface follows the
  palette neutrals — Vesna (232,233,222) vs
  Ocean (229,233,238) — same pixel point, and
  the palette switch was applied live while the
  popup reopened.
- The popup's **Ungroup folder** action was
  exercised twice more (once by accident via a
  stale-coordinate tap between the two buttons):
  every time the folder dissolved and both
  members returned to their exact baseline
  cells — the members' return positions are
  stable, not "first free cell".
- Restored: palette Vesna (dot green verified),
  no folder (workspace equal to the baseline),
  both launchers equal to the baseline.
  Evidence: `EVI-VESNA-003/parity143-*`.

## OBS-VESNA-151 — Drawer background matrix completed on v0.4.81

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.81 (86) on the
  `baseline_research_0.4.81` snapshot. Fills the
  remaining combos of 138's drawer-background
  matrix (Rose was verified under Vesna, Dark
  and Ocean there).
- **Sage + Dark theme:** drawer gutter
  **(16,21,16)** — a dark Sage variant,
  contrast-checked like Rose's dark variant.
- **Sage + Ocean palette:** gutter
  **(245,252,244)** — identical to Sage + Vesna:
  the fixed backgrounds do **not** shift with
  the launcher palette, same as Rose (254,247,253
  under both).
- **Rose + Dark** was (23,17,22) (138). Full
  matrix now: fixed backgrounds are
  palette-independent in both themes and
  theme-checked.
- Restored: Follow theme (drawer gutter back to
  the exact (249,250,239)), palette Vesna, theme
  System; both launchers equal to the baseline.
  Evidence: `EVI-VESNA-003/parity144-*`.

## OBS-VESNA-152 — Home screen orientation choice on v0.4.82

- Android 15 research AVD, `en-US`. Published
  signed Vesna v0.4.82 (87), main `b103262a`
  (PR #196 merge), APK SHA-256
  `9d3fa1aded06dfbf1c189a5e59dce0e355a7eb636cf614c8cc8c8ce06fc30e44`,
  same verified v2 signer. Installed in place
  over the restored v0.4.81 original state; the
  layouts survived the upgrade. Closes #189.
- **Control:** Settings search `orientation` →
  Home screen → **Home screen orientation**
  ("Rotate the workspace, dock and page controls
  with the device, or keep Home portrait. Apps
  launched from Home keep the device
  orientation."), radios **Follow device**
  (default, selected out of the box) and
  **Portrait**.
- **Portrait + forced landscape**
  (`accelerometer_rotation 0` + `user_rotation
  1`, `mCurrentRotation=ROTATION_90` verified):
  the Home window stays **1080×2400** —
  workspace, dock and the app drawer (its Search
  apps field included) all remain portrait.
- **Follow device + forced landscape:** Home
  **and the drawer rotate** to [2400×1080] —
  matching OBS-131/144's follow-device records.
- **Apps launched from Home keep the device
  orientation:** partially verified — the Clock
  app stayed portrait (the Clock app itself
  appears portrait-locked), so a freely rotating
  third-party app test was not possible; Vesna's
  own Settings activity rotated with Follow
  device.
- **Persistence:** Portrait survived
  `am force-stop` + relaunch with the device
  still forced landscape (home remained
  portrait), then Follow device under the same
  force rotated — both selections persist.
- Probe caveat: the section renders inside the
  teal "Search match" band, so colour-sampling
  radio probes there read the band tint; verify
  selection visually or functionally.
- Restored: Follow device (default), the system
  rotation back to auto (`user_rotation 0`,
  `accelerometer_rotation 1`); both launchers
  equal to the baseline. Saved
  `baseline_research_0.4.82`, proved that it
  loads, and deleted the 0.4.81 baseline.
  Evidence: `EVI-VESNA-003/parity145-*`,
  `release-0.4.82/`.
  [Verification comment in
  #189](https://github.com/vladon/vesnalauncher/issues/189#issuecomment-7139599369).

## OBS-VESNA-153 — Nova gesture bindings inventory and pinch-in default on 9.0.1

- Android 15 research AVD, `en-US`. Nova 9.0.1
  Prime (90100). Settings → Gestures & inputs →
  Gestures, full list with defaults: **Swipe up →
  App drawer**; **Swipe down → Expand
  notifications / Settings** (a nested choice);
  **Swipe left → None**; **Swipe right → None**;
  **Double tap → None**; **Double tap + swipe up →
  None**; **Double tap + swipe down → None**;
  **Two finger swipe up → Nova Settings**;
  **Two finger swipe down → Nova Search**;
  **Pinch in → Desktop previews**; **Pinch out →
  Recent apps**; **Two finger rotation
  (counterclockwise) → None**; **Two finger
  rotation (clockwise) → None**.
- **Pinch in → Desktop previews is a bound
  default**: Nova 9.0.1 has a desktop-previews
  surface behind the pinch-in gesture. This
  corrects the implication left by 125's
  multi-touch attempts (customize-screen
  reactions, "no page overview"): the attempt
  never reproduced a recognized pinch — an
  input-method limitation, not evidence that
  Nova lacks the surface. Three synthetic
  pinch-in attempts (converging horizontal tracks
  in empty workspace cells, root injection via
  event2) still did not open Desktop previews —
  Nova does not recognize the synthetic stream as
  a pinch.
- The gesture rows scroll below the fold (Pinch
  in/out and the rotations are past 'Two finger
  swipe down'; one more full-page scroll reveals
  them).
- Vesna comparison: no gesture settings and no
  Desktop-previews surface — the reference
  defaults for #183.
- Restored: `adb unroot`; both launchers equal to
  the baseline. Evidence:
  `EVI-VESNA-003/parity146-*`.

## OBS-VESNA-154 — Folder popup under Dark theme on v0.4.82

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.82 (87) on the
  `baseline_research_0.4.82` snapshot. Extends
  150's palette-reach probe to the Dark theme.
- A folder (Maps dropped onto Gmail) was opened
  under the Dark theme: the open-folder popup
  surface reads **(40,43,36)** (the light-theme
  Vesna palette read (232,233,222)) — the popup
  follows the theme's dark neutrals. The popup's
  Ungroup/Rename rows stay in place.
- The **Rename folder dialog probe did not
  complete**: the tap between the two popup
  buttons landed on the adjacent **Ungroup
  folder** action again (the clickable rows
  extend past their labels), dissolving the
  folder before the dialog opened. The dialog
  shares the popup's Material surface, so the
  popup probe stands as the palette/theme reach
  evidence; the dialog itself remains unprobed.
- Maps and Gmail returned to their exact
  baseline cells (the Ungroup return positions
  are stable, re-confirmed).
- Restored: theme System, no folder; both
  launchers equal to the baseline.
  Evidence: `EVI-VESNA-003/parity149-*`.

## OBS-VESNA-154 follow-up — Web suggestions = None on Nova 9.0.1

- Same environment (Nova 9.0.1 Prime, emulator,
  v0.4.82 cycle). Settings search (`web
  suggestions`) reaches the dropdown directly;
  options **None / DuckDuckGo / Google**.
- **None selected:** a no-match drawer query
  ("zzzz") loses the **web query suggestions**
  (only the keyboard strip and a Home button
  remain) and the provider row **shrinks** —
  Google, Play Store, Wikipedia, Google Maps,
  YouTube (DuckDuckGo and Spotify drop out).
  The **Search with row itself remains** — Nova
  does not collapse to Vesna's minimal
  "No matching apps" state even with web
  suggestions off.
- Restored: Web suggestions = Google; the
  provider row returned to Google-first (the
  used-provider memory kept DuckDuckGo as a
  second icon from the earlier test).
- Vesna comparison for #113: Vesna's
  Search-actions-off state shows only "No
  matching apps" — a stricter minimal state than
  Nova's None mode. The Nova-side control
  (a service dropdown incl. None) has no Vesna
  counterpart.
  Evidence: `EVI-VESNA-003/parity147-*`.

## OBS-VESNA-155 — Rename folder dialog palette/theme probe completed on v0.4.82

- Android 15 research AVD, `en-US`. Signed Vesna
  v0.4.82 (87) on the
  `baseline_research_0.4.82` snapshot. Completes
  the dialog part left unprobed in 150/154.
- **Root cause of the earlier failures found:**
  the Rename-folder probe tapped at a hardcoded
  x=540, which falls in the gap between the
  popup's two action buttons (Ungroup at
  x 260–526, Rename at x 611–865) — the gap
  belongs to the wider Ungroup clickable row, so
  every earlier tap dissolved the folder instead
  of opening the dialog. Tapping the **text
  node's own bounds center** (738,1460) opens
  the dialog reliably.
- **Dialog verified under the Vesna light
  palette:** surface (232,233,222) at two
  points, an EditText ("Folder"), Cancel/Save
  buttons — a standard Material dialog following
  the palette neutrals.
- **Dialog verified under the Dark theme:**
  surface **(40,43,36)** at the same points —
  the dialog follows the theme's dark neutrals.
- Restored: dialog cancelled, folder dissolved
  via Ungroup (tapped by the label bounds),
  members back to their exact baseline cells;
  both launchers equal to the baseline.
  Evidence: `EVI-VESNA-003/parity150-*`.

## OBS-VESNA-156 — Work-profile apps and icon-pack fallback on v0.4.82

- Research-AVD expansion (persists by owner request): a real
  managed work profile was created (`pm create-user --profileOf
  0 --managed Work`, user 11) and the debug-signed research
  probe `com.vesnaresearch.iconprobe` 1.0 was installed for
  user 0 and 11, set as profile owner (`dpm set-profile-owner`).
  The probe has a custom magenta icon no pack covers; the
  profile holds its only user app. Official Arcticons Black
  15.4.7 (`com.donnnno.arcticons.light`) was installed for the
  probe run and uninstalled afterwards; the Vesna Icon pack was
  restored to System (radio re-checked) and the final drawer
  matches the pre-pack frame pixel-for-pixel.
- **Vesna merges work apps inline:** the v0.4.82 drawer shows
  16 work entries in the same grid, each directly after its
  personal twin (verified over both drawer dumps: 0 of 16
  pairs violated the adjacency; Calendar → Work Calendar,
  IconProbe → Work IconProbe). Visible labels keep the plain
  app name — the badge is the only visual marker — while the
  tiles' accessibility descriptions are prefixed `Work`
  (Work Calendar, Work IconProbe). Vesna has no Work tab.
  Nova's app drawer does have one, reached with the vertical
  swipe-up from the workspace (its "Open App Drawer: Swipe"
  binding): a full-width **Apps | Work** tab bar under the
  frequent row, and the Work tab lists only the work-profile
  apps — Calendar, Camera, Chrome, Clock, Contacts, Drive,
  Files, Gmail, Google, IconProbe, Maps, Messages, Phone,
  Photos, Safety, YouTube, YT Music — with plain labels and the
  work badge on each icon, plus a "Turn off work apps" button.
  The horizontal right-swipe used first opens a different
  surface (Nova Search/Now: search bar, frequently-used row,
  action chips, an Add card block) — not the drawer.
- **Work badge:** personal tiles carry no badge; each work tile
  shows a small blue badge (26,115,232), about 25×24 px, at the
  icon's bottom-right corner (555 probe pixels), unchanged
  across pack install/uninstall. The visible labels of a
  personal/work pair are pixel-identical (IconProbe pair label
  ink 5736/5736), confirming no visible prefix.
- **Icon-pack fallback verified on v0.4.82** (Settings ›
  Appearance › Icon pack): with Arcticons Black selected,
  covered apps re-render (Chrome tile changed 13662 px against
  the pre-pack frame) while the probe's personal and work
  artwork stayed pixel-identical (0 of 35700 px compared
  crop-to-crop; magenta counts 9928/8355 unchanged) and the
  work badge stayed — matching the selector's own subtitle
  "Apps the pack does not cover keep their system artwork, and
  work badges stay as they are". This extends OBS-VESNA-108's
  Nova reference behavior to Vesna's new selector.
- Evidence: `EVI-VESNA-003/parity152-wp-*` and
  `EVI-VESNA-003/parity152-ndrawer-*`.

## OBS-VESNA-157 — Drawer fast scroll and work-profile pause on v0.4.82

- **Fast scroll exists in both drawers.** Vesna's drawer has a
  right-edge seek strip (a11y "Jump to app letter", bounds
  [954,430][1080,2337]): touching it shows a thumb and a letter
  bubble (an "N" bubble was captured beside the thumb), and
  dragging scrolls the grid with the finger; a fresh drawer
  shows the thumb at the track top. The strip sits inboard
  (thumb at x≈1009–1024) and synthetic input drives it fine.
- Nova's **Fast scrollbar** setting is ON on this AVD; its
  thumb renders at the extreme right edge (x≈1061–1079,
  partially clipped by the screen edge). Synthetic drags
  starting at that x never grabbed it — the gesture-edge zone
  is the likely cause — so its drag-to-jump behavior was not
  demonstrated; fling scrolling works (one fast fling moved the
  Work list about eight rows, while a Vesna grid fling moves
  the grid only about two; the current app set leaves the Vesna
  drawer roughly two rows of scroll range, so its strip covers
  most of the range).
- **Work-profile pause.** Nova's Work tab offers *Turn off work
  apps*, which suspends the profile immediately with no
  confirmation (user 11 flags gain QUIET_MODE) and replaces the
  list with "Work apps are paused", the reason text and a TURN
  ON WORK APPS button. While paused Vesna keeps every work tile
  in the merged grid — after a force-stop and restart too — but
  renders them dimmed against the bright personal tiles; a tap
  on a paused work tile neither launches anything nor shows a
  message, and the drawer stays. Vesna offers no pause control
  and no paused banner. Turning the apps back on via Nova's
  button cleared QUIET_MODE and restored the bright pairs and
  badges.
- Environment note (resolved): this cycle's captures rendered in
  Vesna's Dark theme (drawer background ≈ (17,20,14)) — the
  Appearance Theme radio read **Dark**, left on by the earlier
  OBS-VESNA-155 palette/theme probe, whose restoration covered
  the dialog and folder but not the theme; the system stayed
  light throughout (Night mode: no, Battery Saver off,
  `low_power` 0). Every OBS-VESNA-156/157 pixel comparison ran
  under the same theme on both sides of each diff, so the
  results stand. The theme has been restored to System (radio
  verified): settings and drawer are back to (249,250,239), the
  drawer's fresh dump shows the full 57 tiles / 16 work tiles,
  and the light frames match the older cycles.
- **Work-app enumeration differs.** Set-diff over the saved
  dumps: Vesna's grid shows 16 work tiles — Calendar, Camera,
  Chrome, Clock, Contacts, Drive, Files, Gmail, Google,
  IconProbe, Maps, Messages, Phone, Photos, Safety, Voice
  Search — while Nova's Work tab lists 17 apps: the same set
  minus Voice Search, plus YouTube and YT Music. `pm list
  packages --user 11` confirms youtube, youtube music and
  googlequicksearchbox are installed and enabled for the work
  profile (youtube `enabled=1`, music `enabled=0` = default, in
  both users), so Vesna omits two enabled work apps and adds a
  work Voice Search entry (an activity of the Google package;
  Vesna lists Google as well). Nova's list matches the package
  set one-to-one.
- **Hidden work apps.** Both launchers hide work copies
  individually. Vesna's Settings › App drawer › Hide apps lists
  Work Calendar, Work Camera, … as separate toggle rows:
  hiding Work Camera removed only that tile and kept the
  personal Camera. Nova's Hide apps page lists the work copies
  as badge-marked icons with plain labels and per-entry
  checkboxes; with the work Camera checked, its Work tab list
  skipped Camera (Calendar → Chrome). Hiding is
  launcher-private: with the work Camera hidden in Nova,
  Vesna's drawer still showed the Work Camera tile. Restored:
  both hides cleared — the tile is back in Vesna's grid and
  Camera is back in Nova's Work list.
- Evidence: `EVI-VESNA-003/parity153-*`.

## OBS-VESNA-158 — Notification badge configuration parity (SYS-003)

- Cycle start: v0.4.82 remains the latest Vesna release and the
  installed AVD build (main tip b103262a, no open PRs).
- **Nova 9.0.1 Prime** (main settings › Notification badges):
  a master switch (ON), *Choose a style* = **Dynamic badges**
  (the subtitle names the alternatives — notification dots and
  numeric dots), a **Large / Medium / Small** size radio with a
  live preview tile (Small selected on this AVD), a
  *Notifications in popup menu* toggle (ON — show notification
  content when long-pressing a badged app), and a *Test
  notification badge* button (known to post a group summary,
  which Android never badges — OBS-SYS-113).
- **Vesna v0.4.82** has no badge configuration at all: settings
  search for `badge` returns only the work-badge mentions inside
  the Icon shape and Icon pack subtitles; `notification` and
  `dot` return **No settings found**.
- **The pipeline difference is structural.** The research probe
  posted a real, badgeable notification (importance=4, no group
  flags). The AVD's `enabled_notification_listeners` holds only
  Google's AiAi and Pixel Launcher's listener — neither
  launcher's — so nothing renders on either launcher here.
  Decisively, Vesna's APK contains **no
  NotificationListenerService** (no `listener` reference in the
  dex or the binary manifest — the only Badge strings are the
  work-badge artwork), so notification badges are structurally
  impossible on v0.4.82. Nova implements
  `com.teslacoilsw.launcher/.notificationlistener.NotificationListener`
  (granted on ENV-1, OBS-SYS-112).
- Tooling note: the probe was rebuilt (same debug signature) to
  post a notification from a broadcast receiver, after its first
  raw-sdk build rendered an empty activity; the fixture remains
  installed for user 0 and 11. The test notification was
  dismissed after the check. No launcher setting was changed.
- Evidence: `EVI-VESNA-003/parity154-*`.

## OBS-VESNA-159 — Badge render attempt and Nova scrollbar drag on the AVD

- **Badge render (Nova side) not reproduced.** Nova's listener was
  granted on the AVD (`cmd notification allow_listener`; binding
  verified by a live INotificationListener proxy), the probe's
  real notification was re-posted (importance=4, no group flags),
  and IconProbe was pinned to Nova's Home via the search-drag
  route. No badge rendered on the Home pin or the drawer
  category row, before and after a Nova process restart. This
  matches OBS-SYS-114's inconclusive third-party badge matrix:
  Nova-side badge rendering stays unconfirmed on this AVD
  (Vesna's absence is structural — OBS-VESNA-158). Restored:
  listener disallowed (the list is back to AiAi + Pixel
  Launcher) and the pin removed. The notification itself
  remained active during every badge observation (verified by
  its key `0|com.vesnaresearch.iconprobe|1001|null|10212`), so
  the no-badge conclusions stand; it was cancelled afterwards
  via the probe's own cancel action after shade swipes proved
  unreliable.
- **Nova scrollbar drag not reproduced synthetically.** With the
  drawer open the scrollbar thumb is persistently visible at the
  right edge (x≈1061–1074); touching it enlarges it, but neither
  the thumb nor the list followed a synthetic drag — precise hits
  on the thumb, smooth interpolated moves, in 3-button
  navigation throughout. The gesture-edge-zone hypothesis from
  OBS-VESNA-157 is wrong: navigation_mode was already 0
  (3-button) before the attempt. Nova's drag-to-scroll therefore
  stays functionally undemonstrated, while Vesna's inboard strip
  responded to the same input method (OBS-VESNA-157). The
  navigation overlay and mode were restored to their original
  state (gestural overlay, mode 0).
- Evidence: `EVI-VESNA-003/parity154-*`.

## OBS-VESNA-160 — System display size change (SYS-007)

- Cycle start: no new release; main unchanged at 510c895f (#195
  cold-start fix merged, not yet in a release — device
  verification deferred until v0.4.83+). Scenario picked from
  the matrix's untested rows.
- `wm density 420 → 460` on the AVD. **Both launchers preserved
  their full layouts**: Nova kept the complete pin set
  (Photos / Nova Settings / Gmail + the five dock pins) with a
  small re-layout (the Gmail cell moved from
  [270,797][540,1240] to [270,779][540,1210]); Vesna kept its
  workspace set and the drawer's 57 tiles with all 16 work
  tiles. After a force-stop and restart of each launcher at 460
  the sets stayed unchanged (Nova's Gmail bounds stable).
- `wm density reset` returned the system to 420 and both
  launchers to their exact pre-change state: Nova's Gmail cell
  back at [270,797][540,1240] with the full baseline set
  verified against the saved dump, and Vesna's workspace set
  identical to the baseline capture. Parity confirmed — neither
  launcher lost pins or broke its drawer; no difference to
  file.
- Evidence: `EVI-VESNA-003/parity155-*`.

## OBS-VESNA-161 — Contact search and the permission flow (SYS-004, DRAWER-103)

- Cycle start: v0.4.82 still the latest release; main unchanged
  (510c895f). Scenario: the DRAWER-103 enable flow (contact
  search is opt-in per R-DRAWER-103.1, derived from Nova's
  "Tap to enable contact suggestions" bar, OBS-DRAWER-001).
- A real contact ("Jenny Badge") was inserted via the content
  provider; the contacts DB held exactly that entry.
- **Vesna v0.4.82 has no contact search at all.** Drawer search
  for `Jenny` shows only "No matching apps" — no enable offer
  (R-DRAWER-103.1 is not implemented); settings search
  `contact` returns **No settings found**; structurally the APK
  contains no `READ_CONTACTS`, no `ContactsContract` and no
  `contacts` string at all, and the manifest declares only the
  self-defined DYNAMIC_RECEIVER permission. As with
  notification badges (OBS-VESNA-158), the capability is
  structurally absent rather than merely hidden.
- **Nova reference on this AVD:** READ_CONTACTS is
  `granted=false` with USER_SET|USER_FIXED flags (a "Don't
  allow" dismissal from an earlier session), so Nova Search for
  `Jenny` shows the web-suggestion rows and no contact results,
  with no re-prompt; the enable route is the system App info.
  Nova's drawer contact-suggestions bar itself is not visible on
  9.0.1's drawer.
- Restored: the test contact deleted (contacts DB empty), no
  permissions granted or revoked. DRAWER-103's enable flow
  remains untestable on Vesna until contact search exists.
- Evidence: `EVI-VESNA-003/parity155-*`.

## OBS-VESNA-162 — Cold start on v0.4.83 (#195 device verification)

- v0.4.83 (88) — the release carrying the #195 first-frame fix —
  was installed over the verified v0.4.82 state (signer
  21a9fb9c… verified); both workspace sets and the drawer's
  57/16 tiles survived the upgrade.
- **Force-stop cold launches, frame-settle measurement**
  (screenrecord around `am start`, settle = first static frame
  window matching the final frame): v0.4.83 settled the
  workspace in **0.73–1.02 s** across six runs (drawer-restore
  and workspace-restore pre-states both). A same-protocol A/B
  on the downgraded v0.4.82 (install -r -d, three runs, then
  re-upgrade) measured **0.76–0.99 s** — the earlier 2.11–2.14 s
  v0.4.82 numbers and the release note's ~2.1 s baseline do not
  reproduce on today's warm AVD (work profile present, caches
  warm), so the total-time A/B is inconclusive here.
- **Qualitative first-frame evidence supports the fix**: at
  ~0.25 s after launch the v0.4.82 recording still showed the
  Nova fallback screen, while the v0.4.83 recording already
  showed the cross-fade into Vesna's content (captured frames
  parity155-firstframe-082/083.png).
- Environment note: the cold-launch landing surface follows the
  pre-force-stop state — with the drawer open it reopens the
  drawer (drawer-settled runs), from the workspace it restores
  the workspace (workspace-settled runs).
- Restored: v0.4.83 remains installed; density, navigation,
  listeners, theme and layouts all at baseline.
- Evidence: `EVI-VESNA-003/parity155-*` (cs1–3, cw4–6,
  cold{a–f}, firstframe-082/083).

## OBS-VESNA-163 — Forced landscape on v0.4.83 (SYS-006 update-touch)

- Scenario picked because the #195 first-frame decode change
  could touch non-portrait rendering. Rotation was forced after
  fixing a post-snapshot-load environment wedge: the settings
  provider hung across a reboot until a framework restart
  (`adb root` + `stop` + `start`) unwedged it — recorded as an
  environment fault of the snapshot-loaded state, not a launcher
  behavior.
- With auto-rotate locked (`accelerometer_rotation 0`) and
  `user_rotation 1`: v0.4.83 (88) renders its workspace in
  landscape (2400×1080) with the complete pin set (all 23
  workspace nodes verified against the saved baseline), opens
  the drawer (37 visible tiles; the full 57/16 set was verified
  in portrait this cycle), and Nova renders its single-page
  Home with the same pins in the same landscape.
- Restored: `accelerometer_rotation 1`, `user_rotation 0` — the
  display returned to portrait and Vesna's workspace matched the
  baseline exactly. Environment note: on a configuration change
  the system re-surfaces the HOME role holder (Nova — verified
  this cycle via `cmd role get-role-holders
  android.app.role.HOME` and recorded in TEST_ENVIRONMENTS.md);
  Vesna is relaunched to the front explicitly.
  Correction (next cycle): the rotation restore above did not
  persist — its settings writes landed in the already-wedging
  provider (cached reads returned the restored values while the
  disk kept the forced-landscape ones, which resurfaced after
  the framework restart). The wedge matches the overlapping
  parallel QA-loop session's second-emulator experiment on this
  AVD (recorded as OBS-SYS-117 on the developer's side, PR
  #205's enumdiag fixture window); the framework restart
  (`adb root` + `stop` + `start`) cleared it, and the true
  portrait restore happened in the next cycle (OBS-VESNA-164's
  session: `accelerometer_rotation 1`, `user_rotation 0`,
  verified by frame size and a fresh dump).
- Evidence: `EVI-VESNA-003/parity156-*`.
## OBS-VESNA-164 — Drawer list staleness: newly installed apps appear only after a framework restart
- A comparison pass surfaced three apps missing from the drawer
  sets: EnumDiag (personal + work) and the work-profile copies
  of YouTube and YT Music. Package records date their installs
  well before the observations: the EnumDiag fixture
  (`com.vesnaresearch.enumdiag` 1.0, installed by an external
  party — not this research session) at device-time
  2026-11-25 01:16:45 — about 8.5 h before the v0.4.82 drawer
  capture — and the work YouTube/YT Music copies at
  2026-11-24 21:35 — about 12 h before it. The v0.4.82 drawer
  contained none of them (the pre-change name sets: 22 personal
  + 16 work names; the dump's 57 tile nodes reflect the
  accessibility tree's duplication, so set comparisons in this
  entry use names).
- The apps appeared only after a framework-level restart
  (`adb root` + `stop` + `start`, performed to clear an
  unrelated settings-provider wedge). Neither the installs
  themselves nor the v0.4.82→v0.4.83 package-replace upgrade had
  refreshed the list: the post-upgrade drawer verification still
  showed the old set (57 tile nodes = the pre-change name sets).
  On the restarted v0.4.83 the refreshed drawer matches the
  package records: 23 personal names (including EnumDiag) and
  19 work names (the OBS-VESNA-156 set + Work EnumDiag + Work
  YouTube + Work YT Music). The same staleness spanned a
  launcher force-stop + restart during the work-profile cycle,
  so a launcher restart alone did not refresh it either — only
  the framework restart did.
- Nova's behavior on this axis was not established on this AVD
  (its Work-tab captures did not cover the late-installed apps).
- Environment note: the EnumDiag fixture (installer unknown,
  both users) is treated as environment and must be accounted
  for in future drawer set-comparisons. Provenance note (next
  cycle): PR #205 identifies it as the developer's QA-loop
  fixture (`com.vesnaresearch.enumdiag`, ROADMAP P3.3
  badge-compat verification on this AVD).
- Restored: nothing to restore; all layouts and settings at
  baseline.
- Evidence: `EVI-VESNA-003/parity155-*`, `parity156-*`.

## OBS-VESNA-165 — Drawer refresh triggers on v0.4.83 (#203 follow-up)

- On v0.4.83 (88), after the framework restart from
  OBS-VESNA-164's session: **a live refresh is confirmed**. With
  the drawer open, uninstalling the research fixture ProbeB
  (`com.vesnaresearch.iconprobeb`) removed its tile live, and
  reinstalling it brought the tile back — both while the drawer
  stayed open. Earlier in the same session an install made with
  the drawer closed appeared on the first drawer build (ProbeB
  present at the next open, 57 tile nodes).
- The v0.4.82 staleness (OBS-VESNA-164 — newly installed apps
  missing for 8.5–12 h across launcher restarts and the
  package-replace upgrade) did not reproduce on v0.4.83 in this
  configuration: #203's acceptance clause "appear on
  package-added while running" is satisfied on v0.4.83; the
  v0.4.82 defect remains the historical finding to fix.
- Restored: ProbeB uninstalled (its tile removed live again);
  workspace and rotation at baseline (portrait, auto-rotate on).
- Evidence: `EVI-VESNA-003/parity156-*`.

## OBS-VESNA-166 — v0.4.84 upgrade: complete work enumeration and the pause flow (#199 device verification)

- v0.4.84 (89) — the release carrying the #199 catalogue
  enumeration work (tag → commit 60c0704d, `fix(catalogue):
  refresh on work-profile suspension events (#199)`; the
  release body: "Enumeration verified complete on a managed
  work profile (YouTube, YT Music and every launchable activity
  listed; one entry per launchable activity, badges and
  adjacency kept)") — was installed over v0.4.83 (signer
  verified). Both workspace sets and the drawer survived.
- **Enumeration verified complete on this AVD's work profile**
  (the exact apps from the #199 set-diff): the drawer's work set
  is now **19 names** — the OBS-VESNA-156 set of 16 (Calendar,
  Camera, Chrome, Clock, Contacts, Drive, Files, Gmail, Google,
  IconProbe, Maps, Messages, Phone, Photos, Safety, Voice
  Search) plus **Work YouTube, Work YT Music and Work EnumDiag**,
  matching the profile's launchable work apps one-to-one; the
  v0.4.82 omission of the work YouTube/YT Music copies did not
  reproduce on v0.4.84 (the app state was unchanged between the
  observations, so the difference is not explained by app state;
  the release body indicates the enumeration side was addressed
  in this release). Personal side: 23 names including
  EnumDiag. Pairs adjacency and the work badges hold (visible in
  the settled capture).
- **The pause flow on v0.4.84** (work paused via Nova's Work tab
  → Turn off, QUIET_MODE verified): the work tiles remain in the
  drawer, bright with badges (no dimming, no banner — the
  same-conditions v0.4.82 behavior); tapping a paused work tile
  opens the system **"Unpause work apps?"** dialog (Cancel /
  Unpause) — not silent; choosing Unpause resumes the profile
  (QUIET_MODE cleared) and the pending launch then completes
  (Google Calendar's splash fired right after). Tap behavior on
  v0.4.82 remains unverified (the earlier attempt raced).
- Restored: work resumed via the dialog's Unpause button; the
  drawer at baseline (work set 19, badges, adjacency); ProbeB
  remains uninstalled.
- Evidence: `EVI-VESNA-003/parity156-*` (v084-*).

## OBS-VESNA-167 — Nova badge-dot render attempt on the AVD (#200 Nova-side data)

- Nova's listener was granted on the AVD (`cmd notification
  allow_listener`; binding verified), the probe's real
  notification was posted live (importance high, no group
  flags), and Nova's badge config was ON (Dynamic badges,
  Small). **No badge dot was observed** on the checked surfaces:
  the app's tiles in the drawer's category sections nor in the
  drawer search results (the personal and work copies both
  dotless; the work copy carries only the briefcase badge).
  Nova 9.0.1's search-results surface may simply not be a badge
  surface; combined with OBS-SYS-114's inconclusive matrix,
  Nova-side dot rendering stays undemonstrated on this AVD.
- Restored: listener disallowed (AiAi + Pixel Launcher remain),
  the notification cancelled via the probe's CANCEL action.
- Evidence: `EVI-VESNA-003/parity156-*` (nova-badge-check,
  nova-enum-search). Posted to #200 as the Nova-side reference
  for the product decision.

## OBS-VESNA-168 — Rotation with the drawer open (SYS-006 deep-pass, v0.4.84)

- With Vesna's drawer open (portrait, 57 tiles), forcing
  landscape (`accelerometer_rotation 0` + `user_rotation 1`)
  re-lays the drawer out live: 2400×1080, the tile set intact
  (37 visible incl. 8 work tiles), and returning to portrait
  restores the full 57-tile/16-work state in the 1080×2400
  frame. The drawer survives the rotation with no state loss.
- **Nova reference:** with Nova's drawer open (the Apps tab,
  Smart-Folders category list), the same forced landscape leaves
  the frame at 1080×2400 with the identical portrait layout —
  Nova's drawer does not re-layout in forced landscape on this
  build. A launcher-side rendering difference on this axis
  (Vesna re-lays out; Nova keeps the portrait drawer layout).
- Restored: `accelerometer_rotation 1`, `user_rotation 0` —
  Vesna's workspace verified against the saved baseline.
- Evidence: `EVI-VESNA-003/parity157-*`.

## OBS-VESNA-169 — v0.4.85 upgrade: the #198 paused-work flow device-verified

- v0.4.85 (90) — the release carrying the #198 paused-work
  banner/resume implementation (branch fix/work-paused-banner +
  the paused-work surface completion, merged as 7c53474f and
  df871dbc) — was installed over v0.4.84 (signer verified).
  Both workspace sets and the drawer survived the upgrade.
- **The paused-work surface device-verified** (profile paused
  via Nova's Work tab → Turn off, QUIET_MODE verified): the
  drawer shows the banner **"Work apps are paused. Resume to
  launch them and receive their notifications."** with a **TURN
  ON WORK APPS** button above the app grid; all work tiles stay
  in place, bright with badges (14 visible in the A–F window;
  the full 19-name work set verified after resume). Tapping a
  paused work tile (Work Calendar) opens the system **"Unpause
  work apps?"** dialog (Cancel / Unpause); Unpause resumes the
  profile (QUIET_MODE cleared) — the earlier silent no-op is
  resolved in v0.4.85.
- The banner's TURN ON WORK APPS button tap routes to the
  system Settings confirm flow by design: with Nova as the HOME
  role holder, Vesna's quiet-mode request throws
  SecurityException and Vesna intentionally sends the user to
  system Settings (the developer's #198 closing note). In this
  pass the Settings confirm was not completed; the resume was
  instead exercised through the paused-tile tap → the system
  Unpause dialog (above), which works reliably. The earlier
  "did not engage the resume" framing was a misread of this
  designed routing.
- Restored: work resumed via the dialog's Unpause; the drawer at
  baseline (19 work names, badges, adjacency); ProbeB remains
  uninstalled.
- Evidence: `EVI-VESNA-003/parity158-*`.

## OBS-VESNA-170 — v0.4.88 install + the #197 Work tab device-verified (option A)

- Build provenance: the AVD already ran v0.4.88 (93) from the dev's upgrade cycle; the
  pulled `base.apk` is byte-identical to the release asset
  (`VesnaLauncher-0.4.88.apk`, SHA-256 `88a74e7e…8b220d`, 2 118 476 bytes) and the APK
  verifies v2-only under the release certificate `21a9fb9c…e1c58` — the checked bits are
  the published release, not a local build.
- Switch: Settings → App drawer → **Work apps in their own tab** renders only on the
  managed-profile AVD (user 11 present), subtitle "Move work-profile apps to a dedicated
  Work tab in the drawer", default off; the row sits below the fold under Drawer icon
  size / Hide apps. Toggling flips the track grey (226,227,217) → green (73,103,46).
  The state persists across `am force-stop` + relaunch.
- Tab bar: switch on → the drawer gains an **Apps | Work** tab bar directly under the
  search field ([42,441][540,567] / [540,441][1038,567]); switch off → no tab bar and the
  inline merge returns (50 visible tiles / 14 `Work ` a11y tiles, same as cycle start).
- Work tab contents: 17 managed apps, Calendar … YT Music — alphabetical, plain visible
  labels ("Calendar" under the Work Calendar tile), a11y descriptions prefixed `Work`,
  and the blue badge (26,115,232): the first
  screen shows 15 uniform 24×24 badge blocks (~467 solid px each) at one fixed tile
  offset (+142..166, +101..125); a first-row screenshot shows the badge on every icon.
  Composition equals the profile's launchable work set: OBS-VESNA-157's 17 minus Google
  plus EnumDiag. Google is installed and enabled in user 11 (`installed=true
  hidden=false suspended=false`) but has **no LAUNCHER activity in user 11**
  (`cmd package resolve-activity --user 11 -c LAUNCHER` → "No activity found", while
  YouTube resolves) — so both launchers' work lists legitimately omit it today; the
  OBS-157-era Google presence reflects earlier profile state.
- Apps-tab exclusion: the live Apps grid carries no badge-slot blocks — every
  exact-blue cluster is icon artwork at non-badge offsets (e.g. a 47×47 block inside a
  tile, never a 24×24 slot at the fixed offset). The EnumDiag/IconProbe entries in the
  Apps grid are their user-0 copies (`pm list packages --user 0/11` shows both).
- Pause affordance: the Work tab carries **Turn off work apps** above the tiles; with
  Nova as the HOME role holder the tap opens `com.android.settings` (the #198 quiet-mode
  fallback), no pause initiated and user 11 stayed running.
- Search per tab: query `ca` typed on Apps re-arms in the Work tab's focused field
  (`EditText 'ca'`) and filters it (Work Calendar/Work Camera only).
- Hidden work apps: Hide apps is an inline per-profile-copy switch list on the same
  settings page (Calendar/Work Calendar/Camera/Work Camera/… rows). Work Calendar
  hidden → the Work tab's first row becomes Camera/Chrome/Clock/Contacts (screenshot:
  plain labels + badges, no Calendar); unhidden → restored.
- Scroll-reset unexercised: the 17-tile Work tab fits without scrolling on this AVD
  (5 rows, no overflow), so the PR's scroll-reset claim has no device surface here.
- Not device-testable: the no-profile drawer-unchanged case (single managed-profile
  AVD); PR #208 covers it with view tests — kept as release-side evidence only.
- Method note: uiautomator dumps again returned a merged tree — the previous tab's grid
  persisted as a stale layer alongside the live one (personal rows at y=167 sit above
  the tab bar, proving they are not rendered). All conclusions above were pixel- or
  screenshot-verified; dump structure was used only for navigation.
- Restored: switch off (track grey), Work Calendar unhidden, work profile resumed,
  drawer inline at 50/14 as at cycle start; no snapshot refresh needed (the v0.4.88
  baseline already exists from the dev's upgrade cycle).
- **Residual defect found (kin #199): the inline merge on v0.4.88 enumerates only 15
  work copies — Work YouTube and Work YT Music are missing** — while the same release's
  Work tab lists both and `pm`/`resolve-activity` show them installed, enabled,
  non-hidden and LAUNCHER-resolvable in user 11. The live inline list provably ends at
  Work Safety (scroll-stabilized bottom row y≈1909 at the live pitch; 3 consecutive
  no-new-name captures). v0.4.84/85 enumerated the full inline set (OBS-VESNA-164/166),
  so the regression window is v0.4.86–88 — the releases carrying the Work-tab slice
  refactor (PR #208). Filed as facts on #199; not counted against #197's acceptance.
- Evidence: `EVI-VESNA-003/parity159-*`.

### OBS-170 addendum (same cycle, review follow-up) — intermittent broken tab-slice render captured

- While re-exercising the Apps tab for a full-height exclusion sweep, the drawer was
  captured in a broken state: the tab bar rendered with the **Work pill selected**
  (pill-half mean signature matches the known Work-active reference
  `parity159-C-worktab-fresh2`: apps-half lighter, work-half darker) but the grid below
  rendered the **merged personal+work catalogue** — adjacent pairs with badges
  (Contacts | Work Contacts | Drive | Work Drive …), no *Turn off work apps* row — and
  stayed broken across the whole scroll sweep
  (`parity159-Q-s0…s4`, `parity159-R-now`; crops `apps-sweep-crop.png`, `R-crop.png`).
- As captured, the state violates the #197 acceptance's Apps-exclusion criterion: work
  tiles with badges render on the tab surface regardless of which slice it claims.
- **Not reproduced in three replays**: plain reopen (E1: clean Apps, personal-only,
  no badges), explicit Work tap → close → reopen (E2b: clean Work, 17 + Turn-off row),
  and an exact settings OFF→ON → BACK → first-open replay (P3: clean Work). The clean
  states were pixel-verified, not only dump-read.
- The broken render also re-confirms the inline-surface omission independently: the
  merged pairs enumerate Work Calendar…Safety only — Work YouTube/YT Music absent
  there as well (see the #199 facts above).
- Suspected race between tab restore and slice application on the first drawer open
  after enabling the switch; needs developer attention.
- Restored afterwards: switch off, drawer inline (no tab bar), 14 work tiles visible —
  baseline as at cycle start.

## OBS-VESNA-171 — v0.4.89–91 upgrade + the #200 notification dots device-verified

- Upgrade cycle: `baseline_research_0.4.91` saved on the healthy post-install VM
  (v0.4.91, versionCode 96; asset SHA-256 `34c9f915…91e898`, release cert
  `21a9fb9c…e1c58`), proved by kill + relaunch with `-snapshot baseline_research_0.4.91`
  (versionName 0.4.91, Nova HOME, sw411dp config) and `baseline_research_0.4.88`
  deleted. Release content: v0.4.89 = notification dot badges (#200, PR #219);
  v0.4.90 = badge fixes (recycle-safe, dark token, a11y suffix, #220); v0.4.91 =
  closed-folder drop onto an app displaces it (#169, PR #221). No drawer/enumeration
  commits — the #199 inline YT* omission and the OBS-170-addendum intermittent render
  are not fixed in these releases.
- Settings surface (en-US): App drawer → **Show notification dots** ("Draw a dot on app
  tiles that have an unread notification. Only package names are read — never
  notification text.", default off) + **Notification access** deep-link row. Both sit
  below the Hide-apps list; note the settings search does not surface them (searches
  for `notification`/`dot` return No settings found) — row-walking only.
- Grant: the deep-link opens the system *Notification read, reply & control* page;
  Vesna Launcher → Allow + the system confirmation dialog. `enabled_notification_listeners`
  gains `dev.vladon.vesna.launcher/.notifications.VesnaNotificationListener`.
- Dot appears: a running Clock timer (30s set, real deskclock notification) lights
  **red #BA1A1A dots on both Clock copies** — the personal and the Work tile in the
  drawer (two 492-px 26×26 solid blocks at one tile offset), visible in the inline
  merge with the switch off, and the **dock copy's** a11y description also announces it.
  Screenshot evidence: dots co-render with the work briefcase badge on the Work Clock
  icon (the acceptance's icon-pack/work-badge pixel-consistency point).
- A11y: dotted tiles' content descriptions gain the localized suffix —
  `Clock, has notifications` / `Work Clock, has notifications` (PR #220's announcement).
- Dot clears: stopping the timer removes the notification; the drawer re-renders with
  **zero** #BA1A1A pixels on screen.
- Not exercised on device: group-summary skip and hidden-app respect (covered by the
  dev's `NotificationListenerBadgeTest` 5/5 + slice tests, QA record
  VESNA-QA-BADGE-DOTS); per-profile dots need a work-profile grant (recorded limitation);
  a live Nova-dot style comparison was skipped — the timer's heads-up card covered
  Nova's icon top, and the #200 scope decision went dot-only by design, so no style
  parity claim is made (Nova's pipeline itself is documented in OBS-SYS-112/113).
- EnumDiag probe note: its POST/CANCEL broadcasts completed result=0 but posted no
  active NotificationRecord — not usable as a badge source; the Clock timer (the dev
  QA's own source) was used instead.
- Env deltas kept after the pass (documented): Vesna's listener granted and dots
  enabled in the live VM; the saved snapshot keeps shipped defaults (dots off,
  un-granted) so future cycles re-verify default-off. Settings-search misses for the
  dots rows recorded above.
- Evidence: `EVI-VESNA-003/parity160-*`.

## OBS-VESNA-172 — launch-timing pairs + post-reboot first load on v0.4.91 (QA-009 refresh, #195 data point)

- Warm-system force-stop pairs (6×, emulator-5588, concurrent `mCurrentFocus` TTI polling
  per the QA-009 refresh; TotalTime / concurrent TTI):
  - Vesna v0.4.91 (96): COLD med **435.5 ms** (min 376 / max 471), cold TTI med **224 ms**;
    WARM med **274 ms**, warm TTI med 130.5 ms.
  - Nova 9.0.1: COLD TotalTime reported 0 ms in all six pairs (the system treats the
    task as resumed — the known TotalTime-reads-zero accounting); its concurrent TTI
    cold med **125 ms**; WARM TTI med 88.5 ms.
  - v0.4.91's warm-system cold (435 ms) is ~5× better than the v0.4.81 era (1908 ms) and
    matches the #195 warm reference (434 ms).
- Post-reboot first load (two full `adb reboot` runs, boot_completed-gated):
  - run 1: Vesna first-launch TotalTime **809 ms**;
  - run 2: TotalTime **1071 ms**, with a 5-frame screencap loop (~0.35 s cadence + ~0.5-1 s
    capture latency): the frame at +2.1 s still showed **Nova's workspace**, and the next
    frame (~2.5-3 s) showed **Vesna's home fully settled with every icon**, byte-identical
    to all later frames (screencap diff 0.00). Nova's own desktop appeared sub-second after
    `boot_completed` (system-driven HOME start — this is why Nova reads as "instant":
    its cold load runs inside the boot sequence before the user can observe it).
  - Versus the #195-era v0.4.81 numbers (TotalTime 1.8-1.9 s, icons at 4.4-6.3 s):
    v0.4.91 is ~2× faster on the first frame and settles within ~2.5-3 s, meeting the
    ticket's acceptance (~1 s first frame / ~2.5 s icons) at the margin.
- Source-side root cause for the remaining settle gap (research-tree read, vladon/
  vesna-research): `AppDiscovery.discover()` calls `activity.getBadgedIcon(dpi)` for every
  activity of every `launcherApps.profiles` entry (~190 calls across user 0 + user 11 on
  this AVD), and `LauncherController.state = combine(_apps, workspaceRepository.items)`
  stays at the empty default until the whole discovery pass completes — so the first
  frame renders with whatever is on screen until discovery finishes, and the icon-complete
  grid arrives in one jump. Nova (Launcher3 heritage) renders its first frame from its
  persisted launcher DB and refreshes discovery async, which is the structural difference
  the reporter perceives. Fix direction (dev's call): persist the app catalogue + icon
  cache across launches, render the first frame from cache, and refresh discovery
  incrementally off-thread (the v0.4.87 resume self-heal already runs off-thread; the
  gate is the discovery-first state emission).
- Method notes: Nova TotalTime reads 0 on force-stop relaunch (resumed-task accounting) —
  use concurrent focus TTI for cross-launcher comparisons; screencap capture latency
  ~0.5-1 s makes frame timestamps upper bounds (QA-009 limitation).
- Evidence: `EVI-VESNA-003/parity160-settle-00..04.png`, `settle-f0/f1.png`;
  `.tmp/launch_pairs.py`.

### OBS-172 addendum 2 — the snapshot-restore path (the slow one)

- Third path measured: kill + relaunch with `-snapshot baseline_research_0.4.91`
  (restore +27 s to boot_completed, Nova focused at +37.5 s — its desktop was already
  rendered inside the snapshot), then the first Vesna `am start`:
  - TotalTime **2288 ms** (vs 809/1071 ms post-reboot, 435 ms warm) — 3-5× the other paths;
  - screencap loop: content still changing at +4.36 s → +6.12 s, **fully settled by
    +7.82 s** (frames 3-4 identical; `parity160-snapsettle-00..04.png`).
- This is the only launch path that still overshoots the #195 acceptance sizing
  (~1 s frame / ~2.5 s icons), and the plausible scenario behind "the first cold load
  is slow": Nova reads as instant because its rendered desktop is part of the snapshot
  itself. PackageManager/IconCache/LauncherApps handshakes re-run against a restored
  system on this path, so the discovery-first state emission pays full price.

## OBS-VESNA-173 — v0.4.92 upgrade + the #176 empty-page auto-removal FAILS on edge-drag moves

- Upgrade: signed v0.4.92 (97) release asset installed over the snapshot-restored VM
  (SHA-256 `fd430bf9…4e3d966`, release cert `21a9fb9c…e1c58`), `baseline_research_0.4.92`
  saved, prove-loaded (gate iter 1: versionName 0.4.92, HomeActivity focused, HOME=Nova),
  `baseline_research_0.4.91` deleted. Workspace baseline before tests: one Home page,
  19 pins (incl. YT Music at [31,1603] and Voice Search at [549,1244]), dock 4.
- **The #176 acceptance criterion FAILS on device**: moving the last pin off a secondary
  Home page by an edge-drag does NOT remove the emptied page.
  - Case 1 (YT Music): drag to the right edge created page 2 with the single pin
    (`Home page 2 of 2`); dragging it back to page 1 through the left edge landed the pin
    in its origin cell but left page 2 in place — the counter stayed `Home page 1 of 2`,
    the `Next home page` arrow rendered real content, a swipe reached the still-empty
    page, and the empty page **survived a launcher force-stop + restart** (it even came
    back as the active page).
  - Case 2 (Voice Search, clean re-test in the same session): same two-move sequence —
    the emptied page 2 again persisted.
  - Manual `Remove empty page` (Home options on the emptied page) still works and was
    used for cleanup — that keeper of the acceptance is intact.
- PR #223's stated triggers include "pin page moves", and `PageAutoRemovalTest` 5/5
  passed on the candidate — so the drag-commit path exercised by real edge-drag moves
  appears not to reach the auto-removal trigger the instrumentation covers. Suggest
  checking the cross-page drag commit route (the existing-neighbor edge route, #163)
  against the trigger wiring.
- Recovery notes (test-harness damage, all repaired and visually verified):
  the restore drop of YT Music landed on a folder pin that had appeared in YT's origin
  cell during the moves (folder join, #156 semantics), and a second restore mistake
  removed the Voice Search pin from the workspace instead of moving it. Final state:
  re-added Voice Search from the drawer (Add to workspace → placed at [549,1244]),
  extracted YT Music from the folder (Remove from folder → placed at [31,1603] after
  the emptied folder auto-removed), deleted the extra Voice Search copy
  (Remove from workspace), removed the empty page 2 manually. Layout asserted EXACT
  against the saved baseline (JSON diff clean; remaining "diff" entries were the dock
  leaking into the compare set and the TMoble↔SIM Toolkit label mapping).
- uiautomator dumps were unreliable throughout this pass (stale layers kept reporting
  both `Folder` and `YT Music` at the same cell, and missed rows entirely); every
  conclusion above is pixel- or screenshot-verified (`parity161-*` crops and full
  screenshots).
- Nova cross-check: Nova's desktop is byte-identical before/after the cycle
  (settle-00 vs post-pass diff 0.02) — untouched, its emptied-page auto-removal
  behavior was already documented in #176's comparison.
- Evidence: `EVI-VESNA-003/parity161-*`.

## OBS-VESNA-174 — the persistent bottom pills are Vesna-only; decision request filed (#228)

- The workspace always renders two bottom pills: `⋯` = Home options (wallpaper, Add home
  page, Go to page…, Remove empty page, Vesna settings, Default launcher) and the 3×3
  grid = Open app drawer. They never hide (a11y descs `Home options` / `Open app
  drawer`), on every page. Nova 9.0.1 has no persistent buttons: drawer = swipe up,
  settings menu = long-press on empty space.
- The pills are additive: the drawer also opens via the upward swipe, and long-press on
  empty space opens the same Home options menu (`HomeActivity.onEmptyAreaLongClick`) —
  removing them would remove visible entry points, not capabilities.
- First documented in the OBS-VESNA-001-era baseline description ("search pill (grid
  icon + more button)"); no prior ticket. Decision request filed as **#228** (keep /
  gesture-only / first-run-hint middle ground).
- Evidence: `EVI-VESNA-003/parity161-K7-final.png` (pills on the single-page workspace).

### OBS-174 addendum — decision recorded: the pills go (full Nova parity)

- The product owner recorded the decision on #228 (2026-11-26): full Nova parity —
  the persistent Home options / Open app drawer pills are removed; the workspace goes
  gesture-only (swipe-up drawer, long-press empty space for the Home options menu).
  Implementation acceptance criteria posted on #228 (no pill nodes on any page state,
  both gesture routes preserved, TalkBack path documented, counter/navigation
  regressions watched). Implementation now on the dev queue; device verification of the
  removal follows in a later cycle.

## OBS-VESNA-175 — v0.4.93-95 upgrade pass; truncated labels + bottom search bar on 0.4.95 (triage pending)

- Upgrade: signed v0.4.95 (100) installed (asset SHA-256 `a036c271…413`, release cert
  `21a9fb9c…e1c58`), `baseline_research_0.4.95` saved (state includes the observations
  below — triage pending), `baseline_research_0.4.92` NOT yet deleted pending triage.
  Release content: v0.4.93 = unlock from the locked notice, session-scoped + auto-relock
  (#177/#224); v0.4.94/95 = optional persistent search bar opening the drawer search
  (#186/#226); v0.4.95 = label size and font for Home/dock labels (#173/#229). My open
  defects (#199/#176/intermittent) were NOT addressed in 93-95.
- **New divergence on 0.4.95 — truncated labels**: every workspace/dock label truncates
  to 1-3 characters + ellipsis («C…», «Dr…», «Y…») where Nova renders full labels
  (Contacts/Drive/Files…). Suspected link: the #229 label size/font defaults interacting
  with the 4-column grid width. Screenshot `parity161-A0-95.png`.
- **New surface — persistent bottom search bar** (#226): a `Search apps` field now
  renders below the dock, full width. Nova has no such bottom bar (its drawer search is
  inside the drawer). Full-copy question: keep (if considered Nova-like) or remove.
- **Geometry shift**: tile heights shrank (~15 px), the grid ends higher, the dock row
  and the Home options/drawer pills moved up into near-collision with dock icons
  (`Home options` [403,1902] vs dock Clock [805,1893]); the grid pill visually overlaps
  Chrome's dock icon in the screenshot.
- Settings search gap RE-VERIFIED on 0.4.95: `notification` → No settings found.
- Triage pending next cycle: truncated labels (defect vs label-size default), dock/pill
  collision, search-bar keep-or-remove vs Nova, re-verify #176/#199/intermittent on
  0.4.95, snapshot deletion of 0.4.92 after triage.
- Evidence: `EVI-VESNA-003/parity162-A0-95.png` (saved as parity161-A0-95.png by the
  in-kernel PFX), `A0-view.png`.

### OBS-175 addendum — triage corrections and the dock-label defect (#231)

- CORRECTION to the entry above: the workspace/dock **grid** labels are NOT truncated on
  v0.4.95 — the label zones are pixel-identical to v0.4.92 (1372 text px, same extents).
  The "truncated labels" reading was an artifact of viewing downscaled screenshots.
- The REAL defects, pixel-measured on the dock row:
  1. **Dock labels truncate** («Ca…» / «Ch…» / «Cl…» ~110 px boxes vs full
     «Calendar» / «Chrome» / «Clock» ~140 px on v0.4.92) — dock-label-specific; the
     grid labels are unaffected. Persists with the search bar Off (Label size 100%,
     Inter Medium defaults). Filed as **#231**.
  2. **Pill/dock collision with the search bar shown** (placement Below the dock,
     default): the Home options (⋯) pill repositions onto the Camera dock icon and the
     drawer-grid pill onto Chrome. Search bar = **Off** clears the overlap — and per
     the #228 full-copy directive (Nova has no bottom search bar) the Off state is the
     parity state, so the search bar was set to Off permanently on this AVD.
- The 15 px tile-height shrink and the ~75 px bottom-block rise vs v0.4.92 remain
  visible with the bar Off — cosmetic deltas of the #226/#229 passes, recorded but not
  defect-filed.
- Snapshots: `baseline_research_0.4.95` re-saved over the triaged state (search bar
  Off, restored layout), and `baseline_research_0.4.92` deleted.
- Evidence: `parity161-A0-bottom.png` vs `parity161-K7-bottom.png` (full-resolution
  dock-row crops), `R5-bottom.png` (post-Off state).

### OBS-175 addendum 2 — bisected: the breaking commit is #229 (79b72ec); fix branch delivered

- Downgrade-bisect with fresh-seeded docks (pm clear per version; release assets,
  `install -r -d`; crops `parity162-bisect-v92..95.png`): dock labels render FULL on
  v0.4.92/93/94 and truncate («Ca…» ×4, ~2× glyph size) exactly on v0.4.95 —
  **breaking commit `79b72ec` (#229, label typography)**, the only functional commit
  in that range.
- Root cause: px/sp unit bug — `AppIconView.applyLabelTypography()` passes a PX-captured
  `baseLabelTextSizePx` into `TextView.setTextSize(Float)` (SP units) → dock labels
  render at density-times size (~2.6× at 420 dpi) and ellipsize. Pixel glyph growth
  matches the density factor.
- Fix delivered on the parity-worktree branch
  [`parity/pills-removal`](https://github.com/vladon/vesnalauncher/tree/parity/pills-removal)
  commit `1893658` (one line: `TypedValue.COMPLEX_UNIT_PX`; `compileDebugKotlin` green).
  Facts + branch posted on #231.
- End state on the AVD: release v0.4.95, fresh-seeded workspace (the 17-pin parity
  layout was consumed by the bisect wipes; the exact layout is restorable from the
  `parity161-baseline.json` map + the saved snapshot lineage if needed).

## OBS-VESNA-176 — v0.4.96-107 upgrade: the parity batch landed; full A/B verification

- Upgrade: signed v0.4.107 (112) installed over the bisect-fresh-seed state (asset
  SHA-256 `220dd870…c0012d`, release cert `21a9fb9c…e1c58`). Releases 96-107 carried the
  dev's implementation of the parity audit: work tab always-on (#236, my 42287ae
  cherry-picked — device-verified by the dev per VESNA-QA-WORK-TAB-ALWAYS-ON), #231 dock
  label px fix + controls lift (#235), page transition slide (#234), pages follow finger
  (#238), page loop + indicator choice (#240), wallpaper scroll with off (#241), outward
  swipe opens the drawer (#233), make-this-page-main (#230), gesture bindings +
  swipe-down notifications + None binding (#242-244), a11y up-navigation label (#246),
  orphan work-tab strings dropped (#239).
- **#199 RESOLVED on 0.4.107**: the drawer is always tabbed now (no merged-inline
  mode left to omit entries) — the Apps tab lists all 23 personal apps **including
  YouTube and YT Music** (the omitted pair), the Work tab lists the full 17-entry
  managed set; both verified by dump + screenshot.
- **Work tab always-on VERIFIED**: the Apps | Work bar renders with the switch gone;
  the Work tab carries the Turn-off row; the Apps tab keeps the bar (my parity
  semantics adopted: "Apps keeps the bar + merged list").
- **#231 VERIFIED fixed**: dock labels render FULL («Calendar», «Camera», «Camera» with
  work briefcase badges co-rendering) after re-adding dock pins on the fresh-seed dock;
  the px/sp density-times-size truncation is gone (dev implemented the px-unit fix per
  my #231 diagnosis).
- **Settings surfaces verified present**: Gestures & input page (Double-tap on empty
  space, Expand notifications, Swipe down on empty space, Open the app drawer, Open
  Settings, Open search, Two-finger swipe up, Unassigned); Home screen page rows: Loop
  pages, Page indicator, Page transition effect, Wallpaper scrolling, Label font (Inter
  Medium default/Inter Regular/Nunito), Label size (100%), Search bar on Home
  (Below/Above/Off), Dock/Home icon size, Lock workspace layout + Automatically relock.
- **Settings search gap persists on 0.4.107**: `notification` → No settings found
  (the dots/style rows still do not surface via search).
- **Pills still render** (Home options + Open app drawer) — the #228 removal is not in
  96-107; implementation map stands.
- Snapshots: `baseline_research_0.4.107` saved (settled post-verification state) and
  prove-loaded (versionName 0.4.107, Vesna focused); `baseline_research_0.4.95`
  deleted. The AVD workspace is the fresh-seeded layout (bisect wipes consumed the
  restored 17-pin layout; the exact map stays in `parity161-baseline.json`).
- Audit statuses updated: NOVA-PARITY-AUDIT §1 items 3/5/6 re-scoped (work tab shipped
  + always-on; #199 moot-resolved by the tabbed architecture; settings-search persists);
  §2 items 8/11/12 partially landed (work tab, page extras, gesture bindings phase 1).
- Evidence: `EVI-VESNA-003/parity162-*`.

### OBS-176 addendum — re-checks on v0.4.107: #176 persists; #199 moot-resolved; intermittent not reproduced

- **#176 re-confirmed broken on v0.4.107**: an injected edge-drag moved the last pin
  (EnumDiag) off a freshly created secondary page; the emptied page persisted
  (pager 2 dots after the move). Restore: the pin was extracted from an accidental
  folder join (drop onto the Folder cell) and the empty page removed via the manual
  Remove empty page keeper. Caveat recorded: injected-swipe limitation (the dev's
  #249 walkthrough hit the same wall) — real-finger drags may behave differently.
- **#199 moot-resolved by the architecture**: the always-tabbed drawer leaves no
  merged-inline surface for the omission; Apps tab = all 23 personal apps (YouTube +
  YT Music present), Work tab = the full 17. #199 stays closed.
- **Intermittent Work-tab render: not reproduced on 0.4.107** — Work/Apps toggles and
  the work-tab passes this cycle rendered clean slices (Work tab: work-only + Turn-off
  row; Apps tab: personal-only). The 0.4.95-era capture stands as the only occurrence.
- **Fresh-seed layout note (v0.4.107 seed)**: the default workspace seeds personal and
  work-app pins as inline pairs with badges (Chrome/Clock/Contacts/Drive/Files/Gmail/
  IconProbe/Maps/Messages twins + Folder + dock Calendar/Camera twins) — 24 tiles on
  one page; different from the v0.4.92-era seed. Post-verification the state was
  restored to this exact seed layout (EnumDiag pair in place, single page).
- Item re-verified: **Work tab always-on** (bar without the switch) and **#231 dock
  labels** (full «Calendar»/«Camera» after re-adding dock pins — the px/sp fix works
  on the release).

## OBS-VESNA-177 — v0.4.119: CRITICAL upgrade crash (#267); gesture-only desktop verified; widget picker landed

- **CRITICAL DEFECT (#267)**: upgrading to v0.4.119 over pre-widgets data crash-loops
  the launcher — Room rejects the ENG-102 widgets-table migration
  (`Migration didn't properly handle: widgets(WidgetEntity)`, FATAL on every start,
  Nova takes over). Fresh install (pm clear) is unaffected: v0.4.119 launches
  (8224 ms COLD) and the widget feature works from scratch. Repro path + Expected
  schema captured (`parity162-migration-crash.txt`); the Found section was truncated
  by the logcat buffer. Filed as #267.
- **Gesture-only desktop VERIFIED on v0.4.119** (#254 landed in v0.4.109): no
  Home options / Open app drawer pills on the workspace (dump + screenshot); the
  long-press empty-space menu works with all items preserved: Vesna settings, Set
  wallpaper, Default launcher, **Add widget** (the #149/#261 picker entry), Add home
  page. Nova-presentation parity reached for the pills surface.
- **Widget ecosystem quick-verify** (ENG-102 slices in 112-119): Add widget entry
  present in the Home options menu on the fresh database — the picker pipeline works
  from scratch; deeper placement/resize/undo verification next cycle.
- **Dock labels FULL on 0.4.119** (the #231 px/sp fix holds; the dock pins survived
  pm clear re-seed: Calendar ×2 / Camera ×2 with work twins).
- Upgrade-bisect result (from the previous pass): v0.4.92-94 dock labels full,
  v0.4.95 truncated — the breaking commit was #229 (79b72ec); the dock-label
  px/sp regression was fixed in #235 (v0.4.96) per the dev's release notes.
- Audit statuses: §1 item 5 (pills) → RESOLVED+verified on v0.4.119; §2 item 22
  (widget picker) → implemented, quick-verified; remaining: popup-content toggle
  (ADR-NOTIF-1 revision required), Dynamic-style mapping, test button.
- Evidence: `parity163-fresh119.png`, `parity163-menu.png`,
  `parity162-migration-crash/full.txt`.

### OBS-176 addendum 3 — the #267 migration defect precisely diagnosed

- The upgrade repro on a v0.4.92-era fresh-seed database: the 119 upgrade **launched
  successfully this time** (TotalTime 6184 ms WARM) — the earlier crash depended on the
  database state that had passed through the 95→107→111 upgrade chain (data-dependent).
- The persistent crash-buffer record yielded the FULL Expected/Found TableInfo dump:
  the `widgets` **columns are identical** (9 columns, same names/notNull/pk), and the
  mismatch is the **indices**: the migration created `index_widgets_appWidgetId` and
  `index_widgets_pageId` (both unique=false) while `WidgetEntity` declares no indices.
  Room's TableInfo.equals fails on the indices → the crash loop.
- Precise diagnosis + fix directions posted on #267 (comment 7261196265): drop the
  extra CREATE INDEX statements from the migration, or declare the indices on the
  entity. Full dump: `parity163-migration-full.txt`.

### OBS-176 addendum 4 — refined bisect: the breaking release is v0.4.111

- Upgrade-chain bisect with a fresh-seeded database per step (`pm clear` between
  versions; cross-version data incompatible): v0.4.92 fresh seed → 95 → 107 all launch
  (COLD 4357/4917/4106 ms), **v0.4.111 kills the launcher** (install Success, launch →
  pid DEAD, focus falls to Nova); the subsequent v0.4.119 install then failed
  (post-crash package state) until a recovery pass.
- **Breaking release: v0.4.111 (versionCode 116) — the ENG-102 slice 1 widget host
  (#256, 3bbaaf24)**, the commit introducing the `widgets` table and its migration.
  v0.4.119 inherits the broken migration on any pre-slice-1 database.
- Full findings posted on #267 (comments 7261196265 + 7261420782): columns identical,
  mismatch = the two `index_widgets_*` indices the migration creates while the entity
  declares none; fix directions (drop the CREATE INDEX statements or declare the
  @Index annotations); repro = any database predating slice 1.
- The 17-pin restored layout was consumed by the bisect wipes (pm clear); the AVD now
  runs the v0.4.119 fresh-seeded state; the exact pre-bisect layout map remains in
  `parity161-baseline.json` if a rebuild is needed.

### OBS-177 addendum — picker catalog verified; snapshot cycle 0.4.119 completed

- The **Add widget → picker catalog verified on device**: the dialog renders the
  **Search widgets** field (searchable per #261) and a grouped catalog with sizes
  (Chrome Shortcuts 4×2, Chrome Dino 4×5, Chrome bookmarks 4×5, Chrome search) — the
  WIDGET-001..008/#149 picker surface works from a fresh database.
- Snapshot cycle corrected: the first `baseline_research_0.4.119` save actually baked
  the **v0.4.111 state** (the bisect had left v0.4.111 installed — the "install 119"
  in that pass had failed on a vanished TEMP apk and I missed it). Re-installed
  v0.4.119 (asset `ab029ec8…` re-verified), pm clear, re-saved the snapshot over the
  true 0.4.119 state and proved the reload (versionName 0.4.119, Vesna focused,
  no pills). `baseline_research_0.4.107` had been deleted earlier as planned.
- Lesson recorded: after ANY bisect/upgrade chain, re-check `dumpsys package
  versionName` IMMEDIATELY before snapshot save — the save bakes whatever is
  installed, not what was intended.
