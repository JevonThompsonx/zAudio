# State, coroutines and network

## A cancel arrives as an exception

- **Symptom:** work goes on after the person cancelled it, or a cancelled call shows an error message.
- **Cause:** `CancellationException` is an `IllegalStateException`. `catch (e: Exception)` and
  `runCatching` around a suspending call swallow it
  ([docs](https://kotlinlang.org/docs/cancellation-and-timeouts.html)).
- **Rule:** catch `CancellationException` first and rethrow it. Wrapping it in an own exception swallows it too. Catch narrow types such as `IOException`
  where you can. `withTimeout` throws a kind of cancellation too: use `withTimeoutOrNull` when a
  timeout is an answer.
- **Check:** `swallowed-cancellation` in the checker; a test that cancels the job and expects no error state.

## Two writers, one state

- **Symptom:** a flag such as `busy` stays on, or a change disappears, once in a hundred times.
- **Cause:** `_state.value = _state.value.copy(...)` reads and writes in two steps.
- **Rule:** `_state.update { it.copy(...) }`. The block may run more than once, so it only computes:
  no logging, no request, no id made inside.
- **Check:** `state-lost-update`.

## Steps in between are not seen

- **Symptom:** the screen shows "loading" over a page that is ready, or an event is missed.
- **Cause:** a `StateFlow` keeps the newest value only and drops one that is equal
  ([docs](https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines.flow/-state-flow/)).
  Several writes in one function reach the screen as the last one, and a helper that "also" sets the
  state can win over the decision of its caller.
- **Rule:** one event makes one write, at the end, where everything is known. Helpers return a value
  instead of writing the state. Something that must arrive each time is not a state: give it an id and
  let the screen confirm it, as `Added` in the starter does.
- **Check:** look for a function that assigns the state twice, or calls a helper that does.

## The late answer

- **Symptom:** the page of A shows the text of B after fast switching.
- **Cause:** the first request is still running when the second one starts.
- **Rule:** cancel the old job, or use `collectLatest` / `flatMapLatest` on the id. When the old one
  cannot be stopped, compare an id or a counter before writing (`refreshEpoch` in the starter). Clear
  the old content at the moment the id changes. A combined key holds every value the work reads.
- **Check:** a test with two requests where the first one answers last.

## One job for one concern

- **Symptom:** a progress loop ticks two or three times per second after some use.
- **Cause:** each start launches a new loop and nothing stops the old one.
- **Rule:** keep the `Job`, cancel it before you start again, and let the end of an old job touch
  nothing of its successor.
- **Check:** call start twice in a test with virtual time and count the ticks.

## Do not store what you can compute

- **Symptom:** a wrong state for one frame, or a changed default that has no effect.
- **Cause:** a flag is guessed with `remember` and corrected in a `LaunchedEffect`, which runs after the
  first frame.
- **Rule:** compute it from its source. Store it only when the person can change it independently.
- **Check:** search for a `LaunchedEffect` whose only job is to set a `remember` value.

## "Not loaded yet" is a value

- **Symptom:** "Nothing here" flashes on each start.
- **Cause:** the initial value of `stateIn` is an empty list, which means something else.
- **Rule:** the initial value says that nothing is known yet. Order the branches: content, loading,
  failed, empty. An error replaces the page only when there is no content.
- **In a search:** the pause after the last key counts as loading. Set `busy` when the text changes, not when the
  request starts, or "No results" flashes before anybody has searched.
- **Check:** a test of the first emitted state.

## Success that did nothing

- **Symptom:** the app says "saved" and the server has nothing.
- **Cause:** the answer is 200, and its body says that the item was ignored.
- **Rule:** read the body of a write. Tell accepted, ignored and failed apart, and show or count the ignored.
- **Check:** a test with a 200 answer that refuses the item. Needed only when the API can do that.

## Unknown is not zero

- **Symptom:** an average is too low, or a missing price counts as free.
- **Cause:** `optInt`, `?: 0` and `?: ""` turn a failure into a legal value.
- **Rule:** use `null` or an own type up to the screen. A missing required field fails that item; the
  others stay, and the number of dropped items is logged.
- **Check:** a parser test with a missing field, a wrong type and an additional field.

## Retry with an end

- **Symptom:** a warm phone, a full log, a blocked account.
- **Cause:** a retry without a pause, or a retry of something that cannot succeed.
- **Rule:** wait longer each time, add a random part, set a cap. Retry an `IOException` and an `ApiException`
  with `canRetry`, nothing else: 400, 401, 403 and 404 stay the same. The
  counter goes back to zero after a real success, not after a connection. Then say that it stopped.
- **Check:** `endless-retry`; a test with virtual time that counts the attempts.

## Losing the login

- **Symptom:** after signing out, features stay on and fail one by one.
- **Rule:** one function clears the credential and everything that came from it. Both ways lead there:
  the person signs out, or the server answers 401 for good.
- **Check:** list what is stored per account, and see that this function covers the list.

## A temporary mode is not a setting

- **Symptom:** a setting is off, and the person never touched it.
- **Cause:** a mode switched the stored value off and wanted to restore it at the end. The process died first.
- **Rule:** keep the suppression in memory and read both: `enabled && !suppressed`. Never store it.
- **Check:** list the writers of each setting. Only the settings screen, an import and a reset belong there.

## One condition, several ways in

- **Symptom:** a paused reminder still comes, but only after a restart or a retry.
- **Cause:** the button checks the condition. The alarm, the worker and the boot receiver start the same work without it.
- **Rule:** the check sits in the one function that starts the work, and every way in calls that function.
- **Check:** search for all callers of the work, and test the least common one.
