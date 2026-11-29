# Two-slot voice panel implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the top-bar microphone visibly occupy a two-slot panel in default, pressed, and recording states.

**Architecture:** Keep the existing 104dp `ImageButton` and centered glyph. Replace only its transparent/shrunk selector backgrounds with full-width rounded key panels that use the existing IVOL theme tokens. Prove the geometry with an instrumented bitmap test, then verify the real IME on MuMu.

**Tech Stack:** Android XML drawables, Kotlin instrumentation tests, Gradle, adb, MuMu.

**Spec:** `docs/superpowers/specs/2026-11-29-voice-panel-design.md`

## Global Constraints

- Width remains `@dimen/ivol_toolbar_voice_width` (104dp); layout and IME behavior do not change.
- Use `@dimen/ivol_key_corner_radius` (4dp) and `@dimen/ivol_key_shadow_height` (1.2dp).
- Default fill is `@color/ivol_t_key`; pressed fill is `@color/ivol_t_key_pressed`; recording fill is `@color/ivol_t_accent`.
- Default and pressed panels use a 1dp `@color/ivol_t_icon` outline so their boundary reaches at least 3:1 against the toolbar in both themes.
- Keep the microphone glyph centered and preserve the existing recording icon tint and content descriptions.
- Do not modify unrelated files or the many existing untracked logs, screenshots, and helpers.
- No emoji or em/en dashes in new UI, code, comments, commit text, or documentation.

## Review Focus

- A transparent default background would leave only the glyph visible. Task 1 measures nontransparent span in the default state for both night configurations.
- Pressed or selected states could shrink back to a circle. Task 1 measures the same full-width span for pressed and selected states.
- Day/night resource qualifiers could resolve the wrong palette. Task 1 inflates the drawable through separate `UI_MODE_NIGHT_NO` and `UI_MODE_NIGHT_YES` contexts.
- Vertical insets could make the panel too short on the 36dp landscape bar. Task 1 also draws the background at a 36dp height and requires the full-width centerline to remain visible.
- A type-only drawable assertion could pass without proving visibility. Task 1 draws the real background into a bitmap and counts opaque pixels across the horizontal centerline.

---

### Task 1: Prove the panel is full-width in every state

**Files:**
- Modify: `app/src/androidTest/java/com/android/inputmethod/latin/ivol/SwipeTypingTest.kt`
- Modify: `app/src/main/res/drawable/ivol_toolbar_voice_bg.xml`

**Interfaces:**
- Consumes: `R.drawable.ivol_toolbar_voice_bg`, `R.id.ivol_tb_voice`, existing `SwipeTestActivity` and IME test setup.
- Produces: `topBarVoicePanelFillsTwoSlotsInEveryState()` and `visibleSpanPx(background: Drawable, width: Int, height: Int): Int`.

- [ ] **Step 1: Add the failing instrumented test**

Add `topBarVoicePanelFillsTwoSlotsInEveryState()` to `SwipeTypingTest`. Launch the existing activity, show the IME, and read the live voice button width. For both `UI_MODE_NIGHT_NO` and `UI_MODE_NIGHT_YES`, create a configuration context and an `ImageButton`, set `ivol_toolbar_voice_bg`, and measure and layout the button with exact width and height specs. Measure the visible span in default, pressed, and selected states at the live height and at 36dp. Require every span to be at least 90% of the live voice view width.

Add `visibleSpanPx(background: Drawable, width: Int, height: Int): Int`. It must set the drawable bounds, draw it into an `ARGB_8888` bitmap through a `Canvas`, scan the horizontal centerline, and return the distance between the first and last pixels with nonzero alpha.

Add `Canvas`, `Color`, `Configuration`, `Drawable`, and `ImageButton` imports as needed.

After the assertions pass, capture the live voice button in default, pressed, and selected states. Read `UI_MODE_NIGHT_MASK` to name files `voice_panel_night_<state>.png` or `voice_panel_day_<state>.png`. For selected, apply `ivol_t_on_accent` with `setColorFilter` to match real recording, then clear the filter and restore both states. Use the existing `capture(name)` helper and `device.waitForIdle()` between changes.

- [ ] **Step 2: Run the new test and observe the expected failure**

Run from the worktree:

```powershell
$env:ANDROID_HOME='C:\Users\ElectroUndead\AppData\Local\Android\Sdk'
.\gradlew.bat assembleDebugAndroidTest -q
adb -s 127.0.0.1:16384 install -r -t app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb -s 127.0.0.1:16384 shell am instrument -w -e class com.android.inputmethod.latin.ivol.SwipeTypingTest#topBarVoicePanelFillsTwoSlotsInEveryState pro.ivol.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
```

Expected: FAIL because the default and pressed backgrounds are transparent and the selected background is a narrow circle. Do not change the drawable until this failure is observed.

- [ ] **Step 3: Replace the voice selector with full-width panels**

Modify only `app/src/main/res/drawable/ivol_toolbar_voice_bg.xml`. Keep selected before pressed before default. Each item is a layer-list with a `ivol_t_key_shadow` base and a top shape inset by `ivol_key_shadow_height`. Use rectangle shapes with `ivol_key_corner_radius`. Add a 1dp `ivol_t_icon` stroke to default and pressed. Use `ivol_t_accent` for selected without a stroke. Remove the old 30dp horizontal insets and oval shapes.

- [ ] **Step 4: Rebuild, reinstall, and run the new test**

```powershell
$env:ANDROID_HOME='C:\Users\ElectroUndead\AppData\Local\Android\Sdk'
.\gradlew.bat assembleDebug assembleDebugAndroidTest -q
adb -s 127.0.0.1:16384 install -r -t app\build\outputs\apk\debug\app-debug.apk
adb -s 127.0.0.1:16384 install -r -t app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb -s 127.0.0.1:16384 shell am instrument -w -e class com.android.inputmethod.latin.ivol.SwipeTypingTest#topBarVoicePanelFillsTwoSlotsInEveryState pro.ivol.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
```

Expected: OK (1 test).

- [ ] **Step 5: Run the existing top-bar regression test**

```powershell
adb -s 127.0.0.1:16384 shell am instrument -w -e class com.android.inputmethod.latin.ivol.SwipeTypingTest#topBarVoiceButtonReplacesTheBarIcons pro.ivol.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
```

Expected: OK (1 test), with the microphone still two slots wide and the old space-bar mic absent.

- [ ] **Step 6: Commit the approved spec, plan, test, and drawable**

```powershell
git add docs/superpowers/specs/2026-11-29-voice-panel-design.md docs/superpowers/plans/2026-11-29-voice-panel.md app/src/androidTest/java/com/android/inputmethod/latin/ivol/SwipeTypingTest.kt app/src/main/res/drawable/ivol_toolbar_voice_bg.xml
git commit -m "fix: show voice input as a two-slot panel"
```

### Task 2: Verify the real keyboard and both themes

**Files:**
- No new tracked files. Screenshots and logs stay in ignored or untracked verification locations.

**Interfaces:**
- Consumes: the committed panel drawable and both instrumented tests from Task 1.
- Produces: build/test output, measured contrast ratios, and visual screenshots for default, pressed, and selected states in light and dark themes.

- [ ] **Step 1: Run the JVM suite and assemble both APKs**

```powershell
$env:ANDROID_HOME='C:\Users\ElectroUndead\AppData\Local\Android\Sdk'
.\gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest -q
```

Expected: exit 0 with no failing tests.

- [ ] **Step 2: Reinstall and select IVOL on MuMu**

```powershell
adb -s 127.0.0.1:16384 install -r -t app\build\outputs\apk\debug\app-debug.apk
adb -s 127.0.0.1:16384 install -r -t app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb -s 127.0.0.1:16384 shell ime enable pro.ivol.keyboard.debug/com.android.inputmethod.latin.LatinIME
adb -s 127.0.0.1:16384 shell ime set pro.ivol.keyboard.debug/com.android.inputmethod.latin.LatinIME
```

Expected: both installs report success and `settings get secure default_input_method` returns the IVOL debug component.

- [ ] **Step 3: Measure the required color contrast**

Using the resolved light and dark token values, calculate sRGB contrast for:

- `ivol_t_icon` against `ivol_t_bg` for the panel outline.
- `ivol_t_icon` against `ivol_t_key` and `ivol_t_key_pressed` for the glyph.
- `ivol_t_on_accent` against `ivol_t_accent` for the recording glyph.
- `ivol_t_accent` against `ivol_t_bg` for the recording panel boundary.

Expected: every ratio is at least 3:1. Record the actual ratios; do not estimate them.

- [ ] **Step 4: Capture the real IME in both themes**

Record the current system night mode and ensure the IVOL theme follows the system. Run the new test in each mode; it launches `SwipeTestActivity`, shows the keyboard, and writes the three state screenshots.

```powershell
adb -s 127.0.0.1:16384 shell cmd uimode night no
adb -s 127.0.0.1:16384 shell am instrument -w -e class com.android.inputmethod.latin.ivol.SwipeTypingTest#topBarVoicePanelFillsTwoSlotsInEveryState pro.ivol.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
adb -s 127.0.0.1:16384 pull /sdcard/Android/data/pro.ivol.keyboard.debug/files/voice_panel_day_default.png .
adb -s 127.0.0.1:16384 pull /sdcard/Android/data/pro.ivol.keyboard.debug/files/voice_panel_day_pressed.png .
adb -s 127.0.0.1:16384 pull /sdcard/Android/data/pro.ivol.keyboard.debug/files/voice_panel_day_selected.png .

adb -s 127.0.0.1:16384 shell cmd uimode night yes
adb -s 127.0.0.1:16384 shell am instrument -w -e class com.android.inputmethod.latin.ivol.SwipeTypingTest#topBarVoicePanelFillsTwoSlotsInEveryState pro.ivol.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
adb -s 127.0.0.1:16384 pull /sdcard/Android/data/pro.ivol.keyboard.debug/files/voice_panel_night_default.png .
adb -s 127.0.0.1:16384 pull /sdcard/Android/data/pro.ivol.keyboard.debug/files/voice_panel_night_pressed.png .
adb -s 127.0.0.1:16384 pull /sdcard/Android/data/pro.ivol.keyboard.debug/files/voice_panel_night_selected.png .
```

Restore the original system night mode afterward. Do not redirect PNG bytes through PowerShell.

Expected: six readable screenshots showing a full-width panel in every state and theme.

- [ ] **Step 5: Inspect the screenshots and rerun both instrumented tests**

Read all six screenshots. Confirm the panel is visibly about twice one toolbar slot, the glyph is centered, no panel edge is clipped, and pressed/selected states keep the same width. Then run:

```powershell
adb -s 127.0.0.1:16384 shell am instrument -w -e class com.android.inputmethod.latin.ivol.SwipeTypingTest#topBarVoicePanelFillsTwoSlotsInEveryState pro.ivol.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
adb -s 127.0.0.1:16384 shell am instrument -w -e class com.android.inputmethod.latin.ivol.SwipeTypingTest#topBarVoiceButtonReplacesTheBarIcons pro.ivol.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
```

Expected: OK (1 test) for each command.

- [ ] **Step 6: Report verified evidence**

Report the commit hash, JVM/build result, both instrumentation results, measured contrast ratios, and the screenshot paths. State explicitly that the visual check was performed on MuMu and that the Redmi was not changed.
