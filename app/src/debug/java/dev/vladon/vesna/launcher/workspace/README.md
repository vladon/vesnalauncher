# Debug Workspace Widget Fixtures

## Overview

This debug-source-set package supplies deterministic Android app-widget providers and a configuration activity for widget-host and placement tests. Their registration is in the debug [manifest](../../../../../../AndroidManifest.xml). [app/src/debug/AndroidManifest.xml:WidgetFixtureProvider]

## Interface

- `WidgetFixtureProvider` is the no-configuration `AppWidgetProvider` fixture; `ConfigurableWidgetFixtureProvider` is a separate provider for configuration flows. Neither subclass overrides provider behavior. [WidgetFixtureProvider.kt:WidgetFixtureProvider] [ConfigurableWidgetFixtureProvider.kt:ConfigurableWidgetFixtureProvider]
- `WidgetFixtureConfigureActivity` handles `APPWIDGET_CONFIGURE` with explicit complete and cancel buttons. The debug manifest exports both update receivers and the configuration activity. [WidgetFixtureConfigureActivity.kt:onCreate] [app/src/debug/AndroidManifest.xml:WidgetFixtureConfigureActivity]
- The [ordinary provider metadata](../../../../../../res/xml/widget_fixture_provider_info.xml) and [configurable provider metadata](../../../../../../res/xml/configurable_widget_fixture_provider_info.xml) declare widget dimensions, the shared initial layout, and home-screen category; only the latter names the configuration activity. [app/src/debug/res/xml/widget_fixture_provider_info.xml:initialLayout] [app/src/debug/res/xml/configurable_widget_fixture_provider_info.xml:configure]

## Invariants

- Both widgets request 40dp minimum width and height, a 1 × 1 target cell, no resize, and no periodic updates. [app/src/debug/res/xml/widget_fixture_provider_info.xml:targetCellWidth] [app/src/debug/res/xml/configurable_widget_fixture_provider_info.xml:updatePeriodMillis]
- The activity defaults to `RESULT_CANCELED`. A missing `EXTRA_APPWIDGET_ID` or one equal to `INVALID_APPWIDGET_ID` finishes before the UI is created; otherwise the complete and cancel buttons use `android.R.id.button1` and `android.R.id.button2` respectively. [WidgetFixtureConfigureActivity.kt:onCreate]
- Completing returns `RESULT_OK` with the received widget ID; cancelling finishes without replacing the canceled result. The activity does not show any further ID validation. [WidgetFixtureConfigureActivity.kt:onCreate]

## Side Effects

- The fixture activity installs a vertical Android view hierarchy, sets its activity result, and finishes in response to invalid input or a button press. The provider classes inherit platform `AppWidgetProvider` behavior. [WidgetFixtureConfigureActivity.kt:onCreate] [WidgetFixtureProvider.kt:WidgetFixtureProvider] [ConfigurableWidgetFixtureProvider.kt:ConfigurableWidgetFixtureProvider]

## Verification

- Run: `./gradlew :app:testDebugUnitTest`
- Configuration and binding flows additionally require Android instrumentation/device coverage, such as `WidgetConfigurationFlowTest`; the unit-test task alone does not run it.
