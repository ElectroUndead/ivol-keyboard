# Task 2 Report: Add the pure sentence deletion helper

**Status:** DONE
**Date:** 2026-11-29
**Worktree:** `C:\Users\ElectroUndead\orca\workspaces\ivol-keyboard\smart-swipe-gboard-yandex`
**Base HEAD before work:** `1abc145a4fe75dc3817b788e44260b089173c240`
**Produced commit:** `cc247a99111b426f1b12d13b5a3c101215b3dda2` (`feat: add sentence swipe deletion helper`)

## Scope honored

- Modified only `app/src/main/java/com/android/inputmethod/latin/WordDeleteHelper.java` and
  `app/src/test/java/com/android/inputmethod/latin/WordDeleteHelperTest.java`.
- Did not touch `Constants.java`, `InputLogic.java`, `PointerTracker.java`, any Gradle file, any
  device, any unrelated tracked file, or any of the many pre-existing untracked artifacts in the
  worktree. No subagents were spawned.
- No emoji and no em/en dashes in code, comments, the commit message, or this report.
- Line endings preserved: both edited files were LF before and remain LF after (CRLF count 0).
  Git emitted its usual harmless `LF will be replaced by CRLF` staging warnings because of
  `core.autocrlf=true`.

## Environment note

The inherited shell had no `ANDROID_HOME`, so the first Gradle invocation failed at configuration
with `SDK location not found`. Every subsequent command set
`$env:ANDROID_HOME='C:\Users\ElectroUndead\AppData\Local\Android\Sdk'` in the same shell, matching
the documented Windows setup. No `local.properties` was created or changed.

## Steps and results

### Step 1: Add failing sentence-deletion tests

Added 11 test methods to `WordDeleteHelperTest.java` plus two small private helpers
(`assertSentence`, `repeat`). Coverage maps to the brief:

| Test | Cases pinned |
|---|---|
| `englishSentenceDeletesFromAfterPreviousBoundary` | `Hello world. How are you?` returns 13 and leaves ` How are you?` behind |
| `russianSentenceDeletesFromAfterPreviousBoundary` | `Привет мир. Как дела?` returns 10 and leaves ` Как дела?` |
| `dotExclamationAndQuestionMarkAreBoundaries` | `.`, `!`, `?` each terminate the previous sentence |
| `newlineIsABoundaryAndATrailingNewlineIsDecorated` | `\n` is a boundary; a trailing `\n` is skipped |
| `closingQuotesAndBracketsAreSkippedAtTheCursor` | `"`, `(`, `[`, `{`, and Russian `«...»` |
| `emptyAndNullNeedNoDeletion` | `""` and `null` return 0 |
| `whitespaceOnlyFallsBackToOneCharacter` | spaces and line breaks only return 1 |
| `cursorAtSentenceEndDeletesTheWholeCurrentSentence` | `First sentence. Second sentence.` deletes ` Second sentence.` |
| `boundaryAtLookbehindEdgeIsFound` | boundary at index 1 with 2047 characters after it is still found |
| `boundaryBeyondLookbehindFallsBackToWordDeletion` | boundary with 2048 characters after it is out of range |
| `noBoundaryFallsBackToWordDeletion` | `Hello world` falls back to the word helper (5) |

The suffix assertions check both the exact length and the exact text removed, so "starts after the
previous boundary and includes separator whitespace through the cursor" is verified, not just a
number.

### Step 2: Verify RED

Command:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.android.inputmethod.latin.WordDeleteHelperTest -q
```

Result: `BUILD FAILED in 1s`, `GRADLE_EXIT=1`, 10 compilation errors of the form
`cannot find symbol: method getSentenceDeletionLength(String)` (`<null>` for the null case).
RED is a missing-symbol failure, exactly as the brief predicted.

### Step 3: Implement the pure sentence helper

Added to `WordDeleteHelper.java`:

- `private static final int MAX_SENTENCE_LOOKBEHIND = 2048;`
- `public static int getSentenceDeletionLength(CharSequence textBeforeCursor)`
- private `isSentenceDecoration(char)`, `isSentenceTerminator(char)`, and
  `isClosingQuoteOrBracket(char)` helpers.

Algorithm:

1. Null or empty returns 0.
2. Walk backward from the cursor, stripping trailing decorations (whitespace, closing quotes and
   brackets `"` `'` `)` `]` `}` `»` `›`, and the sentence's own terminator `.` `!` `?` `\n` `\r`).
   This is what prevents a terminator at the cursor, or trailing whitespace/quotes, from being
   mistaken for the previous sentence boundary.
3. Scan backward from that content end to `max(0, length - 2048)` for the first `.`, `!`, `?`,
   `\n`, or `\r`. On finding it, return `length - boundaryIndex - 1`, i.e. everything from just
   after the boundary through the cursor, separator whitespace included.
4. If no boundary exists in the window, return `getWordDeletionLength(textBeforeCursor)` as a safe,
   already-tested fallback. This also covers whitespace-only input (returns 1).

`Constants`, `InputLogic`, and all event routing were deliberately left for Task 3.

### Step 4: Verify and refactor the pure helper

Focused rerun after implementation initially showed `16 tests completed, 1 failed`. The failure was
`noBoundaryFallsBackToWordDeletion`: expected 6, got 5. Recounting `Hello world` confirmed the test
expectation was wrong (`getWordDeletionLength` returns 5), not the implementation; the assertion
was corrected to 5. No production change was needed.

Final focused rerun:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.android.inputmethod.latin.WordDeleteHelperTest -q
```

`GRADLE_EXIT=0`; report XML: `tests="16" skipped="0" failures="0" errors="0"`.

Self-review found no duplicated boundary logic and no shared code worth extracting to a method
other than the three tiny predicates already added, so no refactor was performed.

### Step 5: Verify GREEN and build

Command:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug -q
```

`FULL_EXIT=0`. Aggregate over `app/build/test-results/testDebugUnitTest/TEST-*.xml`: 5 suites,
35 tests, 0 failures, 0 errors, 0 skipped (24 before this task plus 11 new tests).
`app/build/outputs/apk/debug/app-debug.apk` produced (34,694,368 bytes).

### Step 6: Commit

Verified `git diff --check` clean (exit 0), `git diff --name-only` listed exactly the two planned
files, and staged only those two paths. Commit:

```
[ElectroUndead/smart-swipe-gboard-yandex cc247a9] feat: add sentence swipe deletion helper
 2 files changed, 131 insertions(+)
```

Post-commit `git status --porcelain` for both paths is empty. The report file was written to the
gitignored `.superpowers` directory and was **not** force-added.

## Concerns

- No blocking concerns. The fallback when no boundary is found is the existing word deletion
  length, not "delete all text before the cursor". That choice is safe and matches the brief's
  "consumes `getWordDeletionLength`" interface, but it means a sentence swipe on a single unsplit
  sentence removes one word. Task 3 can revisit this if live MuMu behavior calls for whole-text
  deletion.
- The spec does not define behavior for abbreviations or ellipses (`Dr. Smith`, `Wait... really?`);
  the helper treats each `.` it encounters as a boundary. The brief does not require those cases.
- Lookbehind is inclusive of the character at `length - 2048`, so a boundary with 2047 characters
  after it is found and one with 2048 characters after it is not. Both edges are pinned by tests.
- Pure JVM tests only. Real Delete swipe integration (word swipe, then continued sentence swipe,
  editor safeguards, and held-Delete regression) remains Task 3 on MuMu.

## Fix round 1/5: no earlier boundary deletes the current sentence

**Findings addressed:** F1 (Important) no-boundary and over-window fallback to word deletion
contradicted current-sentence semantics, and F2 (Minor) the scan window was anchored to total
length so trailing decorations shrank the effective content window.
**Fix base:** `cc247a99111b426f1b12d13b5a3c101215b3dda2`.
**Date:** 2026-11-29.
**Controller ruling (binding):** current-sentence deletion with no earlier terminator starts at the
effective scan start. Content of at most 2048 characters with no earlier boundary is deleted whole,
including trailing punctuation and decorations. Content longer than 2048 with no boundary in the
content window loses the 2048-character window plus trailing decorations. Anchor the scan window to
`contentEnd`.

### Covering tests, written before the production change

- Replaced the tautological `boundaryBeyondLookbehindFallsBackToWordDeletion` (which compared the
  sentence helper to the word helper) with `boundaryBeyondLookbehindDeletesTheWindowSuffix`, which
  asserts the concrete length `2048` and the concrete suffix for `"X." + 2046 'a' + " Y"`.
- Replaced `noBoundaryFallsBackToWordDeletion` with `noBoundaryDeletesTheWholeAvailableSuffix`:
  `"Hello world"` now expects `11` and `"Hello world."` expects `12`, with a suffix assertion.
- Added `longNoBoundaryDeletesTheWindowPlusTrailingDecorations`: 2049 'a' plus a space and a closing
  quote expects `2050`, that is the 2048-character window plus two trailing decorations.
- Added `trailingDecorationsDoNotShrinkTheContentWindow`: `"X."` plus 2047 'a' plus three trailing
  spaces puts a boundary exactly at `contentEnd - 2048`; it expects `2050`, proving the window is
  anchored to content rather than total length.

### RED output

Command:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.android.inputmethod.latin.WordDeleteHelperTest -q
```

`RED_EXIT=1`, `18 tests completed, 4 failed`, report XML `tests="18" skipped="0" failures="4" errors="0"`.
The four failures were:

```
noBoundaryDeletesTheWholeAvailableSuffix: expected:<11> but was:<5>
boundaryBeyondLookbehindDeletesTheWindowSuffix: expected:<2048> but was:<1>
longNoBoundaryDeletesTheWindowPlusTrailingDecorations: expected:<2050> but was:<1>
trailingDecorationsDoNotShrinkTheContentWindow: expected:<2050> but was:<2052>
```

The last value shows the old window dropped the boundary and fell back to the word helper, which
returned the entire 2052-character string including trailing spaces.

### Smallest correction

In `WordDeleteHelper.getSentenceDeletionLength`, anchored the window to the content end and
replaced the word-deletion fallback with the scan start, keeping the single-character fallback only
when there is no sentence content at all:

```java
-final int scanStart = Math.max(0, length - MAX_SENTENCE_LOOKBEHIND);
+final int scanStart = Math.max(0, contentEnd - MAX_SENTENCE_LOOKBEHIND);
...
-return getWordDeletionLength(textBeforeCursor);
+return contentEnd == 0 ? getWordDeletionLength(textBeforeCursor) : length - scanStart;
```

The Javadoc was updated to describe the new window anchor and fallback. No other production code,
no `Constants`, no `InputLogic`, and no device work was touched. No refactor was needed.

### GREEN and build

Focused command (same as RED): `FOCUSED_EXIT=0`, XML
`tests="18" skipped="0" failures="0" errors="0"`.

Full command:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug -q
```

`FULL_EXIT=0`; aggregate over all report XML files: 5 suites, 37 tests, 0 failures, 0 errors,
0 skipped. `app/build/outputs/apk/debug/app-debug.apk` produced (34,694,368 bytes).

`git diff --check` was clean. Only `WordDeleteHelper.java`, `WordDeleteHelperTest.java`, and this
report were staged for the fix commit; the report needs `git add -f` because `.superpowers/sdd` is
gitignored. No unrelated tracked or untracked file was changed.

### Concerns

- F1 and F2 are addressed, with concrete lengths replacing the disputed and tautological
  assertions; no new Critical or Important breakage was observed.
- Whitespace-only input still returns 1: with `contentEnd == 0` there is no current sentence, so the
  existing single-character guard is preserved rather than deleting an entire indentation run.
- The window now counts 2048 content characters back from `contentEnd`; a boundary at exactly
  `contentEnd - 2048` is included and one character further back is not. Both edges are pinned.
- Real Delete swipe integration and editor safeguards remain Task 3 on MuMu; this fix is JVM only.
