# Change history

## 1.2.1 · December 12, 2026

[Signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2.1/Bengaluru-Bus-Map.apk) · [Android source used for this APK](https://github.com/subhatitm/bengaluru-bus-map-android/tree/v1.2.1)

### Fixes & Improvements

- **Startup crash fixed**: Removed background-thread WebView pre-warming in `MapApplication` that caused `Looper` crashes on some devices. WebView is now created safely on the main UI thread in `MapActivity`.
- **MapLibre/Satellite host allowlist**: Updated `shouldInterceptRequest` to allow `cdn.jsdelivr.net`, `tiles.openfreemap.org`, and `server.arcgisonline.com` (Esri World Imagery) for satellite tiles and MapLibre assets, while keeping geolocation strictly restricted to `maps.reclaim.city`.
- **Satellite View toggle**: Added a floating layers button (top-right) to toggle Esri World Imagery satellite layer on/off. The raster source (`https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}`, `tileSize: 256`, `maxzoom: 19`) is injected via JavaScript below BMTC routes and labels. Preference persists in `SharedPreferences` and survives rotation.
- **Baseline Profile corrected**: Fixed malformed class descriptors, removed references to deleted pre-warming method, added `ProfileInstaller.writeProfile` hook. Verified merged ART profile rules appear in `build/intermediates/merged_art_profile/`.
- **Lint & Tests**: Resolved Android lint warnings. Added unit tests for startup safety, host allowlisting (including `server.arcgisonline.com`), and geolocation restriction.

### Build

- Version code 4, version name 1.2.1.

## 1.2 · December 12, 2026

[Signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2/Bengaluru-Bus-Map.apk) · [Android source used for this APK](https://github.com/subhatitm/bengaluru-bus-map-android/tree/v1.2)

### UI Smoothness & Performance

- **Pre-warmed WebView** at application startup eliminates cold-start lag (Chromium JS engine + GPU context initialized before `MapActivity` creates the map).
- **Cache-first navigation** (`LOAD_CACHE_ELSE_NETWORK`) shows previously loaded map tiles instantly on repeat visits, even on slow/flaky mobile networks.
- **Deferred location settings checks** — `checkMapLocationSettings()` runs only when a geolocation request is actually pending, removing 50–150 ms Play Services IPC overhead on every `onResume()`.
- **Hardware layer acceleration** enabled for WebView (`LAYER_TYPE_HARDWARE`) for smoother scrolling/zooming on supported devices.
- **10 MB disk cache** configured with explicit path, avoiding default cache eviction and reducing network round-trips.
- **Baseline Profile** added (`baseline-prof.txt` + `profileinstaller`) so ART compiles hot paths ahead-of-time; first 3–5 launches now run at native speed instead of interpreted.
- **Release build hardened**: R8 minification + resource shrinking, zipAlign enabled, pseudo-locales stripped.

### Location Reliability

- Geolocation callbacks now explicitly denied when WebView renderer crashes (`onRenderProcessGone`), preventing dangling callbacks.
- Cross-origin subresources blocked via `shouldInterceptRequest` — only `maps.reclaim.city` assets load, reducing attack surface and unwanted network traffic.

### Build & Testing

- Version code 3, version name 1.2.
- Automated regression tests and Android Lint pass on release build.

## 1.1 · December 12, 2026

[Signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.1/Bengaluru-Bus-Map.apk) · [Android source used for this APK](https://github.com/subhatitm/bengaluru-bus-map-android/tree/b2a67a546d69a8a4c8b052ca11f4729dc1bdb324)

### Location behavior

- Tapping the original map’s location control asks for foreground Android permission as needed. Both precise and approximate grants are accepted.
- The Kotlin activity passes a high-accuracy location request with a 5,000 ms interval and a balanced request for network positioning to Google Play services. It also checks the Google Location Accuracy switch explicitly. The interval describes the native settings request. The map’s WebView manages its own position updates.
- When settings need a user decision, a resolvable Play services error launches the system dialog through AndroidX Activity Results. The app requests the affirmative and decline choices with `setAlwaysShow(true)`. Google Play services supplies the wording in the phone’s language.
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
