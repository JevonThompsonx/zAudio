# Decisions

Newest first. A changed decision gets a new entry.

## DEC-009 · Native Kotlin and Compose since 0.3.0

- 2027-01-02. The app is native Kotlin with Jetpack Compose since 0.3.0.
  Owner's choice: faster, smaller, direct use of Media3. The Flutter client
  (up to 0.2.2) is no longer shipped.

## DEC-008 · The version code comes from pubspec.yaml

- 2026-12-31. `version:` in `pubspec.yaml` is `MAJOR.MINOR.PATCH+N`, and `N`
  is the Android versionCode (0.2.0+2 gave versionCode 2 in the published APK).
  The release is one arm64 APK built with
  `flutter build apk --release --target-platform android-arm64`, so the APK
  carries `N` directly. If a split build is ever used, Gradle sets
  `N * 10 + ABI` (arm64 is 2); a split build and a plain build must not share a
  release line. Raise `N` for every published release and never lower it.

## DEC-007 · Release for 64 bit ARM only

- 2026-12-31. The kit's advice: four processor types multiply the size. A phone
  with a 32 bit processor cannot update from 0.1.0.

## DEC-006 · A model on the phone, first in line

- 2026-12-31, from the z apps' kit and zReader's DEC-014. Replaces the last two
  sentences of DEC-004. The small model only sorts words; only the large one
  writes. Length and state of a book are read by rules, never by a model.
- Speech on the phone is left out: it needs a second engine and a second
  download. The recap keeps needing the AI server.

## DEC-005 · Recap through the server's HLS pieces

- 2026-12-31. Audiobookshelf cuts the audio for any file format, so no native
  code is needed. Costs a second play session and needs the AI server.

## DEC-004 · Plain code first, models only for words

- 2026-12-31. Search, suggestions and cleanup are rules that can say why. The
  home AI server reads a wish only when the rules find nothing. A model on the
  phone is not built yet.

## DEC-003 · Full library control, behind the server's permissions

- 2026-12-31, owner answer. Removing keeps the files unless the box is ticked.

## DEC-002 · z family look

- 2026-12-31, owner answer. Material and Liquid Glass in zAudio only; other z
  apps are not changed.

## DEC-001 · Hard fork of Storii

- 2026-12-31, owner answer. New name, package and id; iOS and upstream CI
  removed. Upstream fixes are ported by hand. GPL-3.0 and Storii's credit stay.
