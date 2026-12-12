# Bengaluru Bus Map for Android

**[Download the latest signed APK](https://github.com/subhatitm/bengaluru-bus-map-android/releases/latest/download/Bengaluru-Bus-Map.apk)** · [All releases](https://github.com/subhatitm/bengaluru-bus-map-android/releases)

This unofficial Android app opens [reclaim.city's Bengaluru BMTC map](https://maps.reclaim.city/bmtc/) in Android System WebView. Reclaim.city supplies the interface, route search and live bus data.

## Install or update

Open the downloaded APK and tap **Install** or **Update**. Version 1.2.2 uses a new signing key (PKCS12, RSA 2048); users upgrading from 1.2 or earlier must **uninstall the old version first**. The live map needs an internet connection.

| Version | APK download |
| --- | --- |
| 1.2.2 | [Download version 1.2.2](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2.2/Bengaluru-Bus-Map.apk) |
| 1.2.1 | [Download version 1.2.1](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2.1/Bengaluru-Bus-Map.apk) |
| 1.2 | [Download version 1.2](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.2/Bengaluru-Bus-Map.apk) |
| 1.1 | [Download version 1.1](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.1/Bengaluru-Bus-Map.apk) |
| 1.0 | [Download version 1.0](https://github.com/subhatitm/bengaluru-bus-map-android/releases/download/v1.0/Bengaluru-Bus-Map.apk) |

See the [change history](CHANGELOG.md) for differences between versions.

SHA-256 of version 1.2.2 will be published with the release.

## Find your location

Tap the map's crosshair and grant foreground location access. You can choose approximate location. If the phone needs a settings change, Google Play services offers a system dialog. Accepting resumes the map's location request. Declining leaves the map available for browsing and you can try the crosshair again later. The wording of the buttons depends on your device and language.

The app checks a high-accuracy request with a five-second interval and verifies Google Location Accuracy. Android System WebView delivers positions to the map. On phones without compatible Google Play services, the app can use an already-enabled Android location provider.

### Satellite View

Tap the layers button (top-right) to toggle satellite imagery (Esri World Imagery) on/off. The satellite layer is rendered below bus routes and street labels so they remain visible. Your preference is saved and restored on app restart.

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