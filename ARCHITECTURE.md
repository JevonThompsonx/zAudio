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
| `lib/features/ai/logic` | plain-code search, suggestions, cleanup, recap, server clients |
| `lib/features/ai/ui` | assistant, server settings, recap dialog |

## Servers

| Server | Calls | Sign-in |
| --- | --- | --- |
| Audiobookshelf | its API; upload `POST /api/upload`, removal `DELETE /api/items/:id[?hard=1]` | user token |
| AI server (optional) | `POST /transcribe` (audio bytes), `POST /chat` (`messages`) | `X-Auth-Secret` |
| zMedia (optional) | `GET /v1/search?kind=book`, `POST /v1/requests` | `Authorization: Bearer` |

Server keys are in secure storage. Those two clients follow no redirects and do
not send the header that would allow a paid model.

## Recap

A second play session with its own device id and `forceTranscode` makes HLS
pieces. The app takes the pieces before the listening position, closes the
session without a sync, and sends the audio to the AI server.

## Verified

2026-12-31, against Audiobookshelf 3.0.1: upload, list, series parsing, rename,
removal with files, and the recap's audio. The AI server and zMedia calls are
tested against stubs only.
