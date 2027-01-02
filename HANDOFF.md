# Handoff

2027-01-02. 0.4.0 is the version in the tree. It is the native Kotlin app with the
functions of 0.2.2; see [CHANGELOG.md](CHANGELOG.md) and
[ARCHITECTURE.md](ARCHITECTURE.md).

- Checks: see the commands in [AGENTS.md](AGENTS.md). `tools/e2e/seed.py` starts a
  throwaway server with made-up books. `tools/e2e/capture.py` records its real
  answers, and the tests read those. Write no test against an invented answer:
  0.3.0 passed its tests and showed empty screens for that reason.
- AGP 9 lets R8 remove the constructor of a class kept by `-keep class A`, and
  WorkManager with Room needs it. No unit test sees this, so start every release
  APK in an emulator before it is published: `tools/smoke/`.
- The last Flutter version is at tag `zaudio-v0.2.2`. Use it as the reference when
  the behavior of a screen is in doubt.
- Remotes: `origin` is the private mirror, `github` the public fork, `upstream`
  Storii. Releases are tagged `zaudio-v...`; plain `v...` tags are from Storii.
- Release facts and the pinned certificate are in [ARCHITECTURE.md](ARCHITECTURE.md).
