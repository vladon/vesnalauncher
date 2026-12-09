# Platform

## Overview

Android-facing discovery, activity and shortcut launching, package-change observation, home-role requests, and icon-pack resolution. This package translates platform profiles and services into launcher models. [AppDiscovery.kt:LauncherAppsAppDiscovery] [AppShortcuts.kt:AppShortcuts] [PackageChangeMonitor.kt:PackageChangeMonitor]

## Interface

- [`AppDiscovery`](./AppDiscovery.kt) provides `discover(decodeIconsFor)` and profile-aware `isPackageConfirmedInstalled`. `LauncherAppsAppDiscovery` uses Android `LauncherApps` and `UserManager`; `AppLauncher` launches apps or shortcuts and can open profile-specific app details. [AppDiscovery.kt:AppDiscovery] [AppDiscovery.kt:LauncherAppsAppDiscovery] [AppDiscovery.kt:AppLauncher]
- [`AppShortcuts`](./AppShortcuts.kt) is a module-internal shortcut-host adapter for querying published actions, resolving saved pins, launching actions, replacing a publisher's pins, and listing pinned publishers. `ShortcutPublisher` scopes a publisher to a profile. [AppShortcuts.kt:AppShortcuts] [AppShortcuts.kt:ShortcutPublisher]
- [`PackageChangeMonitor`](./PackageChangeMonitor.kt) exposes a read-only flow of `PackageEvent` values and `start`/`stop` callback registration. Events distinguish additions, removals, catalogue changes, and shortcut changes. [PackageChangeMonitor.kt:PackageChangeMonitor] [PackageChangeMonitor.kt:PackageEvent]
- [`HomeRoleChecker`](./HomeRoleChecker.kt) checks the default-home status and creates a request intent when an appropriate system flow is available; it does not launch that intent. [HomeRoleChecker.kt:HomeRoleChecker]
- [`IconPackResolver`](./IconPackResolver.kt) lists visible ADW-style packs and resolves selected component artwork; `parseAppfilter` parses component-to-drawable mappings. [IconPackResolver.kt:IconPackResolver] [IconPackResolver.kt:parseAppfilter]

## Invariants

- Discovery enumerates accessible profiles, excludes Vesna's own package, uses the package name for a blank activity label, and sorts by label with `Locale.ROOT`. A non-null `decodeIconsFor` leaves icons outside the set null; a null set decodes all icons. Pack artwork is profile-badged before use. [AppDiscovery.kt:LauncherAppsAppDiscovery.discover]
- `isPackageConfirmedInstalled` returns true only for a positive lookup in an available profile. False includes unknown or unavailable profiles and is never evidence of an uninstall. Discovery construction requires the `LauncherApps` service. [AppDiscovery.kt:LauncherAppsAppDiscovery.isPackageConfirmedInstalled] [AppDiscovery.kt:LauncherAppsAppDiscovery]
- App launches for the current Android user use an explicit main intent; other eligible profiles use `LauncherApps.startMainActivity`. If `LauncherApps` is unavailable, a different profile is never launched as the current user. Shortcut keys use `startShortcut`. Missing targets, inaccessible profiles, and the handled platform launch failures return false. [AppDiscovery.kt:AppLauncher.launch] [AppDiscovery.kt:AppLauncher.tryStart] [AppShortcuts.kt:AppShortcuts.launch]
- Published shortcuts require host permission and a resolvable profile; lookup is scoped to the supplied activity, and passing a shortcut entry itself yields an empty list. Enabled dynamic and manifest actions are ordered by rank, then ID. Saved pins require a parent app: with host access only enabled resolved pins appear; without it, saved labels and parent icons provide a fallback. [AppShortcuts.kt:AppShortcuts.published] [AppShortcuts.kt:AppShortcuts.resolvePinned]
- `replacePins` replaces the complete pin list for one publisher and profile, retaining requested IDs only when Android returns them as enabled or already pinned. A new ID must be enabled and either already pinned or published before replacement, and enabled and pinned afterward; an unsuccessful post-check, including a handled exception, attempts to restore the previous pins when the set was changed. Restoration itself can fail. [AppShortcuts.kt:AppShortcuts.replacePins]
- Package availability changes are catalogue refreshes, not removals. Added and removed events include the profile serial and are buffered until consumed. Catalogue, availability, and shortcut refreshes are coalesced; shortcut coalescing retains the latest published IDs. Consumed events are not replayed to later collectors. [PackageChangeMonitor.kt:PackageChangeMonitor.callback] [PackageChangeMonitor.kt:PackageChangeMonitor.onAvailabilityChanged] [PackageChangeMonitor.kt:PackageChangeMonitor.events]
- Home-role checks use `RoleManager` on Android 10 and later and resolve the default HOME activity on older versions. Request-intent creation returns null if the relevant role or system flow is unavailable. [HomeRoleChecker.kt:HomeRoleChecker.isDefaultHome] [HomeRoleChecker.kt:HomeRoleChecker.defaultHomeRequestIntent]
- Icon-pack lookups and pack enumeration must run off the main thread. System icons, missing packs or mappings, and failed drawable loads yield null so the caller can use system artwork. Appfilter is parsed as XML independent of attribute order; invalid mappings are skipped, malformed XML and DTDs reject the document, and the first mapping for a component wins. [IconPackResolver.kt:IconPackResolver.selectedDrawableFor] [IconPackResolver.kt:parseAppfilter]
- The manifest declares package-visibility queries for launcher activities and ADW themes, rather than `QUERY_ALL_PACKAGES`. [AndroidManifest.xml:queries]

## Side Effects

- Discovery and icon resolution query Android services and package resources; icon resolution reads an installed pack's `appfilter.xml` and updates synchronized in-memory caches. The selected pack's installed update time and source APK path are checked on app-discovery passes that load artwork; saved-activity artwork resolution also refreshes the stamp. Changes to either invalidate cached resources, the component map, and drawable IDs, as do a changed or missing package. Source artwork uses the requested density. [AppDiscovery.kt:LauncherAppsAppDiscovery.discover] [IconPackResolver.kt:IconPackResolver.packResources] [IconPackResolver.kt:IconPackResolver.selectedDrawableFor]
- Launch and app-info operations start Android activities or shortcuts; pin replacement changes the platform's publisher pin list. [AppDiscovery.kt:AppLauncher.launch] [AppDiscovery.kt:AppLauncher.openAppInfo] [AppShortcuts.kt:AppShortcuts.launch] [AppShortcuts.kt:AppShortcuts.replacePins]
- `start` registers the package callback on the main looper, `stop` unregisters it, and callbacks emit into the event flow. [PackageChangeMonitor.kt:PackageChangeMonitor.start] [PackageChangeMonitor.kt:PackageChangeMonitor.stop] [PackageChangeMonitor.kt:PackageChangeMonitor.callback]

## Verification

- From the repository root, run: `./gradlew :app:testDebugUnitTest`
