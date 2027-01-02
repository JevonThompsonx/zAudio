# Changelog

## [Unreleased]

## [v0.3.1] - 2027-01-02

### Fixed

- sign-in no longer fails when Audiobookshelf returns fractional seconds in
  media progress, item durations, chapter positions, or playback sessions

## [v0.2.2] - 2027-01-01

### Security

- other apps on the phone can no longer read private files of zAudio through its
  cover images; please update
- a download cannot be written outside its own folder
- a description loads no pictures from the web and opens only web and mail links
- a sign-in code is no longer written in the log

### Changed

- asking the library and "what next" answer at once in a large library
- the progress of a large library loads in about half the time
- the text size of the phone counts, on top of the one in the app, up to 200 %
- "remove animations" of the phone stops waves, pulses and running text

### Fixed

- a short loss of the connection no longer signs you out
- listening time is neither lost nor counted twice when the server is away
- a download to a full memory card fails and no longer looks finished
- buttons have names for a screen reader, and a queue item can be removed
  without a swipe

## [v0.2.1] - 2026-12-31

### Fixed

- the app opens again: the public 0.2.0 closed at once on every start, because the
  release build had removed the start code of a library
- a failed upload says why, and the delete dialog says what happened to the files
- what you typed for the assistant stays when the screen is left
- a cancelled recap sends nothing more and closes its session on the server
- a list of phone models that did not load can be tried again
- removing a model no longer waits for the download of another one
- logs that you share no longer name your server

## [v0.2.0] - 2026-12-31

### Added

- optional AI on the phone: download a model once, and nothing you ask leaves it
- choose where AI may run: automatic, phone only, or your server
- a test for each model and server, with the reason when it fails
- ask: examples, best matches first, and "closest" when nothing fits exactly
- clean up: filters, tidy many titles at once with undo, books that are there twice, genre suggestions from your own genres
- request: how far your requests are, and what is already in the library
- "Where was I?" shows each step, the words that were said, and retry
- surprise me, covers in the assistant, a title filled in from the uploaded file

### Changed

- what next continues after the last book you finished in a series
- your key is not sent without encryption outside your network unless you agree
- the top bar is clear in Liquid Glass

### Fixed

- the assistant loaded the whole library again every few seconds during playback
- leaving the assistant could fail when zMedia was not set up
- an empty answer from a model listed every book

## [v0.1.0] - 2026-12-31

### Added

- zAudio, based on Storii v0.15.0
- z family look, with an optional Liquid Glass mode
- remove items from the server, with or without their files
- upload books
- assistant: ask your library, what next, clean up, request books
- "Where was I?" summary of the last minutes heard

### Changed

- new name, icon, application id and teal palette

### Removed

- iOS project and Storii's store listing files
