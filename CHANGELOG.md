# Changelog

## [Unreleased]

## [v0.4.0] - 2027-01-02

The move to a native app is complete. 0.3.0 and 0.3.1 could sign in, but many
screens showed icons without names or did nothing. This version has what 0.2.2
had, on the new base.

### Added

- home, library, search, series, authors, collections, playlists and podcasts
  show covers, names and progress, and open what you tap
- library filters and sorting, latest episodes, statistics, upload, accounts,
  logs and a home screen widget
- book page with chapters, bookmarks, description, files, matching, editing and
  removal; every change shows what changes and waits for a tap
- player with queue, chapters, speed, sleep timer, equalizer, bookmarks, history,
  car support and headset buttons
- assistant (what next, ask, tidy up, get books), recap, AI server, zMedia and
  the optional text model on the phone

### Changed

- downloads continue after a lost connection or a restart, check the size of each
  file, and keep chapters for listening without a connection
- listening without a connection is kept and sent once when the server is back
- a list keeps its place when you come back from a book
- a phone held sideways shows the player in two halves, with the play button in view
- the sign-in fields no longer correct what you type; Enter signs in

### Fixed

- book pages, covers and lists failed to load: answers of the server were read on
  the thread that draws the screen, which Android refuses
- a downloaded book did not play without a connection
- switching accounts closes the book first, so listening never goes to the wrong
  account or server
- one damaged entry no longer costs the saved places of all books, and one entry
  the server refuses no longer holds up the others
- a book stopped in its last seconds no longer starts over
- uploads that take longer than a minute finish
- a cancelled download stays cancelled, and a second account uses the finished
  download of the first instead of replacing it
- a downloaded book with several files played the wrong file while the server was
  reachable
- removing one downloaded episode removed all episodes of that podcast
- the sign-in is never sent to another host when a server redirects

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
