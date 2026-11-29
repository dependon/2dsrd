#!/usr/bin/env bash
# Dev helper: build the debug APK, install it on the running emulator/device,
# launch the game, wait, and save a screenshot.
#
# Usage: tools/dev.sh <shot_name> <wait_seconds> [extra am-start args]
#   e.g. tools/dev.sh play1 20 --el seed 20261128 --ez auto true
#
# Requires: JAVA_HOME pointing at JDK 21, a booted device visible to adb.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-/d/android/Sdk}"
ADB="$SDK/platform-tools/adb.exe"
export JAVA_HOME="${JAVA_HOME:-/c/Program Files/Android/Android Studio/jbr}"

NAME="${1:-shot}"
WAIT="${2:-10}"
shift 2 || true

cd "$ROOT"
./gradlew.bat :app:assembleDebug --console=plain 2>&1 | grep -E "^e: |BUILD|What went wrong" | head -20
"$ADB" install -r app/build/outputs/apk/debug/app-debug.apk | tail -1
"$ADB" shell am force-stop com.srd.game
"$ADB" shell am start -n com.srd.game/.MainActivity "$@" | tail -1
"$ADB" shell "sleep $WAIT"
mkdir -p build/shots
"$ADB" exec-out screencap -p > "build/shots/$NAME.png"
"$ADB" logcat -d -s AndroidRuntime:E | tail -8
echo "screenshot: $ROOT/build/shots/$NAME.png"
