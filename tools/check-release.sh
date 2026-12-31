#!/usr/bin/env bash
# Check a release APK: the version in it is the one asked for, and its signing
# certificate is the one pinned in ARCHITECTURE.md.
#
# usage: tools/check-release.sh <apk> <version>
#
# needs: the Android SDK build-tools (aapt2 and apksigner).
set -euo pipefail

apk="${1:?usage: $0 <apk> <version>}"
version="${2:?usage: $0 <apk> <version>}"
[ -f "$apk" ] || { echo "no such APK: $apk" >&2; exit 1; }

here="$(cd "$(dirname "$0")" && pwd)"
arch="$(cd "$here/.." && pwd)/ARCHITECTURE.md"
sdk="${ANDROID_HOME:-$HOME/Android/Sdk}"
aapt2="$(printf '%s\n' "$sdk"/build-tools/*/aapt2 | sort -V | tail -1)"
apksigner="$(dirname "$aapt2")/apksigner"
[ -x "$aapt2" ] && [ -x "$apksigner" ] || { echo "aapt2 and apksigner are needed from $sdk/build-tools" >&2; exit 1; }

pinned="$(sed -n 's/^.*Certificate SHA-256: *\([0-9a-f]\{64\}\).*$/\1/p' "$arch")"
[ -n "$pinned" ] || { echo "no pinned certificate SHA-256 in $arch" >&2; exit 1; }

badge="$("$aapt2" dump badging "$apk" | sed -n 1p)"
code="$(printf '%s\n' "$badge" | sed -n "s/^.*versionCode='\([0-9][0-9]*\)'.*/\1/p")"
name="$(printf '%s\n' "$badge" | sed -n "s/^.*versionName='\([^']*\)'.*/\1/p")"
[ -n "$code" ] && [ -n "$name" ] || { echo "no version in the APK: $badge" >&2; exit 1; }
[ "$name" = "$version" ] || { echo "wrong version in the APK, wanted $version: $badge" >&2; exit 1; }

found="$("$apksigner" verify --print-certs "$apk" | sed -n 's/^.*certificate SHA-256 digest: //p' | sort -u)"
[ "$found" = "$pinned" ] || { echo "wrong signing certificate: $found" >&2; exit 1; }

echo "ok   $version (versionCode $code), signed by the pinned certificate"
