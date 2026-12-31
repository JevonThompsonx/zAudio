# Handoff

2026-12-31. 0.2.0 is published in `zaudio-android-releases`. The tree holds
the audit fixes after it, not published: recap tracks, the delete dialog, the
assistant draft, model download/delete order, the ABI gate, upload errors,
recap cancel/close, the phone model error state, log redaction, the release
check script and the version guard.

- Checks: see the commands in [AGENTS.md](AGENTS.md), and
  `cd android && ./gradlew :app:testDebugUnitTest`.
- Nothing has run on a phone. Start at T-01 in [ROADMAP.md](ROADMAP.md).
- Remotes: `origin` is the private mirror, `github` the public fork, `upstream`
  Storii. Work is on `publish-zaudio`, which is `main` on `github`.
- Release facts and the pinned certificate are in [ARCHITECTURE.md](ARCHITECTURE.md).
