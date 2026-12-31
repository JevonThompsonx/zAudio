# Handoff

2026-12-31. 0.2.1 is published in `zaudio-android-releases`. It holds the fixes
of an audit; see [CHANGELOG.md](CHANGELOG.md).

- Checks: see the commands in [AGENTS.md](AGENTS.md), and
  `cd android && ./gradlew :app:testDebugUnitTest`.
- 0.1.0 was not checked, and 0.2.0 closed at once on every start: AGP 9 lets R8 remove the constructor of
  a class kept by `-keep class A`, and WorkManager with Room needs it. The flag in
  `android/gradle.properties` restores it. No test sees this, so start every release APK in an
  emulator before it is published: `tools/smoke/`.
- 0.2.1 starts in an Android 16 emulator. Nothing has run on a phone. Start at T-01 in [ROADMAP.md](ROADMAP.md).
- Remotes: `origin` is the private mirror, `github` the public fork, `upstream`
  Storii. Work is on `publish-zaudio`, which is `main` on `github`.
- Release facts and the pinned certificate are in [ARCHITECTURE.md](ARCHITECTURE.md).
