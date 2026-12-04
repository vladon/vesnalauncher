# Notification Badges

## Overview

This package tracks which packages have active notifications so launcher tiles can display presence-only dots. It does not expose notification content or counts. [NotificationBadges.kt:NotificationBadges] [VesnaNotificationListener.kt:VesnaNotificationListener]

## Interface

- `NotificationBadges` exposes the `packages` and `updates` state flows, the persisted `enabled` toggle, and `init`, `setPackages`, `addPackage`, `clear`, and `shows`. `init` must run before reading or writing `enabled`, including through `shows`. [NotificationBadges.kt:NotificationBadges] [NotificationBadges.kt:init] [NotificationBadges.kt:shows]
- `VesnaNotificationListener` is the Android notification-listener service. The manifest exports it with `BIND_NOTIFICATION_LISTENER_SERVICE` and the notification-listener intent filter; notification access is granted through system settings, not by this package. [VesnaNotificationListener.kt:VesnaNotificationListener] [app/src/main/AndroidManifest.xml:android.permission.BIND_NOTIFICATION_LISTENER_SERVICE]

## Invariants

- Only package names enter the tracked set; the launcher package is excluded. Notifications from one package produce one presence entry regardless of count, and the listener does not read titles, text, or extras. [NotificationBadges.kt:setPackages] [NotificationBadges.kt:addPackage] [VesnaNotificationListener.kt:rebuild] [VesnaNotificationListener.kt:onNotificationPosted]
- `enabled` defaults to false, and `shows` requires both the toggle and membership in the set; it does not independently check the system grant. Changing the toggle does not clear or rebuild the set, and posted notifications can update it while dots are disabled. [NotificationBadges.kt:enabled] [NotificationBadges.kt:shows] [VesnaNotificationListener.kt:onNotificationPosted]
- Each toggle assignment, set replacement, and clear increments the update counter even if the visible value was unchanged; adding an already tracked or launcher package does not. Concurrent additions and counter increments are atomic. Replacements and clears still replace the entire set, including entries added before them. StateFlow collectors can observe conflated updates rather than every increment. [NotificationBadges.kt:bump] [NotificationBadges.kt:enabled] [NotificationBadges.kt:setPackages] [NotificationBadges.kt:addPackage] [NotificationBadges.kt:clear]

## Side Effects

- Initialization opens the application-private `vesna_launcher` preferences; assigning `enabled` persists `notification_dots_enabled` and updates the in-memory flow. [NotificationBadges.kt:init] [NotificationBadges.kt:enabled]
- Connecting rebuilds the package set from the service's active notifications, posting adds the package, removal rebuilds the set so other notifications from that package can retain its dot, and disconnection clears it. A null active-notifications result is treated as empty. [VesnaNotificationListener.kt:onListenerConnected] [VesnaNotificationListener.kt:onNotificationPosted] [VesnaNotificationListener.kt:onNotificationRemoved] [VesnaNotificationListener.kt:onListenerDisconnected] [VesnaNotificationListener.kt:rebuild]

## Verification

- Run: `./gradlew :app:testDebugUnitTest`
