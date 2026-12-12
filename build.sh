#!/usr/bin/env bash
set -euo pipefail

root="$(cd "$(dirname "$0")" && pwd)"
bash "$root/gradlew" -p "$root" assembleRelease
cp "$root"/build/outputs/apk/release/*-unsigned.apk "$root/build/Bengaluru-Bus-Map-unsigned.apk"
echo "Built $root/build/Bengaluru-Bus-Map-unsigned.apk"
