# Open questions

- Q-003 Turn on GitHub Issues? The in-app bug report links and SECURITY.md point
  there and the fork has them off.
- Q-004 Does an upload retried after a receive timeout add a second book on
  Audiobookshelf? `LibraryApi.upload` sends no idempotency marker. NOT VERIFIED;
  test on a throwaway server.
- Q-005 Does the release APK keep the LiteRT-LM classes through R8? The keep
  rule is in `android/app/src/main/keepRules/zaudio.keep`. NOT VERIFIED; check
  one release build with `unzip`/`dexdump`.

Answered 2026-12-31: signed APKs are in `zaudio-android-releases` (Q-001), with a
new key kept outside the repository (Q-002). The `litert-community` Gemma 4 E2B
and Qwen 3.5 0.8B Hugging Face pages are Apache 2.0, so the credits stand.
