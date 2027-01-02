# Data: Room, SQL, files, numbers

## SQL that is silent

**`NOT IN` and NULL.** One NULL in the subquery makes `x NOT IN (SELECT ...)` match nothing, and the statement
reports success. Use `NOT EXISTS`, or add `WHERE column IS NOT NULL`. A primary key is safe.
Check: `not-in-subquery`; a test with a NULL row.

**`LIKE` and `_`.** `_` stands for any character and `%` for any text. Ids often contain `_`, so a clean-up by
`LIKE` touches its neighbours. Escape `%`, `_` and the escape character, and add `ESCAPE '!'`
([docs](https://www.sqlite.org/lang_expr.html)). An id inside a JSON column is matched with its quotes.

**`REPLACE` deletes first.** `OnConflictStrategy.REPLACE` removes the old row and inserts a new one
([docs](https://www.sqlite.org/lang_conflict.html)). Rows that cascade go with it, and columns that you did
not set are lost. Use `@Upsert`. For a table without children, such as a cache, it is fine.

**A refresh must not write columns that only the phone knows.** Storing a whole row from the server resets a
favourite, a note or a reading position. Update only the server's columns, and test that a local change
survives a refresh.

**Check again inside the `DELETE`.** Between choosing the rows and deleting them, somebody can use one.
Put the condition into the statement, or use one transaction. A foreign key acts when a row goes, not when
a flag changes: remove what belongs to a state at the moment that state ends.

## Migrations

- `exportSchema = true`, one test for each step, and one from the oldest public version to the newest
  ([docs](https://developer.android.com/training/data-storage/room/migrating-db-versions)).
- Never `fallbackToDestructiveMigration`: a forgotten migration then deletes the person's data without a word.
- People skip versions. Every path from any public version must exist.
- Do not build migration SQL with `$value`: one apostrophe in the data stops the upgrade. Bind the value.
- A trigger made in a migration is absent on a new installation. Create it in `onOpen` with `IF NOT EXISTS`.
- `tools/smoke/check.sh` installs over the last release and finds the one that was forgotten.

## Time

- Store an instant in UTC. Work out "today" and "this week" in Kotlin with the time zone of the phone, not
  with `localtime` or `strftime` in SQL.
- A query result class uses the same type as the entity for a converted column. Declared as `Long`, the field skips
  the converter, and the hours can be shifted.
- A period is `start <= t AND t < end`. `BETWEEN` counts the shared moment twice, and `23:59:59` loses the
  last second. A day is not always 24 hours: step with `LocalDate.plusDays(1)`.
- When the person changes from weeks to months, set the step back to "now". Three weeks back is not three
  months back.
- Measure a duration with `TimeSource.Monotonic`, never with `currentTimeMillis()`.

## Lists and caches

- Show what is stored, then the fresh version. After something was shown, an error is a small line and not a page.
- **Search asks the database, not the loaded page.** Filtering a paged list finds only what somebody already
  scrolled past.
- A refresh that yields nothing where there was something is suspicious: keep the old, and say so. A failed
  refresh does not renew the age of the cache.
- Sections of an answer are found by their name, not as `result[0]` and `result[1]`.
- A cache entry that cannot be read is a miss. A document that cannot be read is an error, and it stays on disk.

## Import, export, backup

- Parse everything first. Nothing understood means nothing written, and the person is told.
- Write in transactions, not row by row. Show progress. Name what was left out, and why.
- The format has a version number, and the reader does something with it: refuse a newer one with a clear sentence.
- Run `PRAGMA wal_checkpoint(TRUNCATE)` or `VACUUM INTO` before you copy a database: the newest rows are in the
  `-wal` file. Try a restore.
- `VACUUM` in a `@RawQuery` can fail with "attempt to write a readonly database". Run it on a writable connection.

## Statistics

- **"New" means the first time ever.** Take `MIN(date)` over the whole history, then ask whether it lies in the
  period. Filtering first makes everything look new.
- A share needs the total of everything. The sum of the top ten is not the total.
- A change against nothing is not 100 percent. Without a previous value, show no change. Round, do not cut off:
  a fall must not read `+0%`.
- Bars cover equal time. The running week is marked as unfinished.
- When only a part of the data is known, say which part, also when that part is empty.
- Read all figures of one period in one step, so that the page never mixes two periods.
