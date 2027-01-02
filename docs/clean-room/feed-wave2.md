# Feed parity boundary

## Weather and selected images

Weather uses Open-Meteo's public Geocoding and Forecast APIs. Geocoding is requested only after the user enters a city and explicitly searches; current weather is fetched only after the user chooses a result. Vesna stores that chosen city and a weather snapshot locally. The feed never requests or reads device location. Current conditions use Celsius and Open-Meteo WMO weather codes. The card links to Open-Meteo and GeoNames and displays their CC BY 4.0 attribution.

Sources: [Open-Meteo Forecast API](https://open-meteo.com/en/docs), [Geocoding API](https://open-meteo.com/en/docs/geocoding-api), and [data licence](https://open-meteo.com/en/licence).

The already-shipped Photos and Screenshots cards begin empty. No collection shows an image until the user explicitly selects it. Each collection uses Android's document picker and retains only user-selected content URIs. Sharing is an explicit per-image action; removal, lost grants, deleted items, and unavailable content remain local states. No games card was added. The map-destination card stores names typed by the user and hands them off through a `geo:` intent without location extras.

## Additional Google feed provider blocker

There is no supported public integration path for a third-party launcher to host the Google feed. The [official Nova Google Companion page](https://novalauncher.com/nowcompanion) says Google's feed API is restricted to preinstalled system apps and describes the third-party route as a manually installed debuggable APK outside Play. That route is not a supported public API and is not acceptable for Vesna; it would also require an unofficial companion-install/bypass path.

The supplied clean-room capture did not have the Nova companion, and the companion was not installed or run. Because the supported integration path is blocked, provider loading, cancellation, offline behavior, second-page swipe, RTL, workspace looping, and independent transition/theme behavior are unverified. These flows were not tested. Vesna does not install the companion, call a private provider protocol, or substitute an unrelated feed. The second provider page and its independent transition/theme controls remain blocked until a supported provider integration is available.
