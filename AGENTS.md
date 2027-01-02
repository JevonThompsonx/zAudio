# AGENTS.md

zAudio is a public GPL-3.0 fork. Never commit secrets, private host names or
addresses, keystores or build output.

## Read first

[PRODUCT.md](PRODUCT.md), [ROADMAP.md](ROADMAP.md), [DECISIONS.md](DECISIONS.md),
[OPEN-QUESTIONS.md](OPEN-QUESTIONS.md), then [ARCHITECTURE.md](ARCHITECTURE.md)
before data or server calls, [DESIGN-SYSTEM.md](DESIGN-SYSTEM.md) before UI and
[HANDOFF.md](HANDOFF.md) when resuming.

## Checks

All must pass before a change is done.

```bash
cd android && ./gradlew :app:testDebugUnitTest :app:assembleDebug
```

`tools/e2e/seed.py` starts a throwaway Audiobookshelf server with made-up books
(root / throwaway sign-in). `tools/smoke/` runs a release APK on an emulator.
`tools/check-release.sh` checks a signed APK's version and certificate.

## Rules

- Test first for behavior changes.
- One writer in a working tree. Keep changes small and follow the code around them.
- Plain code before a model. A model never changes the library by itself.
- Nothing leaves the phone to anything but the owner's own servers. No paid model.
- A change to the library shows what changes and waits for a tap.
- Do not add CI or bots without asking the owner.
- Say `NOT VERIFIED` for what was not run.
