# Apps

## Overview

Launcher-facing identities, display records, and the in-memory app search used by the drawer. Android package discovery and launching live outside this package.

## Interface

- [`AppKey`](./AppKey.kt) identifies a target by package, activity class, profile serial, and optional app-published shortcut ID. The serial defaults to `0` and the shortcut ID to `null`. [AppKey.kt:AppKey]
- [`LauncherApp`](./LauncherApp.kt) holds a key, visible label, and optional drawable; `packageName` delegates to the key. Module-internal `publisherLabel`, `accessibilityLabel`, and `withVisibleLabel` preserve publisher and profile-aware labels when a pin is renamed. [LauncherApp.kt:LauncherApp] [LauncherApp.kt:withVisibleLabel]
- [`AppSearch`](./AppSearch.kt) is a module-internal searchable app list; `filter` accepts a nullable query and an optional hidden-key set is supplied at construction. Comparison keys come from `searchKey`. [AppSearch.kt:AppSearch] [AppSearch.kt:filter]

## Invariants

- Profile serial and shortcut ID participate in `AppKey` equality: an app and its shortcuts, and targets in different profiles, remain distinct. [AppKey.kt:AppKey]
- A renamed `LauncherApp` retains the original publisher label and icon reference. The accessibility label includes the visible and badged labels when both a rename and a profile badge are present. Views must use a fresh drawable from its constant state when displaying an icon in multiple places. [LauncherApp.kt:withVisibleLabel] [LauncherApp.kt:accessibilityLabel] [LauncherApp.kt:LauncherApp]
- Empty normalized queries browse only non-hidden apps. Nonempty substring and one-edit fuzzy searches include hidden apps; substring matches come first, followed by fuzzy-only matches, each in input order. Fuzzy matching requires at least four normalized Unicode code points and preserves significant non-Latin diacritics. [AppSearch.kt:filter]
- The supplied app list must remain stable: normalized label keys are built lazily and cached by list index. The hidden-key set is copied at construction, so later mutations cannot change searches independently of browsing. [AppSearch.kt:AppSearch] [AppSearch.kt:filter]

## Side Effects

- The first search with a nonempty normalized query computes and caches normalized label keys in memory; a changed visible label creates a copied display record without changing the original. [AppSearch.kt:filter] [LauncherApp.kt:withVisibleLabel]

## Verification

- From the repository root, run: `./gradlew :app:testDebugUnitTest`
