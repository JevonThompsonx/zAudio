# Roadmap

## Next

1. T-01 Run on a phone: sign in, both looks, remove, upload, assistant, recap,
   large text and TalkBack.
2. T-03 Try the AI server and zMedia calls against the real servers with the
   test buttons under AI and servers.
3. T-05 Test both models on the phone in the release build: speed, warmth, memory.

## Later

- Speech on the phone (sherpa-onnx), so that a recap needs no server
- Say what a series is missing, and request that book in one tap
- Undo for a genre change; merge or remove duplicates from the list
- Keyboard, tablet and chosen colors for accessibility
- Translate the new texts (they show in English)
- E-book reader, Chromecast
- Downloads and widget after a book is removed from the server

## Done

- 2027-01-02 0.4.0: the native app has every screen of 0.2.2 again, tested against
  answers of a real server
- 2027-01-01 0.2.2: performance, security, reliability, AI and accessibility
  passes over the whole app, see the [audit](docs/audit-2027-01-01.md)
- 2026-12-31 0.2.1 published, audit fixes: delete dialog, assistant draft, model
  download/delete order, ABI gate, upload error text, recap cancel and close,
  phone model error retry, log redaction, release check and version guard
- 2026-12-31 0.2.0 in the tree and published: AI on the phone, tiers, tests, a
  better assistant
- 2026-12-31 signing key, `zaudio-android-releases`, 0.1.0 published
- 2026-12-31 fork, rename, look, removal and upload, assistant, recap
