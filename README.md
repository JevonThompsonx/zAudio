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
- z family look: Material, or Liquid Glass

[PRODUCT.md](PRODUCT.md) lists what is built and [ROADMAP.md](ROADMAP.md) what is next.

## Build

Flutter 3.50.3 and the Android SDK.

```bash
flutter pub get
dart run build_runner build
flutter analyze
flutter test
flutter build apk --release --split-per-abi
```

A release build is signed from `android/key.properties`, which is never committed.

## License

GPL-3.0-or-later, see [LICENSE.txt](LICENSE.txt).

```text
zAudio, an Audiobookshelf client
Copyright (C) 2026 Likhith Praveen K (Storii)
Copyright (C) 2026 JevonThompsonx (changes for zAudio, from 2026-12-31)
```
