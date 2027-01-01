# Engineering Roadmap

**Release baseline: [v0.4.152](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.152) (version code 157).**
The original P0 checks and P1 foundations are complete for their recorded scopes.
No new feature is scheduled. The [backlog](BACKLOG.md) owns item status and
scope; the [traceability matrix](REQUIREMENTS_TRACEABILITY.md) links behavior
to evidence. A shipped feature does not imply full research conformance.

## Next verification

**Recommended: check drawer edits across a signed upgrade and file restore.**
On an Android 15 emulator with Personal and Work copies of the same app,
give each a different drawer name and icon in v0.4.151. Upgrade to v0.4.152
and check both copies and their Home pins after restart. Then use
[Export layout and Restore layout](BACKLOG.md#eng-106-backuprestore-policy):

- **Format 10:** Export from v0.4.150 with a folder’s **Jump to page**
  action pointing to an existing page. Other layouts can produce older
  formats. Restoring this file should leave both profiles’ drawer edits intact.
- **Format 11:** Export from v0.4.152 and confirm the file contains only
  Personal drawer edits. Change both profiles’ edits, then restore. Only
  Personal edits should revert. Repeat with an empty list of drawer edits:
  only Personal edits should clear.

This checks user-selected files, not Android device transfer.

## Recent release verification

- [v0.4.151](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.151)
  added per-profile drawer names and icons, a movable Home search widget
  and shortcut placement from the widget picker. The [final PR #320 run](https://github.com/vladon/vesnalauncher/pull/320#issuecomment-8284500059)
  passed 238 targeted tests on an Android 15 emulator. It did not use a real
  managed profile or return a pending shortcut result across an APK upgrade.
- **v0.4.152** was the first release with daily hours for named Feed cards.
  [PR #322](https://github.com/vladon/vesnalauncher/pull/322) passed 13 unit
  tests and 66 Android 15 emulator tests. With a search open, an overnight
  card appeared at 21:00 and disappeared at 09:00. Changing time zones
  refreshed the results. Outside those hours, Home and drawer search kept
  the app and edit control but hid the card’s actions. Editor checks covered
  Light and Dark, keyboard navigation, Russian at 200% text and RTL.

**Signed upgrades to v0.4.152.** After the [version update](https://github.com/vladon/vesnalauncher/pull/323),
the [release workflow](https://github.com/vladon/vesnalauncher/actions/runs/53167135144)
verified the APK signature and reproducibility. Separate in-place upgrades
from v0.4.150 and v0.4.151 on an API 35 emulator kept Vesna as default Home
and preserved each existing card with Clock and Camera, editable and visible
all day. A new 09:00–17:00 schedule survived restart and hid the card at
17:00. Local evidence: `EVI-FEED-DAILY-HOURS-151/integration-320`.

## Deferred verification

- **Paired-device transfer** remains unverified and does not block other
  development. The [emulator checks](#widget-upgrade-and-restore-verification)
  did not exercise Android's setup and pairing flow. When testing resumes,
  use two test devices under the [current Android rules](../../app/src/main/res/xml/data_extraction_rules.xml)
  and check the transferred layout and widget ownership separately.
- **Touch-to-display latency** requires external timing equipment.
- **TalkBack speech** requires a human listening check.

## Widget upgrade and restore verification

Two independent Android 15 (API 35) emulators ran signed release APKs.
Only upgrades from released `main` builds are in scope.

- **In-place upgrade, v0.4.144 → v0.4.150.** A transparent Google Clock
  Digital widget kept its provider, host ID 1108, widget ID 2, local owner,
  page 2, cell 9 and 3 × 2 span. All 19 Home and dock pins survived. The
  clock updated after a process restart and an Android reboot, and tapping
  it opened Clock. No re-add was needed.
- **Exact ID collision, v0.4.150.** The other install independently bound
  a solid clock with the same ID, provider and profile but a different owner.
  Replacing only its Room database with the source snapshot preserved the
  local binding and ownership records. Home reserved the restored cells and
  showed “Widget unavailable” instead of the local clock. Undo restored
  only the unavailable placement. After final removal and restart, the local
  binding still worked when its own database was put back.
- **Android LocalTransport, v0.4.150.** Restoring the source package backup
  on the second emulator made Android remove ID 2 and allocate ID 3 before
  Home opened. The restored row still referenced ID 2. Vesna showed it as
  unavailable, including after cancelling re-add. Completing re-add created
  ID 5 in the original cells. Only that clock rendered after restart. Android
  still listed ID 3, which Vesna could not verify and did not delete.

The [ownership decision](../adr/0004-widget-host-lifecycle.md#legacy-widget-identity-decision)
also records a separate single-emulator transfer simulation. Local evidence:
`EVI-WIDGET-UPGRADE-144-150` and `EVI-WIDGET-COLLISION-150`.

## Work profile verification

Vesna v0.4.150 was tested on an Android 15 (API 35) Google APIs emulator
with a managed profile, a separate Work PIN and distinct Personal and Work
apps and widgets. The test profile owner allowed a static Work widget preview.
The checks did not cover live widget data or a physical Work profile.

| Work state | Vesna result |
| --- | --- |
| Screen slept and woke; Work required its PIN but storage remained available (`RUNNING_UNLOCKED`, `deviceLocked=1`) | All 18 Work drawer entries, Home shortcuts and the badged preview remained visible after cancellation. Android blocked the test app until the correct PIN was entered. |
| The profile owner evicted the storage key (`RUNNING_LOCKED`, `deviceLocked=1`) | The drawer hid Work apps and the picker hid Work previews, including after cancellation. Both recovered after authentication and reopening. |

From both the [drawer](https://github.com/vladon/vesnalauncher/pull/311)
and [picker](https://github.com/vladon/vesnalauncher/pull/312), Android
security settings led to **More security & privacy → Work profile lock**.
Cancelling the PIN prompt left storage locked. Entering the PIN unlocked
Work without changing the credential. All 20 Personal drawer entries and
the Personal preview remained available.

**Regression criteria:** Check storage and PIN state separately. Cancellation
must not launch the app or unlock Work. Keep Work rows and previews hidden
while storage is locked, restore them after unlock and reopening, and preserve
Personal entries throughout. The original requirement to hide Work apps and
previews whenever a PIN is required was not met after sleep. Extending the
mask to that state would be a separate privacy decision.

**Comparison:** On Android 15 build `AE3A.240806.043/12960925`, Nova Launcher
9.0.1 and Pixel Launcher 15 (907) showed Work entries, the Home shortcut and
static preview in both lock states. With storage locked, Nova 9.0.1 showed a
blank preview once; reopening the picker restored it without unlocking.
Nova 9.0.9 (90900) showed the preview in both states in a separate run.
Cancelling the PIN prompt prevented launch on all three builds.
Pausing Work was different: Pixel hid the provider, while both Nova versions
still showed its static preview. These observations describe the tested
launchers, not an Android requirement. Local comparison evidence:
`EVI-WORK-001` (9.0.1 and Pixel) and `EVI-WORK-002` (9.0.9).

## Pixel 9a verification

On Android 17 (API 37), the in-place v0.4.149 → v0.4.150 upgrade preserved
the configured Home and dock layout. Vesna remained the default launcher.
The phone had one Android user and no bound Vesna widgets.

- **Home and search:** Exact and one-typo searches found Calculator. Launching
  it and returning with Home worked. After closing the drawer, tile order,
  label visibility and 125 px icon bounds matched the starting layout.
  No Vesna crash or ANR appeared in the event log during the checks.
- **Widgets:** Filtering the Personal catalog for Clock and expanding it
  displayed the analog preview. Dismissing the picker left zero bindings.
  This did not exercise Work recovery, placement or restore.
- **Drawer rendering:** Six end-to-end scrolls produced 355 completed frames
  in `HomeActivity` (`gfxinfo framestats`). Median completion time was
  7.27 ms, p90 was 9.05 ms, and 3 frames missed their deadlines (0.85%).
  These are `FrameCompleted − IntendedVsync` timings for scrolling only,
  excluding stationary edge swipes. They do not measure touch-to-display latency.

## Decisions before new implementation

| Area | Decision or prerequisite |
| --- | --- |
| [ENG-105: other card triggers](BACKLOG.md#eng-105-cards-surface) | Before adding location-based cards, decide what location data is needed, when it can be used and how the feature works without location access. |
| [ENG-106: backup and reset](BACKLOG.md#eng-106-backuprestore-policy) | Review the separate [transfer snapshot proposal](../adr/0002-backup-and-privacy.md) before changing Android backup policy. A whole-launcher wipe would need separate scope, confirmation and recovery rules. Neither decision blocks the existing file export. |
| [ENG-107: research](BACKLOG.md#eng-107-research-matrix-fix-ups-research-branch-not-trunk) | Compare the [original handoff](RESEARCH_HANDOFF.md#known-weaknesses-in-the-research-matrix) with the [later matrix](https://github.com/vladon/vesnalauncher/blob/abfaf600207e7addf1a0e265383904acd2b45f17/docs/clean-room/COVERAGE_MATRIX.md) before adopting a requirement. Resolve ambiguous IDs or missing scenarios on the research branch, then pin the evidence and agree on acceptance criteria. |

The original research approval covers order preservation (`R-DRAWER-100.4`)
and local filtering (`R-DRAWER-101.1`) only. Later approvals apply to their
named scope, not entire [candidate areas](BACKLOG.md#candidate-items-unapproved).
Update the backlog and traceability matrix with each change.

## Shipped foundations

| Area | Delivered scope and evidence |
| --- | --- |
| ENG-101 · Home | [Stable page IDs and migration](../adr/0001-workspace-page-identity.md), [configurable grid](verification/VESNA-QA-WORKSPACE-GRID.md) and [cross-page folder drops](verification/VESNA-QA-CROSS-PAGE-FOLDER-DROPS.md). [v0.4.150](https://github.com/vladon/vesnalauncher/pull/315) migrates legacy spacing, dock labels and icon sizes on direct upgrades from v0.4.144 or earlier. Fresh installs and Reset settings use 110% icons, with dock and drawer linked to Home. |
| ENG-102 · Widgets | [Host lifecycle](verification/VESNA-QA-WIDGET-HOST-MECHANISM.md), [placement](verification/VESNA-QA-WIDGET-PLACEMENT.md), [removal with Undo](verification/VESNA-QA-WIDGET-REMOVAL.md) and [recovery for widgets with unverified ownership](https://github.com/vladon/vesnalauncher/pull/301). |
| ENG-103 · Folders | [Drag-in and vertical scrolling](verification/VESNA-QA-ENG-103.md) remain available. [Folder pages](https://github.com/vladon/vesnalauncher/pull/288) now default to [horizontal scrolling unless configured otherwise](../../app/src/main/java/dev/vladon/vesna/launcher/settings/FolderPreferences.kt), with [RTL ordering](https://github.com/vladon/vesnalauncher/pull/297). |
| ENG-104 · Settings | [Navigation and direct links](verification/VESNA-QA-SETTINGS-NAVIGATION.md), [Settings search](verification/VESNA-QA-SETTINGS-SEARCH.md) and [gesture bindings](verification/VESNA-QA-GESTURE-BINDINGS.md). In 0.4.149, [Reset settings](../../app/src/androidTest/java/dev/vladon/vesna/launcher/settings/SettingsResetTest.kt) restores preferences without removing the layout or saved content. |
| ENG-105 · Feed | [Named cards](BACKLOG.md#eng-105-cards-surface) support app and shortcut actions and [optional daily hours](#recent-release-verification). Calendar and media use separate permissions and do not follow these schedules. |
| ENG-106 · Layout portability | [File export and restore](verification/VESNA-QA-BACKUP-EXPORT.md), [Nova layout import](https://github.com/vladon/vesnalauncher/pull/287) and [restore safeguards for Work pins and widgets](https://github.com/vladon/vesnalauncher/pull/307). Android has separate [backup and transfer rules](../../app/src/main/res/xml/data_extraction_rules.xml). |
| Appearance and notifications | [Icon pack switching](https://github.com/vladon/vesnalauncher/pull/292), [notification dots](verification/VESNA-QA-BADGE-DOTS.md) and [customization](https://github.com/vladon/vesnalauncher/pull/308). Vesna remains the default palette; System is optional. |
| Search and Work profiles | [Typo-tolerant app search and large-text layouts](https://github.com/vladon/vesnalauncher/pull/310) in 0.4.146, then Work recovery in the drawer (0.4.147) and Android 15+ widget picker (0.4.148). |

## Historical verification baselines

The [0.4.1 handoff](PROJECT_STATUS.md) and subsequent checks are evidence for
the builds tested, not a current full-suite result.

- **P0:** [HOME and launch return](verification/VESNA-QA-002.md),
  [package lifecycle](BACKLOG.md#vesna-qa-003-package-lifecycle-verification-done),
  [migration and restart](BACKLOG.md#vesna-qa-004-migration-and-restart-verification-done)
  and [API 26 smoke](verification/VESNA-QA-005-API26.md) have recorded runs.
- **Compatibility:** [API 36.1 smoke](verification/VESNA-QA-006-API36-1.md),
  [signed upgrade](verification/VESNA-QA-API36-1-SIGNED.md) and the
  [pre-feature badge probe](verification/VESNA-QA-BADGE-COMPAT.md).
- **Performance:** [process-cold](verification/VESNA-QA-007-COLD-START.md),
  [cold/warm](verification/VESNA-QA-009-LAUNCH-STATES.md),
  [signed startup](verification/VESNA-QA-SIGNED-STARTUP.md),
  [drawer frames](verification/VESNA-QA-DRAWER-FRAMES.md),
  [drag latency](verification/VESNA-QA-DRAG-LATENCY.md),
  [first drawer open](verification/VESNA-QA-DRAWER-FIRST-OPEN.md) and the
  0.4.87 [launch](verification/VESNA-QA-LAUNCH-0.4.87.md) and
  [interactivity](verification/VESNA-QA-TTI-0.4.87.md) measurements.
