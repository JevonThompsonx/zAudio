---
name: kotlin-footguns
description: Kotlin, coroutines, Flow, Compose, Room, WorkManager, widget and WebView mistakes that compile, pass the tests and fail on the phone. Use before writing or reviewing Kotlin or Compose code in an Android app, and when a screen shows an old, wrong or half state, typed text disappears, work stops or runs twice, a query silently matches nothing, or an animation looks dirty.
---

# Kotlin footguns

Every rule here is about code that looks right. Reading it again does not find the mistake; knowing
the shape does. The rules hold for any coding agent and any person.

## Before you write

Open the one file that matches the work. Do not load all of them.

| You touch | Read |
| --- | --- |
| a ViewModel, a Flow, a coroutine, a retry, a parser | [references/state-and-coroutines.md](references/state-and-coroutines.md) |
| a composable, a list, a text field, a gesture, colour or motion | [references/compose.md](references/compose.md) |
| Room, SQL, import, export, statistics, stored times | [references/data.md](references/data.md) |
| WorkManager, an alarm, a widget, a service, a WebView | [references/background-and-webview.md](references/background-and-webview.md) |

## The eight that happen most

1. **Rethrow `CancellationException`** before any broad `catch`, and do not put `runCatching` around a
   call that suspends.
2. **Change a state flow with `update { }`**, never by reading and writing `.value`.
3. **A late answer must prove that it is still wanted**: compare an id or a counter before you write.
4. **`rememberSaveable` does not survive an `if/else` between screens.** Use a `SaveableStateHolder` or
   a navigation library.
5. **Edge to edge, the keyboard covers the page** until the activity has `adjustResize` and the content
   has `imePadding()`.
6. **Give the rows of a lazy list a `key`**, and select, save and navigate by id, never by position or
   by the text on the button.
7. **Trigger a one-time effect in the event**, not by watching a value: a value also changes when the
   screen comes back.
8. **Unknown is not zero.** A number that could not be read is `null`, and the screen says so.

## After you write

```bash
python3 tools/check-footguns.py        # from the project root
```

- `fix`: change it. If the line is right, say why on the line above:
  `// footgun-ok: run-blocking - ContentProvider calls come in on a binder thread`.
- `look`: read the place and decide. Report what you dismissed and why, one line each.
- The script knows shapes, not meaning. No finding does not mean no bug: also go through the
  **Check** lines of the file you opened.

## When something is already broken

1. **Change one variable at a time.** When two nearly equal things behave differently, list what still
   differs, and run the one experiment that rules out half of it. Do this before the second fix, not
   after the fifth.
2. **In a long build log, find the first error**, not the last. The end only says that it failed.
   A pipe such as `gradlew ... | tail` returns the status of `tail`: use `set -o pipefail`, and look for
   `BUILD SUCCESSFUL`. An empty filter is not a success.
3. **Before you remove a feature**, search for who else uses what it owned: a file, a channel, a
   stored value, a permission.
4. **A manifest entry that does nothing gives no build error.** Read the merged manifest or the APK, not the source.
5. **A workaround gets a comment** with the symptom, the cause and when it may go. Otherwise somebody
   cleans it up.

## Adding a rule

Only for a mistake that really happened or that a source proves. Give the symptom, the cause, the rule
and a check. If the shape can be found by a script, add it to `tools/check-footguns.py` with one wrong
and one right example, run `--self-test`, and try it on a real app: a rule that is mostly wrong there
teaches everybody to skip the output.
