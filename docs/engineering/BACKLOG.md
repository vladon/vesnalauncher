# Engineering Backlog

The single authoritative list of engineering work items. Ownership of content:

- Item definitions and status live **here only**.
- Sequencing and dependencies live in [ROADMAP.md](ROADMAP.md).
- Research-ID correspondence and verification state live in
  [REQUIREMENTS_TRACEABILITY.md](REQUIREMENTS_TRACEABILITY.md).

Status vocabulary: **proposed** (defined, not yet approved for implementation),
**ready** (approved, may start when its dependencies are green),
**in-progress**, **done** (with a link to the verifying run or commit).
Listing an item here implies no approval and no product/privacy decision; gates
are named explicitly.

---

## VESNA-QA-002: HOME and launch-return verification (done)

**Status:** done — device run recorded 2026-11-18 on the dedicated API 35 AVD;
full reproducible record:
[verification/VESNA-QA-002.md](verification/VESNA-QA-002.md). The Android 8
(API 26) legacy follow-up — Settings chooser selection and the
Calculator → HOME return replay — is appended to the same report as
[VESNA-QA-002B](verification/VESNA-QA-002.md#api-26-follow-up-vesna-qa-002b)
(2026-11-19, [PR #37](https://github.com/vladon/vesnalauncher/pull/37)).
**Priority:** P0 (first item). **Depends on:** nothing; reuses the **existing
dedicated API 35 AVD** — no new device work is required to start.
**Research:** none — this is a Vesna platform baseline item and carries **no
approved research ID**.

Verify on the dedicated Vesna AVD (the stock launcher may stay installed;
removing it is not required):

1. Vesna registers as a HOME launcher: the system offers it in the home-app
   selection (`RoleManager` role request on API 29+, home settings on older).
2. After selection, Vesna is the default home: pressing HOME from any app
   returns to the Vesna workspace.
3. Launch an app from workspace/dock/drawer, press HOME, and the workspace is
   restored as left (drawer closed per `singleTask`/`onNewIntent` behavior).
4. **Cleanup restores the previous HOME holder** — the device is returned to the
   HOME selection it had before the run.

Record what "HOME works" means for the 0.4.1 product baseline **first**, since
no research scenario covers this: write down the acceptance assertions, then
automate or script them. On completion, add the run record link to
[REQUIREMENTS_TRACEABILITY.md](REQUIREMENTS_TRACEABILITY.md#home-role-and-launching).

<a id="vesna-qa-003-package-lifecycle-verification-partial"></a>

## VESNA-QA-003: package lifecycle verification (done)

**Status:** done — includes disabled-app pin retention verified on API 35 by
[VESNA-QA-003F](verification/VESNA-QA-003F.md). The earlier drawer-side run
(2026-11-19, dedicated API 35 AVD) is recorded as **VESNA-QA-003A**:
[verification/VESNA-QA-003.md](verification/VESNA-QA-003.md). Install →
drawer, same-package update, disable/re-enable, and uninstall (incl. launcher
process restart and uninstall-while-dead) passed. After
[PR #15](https://github.com/vladon/vesnalauncher/pull/15) restored drawer drops,
[VESNA-QA-003B](verification/VESNA-QA-003B.md) verified pinning, upgrade
retention, and folder cleanup on uninstall on API 35. Disabling an app removed
its workspace and dock placements. Re-enabling it restored drawer discovery.
[VESNA-QA-003C](verification/VESNA-QA-003C.md) (2026-11-19, API 35) verified
the managed-profile case end to end: a shell-provisioned work profile's
fixture was discovered in the drawer, a drawer-drag pin persisted with the
profile's `userSerial`, launching opened the fixture in the work profile, and
a work-only uninstall deleted exactly the work-serial placements while the
personal package and pin survived, stable across a launcher restart.
[VESNA-QA-003D](verification/VESNA-QA-003D.md) (2026-11-19, API 35) verified
uninstall with simultaneous workspace, dock, and folder placements: all three
fixture rows left within seconds, the folder dissolved, and a cold relaunch
showed no ghost entries. The dock folder-capacity defect found in this line
(VESNA-BUG-003) was fixed in [PR #26](https://github.com/vladon/vesnalauncher/pull/26)
and device-verified in [VESNA-QA-003E](verification/VESNA-QA-003E.md)
(2026-11-19, API 35). Disabled apps now keep their stored workspace and dock
positions and folder memberships. They reappear on re-enable; uninstall
still removes pins for the affected profile.
Fixture methodology is recorded at
`D:/orca/scratch/vesna-qa-003/` (hand-built debug APKs: same
package/component/signature, two versionCodes, no permissions).
**Priority:** P0. **Depends on:** the AVD inventory from
[VESNA-QA-002](#vesna-qa-002-home-and-launch-return-verification-done).

Verify the `PackageChangeMonitor` → stale-cleanup path end to end:

- Uninstall an app pinned to workspace, dock, and a folder: all entries leave the
  UI **and** the database (no ghost cells after restart).
- Update an app (same package, new version) in place: entries and order survive
  (`PackageEvent.Replaced` path).
- Disable an app with `pm disable-user`: it is hidden without changing its
  pins or folder memberships, including across a launcher restart.
  Re-enabling restores its icons.
- Repeat at least one case across a managed profile if the AVD supports one
  (also feeds the managed-profile row in
  [REQUIREMENTS_TRACEABILITY.md](REQUIREMENTS_TRACEABILITY.md#data-and-platform-behaviors-without-research-ids)).

## VESNA-QA-004: migration and restart verification (done)

**Status:** done. Separate API 35 runs verified historical migrations and
restart behavior. **Part A,
migrations:** `RoomMigrationQaTest` (merged as
[PR #13](https://github.com/vladon/vesnalauncher/pull/13), merge `14ec712`)
seeds authentic v1 and v2 schemas into isolated on-device test databases and
migrates them through the unmodified production `LauncherDatabase.build`; the
coordinator's independent run executed both cases plus `DrawerSearchTest` on
the dedicated API 35 AVD (2026-11-19). **Part B, persistence:** process death,
full guest reboot, and no re-seed of an emptied workspace — reproducible
record: [verification/VESNA-QA-004B.md](verification/VESNA-QA-004B.md)
(2026-11-19, tested build `0c7269c`, 0.4.1/6).
**Priority:** P0. **Depends on:** AVD inventory.

- Room 1→2 and 2→3 migrations (`MIGRATION_1_2`, `MIGRATION_2_3`): run against
  representative v1 and v2 databases; layout, folders, and per-profile
  `userSerial` values survive intact (part A).
- The persisted placements and icon bounds matched after force-stop and
  relaunch (part B).
- The persisted placements and icon bounds matched after reboot. An emptied
  layout stayed empty (part B).

## VESNA-QA-005: minimum SDK (API 26) smoke verification (done)

**Status:** done — narrow smoke run recorded 2026-11-19 on the dedicated
API 26 AVD (`Vesna_QA_MinSdk_API_26`, Android 8.0, 1080×1920); reproducible
record: [verification/VESNA-QA-005-API26.md](verification/VESNA-QA-005-API26.md).
Scope: build (debug + androidTest), HOME discoverability, explicit cold start
with workspace and drawer render, one fixture drawer round-trip
(discover → launch → uninstall); no default-HOME change, no deep drawer or
workspace editing. The full existing instrumentation suite passed 3/3 on
API 26 — `RoomMigrationQaTest` (both cases) and `DrawerSearchTest`; the
per-case JUnit XML (`TEST-Vesna_QA_MinSdk_API_26-AVD-8.0.0.xml`) is listed in
the record's evidence index. The run exposed VESNA-BUG-004, where the dock
covered the fifth workspace row. [PR #23](https://github.com/vladon/vesnalauncher/pull/23) fixed the overlap and was replayed
on API 26 and API 35. The follow-up on the full eight-test suite — all eight
instrumentation tests passed on API 26 at build `4c5f0c1` — is appended to
the same report as
[VESNA-QA-005B](verification/VESNA-QA-005-API26.md#follow-up-on-the-eight-test-suite)
(2026-11-19, [PR #36](https://github.com/vladon/vesnalauncher/pull/36)); the
original smoke record above predates that suite.
**Priority:** P0. **Depends on:** the AVD inventory from
[VESNA-QA-002](#vesna-qa-002-home-and-launch-return-verification-done) (plus
the dedicated API 26 AVD).

## Engineering work items

### ENG-101: Workspace page identities and schema migration

**Status:** done — shipped in 0.4.3. Stable page identifiers and the additive
Room 3→4 migration follow [ADR-PAGE-1](../adr/0001-workspace-page-identity.md).
The migration preserved existing placements on the first page. Page controls
also shipped; page management by drag (`HOME-104`) remains a separate research
candidate. See the [migration evidence](REQUIREMENTS_TRACEABILITY.md#data-and-platform-behaviors-without-research-ids).

### ENG-102: Widget host — lifecycle only

Add/update/remove widgets; host cleanup on package removal and after restore.
Stable page IDs from ENG-101 are available. The
[widget lifecycle ADR](../adr/0004-widget-host-lifecycle.md) proposes the
ownership and cleanup contract. **Slice 1 (mechanism) shipped in v0.4.110:**
`WidgetHostManager`, the additive `widgets` Room table (schema 7), the startup
reconcile, and the ADR contract checks (`WidgetHostLifecycleTest`, 4/4 green
on the emulator). **Slice 2a (minimal add flow) shipped in v0.4.112:** the
Home-menu picker, the `ACTION_APPWIDGET_BIND` grant, the commit at the first
free 2x2 cell, and the live `AppWidgetHostView` render (recorded in
[VESNA-QA-WIDGET-PLACEMENT](verification/VESNA-QA-WIDGET-PLACEMENT.md)).
**Slice 2b (removal with undo, `WIDGET-102`) shipped in v0.4.113:** the
widget long-press options, the remove with undo (the record first, the
binding released after the undo window), recorded in
[VESNA-QA-WIDGET-REMOVAL](verification/VESNA-QA-WIDGET-REMOVAL.md).
**Slice 2c shipped (v0.4.116-v0.4.123):** move (options + drag gesture),
resize (Widen/Narrow/Taller/Shorter with occupancy validation), and the
drag gesture for placed widgets (long press arms, finger drag drops the
widget on a free cell; release on the same cell opens the options).
The widget stack is feature-complete: place, browse catalog, remove with
undo, move, resize, drag gesture.
Before enabling placement, verify provider configuration cancellation,
restart recovery, and restore behavior against that contract. Removal with
undo (`WIDGET-102`) is a separate interaction.

### ENG-103: Folder pagination and drag-into verification

Verified drag-in from Home and the drawer, restart persistence, and scrolling
through 11–12 members on Android 8 and 15. Fixed gallery items drawing over
the folder header and actions at enlarged text sizes.
See [ENG-103 device evidence](verification/VESNA-QA-ENG-103.md).

Keep the scrollable grid. The published creation, rename, and dismissal
scenarios do not establish a need for pagination; revisit only with evidence
that the current interaction is insufficient.

### ENG-104: Settings search and structured preferences

**Status:** done — Settings navigation shipped in 0.4.4 and Settings search
shipped in 0.4.5.

Settings reset is not part of this item. It belongs to the backup/reset policy
([ENG-106](#eng-106-backuprestore-policy), research `BACKUP-101`).

`NT-SETTING-01` implements clean Settings entry, named page links, and
keyboard-first Back for the current destinations. See the
[Android verification](verification/VESNA-QA-SETTINGS-NAVIGATION.md).
`SETT-110` adds pinned search and highlighted control targets. See the
[acceptance scenario and Android results](verification/VESNA-QA-SETTINGS-SEARCH.md).

### ENG-105: Cards surface

`CARDS-100` is condition-triggered content. Blocked on the **product/privacy
decision** — the location/manual-fallback handling is the open privacy question,
and notification indicators are a separate item. The `DRAWER-105`/`R-DRAWER-103.1`
ID reuse must be repaired in research first; contact opt-in (`R-DRAWER-103.1`)
stays an independent item, separate from the cards conflict. No planning beyond
the placeholder until the decision exists
([RESEARCH_HANDOFF.md](RESEARCH_HANDOFF.md#known-weaknesses-in-the-research-matrix)).

### ENG-106: Backup/restore policy

The [#116](https://github.com/vladon/vesnalauncher/issues/116) scope decision
approved an explicit user-selected-file export and restore (no
launcher-managed cloud backup). **ADR-BACKUP-1** is revised for that scope
([ADR 0002](../adr/0002-backup-and-privacy.md), 2026-11-25 revision: part 1
file export/restore per the decision, part 2 Android device-to-device
transfer still a draft). **Part 1 is implemented (v0.4.88)**: Settings ›
Home screen › Export layout / Restore layout, with the previewed
confirmation, all-or-nothing validation (including the destination dock
capacity), and pending-pin protection against stale-item cleanup; recorded
in [VESNA-QA-BACKUP-EXPORT](verification/VESNA-QA-BACKUP-EXPORT.md). The
manifest's `allowBackup="true"` default stays untouched until part 2 is
decided. Settings **reset** also lands here (research
`BACKUP-101`, partial coverage); it needs its research scenario completed via
[ENG-107](#eng-107-research-matrix-fix-ups-research-branch-not-trunk). Related
research gap: `BACKUP-102` has no dedicated managed-profile scenario.

### ENG-107: Research-matrix fix-ups (research branch, not trunk)

Author the missing scenarios the matrix claims as complete (`HOME-104`,
`DRAWER-104`), resolve `DRAWER-102` Back/IME ambiguity, repair the `DRAWER-105`
ID reuse of `R-DRAWER-103.1` (contact opt-in stays independent), add
`SETT-110`/`BACKUP-102` scenarios and complete `BACKUP-101` reset coverage,
resolve the `WIDGET-100` placement/provider config-cancel gap and specify
`WIDGET-102` removal/undo. Done on `vladon/vesna-research`; trunk items
un-block as each lands.

## Candidate items (unapproved)

Initial product directions kept as candidates only — no approval implied; each
needs research scenarios (via [ENG-107](#eng-107-research-matrix-fix-ups-research-branch-not-trunk))
and an explicit approval before becoming engineering work:

| ID | Candidate | Notes |
|---|---|---|
| CAND-201 | Appearance/theming | Themes, icon customization; research `appearance` spec at the pinned commit |
| CAND-202 | Essential gestures | **Approved; slices 1-2 shipped (v0.4.124, v0.4.125)**: the assignable workspace swipe-up (preset: drawer; explicit bindings override), the drawer-open swipe toggle in Список приложений (R-GESTURE-100.6), and the Home-button binding with the main-page scope (R-GESTURE-100.5) — all through the single gesture-action dispatcher (R-GESTURE-112.2). Remaining: nothing required; polish candidates only. |
| CAND-203 | Icon packs | Depends on appearance direction |
| CAND-204 | Extended dock/grid/folder capacity | More slots/rows/folder sizes; interacts with `DOCK-100`/`FOLDER-*` research gaps |
| CAND-205 | Accessibility | Content descriptions, focus order, TalkTeX-style navigation audit |
| CAND-206 | Foldables | Multi-window/large-screen layout behavior of the fixed 4×5 grid |
| CAND-207 | Work profiles | UX depth beyond current badged-app support; relates to the managed-profile verification gap |

---

## Product decisions for open issues

These are decisions on scope, not a request to start implementation. The
approvals apply only to the named issues, not to the rest of CAND-201,
CAND-203, or CAND-204. They do not override documented dependencies, design
checks, or ADR gates.

| Issue | Decision |
|---|---|
| [#112](https://github.com/vladon/vesnalauncher/issues/112) — Keyboard on drawer open and frequent apps | Split the scope. Approve a separate, off-by-default option that focuses search and opens the keyboard when the drawer opens. Do not collect launch history or build frequency suggestions as part of that work; defer them. |
| [#146](https://github.com/vladon/vesnalauncher/issues/146) — Home and drawer icon sizes | Approve separate size controls with **Follow Home** as the drawer default. Preserve the current default appearance and remember the independent drawer size while linked. Resize artwork only; leave cells, touch targets and placements unchanged. |
| [#116](https://github.com/vladon/vesnalauncher/issues/116) — Layout export and restore | Approve an explicit export to a user-selected file and restore from it, without launcher-managed cloud backup. This is separate from Android-managed transfer. Show what will be restored and which shortcuts are unavailable before asking for confirmation. Replace the layout atomically only after validation and explicit confirmation. Cancel, invalid input, or failure must leave the current layout unchanged. Update and review ADR-BACKUP-1 for this scope before implementation. |
| [#144](https://github.com/vladon/vesnalauncher/issues/144) — Adaptive icon shape | Approve two choices: the current default shape and a rounded square. Apply the choice only to supported adaptive icons on Home, in the dock, and in the drawer; leave legacy artwork and profile badges unchanged. |
| [#155](https://github.com/vladon/vesnalauncher/issues/155) — Launcher palette | Approve curated palettes, not arbitrary color input. Each palette needs contrast-checked Light and Dark variants; the existing Vesna palette remains the default, and the palette choice is independent of System, Light, or Dark mode. |
| [#158](https://github.com/vladon/vesnalauncher/issues/158) — Drawer background color | Defer until #155 provides color and contrast rules. Keep a separate drawer setting with **Follow theme** and a small set of contrast-checked backgrounds. Do not change Home, the dock, or the global theme. |
| [#157](https://github.com/vladon/vesnalauncher/issues/157) — Installed icon packs | Approve after #144 and #146, initially for one documented format verified with Arcticons. Use system artwork for unmatched icons or if the pack is removed, retain profile badges, and do not apply the #144 mask to pack artwork. |
| [#115](https://github.com/vladon/vesnalauncher/issues/115) — Independent dock settings and pages | Approve in stages: visibility and icon size first, then capacity and paging. On reduction, carry overflow to subsequent pages in order; reject the change if the new total capacity cannot hold every pin. Do not move or remove Home placements. |
| [#189](https://github.com/vladon/vesnalauncher/issues/189) — Lock the Home screen orientation to portrait | Approve as a choice: follow the device (the shipped default) or lock the Home window to portrait. The choice covers the workspace, dock and page controls, survives restart, and leaves apps launched from Home on the device orientation. The existing landscape layout stays as is while following the device. (Approved 2026-11-24 in the loop session.) |
| [#195](https://github.com/vladon/vesnalauncher/issues/195) — Cold start shows a black screen before icons | Approve as a performance ticket with the suggested sizing acceptance (first launcher frame ≤ ~1 s, icon-complete workspace ≤ ~2.5 s from a force-stopped cold start) and the recorded OBS-VESNA-147 comparisons against Nova ~1 s. No product choice involved; icon decode must stay off the first-frame path. (Approved 2026-11-25 in the loop session.) |
| [#199](https://github.com/vladon/vesnalauncher/issues/199) — Work-app enumeration: missing work YouTube/YT Music, extra work Voice Search | Approve as an enumeration-correctness ticket: the drawer must cover every launchable app of the managed profile with badges and adjacency kept; per-activity entries (Google + Voice Search) are the documented intended behavior on both sides, and suspension events must refresh the catalogue. (Approved 2026-11-25 in the loop session; #198/#197 presentation tickets stay separate.) |
| [#203](https://github.com/vladon/vesnalauncher/issues/203) — Drawer list goes stale: newly installed apps appear only after a framework restart | Approve as a robustness hardening: Home re-enumerates the catalogue on every resume, outside the package-event pipeline, so lost or withheld events self-heal without user action; the root cause of the wedged AVD session is documented as platform-side (per-uid filtered-view cache) in the #203 control experiment. (Accepted 2026-11-25 in the loop session.) |
| [#198](https://github.com/vladon/vesnalauncher/issues/198) — Work-profile pause: dimmed tiles with a silent no-op tap | Approve per the issue’s own acceptance: keep the dimmed tiles (they cannot drop — the catalogue lists suspended apps) and add the paused banner with a Turn on work apps resume action; a paused tile’s failed launch surfaces the paused notice. (Approved 2026-11-25 in the loop session; #197 presentation and #200 badges stay separate.) |
| [#197](https://github.com/vladon/vesnalauncher/issues/197) — Work-profile apps: inline merge vs dedicated Work tab | Approve per the acceptance’s option A: a dedicated Work tab behind a switch (Settings › App drawer › Work apps in their own tab, default off; shown only on managed-profile devices). The Work tab lists only managed-profile apps alphabetically with badges; the Apps tab excludes them; the pause affordance rides the tab. (Approved 2026-11-25 in the loop session.) |
| [#200](https://github.com/vladon/vesnalauncher/issues/200) — Notification badges | Approve a NotificationListenerService pipeline with **dot badges only, no notification text** (2026-11-25 loop session): dots mark packages with at least one active notification; package names only — no titles, texts, extras, counts, or cloud anything; a Settings toggle (off by default) gates rendering and deep-links to the system notification-access grant. Implemented in v0.4.89 ([PR #219](https://github.com/vladon/vesnalauncher/pull/219)); per-profile dots need a grant inside the work profile. |
| [#169](https://github.com/vladon/vesnalauncher/issues/169) — Dropping a closed folder onto an occupied cell | Approve the **displacement** semantics (2026-11-25 loop session): the folder lands on the cell and the single app pin sitting there moves to the nearest free cell searching forward (the folder's vacated cell counts as free); folder-onto-folder, layout-locked, and a full destination page still reject the drop whole. Implemented in v0.4.91 ([PR #221](https://github.com/vladon/vesnalauncher/pull/221)). |
| [#176](https://github.com/vladon/vesnalauncher/issues/176) — A page emptied by moving its last item away | Approve the **auto-removal** semantics (2026-11-25 loop session): after a move leaves a page with no pins and no folders, the page drops automatically — except the default page and the only remaining page. Silent (no toast); the removal runs after page moves, folder moves, folder drops, folder joins, and pin removals. Implemented in v0.4.92 ([PR #223](https://github.com/vladon/vesnalauncher/pull/223)). |
| [#177](https://github.com/vladon/vesnalauncher/issues/177) — Unlock from the locked-workspace message | Approve the **session unlock** semantics (2026-11-25 loop session): the locked-workspace notice gains an Unlock action that unlocks editing for the current session only; a drag never unlocks. An Automatically-relock switch (on by default) relocks after launching an app or turning the screen off; the stored layout-lock setting is never changed by the relock. Implemented in v0.4.93 ([PR #224](https://github.com/vladon/vesnalauncher/pull/224)). |
| [#173](https://github.com/vladon/vesnalauncher/issues/173) — Size and font of Home app labels | Approve the **typography-only** semantics (2026-11-26 loop session): a label size slider (six steps, 80–130% of the default text) and a small font set (Inter Medium default, Inter Regular, Nunito) for Home and dock labels; the drawer keeps its own appearance; icon artwork, cells, touch targets, placements and the hidden-label switch are unaffected. |
| [#186](https://github.com/vladon/vesnalauncher/issues/186) — Persistent search bar on Home | Approve the **search-bar shortcut** semantics (2026-11-26 loop session): an optional persistent bar on Home that opens the drawer's app search with the keyboard focused (no inline search UI, no web suggestions); placement below or above the dock, or off (default off); closing the search returns to the shown page; the drawer's search behaviour stays as is. Implemented in v0.4.94 ([PR #226](https://github.com/vladon/vesnalauncher/pull/226)). Verified in [VESNA-QA-SEARCH-BAR](verification/VESNA-QA-SEARCH-BAR.md): both placements render live, the tap opens the drawer with the search field focused, Off hides the bar. |
| Choosing which Home page is the main page ([#184](https://github.com/vladon/vesnalauncher/issues/184)) | 0.4.96 — [PR #228](https://github.com/vladon/vesnalauncher/pull/228): the Make-this-the-main-page action in Home options (on every page except the current main); the Home press, a launcher start and a restart open the main page; the page order, pins, dock and the cap stay unchanged; Go to page… and Reorder… keep working. Verified E2E on the API 35 AVD (RU locale): page 2 made main, the restart opens the empty page 2. |
| [#113](https://github.com/vladon/vesnalauncher/issues/113) — External search and suggestions | Split the scope. Approve optional, off-by-default actions that pass a query to the selected app only on an explicit tap. Do not add network suggestions during typing or change the offline local search. |
| [#149](https://github.com/vladon/vesnalauncher/issues/149) — Searchable widget catalog | Do not ship a browse-only entry. Revisit as part of a working add-widget flow after accepting ADR-WIDGET-1 and verifying placement, cancellation, and restart recovery under ENG-102. |
| [#133](https://github.com/vladon/vesnalauncher/issues/133) — Horizontal folder paging | Keep vertical scrolling under ENG-103. Defer horizontal paging until there is evidence that vertical navigation prevents or materially hinders access to members or folder actions. |
| [#184](https://github.com/vladon/vesnalauncher/issues/184) — Choosing which Home page is the main page | Approve the **main-page** semantics (2026-11-26 loop session): a Make-this-the-main-page action in Home options on every page except the current main; the Home press, a launcher start and a restart open the main page; the page order, pins, dock and the eight-page cap stay unchanged; Go to page… and Reorder this page… keep working. Implemented in v0.4.96 ([PR #228](https://github.com/vladon/vesnalauncher/pull/228)). |
| [#179](https://github.com/vladon/vesnalauncher/issues/179) — Outward swipe opens the drawer from the first page | Approve (2026-11-26 loop session): on the first Home page a horizontal outward swipe opens the drawer (any number of pages, from any cell including a shortcut); the page does not change and the drawer opens as after a swipe up; a swipe in the opposite direction inside the drawer closes it; RTL mirrors; with looping (#174) off the outward swipe on the last page keeps doing nothing. Implemented in v0.4.97 ([PR #233](https://github.com/vladon/vesnalauncher/pull/233)). |
| [#180](https://github.com/vladon/vesnalauncher/issues/180) — Choice of Home page transition effect | Approve the **transition-effect** semantics (2026-11-26 loop session): a Settings choice with the instant switch as an option; the animation respects the animator duration scale and the Remove animations setting; page order, the counter, the dock and the cap stay unchanged. Phase 1 (v0.4.98, [PR #234](https://github.com/vladon/vesnalauncher/pull/234)): the committed-change slide animation with the Instant/Slide choice. Phase 2 (v0.4.101, PR #238): the finger-follow drag paging — both pages move with the finger and settle on release ([VESNA-QA-FINGER-FOLLOW](../verification/VESNA-QA-FINGER-FOLLOW.md)); the issue is fully shipped. |
| [#231](https://github.com/vladon/vesnalauncher/issues/231) — Dock labels truncate; the pills collide with the dock while the search bar shows | Fixed in v0.4.99 ([PR #235](https://github.com/vladon/vesnalauncher/pull/235)): the #173 typography passed px to an SP-unit setter (≈2.6× label inflation); the saved size/font now applies at startup; the controls lift follows the whole dock area (dock + the optional bar). Verified on the API 35 AVD: the default/130%/placement matrix and 14/14 regression tests ([VESNA-QA-DOCK-LABELS-PILLS](../verification/VESNA-QA-DOCK-LABELS-PILLS.md)). |
| Work tab always on (audit §2 item 8, owner branch `work-tab-always-on`) | Integrated in v0.4.100 (PR #236): the drawer renders the Apps \| Work tab bar whenever a managed profile exists; the `drawer_work_tab` preference, the Settings switch and its search entry are removed. Verified on the API 35 AVD with the WorkDiag profile ([VESNA-QA-WORK-TAB-ALWAYS-ON](../verification/VESNA-QA-WORK-TAB-ALWAYS-ON.md)); the second owner branch (`parity/pills-removal`) was the #231 label fix already shipped in v0.4.99 and was not integrated again. |
| [#174](https://github.com/vladon/vesnalauncher/issues/174) — Page looping and a page indicator choice | Shipped in v0.4.102 (PR #240): the optional page loop (off by default; looping wraps BOTH outward edges — the last page onto the first and, while the loop is on, the first page onto the last (superseding the #179 drawer edge; the drawer returns when the loop is off)) and the indicator choice — Counter (today's default), Dots, Line — under Settings › Home screen, found via search; both persist after restart; page order, pins, the cap and the counter a11y stay unchanged. Verified on the API 35 AVD ([VESNA-QA-PAGE-LOOP-INDICATOR](../verification/VESNA-QA-PAGE-LOOP-INDICATOR.md)). |
| [#181](https://github.com/vladon/vesnalauncher/issues/181) — Scroll the wallpaper between Home pages, with an option to turn it off | Shipped in v0.4.103 (PR #241): the wallpaper scrolls with the pages via the system offsets (the first page shows the left edge, the last the right; the default on), with a Settings switch to turn it off (the wallpaper stays centered). The tiles, the counter and the dock never move with it; the alignment holds across page-count changes and restarts. Verified on the API 35 AVD with a synthetic wide-gradient wallpaper and a wallpaper-setter fixture ([VESNA-QA-WALLPAPER-SCROLL](../verification/VESNA-QA-WALLPAPER-SCROLL.md)). |
| [#183](https://github.com/vladon/vesnalauncher/issues/183) — Offer Home screen gestures and a way to assign them | Phase 1 shipped in v0.4.104 (PR #242): the gesture framework + the assignment surface (Settings › Gestures & input) + the double-tap, two-finger swipe up, pinch in and out bindings to the internal actions (the drawer, search, Settings; each unassigned by default; the suppression rules and the #170/#179/long-press compat verified). Phase 2 shipped in v0.4.105 (PR #243): the swipe-down gesture binds to the notification expansion BY DEFAULT (Nova's default) via the status-bar-service reflection with `EXPAND_STATUS_BAR` (the normal install-time permission — no accessibility service shipped, per the privacy adjudication; the invocation degrades to a no-op if the platform tightens), reassignable on the Gestures page. Verified on the API 35 AVD ([VESNA-QA-SWIPE-DOWN-NOTIFICATIONS](../verification/VESNA-QA-SWIPE-DOWN-NOTIFICATIONS.md)); the phase-1 record: [VESNA-QA-GESTURE-BINDINGS](../verification/VESNA-QA-GESTURE-BINDINGS.md). |
| [#228](https://github.com/vladon/vesnalauncher/issues/228) — Workspace bottom pills: gesture-only desktop | Decision documented in [ADR-0003](adr/0005-workspace-gesture-only.md): the workspace goes gesture-only (Nova-style) — the persistent bottom pills (Home options, Open app drawer) are removed; the same capabilities stay reachable (the swipe-up drawer, the long-press Home options, the workspace a11y actions for TalkBack). Shipped in v0.4.109 (PR #254). The removal surfaced the launcher-menu popup ANR (the popup anchored to a removed view rendering at 97810 px) — fixed with the dedicated 1 dp menu anchor. Verified on the API 35 AVD ([VESNA-QA-GESTURE-ONLY-WORKSPACE](verification/VESNA-QA-GESTURE-ONLY-WORKSPACE.md)). |

The first suggested implementation, once work resumes, is the keyboard-only
scope from #112. Independent icon sizes (#146) and local layout export/restore
(#116, after its ADR review) are the next priorities.

---

## ADR candidates

Architecture decisions and proposals for the work above. Each linked ADR
records whether its design is accepted or still awaiting review.

### ADR-PAGE-1: Workspace page identity and its migration

Accepted for storage and migration: [ADR 0001](../adr/0001-workspace-page-identity.md)
defines stable page IDs, page-local cells, and Room schema version 4.

### ADR-WIDGET-1: Widget host cleanup

[ADR 0003](../adr/0003-widget-host-lifecycle.md) proposes widget ID allocation,
cleanup on removal, and restart recovery. It gates ENG-102.

### ADR-NOTIF-1: Notification dot badges and privacy

Accepted and implemented: [ADR 0004](../adr/0004-notification-dots.md)
records the approved #200 pipeline (presence-only package names, dots off
by default, the listener grant as the privacy control) and its limits.

### ADR-BACKUP-1: Backup and privacy policy

[ADR 0002 — Backup and privacy](../adr/0002-backup-and-privacy.md) is
revised (2026-11-25) for the approved
[#116](https://github.com/vladon/vesnalauncher/issues/116) scope: part 1
records the user-selected-file export and restore (preview, validation,
atomic replace after explicit confirmation, failure leaves the layout
unchanged); part 2 keeps Android device-to-device transfer as a draft. The
privacy exclusions (no cloud backup, analytics, tracking, profile serials)
are unchanged. Part 1 is implemented in v0.4.88 and recorded in
[VESNA-QA-BACKUP-EXPORT](verification/VESNA-QA-BACKUP-EXPORT.md); part 2
remains gated on review and transport verification.

---

## Done

| Item | Evidence |
|---|---|
| Cold start first-frame icons ([#195](https://github.com/vladon/vesnalauncher/issues/195)) | 0.4.83 — [Android 15 QA](verification/VESNA-QA-COLD-START.md) measured the force-stopped cold launch before/after on the same emulator state: the icon-complete workspace settles ~2.1 s → ~1.2–1.6 s, the first frame already under half a second. The fast catalogue decodes icons only for the saved layout and the drawer's artwork fills in behind it; saved pins, unavailable-app hiding and the icon-pack path are covered by `NullIconCatalogueTest` and the full suites. |
| Work-app catalogue completeness ([#199](https://github.com/vladon/vesnalauncher/issues/199)) | 0.4.84 — [Android 15 QA](verification/VESNA-QA-WORK-ENUMERATION.md) verified on a managed-profile AVD that the drawer lists Work YouTube and Work YT Music with badges and adjacency (18 work entries with the probe and Voice Search), that a same-`<queries>` probe sees the profile’s full launchable set, and that suspension events now refresh the catalogue (`PackageChangeMonitorSuspendTest`; `pm suspend` leaves tiles listed and dimmed). |
| Resume-refresh catalogue self-heal ([#203](https://github.com/vladon/vesnalauncher/issues/203)) | 0.4.87 — [Android 15 QA](verification/VESNA-QA-RESUME-REFRESH.md) verified both directions of the self-heal deterministically (a package materialized for the managed profile via `pm install-existing` joins the catalogue through the resume-refresh entry point; its removal leaves it), with the resume path running the full pass so the rendered drawer never flickers with pending icons. |
| Work tab in the drawer ([#197](https://github.com/vladon/vesnalauncher/issues/197)) | 0.4.86 — [Android 15 QA](verification/VESNA-QA-WORK-TAB.md) verified on the managed-profile research AVD: the Apps/Work tab bar lists the full work set alphabetically with badges, Apps excludes work apps, the Turn-off pause affordance rides the tab, the switch persists across restarts, and a profile-less drawer is unchanged; the slice is pinned by the JVM `DrawerWorkTabSliceTest` and `WorkTabDrawerTest` view tests. |
| Work-profile pause feedback ([#198](https://github.com/vladon/vesnalauncher/issues/198)) | 0.4.85 — [Android 15 QA](verification/VESNA-QA-WORK-PAUSED.md) verified the real quiet-mode cycle on a provisioned managed profile (Nova pause → banner + dimmed badge-carrying tiles → Turn on → exact restoration), the off-default-launcher Settings route, the paused-tile snackbar, the API 28+ gate, and the view tests (`WorkPausedBannerTest`). |
| Home screen orientation ([#189](https://github.com/vladon/vesnalauncher/issues/189)) | 0.4.82 — [Android 15 QA](verification/VESNA-QA-HOME-ORIENTATION.md) verified the searchable Follow device / Portrait choice, the unchanged follow-device landscape layout, the live portrait lock under a forced rotation, restart persistence, released launched apps keeping the device orientation, the switch-back, Russian and Dark. `HomeOrientationTest` pins the stable names and the launch/resume application. |
| Dock capacity and paging ([#115](https://github.com/vladon/vesnalauncher/issues/115) stage 2) | 0.4.81 — [Android 15 QA](verification/VESNA-QA-DOCK-CAPACITY.md) verified the searchable 2–8 slider, the in-order overflow to a second dock page, swipe paging independent of the workspace, the fifth pin flowing onto page two, the rejected impossible reduction with its toast, the single-page expansion, restart on page one, Russian and Dark. `DockPagesTest`, `DockPagingTest` and `WorkspaceRepositoryDockCapacityTest` cover the arithmetic, gestures and write bounds. |
| Installed icon packs ([#157](https://github.com/vladon/vesnalauncher/issues/157)) | 0.4.80 — [Android 15 QA](verification/VESNA-QA-ICON-PACK.md) verified the documented ADW format against Arcticons Black, pack art on Home, dock, drawer and folder, the uncovered-app fallback, retained labels and positions, no #144 mask on pack art, restart persistence, the System switch-back, Settings search, and Russian. `IconPackResolverTest` covers the appfilter mapping. |
| Drawer-only background ([#158](https://github.com/vladon/vesnalauncher/issues/158)) | 0.4.79 — [Android 15 QA](verification/VESNA-QA-DRAWER-BACKGROUND.md) verified the unchanged default, Rose and Sage sampled pixel-exact in both themes, restart, the untouched Home/dock tiles, Settings search, and Russian. `DrawerBackgroundContrastTest` keeps both fixed backgrounds at 4.5:1 or more against the Vesna surface text roles. |
| Curated launcher palettes ([#155](https://github.com/vladon/vesnalauncher/issues/155)) | 0.4.78 — [Android 15 QA](verification/VESNA-QA-PALETTES.md) verified the unchanged Vesna default, Ocean and Sunset on Home, the drawer and Settings, both themes, pref persistence, cold start, Settings search, and Russian. `PaletteContrastTest` keeps every palette's text pairs at 4.5:1 or more and outlines at 3:1 in both themes. |
| Adaptive icon shape ([#144](https://github.com/vladon/vesnalauncher/issues/144)) | 0.4.74 — [Android 15 QA](verification/VESNA-QA-ICON-SHAPE.md) verified the unchanged default, rounded squares on Home, in the dock, the drawer and a folder, unchanged legacy icons, switching back, restart, Settings search, Dark, and Russian at 130 % text. |
| Separate Home and app drawer icon sizes ([#146](https://github.com/vladon/vesnalauncher/issues/146)) | 0.4.73 — [Android 15 QA](verification/VESNA-QA-ICON-SIZES.md) verified the unchanged default, Home scaling with the drawer linked and unlinked, a remembered drawer size, fixed list rows, restart, Settings search, Dark, and compact RTL. |
| Cross-page drops onto an occupied cell create or extend a folder ([#168](https://github.com/vladon/vesnalauncher/issues/168)) | 0.4.72 — [Android 15 QA](verification/VESNA-QA-CROSS-PAGE-FOLDER-DROPS.md) verified an app onto an app and onto a folder from another page, unchanged other rows and dock, cancellation, an invalid release, the pin's own cell, restart, and compact RTL. |
| Optional keyboard when the app drawer opens ([#112](https://github.com/vladon/vesnalauncher/issues/112), approved scope only) | 0.4.71 — [Android 15 QA](verification/VESNA-QA-DRAWER-KEYBOARD-ON-OPEN.md) verified the off-by-default switch, both entry points, Back, restart, recreation, Settings search, Dark, and compact RTL. Frequency suggestions stay deferred. |
| Slow upward swipe opens the drawer instead of the workspace menu ([#170](https://github.com/vladon/vesnalauncher/issues/170)) | 0.4.70 — [Android 15 QA](verification/VESNA-QA-SLOW-SWIPE-DRAWER.md) verified 1100 px swipes from 300 to 925 ms opening the drawer once, a slow 400 px swipe opening neither surface, the stationary-hold menu, and an unchanged tile hold. |
| Create a Home page by dropping a closed folder past the last page ([#167](https://github.com/vladon/vesnalauncher/issues/167)) | 0.4.69 — [Android 15 QA](verification/VESNA-QA-WHOLE-FOLDER-EDGE-APPEND.md) verified the blank preview, cancellation and invalid release, exact placement with unchanged name and member order, restart, the page cap, and compact RTL. |
| Edge-drag a closed Home folder to an existing neighboring page ([#163](https://github.com/vladon/vesnalauncher/issues/163)) | 0.4.68 — [Android 15 QA](verification/VESNA-QA-WHOLE-FOLDER-EDGE-NEIGHBOR.md) verified exact LTR/RTL placement, cancellation, occupied cells, stable membership, and restart without creating an extra page. |
| Create a Home page by dropping a folder member past the last page ([#160](https://github.com/vladon/vesnalauncher/issues/160)) | 0.4.67 — [Android 15 QA](verification/VESNA-QA-FOLDER-MEMBER-EDGE-APPEND.md) verified exact drops and cancellation, sparse-folder cleanup on the source page, compact RTL, and restart. |
| Unpin a Home folder with its shortcuts and Undo ([#132](https://github.com/vladon/vesnalauncher/issues/132)) | 0.4.66 — [Android 15 QA](verification/VESNA-QA-FOLDER-UNPIN-UNDO.md) verified an independent action, exact cell and order on Undo, layout lock, stable other pins, and the packed 2 × 2 case. |
| Create a Home page by dropping an app shortcut past the last page ([#151](https://github.com/vladon/vesnalauncher/issues/151)) | 0.4.65 — [Android 15 QA](verification/VESNA-QA-HOME-EDGE-APPEND.md) verified mirrored blank previews, cancellation and invalid release, exact placement and restart. |
| Remove a secondary Home page emptied by unpinning ([#153](https://github.com/vladon/vesnalauncher/issues/153)) | 0.4.64 — [Android 15 QA](verification/VESNA-QA-HOME-PAGE-UNPIN.md) verified immediate cleanup, stable remaining placements, cold restart and compact RTL keyboard removal. |
| Hide Home app labels without hiding drawer labels ([#152](https://github.com/vladon/vesnalauncher/issues/152)) | 0.4.63 — [Android 15 QA](verification/VESNA-QA-HOME-LABEL-VISIBILITY.md) verified independent Home and drawer labels, restart, and unchanged placement and accessibility. |
| Remember the vertical list with drawer auto-close enabled ([#147](https://github.com/vladon/vesnalauncher/issues/147)) | 0.4.62 — [Android 15 QA](verification/VESNA-QA-DRAWER-REMEMBER-AUTO-CLOSE.md) verified exact Clock → Android Home restoration, Back, filtered launch, both switch controls and restart. |
| Drag a Home or folder shortcut to an existing neighboring page ([#139](https://github.com/vladon/vesnalauncher/issues/139)) | 0.4.61 — [Android 15 QA](verification/VESNA-QA-HOME-EDGE-DRAG.md) verified held previews, exact cells, occupied and canceled drops, layout lock, restart and RTL. |
| Add several apps to an existing Home folder ([#134](https://github.com/vladon/vesnalauncher/issues/134)) | 0.4.60 — [Android 15 QA](verification/VESNA-QA-FOLDER-BATCH-ADD.md) verified one save, both cancel paths, layout lock, restart, single-app drag, and enlarged keyboard access. |
| Remember the vertical drawer list after Android Home ([#141](https://github.com/vladon/vesnalauncher/issues/141)) | 0.4.59 — [Android 15 QA](verification/VESNA-QA-DRAWER-REMEMBER-POSITION.md) verified both switch states, exact row bounds, navigation modes and preference persistence. |
| One-action alphabetical Home folder sorting ([#135](https://github.com/vladon/vesnalauncher/issues/135)) | 0.4.58 — [Android 15 QA](verification/VESNA-QA-FOLDER-SORT.md) verified the explicit command, localized and custom labels, unchanged membership and cell, lock, and restart. |
| Reorder shortcuts inside an open Home folder ([#131](https://github.com/vladon/vesnalauncher/issues/131)) | 0.4.57 — [Android 15 QA](verification/VESNA-QA-FOLDER-REORDER.md) verified insertion, edge scroll, cancellation, lock and restart without regressing drag-out. |
| Optional app drawer auto-close ([#137](https://github.com/vladon/vesnalauncher/issues/137)) | 0.4.56 — [Android 15 QA](verification/VESNA-QA-DRAWER-AUTO-CLOSE.md) verified Back to the same Home page when on and the unchanged scrolled list when off. |
| Drag a member out of a Home folder ([#130](https://github.com/vladon/vesnalauncher/issues/130)) | 0.4.55 — [Android 15 QA](verification/VESNA-QA-FOLDER-MEMBER-DRAG.md) verified chosen cells, cancellation, layout lock, dissolution, and restart. Dock folders are out of scope. |
| NT-HOME-05: App actions and shortcut names on Home ([#114](https://github.com/vladon/vesnalauncher/issues/114)) | 0.4.54 — [Android 15 QA](verification/VESNA-QA-WORKSPACE-APP-ACTIONS.md) verified real published actions, pin/rename, layout lock, and Room v5 → v6. Widgets remain gated on ENG-102. |
| NT-HOME-03: Resize the workspace grid without losing shortcuts ([#106](https://github.com/vladon/vesnalauncher/issues/106)) | 0.4.53 — verified the Room v4 → v5 upgrade, edge-cell reflow and overflow, restart, and unchanged dock in [Android 15 QA](verification/VESNA-QA-WORKSPACE-GRID.md). |
| NT-HOME-04: Opt-in placement of newly installed apps ([#107](https://github.com/vladon/vesnalauncher/issues/107)) | 0.4.52 — verified first install with the setting off and on, updates, locked layout, and no changes while Vesna is stopped in [Android 15 QA](verification/VESNA-QA-NEW-APP-PLACEMENT.md). |
| NT-DRAWER-05: Selectable drawer layouts ([#108](https://github.com/vladon/vesnalauncher/issues/108)) | 0.4.51 — verified vertical grid, list, horizontal paging, global search, and persisted layout selection in [Android 15 QA](verification/VESNA-QA-DRAWER-LAYOUTS.md). |
| NT-DRAWER-09: Hide individual apps from drawer browsing ([#119](https://github.com/vladon/vesnalauncher/issues/119)) | 0.4.50 — verified browsing, exact search, unchanged pins, restart and unhide in [Android 15 QA](verification/VESNA-QA-DRAWER-HIDDEN-APPS.md). |
| NT-DRAWER-06: Alphabetical drawer fast scroller ([#109](https://github.com/vladon/vesnalauncher/issues/109)) | 0.4.49 — verified real thumb drags, visible letters, search and launch in [Android 15 QA](verification/VESNA-QA-DRAWER-FAST-SCROLL.md). |
| NT-HOME-01: Open the workspace from the Vesna app icon ([#101](https://github.com/vladon/vesnalauncher/issues/101)) | Shipped in [0.4.46](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.46) via [PR #104](https://github.com/vladon/vesnalauncher/pull/104). On an Android 15 emulator running the signed APK, real icon taps from Pixel Launcher opened Vesna's workspace on cold launch and relaunch. Vesna's drawer launched Clock, Android Home returned to Pixel Launcher without changing the Home role, and Settings opened from Home options and all four deep links. |
| Drawer search QA baseline (`R-DRAWER-100.4` order-preservation subset, `R-DRAWER-101.1` local-filtering subset) | `DrawerSearchTest` added in PR #9 and strengthened by [VESNA-QA-008 (PR #34)](https://github.com/vladon/vesnalauncher/pull/34). The updated suite passed 8/8 on the dedicated API 35 AVD. |
| VESNA-QA-004 migration and restart verification | Part A: `RoomMigrationQaTest` ([PR #13](https://github.com/vladon/vesnalauncher/pull/13), merge `14ec712`), both migration cases plus `DrawerSearchTest` on the dedicated API 35 AVD; part B: [VESNA-QA-004B](verification/VESNA-QA-004B.md) (force-stop, full guest reboot, no re-seed) — see [PROJECT_STATUS.md](PROJECT_STATUS.md#instrumentation-verification-record) |
| VESNA-QA-005 minimum SDK (API 26) smoke verification | [VESNA-QA-005-API26](verification/VESNA-QA-005-API26.md) (2026-11-19, dedicated API 26 AVD): build, HOME discoverability, cold start, workspace/drawer render, fixture round-trip, instrumentation suite 3/3; VESNA-BUG-004 fixed in [PR #23](https://github.com/vladon/vesnalauncher/pull/23) |
| VESNA-QA-006 Android 16 (API 36.1) smoke verification | [VESNA-QA-006-API36-1](verification/VESNA-QA-006-API36-1.md) (2026-11-19, dedicated API 36.1 AVD on Windows): instrumentation 5/5 at `332fb03` and 7/7 with the integrated BUG-005 candidate `d8d6a748` (later merged as [PR #27](https://github.com/vladon/vesnalauncher/pull/27)); HOME/launch-return smoke; scope limited to that AVD configuration |
| VESNA-QA-007 debug cold-launch timing baseline | [VESNA-QA-007-COLD-START](verification/VESNA-QA-007-COLD-START.md) (2026-11-19, PR #33): ten process-cold `HomeActivity` launches, debug 0.4.1 at `81cea18`, Android 15/API 35 shared-host emulator; see the run record for ActivityManager `TotalTime` observations |
| VESNA-QA-009 launch-state timing verification | [VESNA-QA-009-LAUNCH-STATES](verification/VESNA-QA-009-LAUNCH-STATES.md) (2026-11-19, [PR #40](https://github.com/vladon/vesnalauncher/pull/40)): paired cold and warm ActivityManager timings for one Android 15 debug-emulator configuration |
| VESNA-QA-010 Android 12 (API 31) smoke verification | [VESNA-QA-010-API31](verification/VESNA-QA-010-API31.md) (2026-11-19, [PR #43](https://github.com/vladon/vesnalauncher/pull/43)): 12/12 instrumentation tests on the dedicated API 31 AVD at the debug `75ca3ed` candidate from [PR #39](https://github.com/vladon/vesnalauncher/pull/39); workspace/drawer render; HOME-registration check kept the stock HOME; boot fallback and teardown in the record. The follow-up passed 16/16 on the same API 31 AVD at `1b5dc2e`. |
| NT-BACKUP-01: user-controlled layout export and restore ([#116](https://github.com/vladon/vesnalauncher/issues/116)) | Shipped in [0.4.88](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.88) via [PR #214](https://github.com/vladon/vesnalauncher/pull/214) + [#215](https://github.com/vladon/vesnalauncher/pull/215), per the recorded scope decision and [ADR-BACKUP-1 part 1](../adr/0002-backup-and-privacy.md) (revision [PR #213](https://github.com/vladon/vesnalauncher/pull/213)). Verified in [VESNA-QA-BACKUP-EXPORT](verification/VESNA-QA-BACKUP-EXPORT.md): LayoutTransferTest 10/10, workspace package 101/101, E2E export/restore round trip byte-equal on the API 35 AVD, preview and rejection dialogs captured, pending-pin protection and the destination dock-capacity rejection covered. |
| NT-BADGE-01: notification badge dots ([#200](https://github.com/vladon/vesnalauncher/issues/200)) | Shipped in [0.4.89](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.89) via [PR #219](https://github.com/vladon/vesnalauncher/pull/219), per the recorded scope decision (dots only, no notification text); the follow-ups (the recycled-tile dot fix, the dark-theme token, the TalkBack suffix, [ADR 0004](../adr/0004-notification-dots.md)) in 0.4.90. Verified in [VESNA-QA-BADGE-DOTS](verification/VESNA-QA-BADGE-DOTS.md): NotificationListenerBadgeTest 6/6, E2E on the API 35 AVD — the dot appears on tiles with an active notification and clears when it is removed; RU and EN settings surface; per-profile grants recorded as the open work-profile extension. |
| Closed folder dropped onto an occupied cell displaces the app ([#169](https://github.com/vladon/vesnalauncher/issues/169)) | 0.4.91 — [PR #221](https://github.com/vladon/vesnalauncher/pull/221): the folder lands on the cell and the single app pin moves to the nearest free cell searching forward (the folder's vacated cell counts as free); folder-onto-folder, locked layouts, and a full destination page reject the drop whole (one transaction). Verified by FolderDisplacementTest 3/3 (forward displacement, the vacated source cell, the full-page rejection) plus the workspace package; the pre-existing PagesTest session failures reproduced identically on the unmodified baseline (A/B recorded in the run). Follow-up in 0.4.140 restores whole-folder drops onto visible apps and updates obsolete occupied-cell tests. API 35 LTR/RTL gestures verified displacement and rejection of folder, hidden-pin and widget targets. |
| A page emptied by moving its last item away is removed ([#176](https://github.com/vladon/vesnalauncher/issues/176)) | 0.4.92 — [PR #223](https://github.com/vladon/vesnalauncher/pull/223): after page moves, folder moves, folder drops, folder joins, and pin removals, a page left with no pins and no folders drops automatically (except the default page and the only remaining page). Verified by PageAutoRemovalTest 5/5 (the page-move drop, the non-empty keeper, the default-page keeper, the only-page keeper, the cross-page folder move). Follow-up in 0.4.140: edge moves, including whole folders, remove an emptied secondary page while keeping the destination selected; Undo retains its source page until resolved. Verified with focused API 26 and 35 tests and API 35 LTR/RTL edge gestures; after restart Home opens the main page as specified by #184. |
| Workspace and dock drag targets | 0.4.142 — workspace, drawer and dock drags land at the previewed target with either search-bar position or a hidden dock; the navigation inset is not a drop target. Verified with targeted API 26/35 instrumentation and API 35 LTR/RTL gestures, including the second dock page. |
| Unlock from the locked-workspace message ([#177](https://github.com/vladon/vesnalauncher/issues/177)) | 0.4.93 — [PR #224](https://github.com/vladon/vesnalauncher/pull/224): the locked notice gains an Unlock action for a session-scoped unlock (never persisted; a drag never unlocks); an Automatically-relock switch (on by default) relocks after an app launch or the screen turning off. Verified E2E on the API 35 AVD (RU locale): the lock on → the locked notice with Unlock → unlocked editing (the launcher menu opens) → an app launch relocks → the notice returns. |
| Import apps, folders and dock order from a Nova Launcher backup ([#284](https://github.com/vladon/vesnalauncher/issues/284)) | 0.4.127 — Settings › Главный экран › «Импорт из Nova Launcher»: a .novabackup archive (nova.db + nova.xml) maps onto the ADR-BACKUP-1 snapshot and reuses the same preview → confirm → apply restore; imports personal-profile app pins, folders with members and dock order; widgets, deep shortcuts, drawer groups and work-profile rows are skipped; the grid clamps to 5×6 and stale activity classes re-map onto the destination's launch activity. Verified E2E on the API 35 AVD (RU): fixture .novabackup → preview counts (1 page, 5 pins, 4 dock, 1 folder) → restore renders Chrome/Gmail/Maps, the Media folder and the dock order with unavailable packages pending; a non-Nova archive is rejected with the layout untouched; NovaBackupImportTest 8/8. |
| Optional horizontal paging for overflowing Home folders ([#133](https://github.com/vladon/vesnalauncher/issues/133)) | 0.4.128 — Settings › Главный экран › «Горизонтальные страницы папок» (off by default): an open folder pages left/right in viewport-wide pages of up to four rows (Nova's folder-window behavior) via a dedicated FolderPageLayoutManager; vertical scrolling stays the default. RTL: pages flip with the mirrored fling direction. Verified E2E on the API 35 AVD (RU) with an 18-member folder: forward/backward page flips, snap-back to page edges, the last page does not eject the folder, folder actions stay reachable, and toggling off restores the vertical grid; FolderPagingTest 4/4, package tests green. |
| Nova import: out-of-grid pins and empty trailing pages ([#289](https://github.com/vladon/vesnalauncher/issues/289)) | 0.4.130 — the importer clamps every favorite coordinate into the target canvas and re-places overflowed or colliding items onto the first free cell (own page first, then later pages, then a fresh trailing page), so every converted pin renders; pages whose rows carried no renderable items (widgets-only screens) are dropped instead of surfacing as empty trailing pages, and an import with no renderable items at all is rejected. Verified by NovaBackupImportTest (clamping, collision re-placement, widget-only page drop, fresh-page overflow, widget-only rejection) and E2E on the API 35 AVD: the reported out-of-grid fixture previews 1 page / 5 pins and renders all five apps with no page 2. |
| Icon pack switch does not rebind the workspace until restart ([#286](https://github.com/vladon/vesnalauncher/issues/286)) | 0.4.131 — a SharedPreferences listener applies the pack change the moment the radio is tapped (the resume-time comparison stays as a backstop, and its async re-discovery raced the visible render). Verified on the API 35 AVD: selecting Arcticons Light logs the immediate rebuild and HOME renders line-art workspace and drawer without a restart; switching back to system reverts the same way. |
| Cold start: workspace renders from a persisted icon cache before discovery ([#293](https://github.com/vladon/vesnalauncher/issues/293)) | 0.4.132 — the quick refresh seeds the workspace catalogue from a cacheDir cache of the saved-layout tiles' artwork and labels before any launcher IPC; the real discovery then replaces it, and the pass re-persists the tiles off the critical path. Corrupt or missing cache degrades to the previous behavior. Verified on the API 35 AVD with an A/B screencap-frame comparison: with the cache the frame at ~1.4 s shows the icon-complete workspace while the cache-disabled baseline is still empty (icons land a frame or two later); WorkspaceIconCacheCodecTest covers the index round-trip and corrupt-input degradation. |
| Backup-scope decision: the saved-layout icon cache joins backup and device-to-device transfer ([#295](https://github.com/vladon/vesnalauncher/issues/295)) | 0.4.133 — ADR-BACKUP-1 revision 1 (option 1, approved): the cache moved from cacheDir (never backed up) to filesDir/icon_cache behind an explicit allowlist (data_extraction_rules.xml for API 31+ cloud backup and d2d, backup_rules.xml for API 26-30), carrying only the Room-database-class payload (package/activity identifiers, labels, rendered artwork of the saved-layout tiles). Purpose: after a snapshot restore or device transfer the first Vesna start renders the saved-layout tiles from the restored cache instead of re-decoding at full price (#195 residual). WorkspaceIconCacheCodecTest and lint cover the rules; emulator bmgr verification was inconclusive (local transport rejected the package mid-flow) — noted in #295. |
