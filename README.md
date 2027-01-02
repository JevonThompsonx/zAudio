<img src="assets/icon.png" width="64" height="64" alt="">

# zAudio

An Android app for an [Audiobookshelf](https://github.com/advplyr/audiobookshelf)
server: listen, and keep control of the library.

zAudio is a fork of [Storii](https://github.com/likhithpraveenk/storii) by
Likhith Praveen K. It is not affiliated with Storii or Audiobookshelf.

## What it does

- Streams and downloads audiobooks and podcasts, with progress sync, sleep
  timer, equalizer, bookmarks, queue, widget and Android Auto (from Storii)
- Edits titles, authors, series and covers, matches and scans (from Storii)
- Removes and uploads books
- Assistant: ask your library, what next, tidy missing details, request books
  through zMedia, and "Where was I?"
- z family look: Material, or Liquid Glass

The assistant works with plain rules. A model on the phone, an AI server and
zMedia of your own are optional.

[PRODUCT.md](PRODUCT.md) lists what is built and [ROADMAP.md](ROADMAP.md) what is next.

## Build

JDK 17 and the Android SDK (compileSdk 37, targetSdk 37, minSdk 33 / Android 13).
Android 13 or newer, arm64 phones.

```bash
cd android && export ANDROID_HOME=<your Android SDK> && ./gradlew :app:assembleDebug
```

Tests of the Android code: `cd android && ./gradlew :app:testDebugUnitTest`.

A release build is signed from `android/key.properties`, which is never committed.
Check a signed APK with `tools/check-release.sh <apk> <version>`; the certificate
fingerprint is in [ARCHITECTURE.md](ARCHITECTURE.md).

## License

GPL-3.0-or-later, see [LICENSE.txt](LICENSE.txt).

```text
zAudio, an Audiobookshelf client
Copyright (C) 2026 Likhith Praveen K (Storii)
Copyright (C) 2026 JevonThompsonx (changes for zAudio, from 2026-12-31)
```
