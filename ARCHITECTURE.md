# Architecture

Flutter, Android only. Riverpod, GoRouter, Dio, Hive CE, secure storage. The
layout is Storii's: `lib/api`, `lib/app`, `lib/features/<name>/{logic,ui}`,
`lib/storage`. The Dart package is `zaudio`, the application id
`com.jsquared.zaudio`.

## Added by zAudio

| Path | What it does |
| --- | --- |
| `lib/app/config/glass.dart`, `theme.dart` | the two looks |
| `lib/features/manage` | remove and upload |
| `lib/features/ai/logic` | plain-code search, suggestions, cleanup, recap, tiers, clients |
| `android/.../localai` | the model on the phone: download, check, load, free, answer |
| `lib/features/ai/ui` | assistant, server settings, recap dialog |

## Servers

| Server | Calls | Sign-in |
| --- | --- | --- |
| Audiobookshelf | its API; upload `POST /api/upload`, removal `DELETE /api/items/:id[?hard=1]` | user token |
| AI server (optional) | `GET /models`, `POST /warm`, `POST /transcribe` (audio bytes), `POST /chat` (`messages`) | `X-Auth-Secret` |
| zMedia (optional) | `GET /v1/status`, `GET /v1/search?kind=book`, `GET` and `POST /v1/requests` | `Authorization: Bearer` |

Server keys are in secure storage. Those two clients follow no redirects and do
not send the header that would allow a paid model.

## AI

```text
wish:    rules -> (nothing found, or asked for) model adds known genres and said words -> rules search
genres:  model picks from the library's own genres -> the owner agrees -> saved
recap:   Audiobookshelf cuts audio -> AI server writes it down -> a model sums it up
```

- `runTiers` tries the phone, then the AI server, as the owner's choice allows.
  A tier that is not set up is skipped; a failure is remembered and shown.
- The phone runs LiteRT-LM 0.20.1 on the processor, 64 bit only. The code comes
  from the z apps' kit. `LocalAiChannel.kt` is its door to Dart.
- Qwen 3.5 0.8B (487 MB) only sorts words. Gemma 4 E2B (2.5 GB) may also write
  the recap. Files come from Hugging Face at a fixed revision and are used only
  when size and SHA-256 match. They are not part of backups.
- The model is freed after 90 seconds without use, or when Android needs memory.
- Speech is only written down by the AI server, so "phone only" turns the recap off.

## Recap

A second play session with its own device id and `forceTranscode` makes HLS
pieces. The app takes the pieces before the listening position, closes the
session without a sync, and sends the audio to the AI server.

## Release

- Public feed: <https://github.com/JevonThompsonx/zaudio-android-releases>.
  The newest is v0.2.2, `zaudio-v0.2.2.apk`.
- The signing key is kept outside the repository and is never copied into it.
  Its path is not recorded here.
- Certificate SHA-256: cc05d9547b301db965151a945e2c478952a394b80f065a53b0a34498696879e9
- Check a build before publishing: `tools/check-release.sh <apk> <version>`
  reads versionName and versionCode with aapt2 and compares the certificate
  with the line above using apksigner. It passed on the published v0.2.0 APK
  (versionCode 2) on 2026-12-31.
- With `-PrequireTagVersion=true` the Gradle build fails unless `VERSION_NAME`
  and `VERSION_CODE` are set. `tools/smoke/` starts a release APK on an
  emulator and fails when it does not stay open.

## Covers for other apps

Android Auto and the media notification read covers through
`CoversContentProvider`, which other apps can call. Each link carries an
HMAC-SHA256 signature made with a key that only the app has, in
`cover_links.key` in its private folder. `cover_links.dart` signs and
`CoverLinks.kt` checks. A link without a right signature is refused.

## Known limits

- Android allows cleartext HTTP everywhere: `usesCleartextTraffic` and the
  network security config are inherited from Storii, and the config also
  trusts user certificates. The app warns before saving a non-HTTPS server
  outside the local network, but a home server on plain HTTP keeps working.
  This is on purpose for now.

## Verified

2026-12-31, against Audiobookshelf 3.0.1: upload, list, series parsing, rename,
removal with files, and the recap's audio. The AI server and zMedia calls are
tested against stubs only. The model on the phone compiles, and its download,
hash and idle code is tested on a computer; it has not run on a phone. The
Gemma 4 E2B and Qwen 3.5 0.8B Hugging Face pages state Apache 2.0 on
2026-12-31. The published v0.2.0 APK matches the pinned certificate above.
0.2.2 was started, signed in and played in an Android 16 emulator on 2027-01-01.
