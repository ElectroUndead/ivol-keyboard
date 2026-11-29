# Task 1 Report: Port the proven space-bar language swipe

**Status:** DONE
**Date:** 2026-11-29
**Orca item:** #291
**Worktree:** `C:\Users\ElectroUndead\orca\workspaces\ivol-keyboard\smart-swipe-gboard-yandex`
**Base HEAD before work:** `fa12b20c09bb43765a744f808f59b721bc2cd675`
**Source commit:** `804f32a67ec337d5467568dfba6f67bab3068741` ("Port space-bar left/right swipe language switching")
**Produced commit:** `c883c7b5293523d24eb85760f8ff13787b438ee9` ("feat: port space-bar language swipe")

## Scope honored

- Ported only the `MainKeyboardView.java` and `LatinIME.java` portions of `804f32a` plus its `SpaceSwipeTest.java`.
- Did not reapply the `app/build.gradle.kts` hunks: `testOptions` and the JUnit dependency are already present at base HEAD. No Gradle file was changed.
- Kept the existing voice handling call first in `processMotionEvent`, inserted the space-swipe handler after it, and left the `PointerTracker` dispatch after both.
- No device work, no source changes outside the brief, no unrelated untracked files created, no subagents used.

## Steps and results

### Step 1: Add the six ported unit tests first

Created `app/src/test/java/com/android/inputmethod/latin/SpaceSwipeTest.java` verbatim from `804f32a` using a raw byte redirect (`cmd /c git show 804f32a:... > ...`) so the port is exact. 107 lines, six tests:

1. `tapWithoutCrossingThresholdDoesNotSwallow`
2. `swipeRightSwitchesNextAndSwallowsUntilUp`
3. `swipeLeftSwitchesPrevious`
4. `minimumDensityThresholdAppliesOnNarrowSpaceKey`
5. `nonSpaceDownAndOtherPointerUpAreIgnored`
6. `subtypeIndexWrapsInBothDirections`

### Step 2: Verify RED

Command:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.android.inputmethod.latin.SpaceSwipeTest -q
```

Result: failed as expected with 18 compilation errors: `cannot find symbol` for `MainKeyboardView.IvolSpaceSwipeState` (constructor, `threshold`, fields) and for `LatinIME.ivolNextSubtypeIndex(int,int,int)`. `BUILD FAILED in 1s`, exit code 1.

### Step 3: Port the minimal production change

`MainKeyboardView.java`: added the public static `IvolSpaceSwipeState` helper (pointer arming, threshold `max(spaceWidth / 5f, 32f * density)`, one-shot `pendingDirection`, swallow through UP/CANCEL), the `mIvolSpaceSwipe` field, and `handleIvolSpaceSwipe(MotionEvent)`. On threshold crossing the handler cancels ongoing events, emits `KEYBOARD_TAP` haptic feedback, and calls `LatinIME.ivolSwitchSubtype(direction)` through `ClipboardHistory.getIme()`. The call was inserted in `processMotionEvent` after `handleIvolVoiceTouch(event)` and before the `PointerTracker` lookup.

`LatinIME.java`: `switchToNextSubtype()` now delegates to `ivolSwitchSubtype(1)`; added package-private static `ivolNextSubtypeIndex(currentIndex, step, count)` with positive modulo wrap; added public `ivolSwitchSubtype(step)` containing the original enabled-subtype enumeration and selection logic, now indexed by the step.

The resulting diff is identical to the source commit's hunks: `MainKeyboardView.java` blob `50011ab..6dfbb68`, with the same added lines and context. Line endings preserved: CRLF in both production files (LF count unchanged in style), LF in the new test file matching the other JVM test sources.

### Step 4: Verify GREEN and the JVM suite

Focused command (same as Step 2): exit code 0. Generated report `TEST-com.android.inputmethod.latin.SpaceSwipeTest.xml` shows `tests="6" skipped="0" failures="0" errors="0"`.

Full suite command:

```powershell
.\gradlew.bat testDebugUnitTest -q
```

Exit code 0. Aggregate over all `TEST-*.xml` reports: 5 suites, 23 tests, 0 failures, 0 errors, 0 skipped.

A final post-commit rerun of the full suite also returned exit code 0.

### Step 5: Self-review and commit

Checks performed before staging:

- `git diff --name-only` listed only the two production files; no Gradle or unrelated source changes.
- Em/en dash and non-ASCII scans over the new test and both planned docs were empty; the commit message contains no emoji or em/en dashes.
- Only the five planned paths were staged; the pre-existing unrelated untracked files were left untouched.

Staged and committed exactly five paths with message `feat: port space-bar language swipe`:

- M `app/src/main/java/com/android/inputmethod/keyboard/MainKeyboardView.java`
- M `app/src/main/java/com/android/inputmethod/latin/LatinIME.java`
- A `app/src/test/java/com/android/inputmethod/latin/SpaceSwipeTest.java`
- A `docs/superpowers/specs/2026-11-29-swipe-space-delete-gestures-design.md`
- A `docs/superpowers/plans/2026-11-29-swipe-space-delete-gestures.md`

Result: `[ElectroUndead/smart-swipe-gboard-yandex c883c7b] feat: port space-bar language swipe`, 5 files changed, 456 insertions, 1 deletion. Post-commit `git status` is clean for every planned path.

## Concerns

- No blocking concerns. The work is a faithful manual reapplication of `804f32a`, whose base is `80f3600` rather than `fa12b20`; the resulting diff matches the source hunks exactly, so the divergent base caused no semantic drift.
- JVM coverage is limited to the pure swipe state and subtype index helper. Real touch behavior (haptics, swallowing UP, actual subtype change) still needs the MuMu instrumented verification described in later tasks; this was out of scope for Task 1.
- The spec and plan were untracked at base HEAD, so this commit adds them as-is. Their Task 1 checkboxes were not ticked because the brief did not request content edits to those documents.
- Git emitted harmless `LF will be replaced by CRLF` warnings when staging the new text files, consistent with the repository's autocrlf configuration and the existing JVM test sources.

## Fix round 1/5: primary finger UP disarmed a secondary space swipe

**Finding:** F1 (Important), reported at `MainKeyboardView.java:848-855` and `SpaceSwipeTest.java:84-96`.
**Fix base:** `c883c7b5293523d24eb85760f8ff13787b438ee9`.
**Date:** 2026-11-29.

### Covering test, written first

Added `SpaceSwipeTest.primaryFingerUpDoesNotDisarmSecondarySpaceSwipe`:

1. `ACTION_DOWN` id 0 off space (primary finger), then `ACTION_POINTER_DOWN` id 1 on space, which arms pointer 1.
2. `ACTION_UP` id 0 (primary finger lifts first).
3. `ACTION_MOVE` id 1 past the threshold, then a second move, then `ACTION_UP` id 1.
4. Asserts the space pointer stays armed after the primary UP, exactly one directional switch (`pendingDirection == 1`), no re-trigger on later moves, and a clean reset on the space pointer UP.

Command:

```powershell
.\gradlew.bat testDebugUnitTest --tests com.android.inputmethod.latin.SpaceSwipeTest -q
```

RED output:

```
7 tests completed, 1 failed
FAILURE: Build failed with an exception.
BUILD FAILED in 1s
GRADLE_EXIT=1
```

Failure from `TEST-com.android.inputmethod.latin.SpaceSwipeTest.xml`:

```
FAILED: primaryFingerUpDoesNotDisarmSecondarySpaceSwipe
java.lang.AssertionError: expected:<1> but was:<-1>
	at com.android.inputmethod.latin.SpaceSwipeTest.primaryFingerUpDoesNotDisarmSecondarySpaceSwipe(SpaceSwipeTest.java:107)
```

The `-1` is `state.pointerId` right after the primary `ACTION_UP`, proving the armed space pointer was silently cleared.

### Root cause and smallest fix

`IvolSpaceSwipeState.onEvent` ended the armed gesture for every `ACTION_UP` without checking which pointer lifted, while `ACTION_POINTER_UP` already required `id == pointerId`. In two-thumb typing, the primary finger lifting first therefore disarmed the space swipe and the following swipe did nothing.

Fix in `MainKeyboardView.java`, limited to that condition:

```java
-            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
-                    || (action == MotionEvent.ACTION_POINTER_UP && id == pointerId)) {
+            if (action == MotionEvent.ACTION_CANCEL
+                    || ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
+                            && id == pointerId)) {
```

Both UP variants now end the gesture only for the armed pointer. `ACTION_CANCEL` stays unconditional because the whole gesture is cancelled. No other production code was changed.

### Verification after the fix

Focused command (same as above): exit code `0`; report shows `tests="7" skipped="0" failures="0" errors="0"`.

Full suite command:

```powershell
.\gradlew.bat testDebugUnitTest -q
```

Output: `FULL_EXIT=0`; aggregate over all reports: `suites=5 tests=24 failures=0 errors=0 skipped=0`.

### Bookkeeping

Ticked all five Task 1 checkboxes in `docs/superpowers/plans/2026-11-29-swipe-space-delete-gestures.md`. No checkbox in Task 2 through Task 5 was changed.

### Concerns

- The regression is a pure state test, so the two-thumb sequence is proven at the state-machine level. A live MuMu gesture with the space finger as a secondary pointer is still desirable when instrumented coverage for this gesture is added.
- The fix intentionally keeps `ACTION_CANCEL` unconditional; that preserves existing cancellation semantics for the space swipe.
