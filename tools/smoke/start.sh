#!/usr/bin/env bash
# Starts Android 16 in a container, without a window, for tools/smoke/check.sh.
#
# needs: Docker, /dev/kvm, about 5 GB of free memory, and these SDK packages:
#          sdkmanager emulator "system-images;android-36;google_apis;x86_64"
#        The person needs no access to /dev/kvm; the container gets it.
#        The Android 17.0 image crashed in its own display service on 2026-12-24.
# stop:  docker stop zapp-emulator
set -euo pipefail
sdk="${ANDROID_HOME:-$HOME/Android/Sdk}"
home="$HOME/.cache/zapp-emulator"
export ANDROID_AVD_HOME="$home/avd"
adb="$sdk/platform-tools/adb"
mkdir -p "$ANDROID_AVD_HOME"

# check.sh talks to "the" emulator, so a second one would make the answer meaningless.
if "$adb" devices | grep -q '^emulator-'; then echo "an emulator runs already: $adb devices" >&2; exit 1; fi

docker build -q -t zapp-emulator "$(cd "$(dirname "$0")" && pwd)" > /dev/null
if [ ! -d "$ANDROID_AVD_HOME/zapp36.avd" ]; then
  echo no | "$(printf '%s\n' "$sdk"/cmdline-tools/*/bin/avdmanager | tail -1)" create avd -n zapp36 -k "system-images;android-36;google_apis;x86_64" -d pixel_6 > /dev/null
  sed -i '/^disk.dataPartition.size/d' "$ANDROID_AVD_HOME/zapp36.avd/config.ini"
  echo 'disk.dataPartition.size=8G' >> "$ANDROID_AVD_HOME/zapp36.avd/config.ini"
fi

docker run -d --rm --name zapp-emulator --network host --device /dev/kvm --user "$(id -u):$(id -g)" \
  --group-add "$(getent group kvm | cut -d: -f3)" -m 5g -e HOME="$home" -e ANDROID_AVD_HOME="$ANDROID_AVD_HOME" \
  -e ANDROID_SDK_ROOT="$sdk" -v "$sdk:$sdk:ro" -v "$home:$home" zapp-emulator \
  "$sdk/emulator/emulator" -avd zapp36 -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics \
  -gpu swiftshader_indirect -memory 3072 -cores 4 > /dev/null

for _ in $(seq 60); do
  sleep 5
  if [ "$("$adb" -e shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then sleep 10; echo ready; exit; fi
done
echo "the emulator did not start: docker logs zapp-emulator" >&2
exit 1
