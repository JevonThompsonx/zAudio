# Background work, widgets and WebView

## WorkManager

- **`KEEP` ignores the new request.** A changed interval or constraint has no effect until the work is
  cancelled. Use `ExistingPeriodicWorkPolicy.UPDATE`
  ([docs](https://developer.android.com/develop/background-work/background-tasks/persistent/how-to/update-work)).
- The settings decide, and one place turns them into work: on schedules, off cancels, with the same unique name.
- The worker reads the switch again when it runs, and returns success when it is off.
- **It may run late, twice, or never on that day.** Work out what is due from the last success, save that
  time after the work is done, and give a notification a stable id, so that a second run replaces it.
- `Result.retry()` has a growing pause but no end. Stop by `runAttemptCount`.
- One bad item must not stop the others: catch per item, count, and show what is stuck.

## A broadcast receiver

`goAsync()` needs `finish()` in a `finally`, on every way out, within a few seconds. Longer work goes to WorkManager.

## Something that needs two switches

A service that needs "on" and "signed in" watches both as one value: `combine(...)`, then
`distinctUntilChanged()`, then start or stop. Two separate watchers start with half of it, or keep running after
one is gone. Start and stop can be called twice without harm. Closing runs in `withContext(NonCancellable)`.

## Widgets (Glance)

- The widget shows the state that the app already has. It does not load its own copy.
- After each change, call `update` for the widget. It does not watch anything while it is not being drawn.
- Pictures travel with the widget, and Android limits their total size. Load them at the size at which they
  are shown, count all of them, and test the largest size of the widget.
- Glance is not Compose UI. Test with none, one and many items, and in the smallest and the largest size.
- The whole widget opens the app. A widget without a login says so.

## Large optional files

- Load them only after the person asked. Download into a temporary name, check the SHA-256, then rename.
- "Ready" means that the checked file is there, not that a flag says so. A failed start is tried again.
- The local AI kit of this template does it: `starter/local-ai/`.

## WebView

First ask whether a Custom Tab is enough. For a login or a foreign page it is, and none of this applies.

- **When the system stops the page's process, it takes the app with it**, unless `onRenderProcessGone`
  returns `true` ([docs](https://developer.android.com/reference/android/webkit/WebViewClient)). Kotlin sees
  no exception, so the diagnostics log stays empty. Remove that WebView, make a new one, offer a reload.
  Test it with `chrome://crash`.
- The first WebView of a process is slow and blocks the screen's thread. `CookieManager` starts the same
  machinery. Do not touch either in `Application.onCreate`.
- In an `AndroidView`, call `destroy()` in `onRelease`.
- Creating it can fail, because the component is being updated or is switched off. Catch that and offer the browser.
- `CookieManager.getCookie(url)` returns `null` when that address has none.
- Load a page when its address changes, not in `update`, which runs after each recomposition.
