#!/usr/bin/env bash
# Starts a release APK on the running emulator and fails when it does not stay open.
#
# usage: tools/smoke/check.sh <new.apk> [previous.apk] [picture.png]
#
# With the previous release, that one is installed and started first, and the new one goes over it, as
# on a phone. That finds a missing database migration, a lower version code and another signing key.
# The JVM tests run code that R8 has not touched, so only a start finds what R8 broke.
# The app is removed from the emulator first. Never point this at a phone: it uses "adb -e".
# Speech models do not run here: the engine for ARM phones does not start under the translation.
set -euo pipefail
new="${1:?usage: $0 <new.apk> [previous.apk] [picture.png]}"
old="${2:-}"
picture="${3:-}"
sdk="${ANDROID_HOME:-$HOME/Android/Sdk}"
adb="$sdk/platform-tools/adb"
aapt2="$(printf '%s\n' "$sdk"/build-tools/*/aapt2 | sort -V | tail -1)"
badge="$("$aapt2" dump badging "$new")"
app="$(sed -n "s/^package: name='\([^']*\)'.*/\1/p" <<< "$badge")"
screen="$(sed -n "s/^launchable-activity: name='\([^']*\)'.*/\1/p" <<< "$badge" | head -1)"
[ -n "$app" ] && [ -n "$screen" ] || { echo "no package or start screen in $new" >&2; exit 1; }

start() {
  "$adb" -e logcat -b crash -c
  "$adb" -e install -r --no-incremental "$1" | tail -1
  "$adb" -e shell am start -W -n "$app/$screen" | grep -E "Status|TotalTime"
  sleep 8
  crash="$("$adb" -e logcat -d -b crash | grep -A25 "Process: $app" || true)"
  if [ -n "$crash" ] || ! "$adb" -e shell pidof "$app" > /dev/null; then
    echo "$crash"
    echo "FAIL: the app closed ($1)"
    exit 1
  fi
}

"$adb" -e uninstall "$app" > /dev/null 2>&1 || true
if [ -n "$old" ]; then start "$old"; "$adb" -e shell am force-stop "$app"; fi
start "$new"
if [ -n "$picture" ]; then "$adb" -e exec-out screencap -p > "$picture"; fi
echo "PASS: $app is open${old:+, installed over the previous release}"
