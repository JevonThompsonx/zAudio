# Compose

## Text and state that disappear

**`rememberSaveable` lives as long as its place in the composition.** With `if (settings) Settings() else
Items()`, the draft in `Items` is gone after a visit to Settings; saving covers a rotation and a killed
process, not this. Wrap each screen in `rememberSaveableStateHolder().SaveableStateProvider(id)`, or use a
navigation library, which does it. The starter had this bug; `ScreenStateTest` holds it closed.

**A password must not be saveable.** Saved state leaves the Keystore. Use `remember`, and read it again.

**Save a text field on a button or on Done, not when it loses focus.** A dialog or a rotation takes the
focus away too, and then half a word is stored. If saving trims the text, compare with the trimmed text,
or "unsaved changes" never goes away.

**`key` for rows.** Without it, state belongs to the position
([docs](https://developer.android.com/develop/ui/compose/lists)). The key is a stable id, unique in the
whole list, also across sections. Text without state and without animation does not need one.

**A selection is a set of ids** with one function that adds to it. An index points at another row after a
sort, a reload or a drag. When the list changes, decide what happens to a selected row that is no longer in it:
"3 selected" over a list that shows one of them is a trap before a delete.

**A row that switches on and off is `toggleable`, not `clickable`** (`selectable` when only one can be on). With
`clickable` and a tick, a screen reader never says that the row is selected: a test of
the three found the state only on the first two.

## Events and effects

**A one-time effect belongs to the tap.** Confetti, a vibration or a message in `LaunchedEffect(done)` plays
again when the screen comes back or the list reloads, because the value is still true.

**`pointerInput(Unit)` keeps the first values it saw.** Name what the block reads as keys, or read it
through `rememberUpdatedState`. The same holds for `LaunchedEffect(Unit)`. Handle `onDragCancel` as well as
`onDragEnd`, and change data only in `onDragEnd`.

**Each gesture has a visible twin.** A swipe or a long press is a shortcut for a button or a menu entry.

## Layout

**The keyboard.** Edge to edge, the window no longer shrinks. Set `android:windowSoftInputMode="adjustResize"`
([docs](https://developer.android.com/develop/ui/compose/system/setup-e2e)) and `imePadding()` on the content.
`consumeWindowInsets(padding)` goes before it, or the navigation bar counts twice. `AppScaffold` does this.

**One owner for each inset.** Two bars in a column that both add the status bar leave an empty band. A bar
that floats over the content must be paid for in the padding of the content.

**`weight(1f)` takes its whole share**, also when its text is short. To centre an icon and a text of any
length, use `weight(1f, fill = false)` with `Arrangement.Center`.

**One block is one lazy item.** `spacedBy` also separates a heading from its own card when they are two items.

**A slot must know that its content is absent.** A child that draws nothing still leaves the padding, the
divider and the touch area around it. Ask first, then draw the slot.

**Decide by the size of the window, not by the device.** One flag makes one decision.

**The empty state keeps the controls that lead out of it.** When an empty month replaces the page and the
month arrows go with it, there is no way back.

**An `AnimatedVisibility` inside a `Column` is another function.** Kotlin picks `ColumnScope.AnimatedVisibility`,
which by default also grows and shrinks. Moving the call into a `Column` changes the motion without an error.
Give `enter` and `exit`.

## Settings

**Save an id, show a label.** Looking up the value by its text breaks with a translation or a new wording.

**The range of a slider covers every stored value.** Otherwise the thumb stands at the end, and the first
touch overwrites an imported value.

**A hidden option can still be stored.** Check at the place that uses it, not only in the list of options.

**A child setting needs its parent when it is used.** Read "on" as parent and child together. Do not clear
the child from a composable: while the parent loads, it looks like "off", and the choice is lost.

## Look and motion

**`clip` before `clickable`**, or a round item flashes as a square.

**Do not animate to `Color.Transparent`.** It is black with alpha 0. Halfway from `#FF4040` over white, the
animation shows `#B18989`; with `target.copy(alpha = 0f)` it shows `#FF9F9F` (computed with
Compose 1.13). A *gradient* to `Color.Transparent` is fine on Android: the proof is in `docs/23-kotlin-footguns.md` of siteTemplate.

**Do not smooth a value twice.** A component that animates its own progress or amplitude gets the raw
target. Feeding it an animated value makes it lag or stop.

**`Crossfade` is as large as its largest child.** When the two differ in height, the content jumps at the
end. Give the parent a fixed height, and do not crossfade a control that somebody is pressing.

**Two looks share their measures.** When Material and glass differ in height or spacing, changing the look
moves the page. Colours, corners and rims may differ.

**A placeholder has the size of the real row** and cannot be scrolled.

**A derived colour is a guess.** A colour from a picture or a name needs a measured contrast in light and
dark, and a fallback from the theme. Keep the last colour while the next one is computed.
