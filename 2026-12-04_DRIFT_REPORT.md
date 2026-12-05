## README.md

No drift detected in the bootstrap sections added to the root README. The pre-existing product and release documentation was outside this review.

## app/README.md

No drift detected.

## app/src/README.md

No drift detected.

## app/src/debug/README.md

No drift detected.

## app/src/debug/java/README.md

No drift detected.

## app/src/debug/java/dev/README.md

No drift detected.

## app/src/debug/java/dev/vladon/README.md

No drift detected.

## app/src/debug/java/dev/vladon/vesna/README.md

No drift detected.

## app/src/debug/java/dev/vladon/vesna/launcher/README.md

No drift detected.

## app/src/debug/java/dev/vladon/vesna/launcher/workspace/README.md

No drift detected.

## app/src/main/README.md

No drift detected.

## app/src/main/java/README.md

No drift detected.

## app/src/main/java/dev/README.md

No drift detected.

## app/src/main/java/dev/vladon/README.md

No drift detected.

## app/src/main/java/dev/vladon/vesna/README.md

No drift detected.

## app/src/main/java/dev/vladon/vesna/launcher/README.md

No drift detected.

## app/src/main/java/dev/vladon/vesna/launcher/accessibility/README.md

No drift detected.

## app/src/main/java/dev/vladon/vesna/launcher/apps/README.md

- The contract says browsing excludes hidden apps, but only requires the app list to remain stable. `AppSearch` caches browsing results at construction while reading the supplied hidden set again for nonempty searches; mutating that set can make the two disagree. [AppSearch.kt:6-21](app/src/main/java/dev/vladon/vesna/launcher/apps/AppSearch.kt#L6-L21)

## app/src/main/java/dev/vladon/vesna/launcher/data/README.md

- The folder move guard is described as excluding *another* folder, but the query does not exclude the moving folder. A move to its current cell affects zero rows. [FolderDao.kt:26-34](app/src/main/java/dev/vladon/vesna/launcher/data/FolderDao.kt#L26-L34)
- The default page is not inserted by every possible database builder: creation depends on registering the seed callback, as `LauncherDatabase.build` does. [LauncherDatabase.kt:48-51](app/src/main/java/dev/vladon/vesna/launcher/data/LauncherDatabase.kt#L48-L51) [LauncherDatabase.kt:179-183](app/src/main/java/dev/vladon/vesna/launcher/data/LauncherDatabase.kt#L179-L183)
- Snapshot reference validation is narrower than described: a negative or nonnumeric folder index becomes an absent folder, and workspace-pin package and class fields can be blank, unlike dock fields. [LayoutSnapshotCodec.kt:167-179](app/src/main/java/dev/vladon/vesna/launcher/data/LayoutSnapshotCodec.kt#L167-L179) [LayoutSnapshotCodec.kt:191-219](app/src/main/java/dev/vladon/vesna/launcher/data/LayoutSnapshotCodec.kt#L191-L219)
- The snapshot format excludes widgets, and export excludes work-profile pins. Restore deletes all current pins and recreates personal-profile pins; compatible existing widgets are retained rather than restored from the file. [LayoutSnapshotCodec.kt:20-34](app/src/main/java/dev/vladon/vesna/launcher/data/LayoutSnapshotCodec.kt#L20-L34) [WorkspaceRepository.kt:870-875](app/src/main/java/dev/vladon/vesna/launcher/workspace/WorkspaceRepository.kt#L870-L875) [WorkspaceRepository.kt:966-1067](app/src/main/java/dev/vladon/vesna/launcher/workspace/WorkspaceRepository.kt#L966-L1067)
- `folderId` has no foreign key; deleting a folder row alone does not remove or move its member rows. [WorkspaceItemEntity.kt:29-48](app/src/main/java/dev/vladon/vesna/launcher/data/WorkspaceItemEntity.kt#L29-L48) [FolderDao.kt:36-37](app/src/main/java/dev/vladon/vesna/launcher/data/FolderDao.kt#L36-L37)
- Nova conversion can produce a snapshot that its JSON decoder rejects: conversion allows up to 32 folder members, while decoding requires each member cell to fit the workspace grid. [NovaBackupImport.kt:141-145](app/src/main/java/dev/vladon/vesna/launcher/data/NovaBackupImport.kt#L141-L145) [LayoutSnapshotCodec.kt:167-178](app/src/main/java/dev/vladon/vesna/launcher/data/LayoutSnapshotCodec.kt#L167-L178) [LayoutSnapshotCodec.kt:208-211](app/src/main/java/dev/vladon/vesna/launcher/data/LayoutSnapshotCodec.kt#L208-L211)

## app/src/main/java/dev/vladon/vesna/launcher/notifications/README.md

- The documented concurrency limitation covers the update counter but omits that adding packages also performs a non-atomic set read/modify/write. Concurrent additions could lose one entry until the next rebuild; concurrent listener calls were not established. [NotificationBadges.kt:69-73](app/src/main/java/dev/vladon/vesna/launcher/notifications/NotificationBadges.kt#L69-L73)

## app/src/main/java/dev/vladon/vesna/launcher/platform/README.md

- Shortcut-pin rollback is not attempted for every failed post-check. A handled exception during the post-check exits through `available` without restoring the previous list, even if replacement already occurred. [AppShortcuts.kt:80-102](app/src/main/java/dev/vladon/vesna/launcher/platform/AppShortcuts.kt#L80-L102) [AppShortcuts.kt:127-137](app/src/main/java/dev/vladon/vesna/launcher/platform/AppShortcuts.kt#L127-L137)
- The appfilter scanner does not reject every malformed mapping and skips valid entries with `drawable` before `component`; it searches each line for markers in a fixed order rather than parsing XML. [IconPackResolver.kt:126-147](app/src/main/java/dev/vladon/vesna/launcher/platform/IconPackResolver.kt#L126-L147)
- Icon-pack lookups must run off the main thread, a caller requirement missing from the contract. A selected pack's cached component map is reused without rereading `appfilter.xml`, so package updates alone do not invalidate it. [IconPackResolver.kt:22](app/src/main/java/dev/vladon/vesna/launcher/platform/IconPackResolver.kt#L22) [IconPackResolver.kt:74-100](app/src/main/java/dev/vladon/vesna/launcher/platform/IconPackResolver.kt#L74-L100)
- Package events have no replay: events emitted with no collectors are not retained for later subscribers, despite the extra buffer. [PackageChangeMonitor.kt:44-48](app/src/main/java/dev/vladon/vesna/launcher/platform/PackageChangeMonitor.kt#L44-L48)
- Published shortcut lookup is scoped to the supplied activity; passing a shortcut entry returns an empty list. [AppShortcuts.kt:25-33](app/src/main/java/dev/vladon/vesna/launcher/platform/AppShortcuts.kt#L25-L33)

## app/src/main/java/dev/vladon/vesna/launcher/search/README.md

No drift detected.

## app/src/main/java/dev/vladon/vesna/launcher/settings/README.md

- Restore confirmation does not disclose that snapshots exclude work-profile pins and that applying one deletes existing work-profile pins. Widget records are not exported; existing widgets must be compatible with the replacement layout. [WorkspaceRepository.kt:870-875](app/src/main/java/dev/vladon/vesna/launcher/workspace/WorkspaceRepository.kt#L870-L875) [WorkspaceRepository.kt:966-1058](app/src/main/java/dev/vladon/vesna/launcher/workspace/WorkspaceRepository.kt#L966-L1058)
- The contract says opening a search result highlights its target, but the Gestures page does not install a `SearchTarget`, and page-directory results navigate with a null target. [SettingsScreen.kt:482-486](app/src/main/java/dev/vladon/vesna/launcher/settings/SettingsScreen.kt#L482-L486) [SettingsScreen.kt:616-658](app/src/main/java/dev/vladon/vesna/launcher/settings/SettingsScreen.kt#L616-L658)
- The hidden-app key parser accepts additional slashes in the class field, and serialization discards `shortcutId`; therefore the blanket claim that malformed entries are ignored and the `Set<AppKey>` round-trips needs qualification. [DrawerPreferences.kt:67-70](app/src/main/java/dev/vladon/vesna/launcher/settings/DrawerPreferences.kt#L67-L70) [DrawerPreferences.kt:87-93](app/src/main/java/dev/vladon/vesna/launcher/settings/DrawerPreferences.kt#L87-L93)
- Nova import writes an extracted database to a temporary cache file and attempts to delete it afterward; the contract only says parsing receives the cache directory. [NovaBackupImport.kt:210-220](app/src/main/java/dev/vladon/vesna/launcher/data/NovaBackupImport.kt#L210-L220) [NovaBackupImport.kt:243-246](app/src/main/java/dev/vladon/vesna/launcher/data/NovaBackupImport.kt#L243-L246)
- The UI changes notification dots through `NotificationBadges.enabled`, but `DrawerPreferences.notificationDots` also writes the underlying preference directly without bumping the badge update flow. [DrawerPreferences.kt:45-48](app/src/main/java/dev/vladon/vesna/launcher/settings/DrawerPreferences.kt#L45-L48) [NotificationBadges.kt:37-48](app/src/main/java/dev/vladon/vesna/launcher/notifications/NotificationBadges.kt#L37-L48)

## app/src/main/java/dev/vladon/vesna/launcher/ui/README.md

- The claim that all active drags are canceled on a grid change is too broad: Home clears its drag source and cancels workspace and folder drags, but does not directly cancel the dock's local drag; a dock anchor may remain dimmed until the touch stream ends. [HomeActivity.kt:1085-1095](app/src/main/java/dev/vladon/vesna/launcher/ui/HomeActivity.kt#L1085-L1095) [DockView.kt:226-244](app/src/main/java/dev/vladon/vesna/launcher/ui/DockView.kt#L226-L244)
- A pending in-folder reorder can be accepted without dismissing the dialog. External member placement uses `finishMemberDrop`, but reorder completion uses `finishMemberReorder`, which clears the lock. [FolderDialog.kt:123-149](app/src/main/java/dev/vladon/vesna/launcher/ui/FolderDialog.kt#L123-L149) [FolderDialog.kt:201-216](app/src/main/java/dev/vladon/vesna/launcher/ui/FolderDialog.kt#L201-L216)
- Failed widget completion does not always cancel its pending token: if protecting a quarantined replacement fails, `complete` returns false before clearing pending state, and Home reports failure without canceling it. [WidgetHostManager.kt:267-291](app/src/main/java/dev/vladon/vesna/launcher/workspace/WidgetHostManager.kt#L267-L291) [HomeActivity.kt:2743-2749](app/src/main/java/dev/vladon/vesna/launcher/ui/HomeActivity.kt#L2743-L2749)
- The 64 dp minimum grid-cell description has a narrow-width exception: at least one column is returned even if the available width is under 64 dp. [AppGridColumns.kt:5-11](app/src/main/java/dev/vladon/vesna/launcher/ui/AppGridColumns.kt#L5-L11)
- Drawer quick-launch behavior depends on the input path: physical Enter can launch a single match, while the soft keyboard Done action clears focus and hides the keyboard. [DrawerView.kt:331-355](app/src/main/java/dev/vladon/vesna/launcher/ui/DrawerView.kt#L331-L355) [DrawerView.kt:373-380](app/src/main/java/dev/vladon/vesna/launcher/ui/DrawerView.kt#L373-L380)

## app/src/main/java/dev/vladon/vesna/launcher/workspace/README.md

- Export excludes work-profile pins, but the contract omits that restore deletes existing work-profile pins as well. Widgets are not exported; compatible existing widgets are retained. [WorkspaceRepository.kt:870-875](app/src/main/java/dev/vladon/vesna/launcher/workspace/WorkspaceRepository.kt#L870-L875) [WorkspaceRepository.kt:966-1058](app/src/main/java/dev/vladon/vesna/launcher/workspace/WorkspaceRepository.kt#L966-L1058)
- A dock-origin folder member retains its `DOCK` container and is exported as a top-level dock pin. Restore can therefore count it against dock capacity and, if accepted, restore it outside its folder. [WorkspaceItemDao.kt:53-55](app/src/main/java/dev/vladon/vesna/launcher/data/WorkspaceItemDao.kt#L53-L55) [WorkspaceRepository.kt:889-903](app/src/main/java/dev/vladon/vesna/launcher/workspace/WorkspaceRepository.kt#L889-L903) [WorkspaceRepository.kt:957-963](app/src/main/java/dev/vladon/vesna/launcher/workspace/WorkspaceRepository.kt#L957-L963)
- `seedOrAdopt` does not itself check the seeded preference. A direct call can seed an already-seeded but deliberately empty layout; the controller checks `isSeeded()` before calling it. [WorkspaceRepository.kt:213-231](app/src/main/java/dev/vladon/vesna/launcher/workspace/WorkspaceRepository.kt#L213-L231) [LauncherController.kt:825-828](app/src/main/java/dev/vladon/vesna/launcher/workspace/LauncherController.kt#L825-L828)
