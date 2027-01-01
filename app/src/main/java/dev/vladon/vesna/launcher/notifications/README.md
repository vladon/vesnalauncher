# Notification Badges

## Overview

Badge presence is off by default. The style defaults to DYNAMIC, and the popup preference defaults to on. Popup title and text collection require separate explicit confirmation and notification access; image previews remain separately opt-in. Granting notification access alone is not consent to enable these features. Notification data is retained only in memory and is redacted or cleared on opt-out or profile invalidation.

## Interface

- `NotificationBadges` provides profile-aware `badge` and `popupNotifications` APIs, an `updates` state flow, and `clear` to clear cached notification data. Only the currently eligible calling profile is used.
- `VesnaNotificationListener` is the Android notification-listener service. The manifest exports it with `BIND_NOTIFICATION_LISTENER_SERVICE` and the notification-listener intent filter; notification access is granted through system settings, not by this package. [VesnaNotificationListener.kt:VesnaNotificationListener] [app/src/main/AndroidManifest.xml:android.permission.BIND_NOTIFICATION_LISTENER_SERVICE]

## Invariants

- Only the currently eligible calling profile is used; work and personal packages never share badges. Notifications from the launcher’s own package are excluded.
- Non-numeric styles collect only notification presence, not counts. Numeric styles require explicit selection. Badge presence is off by default; style defaults to DYNAMIC and the popup preference defaults to on. Popup title and text collection require separate explicit confirmation plus notification access; image previews remain separately opt-in.
- Notification access alone does not enable badges or consent to content collection. Notification data remains in memory only and is redacted or cleared when the user opts out or the profile becomes invalid.

## Side Effects

- The listener rebuilds its cache from active notifications on connection, posting, and removal callbacks. Disconnection clears the cache. [VesnaNotificationListener.kt:onListenerConnected] [VesnaNotificationListener.kt:onNotificationPosted] [VesnaNotificationListener.kt:onNotificationRemoved] [VesnaNotificationListener.kt:onListenerDisconnected]

## Verification

- Run: `./gradlew :app:testDebugUnitTest`
