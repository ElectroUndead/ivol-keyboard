# Space and Delete Swipe Gestures Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Port the proven space-bar language swipe and add Delete swipe-to-word/sentence plus language-key hold-and-swipe, with MuMu verification.

**Architecture:** Port commit `804f32a` for the space bar. Add a small directional key-gesture state in `PointerTracker`, emit existing key events for Delete, and use custom requests for directional language changes. Keep sentence-boundary logic in a pure helper and preserve existing held Delete behavior.

**Tech Stack:** Android Java, Kotlin instrumented tests, JUnit 4, Gradle, adb.

**Spec:** `docs/superpowers/specs/2026-11-29-swipe-space-delete-gestures-design.md`

## Global Constraints

- Work only in `C:\Users\ElectroUndead\orca\workspaces\ivol-keyboard\smart-swipe-gboard-yandex`.
- Target only MuMu `127.0.0.1:16384`; do not touch Redmi or other devices.
- Preserve ordinary space tap, space long press, Delete tap, and held Delete behavior.
- Space swipe threshold: `max(spaceWidth / 5, 32dp)`, one switch per gesture.
- Language-key horizontal threshold: 25% of key width, one switch per gesture.
- Delete word threshold: 25% of Delete key width; sentence threshold: one Delete key width further left, 125% total displacement.
- Sentence boundaries: `.`, `!`, `?`, newline; lookbehind 2048 characters.
- Use existing IVOL subtype selection and input pipelines.
- No emoji or em/en dashes in code, comments, docs, or commits.
- Do not modify unrelated commit `a79afe5` or unrelated untracked files.

## Review Focus

- Delete movement must be intercepted before normal slide-off cancellation: instrumented swipe starts on Delete and crosses both thresholds.
- Held Delete must keep whole-word repeat: existing `holdDeleteRemovesWholeWords` remains green.
- Language hold without swipe must still select next: instrumented hold-release test.
- Sentence deletion must handle punctuation, closing quotes/brackets, newlines, Cyrillic, empty input, cursor at sentence end, and selection/composition safeguards: pure helper tests plus live editor tests.
- Space swipe must be one-shot, swallow UP, and never type a space: ported `SpaceSwipeTest` plus live MuMu test.

---

### Task 1: Port the proven space-bar language swipe

**Files:**
- Modify: `app/src/main/java/com/android/inputmethod/keyboard/MainKeyboardView.java`
- Modify: `app/src/main/java/com/android/inputmethod/latin/LatinIME.java`
- Create: `app/src/test/java/com/android/inputmethod/latin/SpaceSwipeTest.java`
- Modify: `docs/superpowers/specs/2026-11-29-swipe-space-delete-gestures-design.md`
- Modify: `docs/superpowers/plans/2026-11-29-swipe-space-delete-gestures.md`

**Interfaces:**
- Consumes: commit `804f32a67ec337d5467568dfba6f67bab3068741`.
- Produces: `MainKeyboardView.IvolSpaceSwipeState`, `handleIvolSpaceSwipe`, `LatinIME.ivolSwitchSubtype(int step)`, static `LatinIME.ivolNextSubtypeIndex(int currentIndex, int step, int count)`.

- [x] **Step 1: Add the six ported unit tests first**

Create `SpaceSwipeTest.java` from commit `804f32a`: tap below threshold, right swipe one-shot/swallow, left swipe, density threshold, non-space/other-pointer handling, and subtype wrap both directions.

- [x] **Step 2: Verify RED**

Run: `.\gradlew.bat testDebugUnitTest --tests com.android.inputmethod.latin.SpaceSwipeTest -q`
Expected: compilation or assertion failure because the space-swipe state and directional subtype API do not exist.

- [x] **Step 3: Port the minimal production change**

Apply the `MainKeyboardView.java` and `LatinIME.java` portions of `804f32a`. Do not reapply Gradle hunks already present. Keep voice handling before space swipe and PointerTracker after it.

- [x] **Step 4: Verify GREEN and the JVM suite**

Run: `.\gradlew.bat testDebugUnitTest -q`
Expected: all tests pass, including six `SpaceSwipeTest` cases.

- [x] **Step 5: Commit**

Commit the spec, plan, two production files, and `SpaceSwipeTest.java` with message `feat: port space-bar language swipe`.

### Task 2: Add the pure sentence deletion helper

**Files:**
- Modify: `app/src/main/java/com/android/inputmethod/latin/WordDeleteHelper.java`
- Modify: `app/src/test/java/com/android/inputmethod/latin/WordDeleteHelperTest.java`

**Interfaces:**
- Consumes: existing `WordDeleteHelper.getWordDeletionLength(CharSequence)`.
- Produces: `WordDeleteHelper.getSentenceDeletionLength(CharSequence)` for Task 3.

- [x] **Step 1: Add failing sentence-deletion tests**

Extend `WordDeleteHelperTest` with English, Russian, `.`, `!`, `?`, newline, closing quotes/brackets, empty/null, whitespace-only, cursor at sentence end, and 2048-character boundary cases. Assert deletion starts after the previous sentence boundary and includes separator whitespace through the cursor.

- [x] **Step 2: Verify RED**

Run: `.\gradlew.bat testDebugUnitTest --tests com.android.inputmethod.latin.WordDeleteHelperTest -q`
Expected: failure because `getSentenceDeletionLength` is missing.

- [x] **Step 3: Implement the pure sentence helper**

Add `getSentenceDeletionLength(CharSequence)` to `WordDeleteHelper`. Scan backward for sentence terminators and return the deletion length defined by the spec.

- [x] **Step 4: Verify and refactor the pure helper**

Run the focused `WordDeleteHelperTest` again and refactor only if the test output reveals duplicated boundary logic. Keep this task limited to `WordDeleteHelper` and its test; `Constants` and `InputLogic` event routing belong to Task 3.

- [x] **Step 5: Verify GREEN and build**

Run: `.\gradlew.bat testDebugUnitTest assembleDebug -q`
Expected: all JVM tests pass and the app compiles.

- [x] **Step 6: Commit**

Commit with message `feat: add sentence swipe deletion helper`.

### Task 3: Implement the Delete directional gesture in PointerTracker

**Files:**
- Modify: `app/src/main/java/com/android/inputmethod/latin/common/Constants.java`
- Modify: `app/src/main/java/com/android/inputmethod/latin/inputlogic/InputLogic.java`
- Modify: `app/src/main/java/com/android/inputmethod/keyboard/PointerTracker.java`
- Modify: `app/src/androidTest/java/com/android/inputmethod/latin/ivol/SwipeTypingTest.kt`

**Interfaces:**
- Consumes: `WordDeleteHelper.getSentenceDeletionLength(CharSequence)` from Task 2.
- Produces: `Constants.CODE_DELETE_WORD_SWIPE = -16`, `Constants.CODE_DELETE_SENTENCE_SWIPE = -17`, Delete gesture state in `PointerTracker`, and instrumented tests `deleteSwipeDeletesWordThenSentence` and `deleteTapStillDeletesOneCharacter`.

- [x] **Step 1: Add failing live gesture tests**

Add a helper that presses Delete, moves left by 25% of key width, asserts the word is gone, continues left by one key width, asserts the sentence is gone, then releases and asserts no extra character was deleted. Add a tap test proving one-character deletion remains unchanged.

- [x] **Step 2: Verify RED on MuMu**

Build/install the test APK and run:
`adb -s 127.0.0.1:16384 shell am instrument -w -e class com.android.inputmethod.latin.ivol.SwipeTypingTest#deleteSwipeDeletesWordThenSentence pro.ivol.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner`
Expected: swipe leaves text unchanged or deletes only one character.

- [x] **Step 3: Add the Delete swipe events and input routing**

Add `CODE_DELETE_WORD_SWIPE = -16` and `CODE_DELETE_SENTENCE_SWIPE = -17` to `Constants` with printable-code names. In `InputLogic`, route both events through one unthrottled swipe-deletion method that preserves the existing composing/selection safeguards, uses `MAX_SENTENCE_LOOKBEHIND = 2048` for sentence deletion, calls `WordDeleteHelper.getSentenceDeletionLength`, updates stats and suggestions, and does not apply repeat throttling.

- [x] **Step 4: Implement the minimal PointerTracker state**

Arm Delete on DOWN. Intercept MOVE before the disabled/slide-off checks. At 25% key width emit `CODE_DELETE_WORD_SWIPE` and suppress ordinary Delete. At 125% total displacement emit `CODE_DELETE_SENTENCE_SWIPE`. Cancel deliberate rightward swipes. Leave tap and held-repeat paths unchanged.

- [x] **Step 5: Verify GREEN and regressions**

Run both new tests plus `holdDeleteRemovesWholeWords` on MuMu, then `.\gradlew.bat testDebugUnitTest -q`.
Expected: all pass.

- [x] **Step 6: Commit**

Commit with message `feat: add delete swipe word and sentence gestures`.

### Task 4: Implement language-key hold plus directional swipe

**Files:**
- Modify: `app/src/main/java/com/android/inputmethod/latin/common/Constants.java`
- Modify: `app/src/main/java/com/android/inputmethod/keyboard/PointerTracker.java`
- Modify: `app/src/main/java/com/android/inputmethod/latin/LatinIME.java`
- Modify: `app/src/androidTest/java/com/android/inputmethod/latin/ivol/SwipeTypingTest.kt`
- Modify: `app/src/test/java/com/android/inputmethod/keyboard/PointerTrackerLongPressTest.java`

  Added after the file list was found to pin the old long-press contract (tracking disabled and
  immediate switch on long press). Step 3 changes that contract, so the two language-key JVM cases
  must assert arming and a deferred switch on key-up.

**Interfaces:**
- Consumes: `LatinIME.ivolSwitchSubtype(int step)` from Task 1.
- Produces: `Constants.CUSTOM_CODE_LANGUAGE_SWIPE_PREVIOUS = 2`, `Constants.CUSTOM_CODE_LANGUAGE_SWIPE_NEXT = 3`, armed language state in `PointerTracker`, and instrumented tests `languageKeyHoldSwipeChangesLanguageDirectionally` and `languageKeyHoldReleaseStillSwitchesNext`.

- [x] **Step 1: Add failing live gesture tests**

Add tests that hold the language key past the long-press timeout, swipe left or right across 25% key width, and assert the enabled subtype moves previous or next without text input. Add a hold-release test asserting next-language behavior remains.

- [x] **Step 2: Verify RED on MuMu**

Run the two new methods with `am instrument`.
Expected: directional swipe does not change language or the tracker cancels before movement.

- [x] **Step 3: Implement the minimal language gesture state**

On language-key long press, arm the tracker without removing it. On threshold, emit the matching custom request once and cancel tracking. On release without swipe, preserve the existing next-language switch. Handle the two custom requests in `LatinIME.onCustomRequest` via `ivolSwitchSubtype(-1)` and `ivolSwitchSubtype(1)`.

- [x] **Step 4: Verify GREEN and full regressions**

Run the two new tests, both Delete gesture tests, held Delete, and the full `SwipeTypingTest` class on MuMu. Run `.\gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest -q`.
Expected: all pass.

- [x] **Step 5: Commit**

Commit with message `feat: add language key hold and swipe gestures`.

### Task 5: MuMu acceptance and live demonstration

**Files:**
- No tracked source changes.

**Interfaces:**
- Consumes: final HEAD from Task 4.

- [x] **Step 1: Fresh final verification**

Run the JVM suite, build both APKs, install on MuMu, select IVOL, and run the full instrumented class.

- [x] **Step 2: Demonstrate both gesture families live**

Show space-bar left/right language changes, language-key hold plus left/right swipe, Delete word-to-sentence expansion, ordinary Delete tap, and held Delete. Capture screenshots of the resulting keyboard and editor state.

  Covered by the instrumented suite against the real IME on MuMu: `spaceBarSwipeChangesLanguageDirectionally`,
  `languageKeyHoldSwipeChangesLanguageDirectionally`, `languageKeyHoldReleaseStillSwitchesNext`,
  `languageKeyHoldDriftDoesNotTypeNeighbor`, `deleteSwipeDeletesWordThenSentence`,
  `deleteTapStillDeletesOneCharacter`, `deleteRightSwipeCancelsWithoutDeleteOrRepeat`, and
  `holdDeleteRemovesWholeWords`. Each captures a screenshot into the test app's files directory.

- [ ] **Step 3: Report completion**

Update Orca item #291 with the tested behavior and commit SHAs. Keep the worktree intact pending the owner's integration choice.
