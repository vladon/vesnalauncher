# Engineering Roadmap

**Release baseline: [v0.4.150](https://github.com/vladon/vesnalauncher/releases/tag/v0.4.150) (version code 155).**
The original P0 checks and P1 foundations are complete for their recorded scopes.
No new feature is scheduled. The [backlog](BACKLOG.md) owns item status and
scope; the [traceability matrix](REQUIREMENTS_TRACEABILITY.md) links behavior
to evidence. A shipped feature does not imply full research conformance.

## What to verify next

**Recommended first: exercise Work recovery with a separate credential on an
Android 15 emulator.** The [drawer](https://github.com/vladon/vesnalauncher/pull/311)
and [widget picker](https://github.com/vladon/vesnalauncher/pull/312) offer
Android security settings for a locked profile. Opening Settings is not proof
that a credential challenge succeeds. Check cancellation and successful unlock:
Work apps and widget previews must stay hidden while locked, return after
unlock and reopening, and never replace Personal entries. Record the build,
profile configuration and result for each surface.

Other verification gaps, not release commitments:

- **Bound widget upgrade.** On a test device, bind a widget on released
  v0.4.144 and upgrade directly to v0.4.150. Check the same provider, host
  ownership, page, cell, span and rendered content after restart. The
  [Pixel check](#pixel-9a-verification) covered previews, not a bound widget.
  Only upgrades from released `main` builds are in scope.
- **Restore.** Test a restored widget ID that collides with an unrelated local
  binding. The [widget ownership decision](../adr/0004-widget-host-lifecycle.md)
  records an API 36.1 single-emulator transfer simulation, not a paired transfer
  or a collision test. An unverified ID must not be attached to a widget.
- **Paired transfer.** Use two test devices to check what Android transfers
  under the [current rules](../../app/src/main/res/xml/data_extraction_rules.xml).
  Verify layout and widget ownership on the destination independently.
- **Deferred measurements.** Physical touch-to-display latency needs an
  external timing setup. TalkBack speech still needs a human listening check.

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
| [ENG-105: condition-triggered cards](BACKLOG.md#eng-105-cards-surface) | Define when cards appear and whether location is needed, including a manual alternative and privacy limits. Existing Feed cards and notification badges do not approve location-based triggers. |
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
