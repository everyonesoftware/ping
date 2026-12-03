#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")/.."
version=${RELEASE_VERSION:?Missing RELEASE_VERSION}
stage=${RELEASE_ARTIFACT_DIR:?Missing RELEASE_ARTIFACT_DIR}
[[ $version =~ ^0\.1\.([1-9][0-9]*)$ ]]
build=${BASH_REMATCH[1]}
[[ $stage == artifacts/android ]]
bash scripts/verify-release.sh
bash android/gradlew -p android --no-daemon --max-workers=2 --console=plain   -PpingBuildNumber="$build" :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
apk=android/app/build/outputs/apk/debug/app-debug.apk
badging=$("${ANDROID_HOME:?}/build-tools/36.0.0/aapt" dump badging "$apk")
[[ $badging == *"name='com.everyonesoftware.ping.debug' versionCode='$build' versionName='$version'"* ]]
bash scripts/verify-android-launcher.sh "$apk"
install -D "$apk" "$stage/ping-android-debug.apk"
printf 'Verified Android version %s, build %s\n' "$version" "$build"
