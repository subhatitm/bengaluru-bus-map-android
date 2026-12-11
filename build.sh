#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")" && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$sdk" ]]; then
    echo "Set ANDROID_HOME to the Android SDK directory." >&2
    exit 1
fi
tools="$sdk/build-tools/36.0.0"
platform="$sdk/platforms/android-36/android.jar"
project="$root/project"
output="$root/build"
mkdir -p "$output"
work="$(mktemp -d "$output/.work-XXXXXXXX")"
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work"/{generated,classes,dex}

"$tools/aapt2" compile --dir "$project/res" -o "$work/resources.zip"
"$tools/aapt2" link -I "$platform" --manifest "$project/AndroidManifest.xml" \
    --java "$work/generated" -o "$work/unsigned.apk" "$work/resources.zip"
sources=()
while IFS= read -r -d '' source; do
    sources+=("$source")
done < <(find "$project/src" "$work/generated" -type f -name '*.java' -print0)
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options \
    -encoding UTF-8 -g:none -classpath "$platform" -d "$work/classes" "${sources[@]}"
(cd "$work/classes" && zip -qr "$work/classes.jar" .)
"$tools/d8" --release --min-api 23 --lib "$platform" --output "$work/dex" "$work/classes.jar"
(cd "$work/dex" && zip -q -0 "$work/unsigned.apk" classes.dex)
"$tools/zipalign" -P 16 4 "$work/unsigned.apk" "$work/aligned.apk"
"$tools/zipalign" -c -P 16 4 "$work/aligned.apk"
mv "$work/aligned.apk" "$output/Bengaluru-Bus-Map-unsigned.apk"
echo "Built $output/Bengaluru-Bus-Map-unsigned.apk"
