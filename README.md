# Bengaluru Bus Map for Android

**[Download the latest signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/latest/download/Bengaluru-Bus-Map.apk)** · [All releases](https://github.com/subhatitm/bengaluru-bus-map-android/releases)

This unofficial Android app opens [reclaim.city's Bengaluru BMTC map](https://maps.reclaim.city/bmtc/) in Android System WebView. Reclaim.city supplies the interface, route search and live bus data.

## Install or update

Open the downloaded APK and tap **Install** or **Update**. Version 1.3 uses the same signing key as 1.2.2 and supports Android 6.0 (API 23) and later. The live map needs an internet connection.

| Version | APK download |
| --- | --- |
| 1.3 | [Download version 1.3](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.3/Bengaluru-Bus-Map.apk) |
| 1.2.2 | [Download version 1.2.2](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2.2/Bengaluru-Bus-Map.apk) |
| 1.2 | [Download version 1.2](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2/Bengaluru-Bus-Map.apk) |
| 1.1 | [Download version 1.1](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.1/Bengaluru-Bus-Map.apk) |
| 1.0 | [Download version 1.0](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.0/Bengaluru-Bus-Map.apk) |

See the [change history](CHANGELOG.md) for differences between versions.

SHA-256 for the [updated 1.3 build](https://github.com/subhatitm/bengaluru-bus-map-android/tree/afd14ab877234af828f9d8694e05f1a9e6ad35b8) is `f33d7979c9c23a44101279974dcc5e4bb4a947b56f7e982579af823c751ee3a5`.

## Find your location

Tap the crosshair to grant foreground location access and center the map at street level. Tap the centered ring to tilt the map and follow the direction your phone is pointing. Tap the needle to return to north-up. Dragging or zooming releases the camera so you can explore. When you rotate the centered map, the small north button resets it.

With permission already granted, the app can show a fix less than two minutes old while it requests a fresh high-accuracy fix. It requests foreground updates every second and interpolates movement over half a second. The translucent circle shows estimated horizontal accuracy. Approximate permission, satellite reception and device hardware affect the result.

Turning device GPS off clears the dot and stops updates. Google Play services can offer its system settings dialog. Choosing **No, thanks** leaves the map available for browsing. Turning GPS back on starts a new lock using a fix obtained after re-enabling it. On devices without Google Play services, switch location on in Android settings.

### Satellite View

Tap the map's **Layers** button and toggle **Satellite** in the menu. The satellite layer is rendered below bus routes and street labels so they remain visible. Your preference is saved and restored on app restart.

## Build from source

Install JDK 17, Android SDK Platform 36 and Android SDK Build Tools 36.0.0. Point `ANDROID_HOME` at the SDK or open this directory in Android Studio. On Linux, macOS or WSL, run the following in the project directory.

```sh
bash build.sh
```

The unsigned APK is written to `build/Bengaluru-Bus-Map-unsigned.apk`. On Windows, `gradlew.bat assembleRelease` produces the unsigned APK in `build/outputs/apk/release/`.

To install your own build, sign it with your Android keystore.

```sh
"$ANDROID_HOME/build-tools/36.0.0/apksigner" sign \
    --ks /path/to/your.keystore \
    --out build/Bengaluru-Bus-Map.apk \
    build/Bengaluru-Bus-Map-unsigned.apk
```

## Test

Run the location regression suite and Android lint from the project directory. On Windows, use `gradlew.bat` in place of `bash gradlew`.

```sh
bash gradlew testDebugUnitTest lintRelease
```

## License and attribution

The original Android wrapper, resources and tests are available under the [MIT license](LICENSE). The hosted map and transit data are supplied by reclaim.city. Google Play services, AndroidX, Kotlin and the Gradle wrapper have their own [third-party notices](licenses/THIRD_PARTY_NOTICES.txt). Version 1.1 includes these notices and license texts inside the APK.