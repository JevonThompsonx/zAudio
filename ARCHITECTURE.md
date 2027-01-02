# Architecture

Native Kotlin Android app (Compose), package `com.jsquared.zaudio`, module
`android/app`. minSdk 33, targetSdk/compileSdk 37, JDK 17, Kotlin 2.5.0
(`android/gradle/libs.versions.toml`). No Flutter, Dart, or Riverpod.

## Packages

- `data/api` (`AbsApiClient.kt`, `AbsModels.kt`, `AbsDirectCalls.kt`,
  `ApiException.kt`): OkHttp client for one Audiobookshelf server.
- `data/auth` (`AuthRepository.kt`, `AuthModels.kt`): accounts, login (password,
  API token, OIDC), token refresh.
- `data/download` (`DownloadManager.kt`, `DownloadModels.kt`): downloads into the
  app's folder.
- `data/store` (`LocalCacheStore.kt`, `SettingsStore.kt`, `UiStyleStore.kt`):
  playback progress/history, pending syncs, app settings, UI style.
- `playback` (`PlayerController.kt`, `PlaybackService.kt`,
  `AbsPlaybackBridge.kt`, `PlaybackEngine.kt`, `MediaControllerPlaybackEngine.kt`,
  `PlaybackQueue.kt`, `EqualizerController.kt`, `SleepTimerController.kt`,
  `ListenTracker.kt`, `Timeline.kt`, `PlayerState.kt`, `PlaybackHttp.kt`,
  `PlaybackCoverLoader.kt`): playback and Media3 session.
- `assistant` (`Ask.kt`, `Suggestions.kt`, `Cleanup.kt`, `Recap.kt`,
  `SmartQuery.kt`, `Tiers.kt`, `Services.kt`, `AssistantSettings.kt`,
  `AbsAssistantLibrary.kt`, `AbsRecapSource.kt`, `BookInfo.kt`, `GenreHint.kt`,
  `AiPrompt.kt`, `AiReader.kt`, `AiWords.kt`, `TextModel.kt`, `TextKit.kt`,
  `LocalNetwork.kt`): rules-first assistant and AI clients.
- `localai` (`PhoneModel.kt`, `TextEngine.kt`, `IdleEngine.kt`,
  `ModelStore.kt`, `ModelDownloads.kt`, `LocalModels.kt`): on-device LiteRT-LM
  model.
- `security` (`SecretStore.kt`): Android Keystore backed secret store.
- `platform/diagnostics` (`Diagnostics.kt`, `DiagnosticsBuffer.kt`): in-app log.
- `ui`: Compose screens, components, navigation, theme.

## Server call (Audiobookshelf)

`AbsApiClient` reads `authHeadersProvider` on every request, so a refreshed
token is used automatically, including retries (`data/api/AbsApiClient.kt`).
`AuthRepository.refreshActiveToken()` is single-flight via `refreshMutex`
(`data/auth/AuthRepository.kt`): one refresh for all waiting calls; returns false
only when the server rejects.

Redirects are followed by `SafeRedirectInterceptor` (`data/api/AbsApiClient.kt`):
it strips headers on a cross-host redirect, so the sign-in never goes to another
host. Non-GET/HEAD requests are not followed across hosts.

## Playback

`PlayerController` drives `PlaybackEngine`; `PlaybackService` hosts the Media3
session; `AbsPlaybackBridge` talks to Audiobookshelf (prepare, report events,
snapshots, history, equalizer, children/search/describe).

Offline sessions are kept in `LocalCacheStore` (`data/store/LocalCacheStore.kt`):
`PendingSync` entries (unsynced sessions) store a running total of listened time
(`totalListenedMs`), because "the server keeps the last number, it does not add"
(`UnsyncedSession` comment). `AbsPlaybackBridge.flushPendingEvents()` sends them.

## Downloads

`DownloadManager` (`data/download/DownloadManager.kt`) enqueues downloads with
auth headers, writes files under a per-item directory, and keeps an index. It
checks `networkAllowed()` before running.

## Assistant tiers

`runTiers` in `assistant/Tiers.kt` tries `AiTier.PHONE` then `AiTier.SERVER`
per the owner's `AiPlace` (AUTO / PHONE_ONLY / SERVER). A tier that returns null
is not set up and skipped; a failure is remembered and shown. There is no paid
tier. Phone runs LiteRT-LM 0.20.1 (`android/gradle/libs.versions.toml`,
`litertlm = "0.20.1"`), 64-bit only. Speech on the phone is not built; the
recap needs the AI server.

## Settings and secrets

`SettingsStore` (`data/store/SettingsStore.kt`) uses SharedPreferences.
`SecretStore` (`security/SecretStore.kt`) uses the Android Keystore. Server keys
for the AI server and zMedia are in secure storage; Audiobookshelf uses the
user token.

## Release

- minSdk 33 (Android 13), arm64 only (`ndk { abiFilters += "arm64-v8a" }`).
- Public feed: `https://github.com/JevonThompsonx/zaudio-android-releases`.
- Pinned certificate SHA-256: `cc05d9547b301db965151a945e2c478952a394b80f065a53b0a34498696879e9`
  (used by `tools/check-release.sh`).
- Check a build: `tools/check-release.sh <apk> <version>`.
- Emulator smoke: `tools/smoke/`.
