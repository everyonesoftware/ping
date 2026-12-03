#!/usr/bin/env bash
set -euo pipefail
apk=${1:?Usage: verify-android-launcher.sh APK}
aapt="${ANDROID_HOME:?}/build-tools/36.0.0/aapt"
aapt2="${aapt}2"
root=$(cd -- "$(dirname -- "$0")/.." && pwd)

manifest=$("$aapt" dump xmltree "$apk" AndroidManifest.xml)
application=$(awk '/E: application/{app=1; next} app && /E:/{exit} app' <<< "$manifest")
icon_id=$(awk -F= '/android:icon\(/{print $2}' <<< "$application")
round_id=$(awk -F= '/android:roundIcon\(/{print $2}' <<< "$application")
if [[ -z $icon_id || $icon_id != "$round_id" ]]; then
  printf 'The launcher and round icon must reference the same adaptive resource.\n' >&2
  exit 1
fi

icon_path=$("$aapt" dump badging "$apk" | awk -F "'" '/^application:/{print $4}')
icon=$("$aapt" dump xmltree "$apk" "$icon_path")
layer_id() {
  awk -F= -v layer="$1" '$0 ~ "E: " layer " \\(" {found=1; next} found && /E:/{exit} found && /android:drawable\(/{print $2}' <<< "$icon"
}

resources=$("$aapt2" dump resources "$apk")
resource_values() {
  awk -v id="${1#@}" '$1=="resource"{found=$2==id; next} found && $1 ~ /^\(/{print}' <<< "$resources"
}

background_id=$(layer_id background)
foreground_id=$(layer_id foreground)
monochrome_id=$(layer_id monochrome)
adaptive=$(resource_values "$icon_id" | awk '{$1=$1; print}')
background=$(resource_values "$background_id" | awk '{$1=$1; print}')
foreground_resource=$(resource_values "$foreground_id" | awk '{$1=$1; print}')
foreground_path=$(awk '$2=="(file)" {print $3}' <<< "$foreground_resource")
if ! grep -Fq 'E: adaptive-icon (' <<< "$icon" ||
  [[ $adaptive != "(anydpi) (file) $icon_path type=XML" ||
     $background != '() #ff5937ba' || -z $foreground_path ||
     $foreground_resource != "() (file) $foreground_path type=XML" ||
     $foreground_id != "$monochrome_id" ]]; then
  printf 'Launcher icon must contain the purple background and shared Relay foreground and monochrome layers.\n' >&2
  exit 1
fi

foreground=$("$aapt" dump xmltree "$apk" "$foreground_path")
relay_svg="$root/android/app/src/main/assets/branding/relay-launcher.svg"
relay_path=$(awk -F ' d="' '/<path / {split($2, path, "\""); print path[1]}' "$relay_svg")
# Normalize away source lines, attribute IDs and AAPT's duplicate raw path.
rendering=$(awk '
  $1=="E:" {print $2}
  $1=="A:" {sub(/^ *A: android:/, ""); sub(/\(0x[0-9a-f]+\)=/, "="); sub(/ \(Raw: .*\)$/, ""); print}
' <<< "$foreground")
expected=$(printf '%s\n' vector 'height=(type 0x5)0x6c01' 'width=(type 0x5)0x6c01' \
  'viewportWidth=(type 0x4)0x42d80000' 'viewportHeight=(type 0x4)0x42d80000' group \
  'pivotX=(type 0x4)0x42580000' 'pivotY=(type 0x4)0x42580000' \
  'scaleX=(type 0x4)0x3f547ae1' 'scaleY=(type 0x4)0x3f547ae1' path \
  'fillColor=(type 0x1d)0xffffffff' "pathData=\"$relay_path\"" 'fillType=(type 0x10)0x1')
if [[ -z $relay_path || $rendering != "$expected" ]]; then
  printf 'Launcher foreground does not contain the original Relay vector.\n' >&2
  exit 1
fi

apk=$(realpath -- "$apk")
work=$(mktemp -d "${TMPDIR:-/tmp}/ping-launcher.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
assets=(assets/branding/relay-{launcher,circle,compact,themed}.svg)
(cd -- "$work" && jar xf "$apk" "${assets[@]}")
for asset in "${assets[@]}"; do
  cmp "$work/$asset" "$root/android/app/src/main/$asset"
done
printf 'Verified adaptive launcher icon and all four Relay artwork exports.\n'
