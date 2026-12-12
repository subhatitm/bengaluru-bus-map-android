# Change history

## 1.3 · December 12, 2026

[Signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.3/Bengaluru-Bus-Map.apk) · [Android source used for this APK](https://github.com/subhatitm/bengaluru-bus-map-android/tree/v1.3)

### Satellite View Integration

- **Integrated Satellite toggle into web map's Layers menu**: Removed the separate native Android button. The "Satellite" option now appears inside the web map's existing Layers menu (`#layer-menu`), right below "Dark map" and above "Dashboard", matching the existing button styling.
- **Real-time Satellite layer injection**: JavaScript injected via `onPageFinished` polls for `window.map` and `#layer-menu`, creates a native-styled button with SVG icon, and injects the Esri World Imagery raster source/layer before the first `symbol` layer (so bus routes, live buses, stops, and labels stay on top).
- **Real-time toggle with persistence**: Button click toggles the layer visibility immediately via `setLayoutProperty('visibility', 'visible'/'none')` and `triggerRepaint()`. State is saved to `localStorage` (`busmapSatellite`) and restored on subsequent visits.
- **Style load resilience**: Listens for `style.load` event to re-apply satellite layer when the map style reloads, with immediate retry if style isn't ready yet.

### Cleanup

- Removed separate native Android Satellite button (`satellite_toggle` ImageButton, `bg_satellite_toggle.xml`, `ic_layers.xml`, `PREFS_SATELLITE` SharedPreferences key, `toggleSatellite()`, `injectSatelliteLayer()`).
- Removed v1.2.1 release artifacts and references.

### Build

- Version code 6, version name 1.3.

## 1.2.2 · December 12, 2026

[Signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2.2/Bengaluru-Bus-Map.apk) · [Android source used for this APK](https://github.com/subhatitm/bengaluru-bus-map-android/tree/v1.2.2)

### Satellite View Improvements

- **Visible Satellite toggle button**: New circular selector drawable (`bg_satellite_toggle.xml`) with white fill + subtle stroke when off, accent fill when on. Material stacked-layers icon (`ic_layers.xml`) switches between dark `#231B1E` (off) and white (on). Button positioned at bottom-right with elevation so it's always visible over the light map and never overlaps web map controls.
- **Correct satellite layer stacking**: Satellite raster layer now inserts before the first `symbol` layer (instead of hardcoded `'road-label'` which doesn't exist in OpenFreeMap's positron style), ensuring bus routes, stop dots, and road labels stay on top of the imagery.
- **Layer injection timing**: Satellite layer injection moved to `onPageFinished()` so it runs after the MapLibre style is fully loaded, with a fallback `map.once('load', ...)` if style isn't ready.

### Build

- Version code 5, version name 1.2.2.
- New PKCS12 release signing key (RSA 2048, 10,000 days, alias `bengaluru-bus-map`). Users upgrading from 1.2 or earlier must uninstall first.

## 1.2.1 · December 12, 2026

[Signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2.1/Bengaluru-Bus-Map.apk) · [Android source used for this APK](https://github.com/subhatitm/bengaluru-bus-map-android/tree/v1.2.1)

### Fixes & Improvements

- **Startup crash fixed**: Removed background-thread WebView pre-warming in `MapApplication` that caused `Looper` crashes on some devices. WebView is now created safely on the main UI thread in `MapActivity`.
- **MapLibre/Satellite host allowlist**: Removed `shouldInterceptRequest` subresource blocking so MapLibre GL, transit APIs, and satellite tiles load reliably, while geolocation remains strictly restricted to `maps.reclaim.city`.
- **Satellite View toggle**: Added a floating layers button (top-right) to toggle Esri World Imagery satellite layer on/off. The raster source (`https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}`, `tileSize: 256`, `maxzoom: 19`) is injected via JavaScript below BMTC routes and labels. Preference persists in `SharedPreferences` and survives rotation.
- **Baseline Profile corrected**: Fixed malformed class descriptors, removed references to deleted pre-warming method, added `ProfileInstaller.writeProfile` hook. Verified merged ART profile rules appear in `build/intermediates/merged_art_profile/`.
- **Lint & Tests**: Resolved Android lint warnings. Added unit tests for startup safety, host allowlisting (including `server.arcgisonline.com`), and geolocation restriction.

### Build

- Version code 4, version name 1.2.1.

## 1.2 · December 12, 2026

[Signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2/Bengaluru-Bus-Map.apk) · [Android source used for this APK](https://github.com/subhatitm/bengaluru-bus-map-android/tree/v1.2)

### UI Smoothness & Performance

- **Deferred location settings checks** — `checkMapLocationSettings()` runs only when a geolocation request is actually pending, removing 50–150 ms Play Services IPC overhead on every `onResume()`.
- **Release build hardened**: R8 minification + resource shrinking, pseudo-locales stripped.

### Location Reliability

- Geolocation callbacks now explicitly denied when WebView renderer crashes (`onRenderProcessGone`), preventing dangling callbacks.

### Build & Testing

- Version code 3, version name 1.2.
- Automated regression tests and Android Lint pass on release build.

## 1.1 · December 12, 2026

[Signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.1/Bengaluru-Bus-Map.apk) · [Android source used for this APK](https://github.com/subhatitm/bengaluru-bus-map-android/tree/b2a67a546d69a8a4c8b052ca11f4729dc1bdb324)

### Location behavior

- Tapping the original map's location control asks for foreground Android permission as needed. Both precise and approximate grants are accepted.
- The Kotlin activity passes a high-accuracy location request with a 5,000 ms interval and a balanced request for network positioning to Google Play services. It also checks the Google Location Accuracy switch explicitly. The interval describes the native settings request. The map's WebView manages its own position updates.
- When settings need a user decision, a resolvable Play services error launches the system dialog through AndroidX Activity Results. The app requests the affirmative and decline choices with `setAlwaysShow(true)`. Google Play services supplies the wording in the phone's language.
- Accepting rechecks settings and app permission, then resumes the waiting map request. Declining shows a short message and keeps route and stop browsing available. The next deliberate location request can try again.
- Concurrent page requests share one settings dialog. A callback arriving after navigation cannot grant access to the old page. Location is granted only to the trusted map origin.
- If compatible Play services is unavailable, an already-enabled Android location provider can serve the map. Otherwise, manual browsing remains available.

### Build and distribution

- Uses the Gradle wrapper, Kotlin, AndroidX Activity and `com.google.android.gms:play-services-location:21.3.0`. The minimum Android version is 6.0 (API 23) and the target is Android 16 (API 36).
- Uses application ID `city.bengaluru.mapviewer`, version code 2 and the original release signing certificate. APK signatures v1, v2 and v3 were verified.
- The original wrapper is MIT-licensed. The signed APK bundles the wrapper license, third-party notices and the Apache 2.0 license text under `assets/licenses/`.
- Eight automated regression tests passed using simulated Play services responses. They cover acceptance, cancellation and retry, already-enabled settings, a repeated resolution request, permission revocation, disabled Google Location Accuracy, unresolvable settings and callbacks from an abandoned page. The release build and Android lint completed without errors.

SHA-256 of the signed APK is `add7dd31d72820e4dc161659e784b1e46ff49ac0f9a620c6b792885f1c849df4`.

## 1.0 · December 11, 2026

[Signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.0/Bengaluru-Bus-Map.apk) · [Version 1.0 source](https://github.com/subhatitm/bengaluru-bus-map-android/tree/v1.0)

Initial Android WebView app for the hosted Bengaluru BMTC map, with foreground location permission, route and stop browsing, external link handling and a retry screen. Minimum Android version 6.0 (API 23), version code 1.

SHA-256 of the signed APK is `3f0accfe47066bea055d1fe5bb666f11f16c5b5308a311863325f88efe4c9039`.