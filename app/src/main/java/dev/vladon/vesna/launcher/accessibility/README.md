# Gesture accessibility service

## Overview

This package contains the Android accessibility service used as a fallback for the launcher's notification-shade gesture. The service exposes its connected instance to the launcher; the caller, not the service itself, requests the global action. [GestureAccessibilityService.kt:GestureAccessibilityService] [../ui/HomeActivity.kt:expandNotifications]

## Interface

- `GestureAccessibilityService` is a public `AccessibilityService` subclass. Its companion exposes an internal nullable `instance` with a private setter; Android invokes its connection, event, interrupt and destruction callbacks. [GestureAccessibilityService.kt:GestureAccessibilityService] [GestureAccessibilityService.kt:instance]
- `app/src/main/AndroidManifest.xml` declares the service non-exported, requires `android.permission.BIND_ACCESSIBILITY_SERVICE`, and points to `gesture_accessibility_service_config.xml`. The application separately requests `android.permission.EXPAND_STATUS_BAR`. [AndroidManifest.xml:.accessibility.GestureAccessibilityService] [AndroidManifest.xml:android.permission.EXPAND_STATUS_BAR]
- The user enables the service in Android accessibility settings; this package does not enable it programmatically. Home attempts status-bar reflection first and, if that throws, requests the notifications global action through the instance when present. A missing status-bar service returns without trying the fallback. [GestureAccessibilityService.kt:GestureAccessibilityService] [../ui/HomeActivity.kt:expandNotifications]

## Invariants

- `instance` starts null, becomes the connected service in `onServiceConnected`, and is cleared on destruction only when it still points to that same service, so destroying an older instance does not clear a newer one. No separate unbind handling is defined here. [GestureAccessibilityService.kt:instance] [GestureAccessibilityService.kt:onServiceConnected] [GestureAccessibilityService.kt:onDestroy]
- Accessibility events and interruptions are ignored. The service configuration declares generic feedback and `canRetrieveWindowContent=false`; it does not explicitly specify event types. [GestureAccessibilityService.kt:onAccessibilityEvent] [GestureAccessibilityService.kt:onInterrupt] [gesture_accessibility_service_config.xml:accessibilityFeedbackType] [gesture_accessibility_service_config.xml:canRetrieveWindowContent]

## Side Effects

- Connection and destruction mutate the shared in-memory instance; destruction also calls the superclass. [GestureAccessibilityService.kt:onServiceConnected] [GestureAccessibilityService.kt:onDestroy]
- The Home caller can request Android's notifications global action when reflection fails and an instance is available; the service itself does not invoke that action. [../ui/HomeActivity.kt:expandNotifications] [GestureAccessibilityService.kt:GestureAccessibilityService]

## Verification

- From the repository root, run: `./gradlew :app:testDebugUnitTest`
