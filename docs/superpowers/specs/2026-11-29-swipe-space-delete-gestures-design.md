# Space and Delete Swipe Gestures Design

## Intent

Bring the existing space-bar language swipe into the current build and add the owner-approved Delete swipe: left deletes the current word, continuing left deletes the sentence before the cursor. Preserve ordinary taps and held Delete behavior.

## Goals

- Space bar: swipe left or right changes to the previous or next enabled language once per gesture.
- Language key: hold and release still selects the next language. Hold plus swipe left selects the previous language, hold plus swipe right selects the next language.
- Delete: a left swipe first deletes the word before the cursor, then a continued left swipe deletes the sentence before the cursor.
- Both gestures work on MuMu and have automated coverage.
- Held Delete keeps deleting whole words at the existing repeat interval.

## Non-goals

- No visual redesign, settings, voice-panel changes, or changes to unrelated toolbar work.
- No change to space-bar tap or long-press picker behavior.
- No physical Redmi work.
- No merge or push without the owner's integration choice.

## Constraints

- Work only in the existing `ElectroUndead/smart-swipe-gboard-yandex` worktree.
- Reuse enabled-subtype selection from `LatinIME`.
- Use existing key, text, and custom-request pipelines where possible.
- No emoji or em/en dashes in code, comments, docs, or commit messages.
- Keep `a79afe5` and all unrelated untracked files untouched.

## Approaches

### Chosen: port the space swipe and add a PointerTracker key-gesture state

Port commit `804f32a` for the space bar. Add a small directional state in `PointerTracker` for Delete and language-key gestures. It intercepts movement before normal slide-off cancellation, emits the existing key event pipeline for Delete, and uses custom requests for directional language changes.

This keeps key timing and cancellation in one place and preserves normal key behavior. It costs changes in core input code, so the plan requires pure helper tests plus real instrumented gestures.

### Rejected: intercept everything in MainKeyboardView

This would isolate IVOL code but duplicate key detection and long-press timing, and could conflict with PointerTracker and voice handling.

### Rejected: reuse only the space-swipe handler for all keys

The space handler assumes the space key and a view-level resources/density path. Delete and language gestures need long-press and repeat interaction, so extending that handler would make it less coherent.

## Decisions

- Space swipe uses the proven `804f32a` behavior: threshold `max(spaceWidth / 5, 32dp)`, one switch, haptic feedback, swallow through UP.
- Language-key horizontal threshold is 25% of the key width. One gesture emits at most one language change.
- Delete word threshold is 25% of the Delete key width. Sentence threshold is one Delete key width further left.
- Any deliberate Delete swipe cancels the ordinary Delete on release. A tap or hold without horizontal movement keeps existing behavior.
- Sentence deletion scans backward for `.`, `!`, `?`, or newline that ends an earlier sentence. Closing quotes or brackets and trailing whitespace at the cursor do not count as an earlier boundary. It deletes from after that boundary through the cursor, including separator whitespace. Lookbehind is 2048 characters.
- Selection and composition use the existing InputLogic deletion safeguards.

## Verification

- Port the six `SpaceSwipeTest` unit tests.
- Add pure sentence-deletion tests for English, Russian, punctuation, newlines, empty input, and long text.
- Add instrumented MuMu tests for space swipe, language-key hold plus swipe in both directions, Delete word-to-sentence expansion, ordinary Delete tap, and held Delete regression.
- Run the JVM suite, build both APKs, install on MuMu, and inspect the live keyboard during each gesture.
