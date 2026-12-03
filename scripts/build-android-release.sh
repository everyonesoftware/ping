#!/usr/bin/env bash
set -euo pipefail
cd -- "$(dirname -- "$0")/.."
version=${RELEASE_VERSION:?Missing RELEASE_VERSION}
stage=${RELEASE_ARTIFACT_DIR:?Missing RELEASE_ARTIFACT_DIR}
source_sha=${GITHUB_SHA:?Missing GITHUB_SHA}
[[ $version =~ ^0\.1\.([1-9][0-9]{0,4})$ ]]
build=${BASH_REMATCH[1]}
[[ $stage == artifacts/android-release && ! -e $stage && ! -L $stage ]]
[[ $source_sha =~ ^[0-9a-f]{40}$ && $source_sha == "$(git rev-parse HEAD)" ]]
[[ ${RELEASE_SIGNING_ENABLED:-false} == true ]]
: "${RELEASE_KEYSTORE_BASE64:?}" "${RELEASE_KEYSTORE_PASSWORD:?}" "${RELEASE_KEY_ALIAS:?}" "${RELEASE_KEY_PASSWORD:?}"

# The Gradle process and its plugins do not need production signing material.
env -u RELEASE_KEYSTORE_BASE64 -u RELEASE_KEYSTORE_PASSWORD -u RELEASE_KEY_ALIAS -u RELEASE_KEY_PASSWORD \
  bash android/gradlew -p android --no-daemon --max-workers=2 --console=plain \
  -PpingBuildNumber="$build" :app:testDebugUnitTest :app:lintRelease :app:assembleDebugAndroidTest :app:assembleRelease

bash scripts/verify-android-launcher.sh android/app/build/outputs/apk/release/app-release-unsigned.apk

umask 077
work=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/ping-sign.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
printf '%s' "$RELEASE_KEYSTORE_BASE64" | base64 --decode > "$work/key.jks"
unset RELEASE_KEYSTORE_BASE64
mkdir -- "$work/verified" "$work/transfer"
tools=${ANDROID_HOME:?}/build-tools/36.0.0
"$tools/apksigner" sign --ks "$work/key.jks" --ks-key-alias "$RELEASE_KEY_ALIAS" \
  --ks-pass env:RELEASE_KEYSTORE_PASSWORD --key-pass env:RELEASE_KEY_PASSWORD \
  --out "$work/transfer/ping.apk" android/app/build/outputs/apk/release/app-release-unsigned.apk
unset RELEASE_KEYSTORE_PASSWORD RELEASE_KEY_ALIAS RELEASE_KEY_PASSWORD
rm -- "$work/key.jks"
# apksigner may also emit a v4 sidecar; only the APK and its expected metadata travel.
rm -f -- "$work/transfer/ping.apk.idsig"
digest=$(sha256sum -- "$work/transfer/ping.apk")
printf '{"version":"%s","sourceSha":"%s","sha256":"%s"}\n' \
  "$version" "$source_sha" "${digest%% *}" > "$work/transfer/build.json"
node scripts/prepare-android-release.mjs "$work/transfer" "$work/verified" "$version" "$source_sha" "v$version"
mkdir -p -- "$stage"
install -m 0644 -- "$work/transfer/ping.apk" "$work/transfer/build.json" "$stage/"
printf 'Verified signed Android version %s, build %s (%s)\n' "$version" "$build" "$source_sha"
