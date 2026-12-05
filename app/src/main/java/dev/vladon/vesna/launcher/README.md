# Launcher Application

## Overview

The application graph connects launcher storage, Android platform services, workspace state, and UI consumers. [VesnaApplication.kt:LauncherGraph]

## Interface

- `LauncherGraph` exposes the application scope, database, widget DAO, workspace repository, widget host, discovery, launcher, package monitor, home-role checker, icon cache, and controller. [VesnaApplication.kt:LauncherGraph]
- `VesnaApplication` exposes its initialized graph and a context-based graph accessor. [VesnaApplication.kt:VesnaApplication.graph]
- Package contracts: [accessibility](./accessibility/README.md), [apps](./apps/README.md), [data](./data/README.md), [notifications](./notifications/README.md), [platform](./platform/README.md), [search](./search/README.md), [settings](./settings/README.md), [UI](./ui/README.md), and [workspace](./workspace/README.md).

## Invariants

- The application scope uses `SupervisorJob` and `Dispatchers.Default`; the controller receives the shared workspace and platform dependencies. [VesnaApplication.kt:LauncherGraph]
- The graph accessor requires a `VesnaApplication` application context and an initialized graph. Locale-dependent apps refresh when the configuration locale list changes. [VesnaApplication.kt:VesnaApplication.graph] [VesnaApplication.kt:VesnaApplication.onConfigurationChanged]

## Side Effects

- Graph construction opens the database and private preferences and starts a package-event collector that forwards removals to the widget host. Application startup initializes notification badges and starts package monitoring; locale changes can refresh apps. [VesnaApplication.kt:LauncherGraph] [VesnaApplication.kt:VesnaApplication.onCreate] [VesnaApplication.kt:VesnaApplication.onConfigurationChanged]

## Verification

- From the repository root, run: `./gradlew :app:testDebugUnitTest`.
