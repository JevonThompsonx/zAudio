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

## Verified

2026-12-31, against Audiobookshelf 3.0.1: upload, list, series parsing, rename,
removal with files, and the recap's audio. The AI server and zMedia calls are
tested against stubs only. The model on the phone compiles, and its download,
hash and idle code is tested on a computer; it has not run on a phone.
