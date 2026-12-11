# Bengaluru Bus Map for Android

[Download the signed Android APK](downloads/Bengaluru-Bus-Map.apk?raw=true)

This unofficial Android app opens the original [reclaim.city Bengaluru BMTC map](https://maps.reclaim.city/bmtc/) in Android System WebView. Reclaim.city supplies the interface, route search and live bus data. The app requests foreground location when the map asks to locate you.

## Install

Download the APK, open it from Downloads and tap **Install**. You can forward the downloaded file to another Android user. Version 1.0 requires Android 6.0 (API 23) or later. Live bus tracking needs internet access.

The SHA-256 checksum of the signed file is `3f0accfe47066bea055d1fe5bb666f11f16c5b5308a311863325f88efe4c9039`. Signature verification, installation and activity launch were checked on an Android 15 emulator. The emulator timed out loading the map, so live rendering and the location prompt still need an on-device check.

## Build from source

On Linux or WSL, use Bash, a JDK 21, the `zip` command, Android SDK Platform 36 and Android SDK Build Tools 36.0.0. Set `ANDROID_HOME` to your SDK directory and run:

```sh
bash build.sh
```

The script produces `build/Bengaluru-Bus-Map-unsigned.apk`. To install a local build, sign it with your own Android keystore:

```sh
"$ANDROID_HOME/build-tools/36.0.0/apksigner" sign \
    --ks /path/to/your.keystore \
    --out build/Bengaluru-Bus-Map.apk \
    build/Bengaluru-Bus-Map-unsigned.apk
```

Android requires the same signing key for an in-place app update. The signed download above uses the original release key.
