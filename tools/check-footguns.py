#!/usr/bin/env python3
"""Look for known Kotlin and Compose mistakes that compile, pass the tests and fail on the phone.

usage: tools/check-footguns.py [android project | source folder]   default: android/ beside tools/, else starter/android/
       tools/check-footguns.py --self-test                         try every rule on its own examples
       tools/check-footguns.py --list                              print the rules

Two levels. "fix" is wrong unless there is a stated reason, and makes this script exit 1. "look" marks a
place to read; it never fails, because the shape alone does not prove a bug.

To keep a line that is right, say why on it or on the line above (a reason is required):
    // footgun-ok: run-blocking - this is the entry point of a test tool

The why behind each rule is in skills/kotlin-footguns/. Tests are not scanned. Standard library only.
"""
import pathlib
import re
import sys

COROUTINE = re.compile(r"\bsuspend\s+fun\b|\b(?:launch|async|withContext|flow|channelFlow|callbackFlow|LaunchedEffect|collect|collectLatest)\b[^{}]*$")


def clean(text):
    """The same text with comments and string contents blanked, so that positions stay the same."""
    out, i, n = list(text), 0, len(text)

    def blank(a, b):
        for k in range(a, min(b, n)):
            if out[k] != "\n":
                out[k] = " "

    while i < n:
        if text.startswith("//", i):
            end = text.find("\n", i)
            end = n if end < 0 else end
            blank(i, end)
        elif text.startswith("/*", i):
            depth, end = 1, i + 2
            while end < n and depth:  # Kotlin comments nest
                if text.startswith("/*", end):
                    depth, end = depth + 1, end + 2
                elif text.startswith("*/", end):
                    depth, end = depth - 1, end + 2
                else:
                    end += 1
            blank(i, end)
        elif text[i] == '"':
            quote = '"""' if text.startswith('"""', i) else '"'
            end = i + len(quote)
            while end < n and not text.startswith(quote, end) and (quote == '"""' or text[end] != "\n"):
                if text.startswith("${", end):  # code inside a string is code
                    inner = closing(text, end + 1)
                    out[end + 2:inner - 1] = clean(text[end + 2:inner - 1])
                    blank(end, end + 2)
                    blank(inner - 1, inner)
                    end = inner
                    continue
                step = 2 if text[end] == "\\" and quote == '"' else 1
                blank(end, end + step)
                end += step
            end += len(quote)
            while quote == '"""' and end < n and text[end] == '"':
                end += 1
        elif re.match(r"'(?:\\u[0-9a-fA-F]{4}|\\.|[^'\\\n])'", text[i:i + 8]):
            end = text.index("'", i + (3 if text[i + 1] == "\\" else 2)) + 1
            blank(i + 1, end - 1)
        else:
            end = i + 1
        i = end
    return "".join(out)


def closing(code, start):
    """Index just after the bracket that closes the one at start."""
    pairs, depth = {"(": ")", "{": "}"}, 0
    for k in range(start, len(code)):
        depth += (code[k] == code[start]) - (code[k] == pairs[code[start]])
        if not depth:
            return k + 1
    return len(code)


def headers_around(code, pos):
    """What stands before each open brace around pos, innermost first."""
    depth = 0
    for k in range(pos - 1, -1, -1):
        if code[k] == "}":
            depth += 1
        elif code[k] == "{":
            if depth:
                depth -= 1
            else:
                yield re.split(r"[{};]", code[max(0, k - 400):k])[-1]


# Functions that wait. main() adds every "suspend fun" of the project.
SUSPENDING = {"delay", "await", "awaitAll", "join", "withContext", "withTimeout", "coroutineScope", "withLock", "emit", "collect", "collectLatest"}


def waits(code):
    return any(name in SUSPENDING for name in re.findall(r"\b(\w+)\s*(?=[({])", code))


def in_coroutine(code, pos):
    for header in headers_around(code, pos):
        if COROUTINE.search(header):
            return True
        if re.search(r"\bfun\b", header):
            return False
    return False


# Each finder gets the cleaned code and the raw text, and yields positions.
def pattern(regex, raw=False):
    compiled = re.compile(regex, re.S)
    return lambda code, text: (m.start() for m in compiled.finditer(text if raw else code))


def lost_update(code, text):
    for m in re.finditer(r"\b(\w+)\.value\s*=\s*\1\.value\b(?!\s*[=!]=)", code):
        # Compose state has the same shape, but only the screen's thread writes it.
        if re.search(rf"\b{m[1]}\b[^\n]*MutableStateFlow", code):
            yield m.start()


def swallowed_cancel(code, text):
    for m in re.finditer(r"\bcatch\s*\(\s*(\w+)\s*:\s*(?:Exception|Throwable|IllegalStateException|RuntimeException)\s*\)", code):
        chain = max((t.start() for t in re.finditer(r"\btry\s*\{", code[:m.start()])
                     if closing(code, t.end() - 1) <= m.start()), default=m.start())
        after = code[m.end():closing(code, code.find("{", m.end()))]
        if "CancellationException" in code[chain:m.start()] or re.search(r"CancellationException|ensureActive\(", after):
            continue
        # Only the same exception thrown again is still a cancel. Wrapped in another one, it is a failure.
        if re.match(rf"\s*\{{\s*throw\s+{m[1]}\b(?!\s*[.(])", after) or not waits(code[chain:m.start()]) or not in_coroutine(code, m.start()):
            continue
        yield m.start()
    for m in re.finditer(r"\brunCatching\s*\{", code):
        end = closing(code, m.end() - 1)
        if waits(code[m.end():end]) and in_coroutine(code, m.start()) and "CancellationException" not in code[m.start():end + 200] and not re.match(r"\s*\.getOrThrow\s*\(", code[end:]):
            yield m.start()


def clip_after_click(code, text):
    for m in re.finditer(r"\.(?:combinedClickable|clickable|toggleable|selectable)\s*(?=[({])", code):
        end = m.end()
        while end < len(code) and code[end] in "({":
            end = closing(code, end)
            end += len(re.match(r"\s*", code[end:])[0]) if code[end:].lstrip().startswith("{") else 0
        if re.match(r"\s*\.clip\s*\(", code[end:]):
            yield m.start()


def animated_transparent(code, text):
    for m in re.finditer(r"\banimateColor(?:AsState)?\s*\(", code):
        call = code[m.start():closing(code, m.end() - 1)]
        if "Color.Transparent" in call:
            yield m.start()


def keyless_items(code, text):
    for m in re.finditer(r"(?<![.\w])items(?:Indexed)?\s*\(", code):
        end = closing(code, m.end() - 1)
        arguments = code[m.end():end - 1]
        is_count = re.match(r"\s*(?:count\s*=|\d)", arguments) or re.search(r"\.(?:size|itemCount)\s*$", arguments)
        if re.match(r"\s*\{", code[end:]) and arguments.strip() and "key" not in arguments and not is_count:
            yield m.start()


def like_without_escape(code, text):
    for m in re.finditer(r"\bLIKE\b[^\n]{0,60}?(?:\|\|\s*:\w+|:\w+\s*\|\|)", text):
        if not re.search(r"\bESCAPE\b", text[m.start():m.start() + 160]):
            yield m.start()


def open_state(code, text):
    for m in re.finditer(r"^[ \t]*(?:(?:public|override|internal|protected)\s+)*va[lr]\s+\w+\s*(?::\s*Mutable(?:State|Shared)Flow\b[^\n=]*)?=\s*Mutable(?:State|Shared)Flow\b", code, re.M):
        # A local variable is nobody else's business; only a property of a class is.
        header = next(headers_around(code, m.start()), "")
        if re.search(r"\b(?:class|object)\b", header) and not re.search(r"\bfun\b", header):
            yield m.start() + len(m[0]) - len(m[0].lstrip())


def webview_without_renderer(code, text):
    for m in re.finditer(r"\bWebViewClient\s*\(\s*\)", code):
        if "onRenderProcessGone" not in code:
            yield m.start()
            return


def rule(id, level, message, find, wrong, right):
    return dict(id=id, level=level, message=message, find=find, wrong=wrong, right=right)


RULES = [
    rule("state-lost-update", "fix",
         "reading and writing .value are two steps; another write in between is lost. Use update { }",
         lost_update,
         ["val _state = MutableStateFlow(S())\nfun a() { _state.value = _state.value.copy(busy = true) }"],
         ["val s = mutableStateOf(S())\nfun a() { s.value = s.value.copy(busy = true) }", "_state.update { it.copy(busy = true) }", "a.value = b.value.copy()", "// _s.value = _s.value.copy()", 'log("_s.value = _s.value.copy()")']),
    rule("open-mutable-flow", "look",
         "everybody can write this flow. Keep it private and expose asStateFlow() / asSharedFlow()",
         open_state,
         ["class A {\n    val state = MutableStateFlow(1)\n}", "class A : B() {\n    val s: MutableStateFlow<Int> = MutableStateFlow(1)\n}",
          "class A {\n    var state = MutableStateFlow(1)\n}"],
         ["class A {\n    private val s = MutableStateFlow(1)\n}", "fun f() {\n    val s = MutableStateFlow(1)\n}"]),
    rule("swallowed-cancellation", "look",
         "a cancelled coroutine arrives here as an exception too. Rethrow CancellationException first",
         swallowed_cancel,
         ["suspend fun a() { try { delay(1) } catch (e: Exception) { log(e) } }",
          "fun a() { scope.launch { runCatching { job.await() }.onFailure { show(it) } } }",
          "suspend fun a() { try { delay(1) } catch (e: Exception) { throw LoadFailed(e) } }"],
         ["suspend fun a() { try { delay(1) } catch (e: CancellationException) { throw e } catch (e: Exception) { log(e) } }",
          "fun a() { try { delay(1) } catch (e: Exception) { log(e) } }",
          "suspend fun a() { delay(1); try { parse() } catch (e: Exception) { log(e) } }",
          "suspend fun a() { try { delay(1) } catch (e: Exception) { currentCoroutineContext().ensureActive(); log(e) } }",
          "suspend fun a() { try { delay(1) } catch (e: Exception) { throw e } }",
          "suspend fun a() { runCatching { delay(1) }.getOrThrow() }"]),
    rule("run-blocking", "fix",
         "blocks the calling thread, which is the screen's thread more often than expected",
         pattern(r"\brunBlocking\b(?=\s*[({<])"),
         ["fun a() = runBlocking { b() }"], ["import kotlinx.coroutines.runBlocking"]),
    rule("global-scope", "fix",
         "nothing cancels this work and nothing reports its failure. Use a scope that has an owner",
         pattern(r"\bGlobalScope\s*\."),
         ["GlobalScope.launch { }"], ["scope.launch { }"]),
    rule("endless-retry", "fix",
         "retries for ever, without a pause. Cap it, wait longer each time, and stop on 401 and 403",
         pattern(r"(?<!\bResult)\.retry\s*(?:\(\s*\)|\{\s*true\s*\})"),
         ["flow.retry()", "flow.retry { true }"], ["flow.retry(3) { it is IOException }", "return Result.retry()"]),
    rule("wall-clock-duration", "fix",
         "the clock can be set back during the measurement. Use TimeSource.Monotonic.markNow() or measureTime { }",
         pattern(r"\bSystem\.currentTimeMillis\(\)\s*-\s*(?:start|began|begin|t0)\w*", False),
         ["val ms = System.currentTimeMillis() - started", 'log("ms=${System.currentTimeMillis() - started}")'], ["val age = System.currentTimeMillis() - item.savedAt"]),
    rule("collect-without-lifecycle", "fix",
         "keeps collecting while the app is in the background. Use collectAsStateWithLifecycle()",
         pattern(r"\.collectAsState\s*\("),
         ["val s by vm.state.collectAsState()"], ["val s by vm.state.collectAsStateWithLifecycle()"]),
    rule("saved-secret", "fix",
         "saved instance state is written to disk outside the Keystore. Use remember",
         pattern(r"(?i:\b\w*(?:password|passphrase|secret|token|apikey)\w*)\s+by\s+rememberSaveable\b"),
         ['var password by rememberSaveable { mutableStateOf("") }'],
         ['var password by remember { mutableStateOf("") }', "var name by rememberSaveable { x }"]),
    rule("clip-after-click", "fix",
         "the ripple is drawn before the clip, so a round item flashes as a square. Put clip first",
         clip_after_click,
         ["Modifier.clickable { go() }.clip(CircleShape)", "Modifier\n  .clickable(onClick = { a(1) })\n  .clip(shape)"],
         ["Modifier.clip(CircleShape).clickable { go() }"]),
    rule("animated-transparent", "look",
         "Color.Transparent is black with alpha 0, so the animation passes through grey. Use target.copy(alpha = 0f)",
         animated_transparent,
         ["val c by animateColorAsState(if (on) scheme.primary else Color.Transparent)"],
         ["val c by animateColorAsState(if (on) p else p.copy(alpha = 0f))", "Brush.verticalGradient(listOf(p, Color.Transparent))"]),
    rule("pointer-input-unit", "look",
         "the gesture code keeps the first values it saw. Name what it reads as keys, or use rememberUpdatedState",
         pattern(r"\bpointerInput\s*\(\s*(?:Unit|true)\s*\)"),
         ["Modifier.pointerInput(Unit) { }"], ["Modifier.pointerInput(mode) { }"]),
    rule("items-without-key", "look",
         "rows are matched by position: after an insert, their state and animation belong to the wrong row",
         keyless_items,
         ["items(notes) { Row(it) }", "itemsIndexed(notes) { i, n -> Row(n) }"],
         ["items(notes, key = { it.id }) { Row(it) }", "items(3) { Dot() }", "items(notes.size) { Dot() }"]),
    rule("not-in-subquery", "look",
         "one NULL in the subquery makes NOT IN match nothing. Use NOT EXISTS, or exclude NULL",
         pattern(r"\bNOT\s+IN\s*\(\s*SELECT\b", True),
         ['@Query("DELETE FROM a WHERE id NOT IN (SELECT a_id FROM b)")'],
         ['@Query("DELETE FROM a WHERE NOT EXISTS (SELECT 1 FROM b WHERE b.a_id = a.id)")']),
    rule("like-without-escape", "look",
         "% and _ in the searched text act as wildcards. Escape them and add ESCAPE",
         like_without_escape,
         ["@Query(\"SELECT * FROM a WHERE t LIKE '%' || :q || '%'\")"],
         ["@Query(\"SELECT * FROM a WHERE t LIKE '%' || :q || '%' ESCAPE '!'\")"]),
    rule("replace-deletes", "look",
         "REPLACE deletes the old row first, and with it every row that cascades. Use @Upsert",
         pattern(r"\bOnConflictStrategy\.REPLACE\b"),
         ["@Insert(onConflict = OnConflictStrategy.REPLACE)"], ["@Upsert"]),
    rule("destructive-migration", "fix",
         "empties the database when a migration is missing. Write the migration and test it",
         pattern(r"\bfallbackToDestructiveMigration(?:From)?\s*\("),
         ["builder.fallbackToDestructiveMigration(true)"], ["builder.fallbackToDestructiveMigrationOnDowngrade(true)"]),
    rule("periodic-work-keep", "look",
         "KEEP ignores a changed interval or constraint until the work is cancelled. Use UPDATE",
         pattern(r"\bExistingPeriodicWorkPolicy\.KEEP\b"),
         ["ExistingPeriodicWorkPolicy.KEEP"], ["ExistingPeriodicWorkPolicy.UPDATE"]),
    rule("webview-renderer", "look",
         "when the system stops the page's process, the whole app closes. Handle onRenderProcessGone",
         webview_without_renderer,
         ["view.webViewClient = WebViewClient()"],
         ["view.webViewClient = object : WebViewClient() { override fun onRenderProcessGone() = true }"]),
]


def check(text, rules=RULES):
    """Every finding in one file: (line number, rule). Waived ones are left out."""
    code, lines = clean(text), text.split("\n")
    for r in rules:
        for pos in r["find"](code, text):
            line = text.count("\n", 0, pos)
            near = lines[max(0, line - 1):line + 1]
            if not any(re.search(rf"footgun-ok:\s*{re.escape(r['id'])}\s*[-:]\s*\w", x) for x in near):
                yield line + 1, r


def keyboard(manifest, sources):
    """Edge to edge, the keyboard covers a field unless the activity asks for adjustResize."""
    if not manifest.is_file() or not any(re.search(r"\b\w*TextField\s*\(", s) for s in sources):
        return
    text = re.sub(r"<!--.*?-->", lambda m: re.sub(r"[^\n]", " ", m[0]), manifest.read_text(), flags=re.S)
    for m in re.finditer(r"<activity\b[^>]*>", text):
        if "adjustResize" not in m[0] and "NoDisplay" not in m[0]:
            yield text.count("\n", 0, m.start()) + 1


def self_test():
    failed = 0
    for r in RULES:
        cases = [(x, True) for x in r["wrong"]] + [(x, False) for x in r["right"]]
        cases.append((f"// footgun-ok: {r['id']} - stated reason\n{r['wrong'][0]}", "\n" in r["wrong"][0]))
        cases.append((f"// footgun-ok: {r['id']}\n{r['wrong'][0]}", True))
        for source, expected in cases:
            if bool(list(check(source, [r]))) != expected:
                failed += 1
                print(f"{r['id']}: expected {'a finding' if expected else 'nothing'} in: {source}")
    print(f"{len(RULES)} rules, {failed} wrong answers")
    return 1 if failed else 0


def main(arguments):
    if "--self-test" in arguments:
        return self_test()
    if "--list" in arguments:
        print("\n".join(f"{r['level']:5}{r['id']:28}{r['message']}" for r in RULES))
        return 0
    here = pathlib.Path(__file__).resolve().parent.parent
    guesses = [here / "android", here / "starter/android"]
    root = pathlib.Path(arguments[0]) if arguments else next((g for g in guesses if g.is_dir()), guesses[0])
    if not root.is_dir():
        sys.exit(f"no such folder: {root}")
    skipped = re.compile(r"/(?:build|\.gradle|generated|test|androidTest|testFixtures)/")
    files = [f for f in sorted(root.rglob("*.kt")) if not skipped.search(f"/{f.relative_to(root)}")]
    if not files:
        sys.exit(f"no Kotlin files in {root}, nothing was checked")
    counts = {"fix": 0, "look": 0}

    def report(place, level, id, message):
        counts[level] += 1
        print(f"{place}: {level}: {id}: {message}")

    texts = {file: file.read_text(encoding="utf-8", errors="replace") for file in files}
    sources = [clean(text) for text in texts.values()]
    for code in sources:
        SUSPENDING.update(re.findall(r"\bsuspend\s+fun\s+(?:<[^>]*>\s*)?(?:[\w<>?, ]+\.)?(\w+)\s*\(", code))
    for file, text in texts.items():
        for line, r in sorted(check(text), key=lambda x: x[0]):
            report(f"{file}:{line}", r["level"], r["id"], r["message"])
    for manifest in sorted(root.glob("**/src/main/AndroidManifest.xml")):
        for line in keyboard(manifest, sources):
            report(f"{manifest}:{line}", "look", "keyboard-covers-field",
                   'an activity with text fields needs android:windowSoftInputMode="adjustResize", and imePadding() on its content')
    print(f"{len(files)} files, {counts['fix']} to fix, {counts['look']} to look at")
    return 1 if counts["fix"] else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
