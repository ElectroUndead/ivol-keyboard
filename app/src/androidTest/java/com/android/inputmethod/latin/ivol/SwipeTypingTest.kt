/*
 * IVOL: instrumented swipe typing check.
 *
 * Why this exists: a glide gesture cannot be injected with `adb shell input`
 * (`input motionevent` is missing on Android 10/MIUI and `sendevent` is denied by
 * SELinux), and a build without root has no other way in. UiAutomation inside the
 * instrumentation process can inject the multi-point path, so this test swipes a
 * real word across the real IME and reads back what got committed.
 *
 * Prerequisites (one time, on the emulator/device):
 *   adb shell ime enable <package>/com.android.inputmethod.latin.LatinIME
 *   adb shell ime set    <package>/com.android.inputmethod.latin.LatinIME
 *
 * Run:
 *   ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.android.inputmethod.latin.ivol.SwipeTypingTest
 */

package com.android.inputmethod.latin.ivol

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.ImageButton
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.inputmethod.keyboard.Key
import com.android.inputmethod.keyboard.Keyboard
import com.android.inputmethod.keyboard.KeyboardSwitcher
import com.android.inputmethod.keyboard.KeyboardView
import com.android.inputmethod.latin.common.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class SwipeTypingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val targetContext = instrumentation.targetContext

    /**
     * Glides a short word list and reports what the decoder commits. The assertion
     * only proves the harness works end to end; recognition quality is logged as a
     * top-1 score so a regression shows up as a number, not as a flaky red test.
     */
    @Test
    fun glideTypingCommitsWords() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            val (keyboard, offset) = waitForKeyboard(scenario)
            Log.d(TAG, "offset=${offset[0]},${offset[1]}")

            // The IME keeps whichever subtype the device uses, so a Russian phone lays out
            // Cyrillic keys and an English word list cannot even be found on the layout.
            val words = if (keyboard.sortedKeys.any { it.label?.equals("h", true) == true }) {
                WORDS_LATIN
            } else {
                WORDS_CYRILLIC
            }
            Log.d(TAG, "swiping ${words.size} words on the current layout")

            val committed = words.map { word ->
                clearField(scenario)
                // The keyboard slides up after it is attached, so an offset captured once can
                // be a few hundred pixels off by the time a word is swiped and every injected
                // point then misses its key. Re-read it after the animation settles.
                val at = stableKeyboardOffset()
                val points = word.map { label ->
                    val key = findKey(keyboard, label.toString())
                    Point(at[0] + key.x + key.width / 2, at[1] + key.y + key.height / 2)
                }
                swipeAlong(points, at)
                device.waitForIdle()
                Thread.sleep(COMMIT_SETTLE_MS)
                readField(scenario).also { Log.d(TAG, "glide \"$word\" -> \"$it\"") }
            }
            capture("after_swipes.png")

            val hits = words.zip(committed).count { (word, typed) ->
                typed.equals(word, ignoreCase = true)
            }
            Log.d(TAG, "top-1 $hits/${words.size}: " + words.zip(committed)
                    .joinToString { "${it.first}->${it.second}" })
            assertTrue(
                "glide injection committed nothing at all: $committed",
                committed.any { it.isNotBlank() }
            )
        }
    }

    /**
     * Holds the Delete key down and checks that whole words disappear instead of single
     * characters.
     *
     * The key repeat is not injected: the DOWN event starts the keyboard's own repeat timer, the
     * test just keeps the finger down long enough for it to fire, so the code path under test is
     * the one a real finger exercises.
     */
    @Test
    fun holdDeleteRemovesWholeWords() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            val (keyboard, _) = waitForKeyboard(scenario)
            val deleteKey = keyboard.sortedKeys.firstOrNull { it.code == Constants.CODE_DELETE }
                ?: throw AssertionError("no Delete key on the current layout")

            scenario.onActivity { activity ->
                activity.editText.setText(FIELD_BEFORE_HOLD)
                activity.editText.setSelection(activity.editText.text.length)
            }
            device.waitForIdle()
            Thread.sleep(CLEAR_SETTLE_MS)

            val at = stableKeyboardOffset()
            holdKey(deleteKey, at, HOLD_MS)
            device.waitForIdle()
            Thread.sleep(COMMIT_SETTLE_MS)

            val remaining = readField(scenario)
            capture("after_hold_delete.png")
            Log.d(TAG, "hold delete: \"$FIELD_BEFORE_HOLD\" -> \"$remaining\"")
            // Refusing the field to be empty in one shot would mean a single repeat deletes the
            // word twice, so both a one-word and a two-word result are accepted; what matters is
            // that no partial word ("hello worl") is left behind.
            assertTrue(
                "held Delete left a partial word: \"$remaining\"",
                remaining.isEmpty() || remaining == "hello"
            )
        }
    }

    /**
     * Drags left from Delete across both gesture thresholds, sampling the editor after each one.
     * The MOVEs are dispatched individually instead of as one dense glide so a word-level delete
     * can be observed before the sentence-level delete fires.
     */
    @Test
    fun deleteSwipeDeletesWordThenSentence() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            val (keyboard, _) = waitForKeyboard(scenario)
            val deleteKey = keyboard.sortedKeys.firstOrNull { it.code == Constants.CODE_DELETE }
                ?: throw AssertionError("no Delete key on the current layout")

            scenario.onActivity { activity ->
                activity.editText.setText(FIELD_BEFORE_DELETE_SWIPE)
                activity.editText.setSelection(activity.editText.text.length)
            }
            device.waitForIdle()
            Thread.sleep(CLEAR_SETTLE_MS)

            val at = stableKeyboardOffset()
            val start = Point(at[0] + deleteKey.x + deleteKey.width / 2,
                    at[1] + deleteKey.y + deleteKey.height / 2)
            val wordX = start.x - (deleteKey.width * 0.30f).toInt()
            val sentenceX = start.x - (deleteKey.width * 1.30f).toInt()
            val downTime = SystemClock.uptimeMillis()
            var eventTime = downTime
            try {
                dispatch(MotionEvent.ACTION_DOWN, start, at, downTime, downTime)
                for (x in start.x - DELETE_SWIPE_STEP_PX downTo wordX step DELETE_SWIPE_STEP_PX) {
                    eventTime += FRAME_MS
                    dispatch(MotionEvent.ACTION_MOVE, Point(x, start.y), at, downTime, eventTime)
                }
                eventTime += FRAME_MS
                dispatch(MotionEvent.ACTION_MOVE, Point(wordX, start.y), at, downTime, eventTime)
                // Reading straight after the main-thread dispatch keeps the finger down well
                // inside the key-repeat start timeout, so no held-Delete repeat can mask the
                // word-level result.
                val afterWord = readField(scenario)
                Log.d(TAG, "delete word swipe: \"$FIELD_BEFORE_DELETE_SWIPE\" -> \"$afterWord\"")
                assertEquals("word swipe did not remove the last word",
                        FIELD_AFTER_DELETE_WORD, afterWord)

                for (x in wordX - DELETE_SWIPE_STEP_PX downTo sentenceX step DELETE_SWIPE_STEP_PX) {
                    eventTime += FRAME_MS
                    dispatch(MotionEvent.ACTION_MOVE, Point(x, start.y), at, downTime, eventTime)
                }
                eventTime += FRAME_MS
                dispatch(MotionEvent.ACTION_MOVE, Point(sentenceX, start.y), at, downTime,
                        eventTime)
                val afterSentence = readField(scenario)
                Log.d(TAG, "delete sentence swipe: \"$afterWord\" -> \"$afterSentence\"")
                assertEquals("sentence swipe did not remove the current sentence",
                        FIELD_AFTER_DELETE_SENTENCE, afterSentence)
            } finally {
                dispatch(MotionEvent.ACTION_UP, Point(sentenceX, start.y), at, downTime,
                        eventTime + FRAME_MS)
            }

            device.waitForIdle()
            Thread.sleep(COMMIT_SETTLE_MS)
            val afterRelease = readField(scenario)
            capture("after_delete_swipe.png")
            Log.d(TAG, "delete swipe release left \"$afterRelease\"")
            assertEquals("releasing the swipe deleted an extra character",
                    FIELD_AFTER_DELETE_SENTENCE, afterRelease)
        }
    }

    /** A plain Delete tap must still remove exactly one character. */
    @Test
    fun deleteTapStillDeletesOneCharacter() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            val (keyboard, _) = waitForKeyboard(scenario)
            val deleteKey = keyboard.sortedKeys.firstOrNull { it.code == Constants.CODE_DELETE }
                ?: throw AssertionError("no Delete key on the current layout")

            scenario.onActivity { activity ->
                activity.editText.setText(FIELD_BEFORE_DELETE_TAP)
                activity.editText.setSelection(activity.editText.text.length)
            }
            device.waitForIdle()
            Thread.sleep(CLEAR_SETTLE_MS)

            val at = stableKeyboardOffset()
            val point = Point(at[0] + deleteKey.x + deleteKey.width / 2,
                    at[1] + deleteKey.y + deleteKey.height / 2)
            val downTime = SystemClock.uptimeMillis()
            dispatch(MotionEvent.ACTION_DOWN, point, at, downTime, downTime)
            dispatch(MotionEvent.ACTION_UP, point, at, downTime,
                    SystemClock.uptimeMillis())

            device.waitForIdle()
            Thread.sleep(COMMIT_SETTLE_MS)
            val remaining = readField(scenario)
            capture("after_delete_tap.png")
            Log.d(TAG, "delete tap: \"$FIELD_BEFORE_DELETE_TAP\" -> \"$remaining\"")
            assertEquals("Delete tap no longer removes one character",
                    FIELD_AFTER_DELETE_TAP, remaining)
        }
    }

    /**
     * A deliberate rightward swipe on Delete must cancel the whole gesture: no character on UP and
     * no held-key word deletion from the repeat timer that DOWN started. The finger stays down past
     * the repeat-start delay so a timer that was left running cannot hide behind a quick release.
     */
    @Test
    fun deleteRightSwipeCancelsWithoutDeleteOrRepeat() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            val (keyboard, _) = waitForKeyboard(scenario)
            val deleteKey = keyboard.sortedKeys.firstOrNull { it.code == Constants.CODE_DELETE }
                ?: throw AssertionError("no Delete key on the current layout")

            scenario.onActivity { activity ->
                activity.editText.setText(FIELD_BEFORE_RIGHT_SWIPE)
                activity.editText.setSelection(activity.editText.text.length)
            }
            device.waitForIdle()
            Thread.sleep(CLEAR_SETTLE_MS)

            val at = stableKeyboardOffset()
            val start = Point(at[0] + deleteKey.x + deleteKey.width / 2,
                    at[1] + deleteKey.y + deleteKey.height / 2)
            val rightX = start.x + (deleteKey.width * 0.30f).toInt()
            val downTime = SystemClock.uptimeMillis()
            var eventTime = downTime
            try {
                dispatch(MotionEvent.ACTION_DOWN, start, at, downTime, downTime)
                eventTime += FRAME_MS
                dispatch(MotionEvent.ACTION_MOVE, Point(rightX, start.y), at, downTime, eventTime)
                // Hold longer than the Delete repeat-start timeout while the finger is still down.
                Thread.sleep(HOLD_MS)
            } finally {
                dispatch(MotionEvent.ACTION_UP, Point(rightX, start.y), at, downTime,
                        SystemClock.uptimeMillis())
            }

            device.waitForIdle()
            Thread.sleep(COMMIT_SETTLE_MS)
            val remaining = readField(scenario)
            capture("after_delete_right_swipe.png")
            Log.d(TAG, "rightward Delete swipe left \"$remaining\"")
            assertEquals("rightward Delete swipe deleted text",
                    FIELD_BEFORE_RIGHT_SWIPE, remaining)
        }
    }

    /**
     * Holds the language key past the long press timeout, then swipes left or right. With three
     * languages enabled the two directions land on different subtypes, so the assertion proves
     * the swipe direction is honored instead of merely cycling to the next language.
     */
    @Test
    fun languageKeyHoldSwipeChangesLanguageDirectionally() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            waitForKeyboard(scenario)
            val savedLanguages = prepareThreeLanguages()
            try {
                waitForKeyboard(scenario)
                scenario.onActivity { activity ->
                    activity.editText.setText(FIELD_BEFORE_LANGUAGE_SWIPE)
                    activity.editText.setSelection(activity.editText.text.length)
                }
                device.waitForIdle()
                Thread.sleep(CLEAR_SETTLE_MS)

                holdLanguageAndSwipe(scenario, -1)
                Log.d(TAG, "language hold swipe left -> ${currentLocale()}")
                waitForLocale(LOCALE_PREVIOUS)

                selectMiddleLanguage()
                showKeyboard(scenario)
                waitForKeyboard(scenario)
                holdLanguageAndSwipe(scenario, 1)
                Log.d(TAG, "language hold swipe right -> ${currentLocale()}")
                waitForLocale(LOCALE_NEXT)

                val remaining = readField(scenario)
                capture("after_language_swipe.png")
                assertEquals("language swipe typed text", FIELD_BEFORE_LANGUAGE_SWIPE, remaining)
            } finally {
                restoreLanguages(savedLanguages)
            }
        }
    }

    /** Releasing a held language key without swiping must still switch to the next language. */
    @Test
    fun languageKeyHoldReleaseStillSwitchesNext() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            waitForKeyboard(scenario)
            val savedLanguages = prepareThreeLanguages()
            try {
                waitForKeyboard(scenario)
                holdLanguageKeyThenRelease(scenario)
                Log.d(TAG, "language hold release -> ${currentLocale()}")
                waitForLocale(LOCALE_NEXT)
                capture("after_language_hold_release.png")
            } finally {
                restoreLanguages(savedLanguages)
            }
        }
    }

    /**
     * While the language gesture is armed, a vertical drift onto a neighbor must not drag to that
     * key and type it on release. With no horizontal swipe the hold-release path still selects the
     * next language, so both the editor text and the resulting subtype are asserted.
     */
    @Test
    fun languageKeyHoldDriftDoesNotTypeNeighbor() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            waitForKeyboard(scenario)
            val savedLanguages = prepareThreeLanguages()
            try {
                waitForKeyboard(scenario)
                scenario.onActivity { activity ->
                    activity.editText.setText(FIELD_BEFORE_LANGUAGE_SWIPE)
                    activity.editText.setSelection(activity.editText.text.length)
                }
                device.waitForIdle()
                Thread.sleep(CLEAR_SETTLE_MS)

                holdLanguageAndDriftToNeighbor(scenario)
                val remaining = readFieldRaw(scenario)
                Log.d(TAG, "language hold drift text: \"$remaining\"")
                Log.d(TAG, "language hold drift -> ${currentLocale()}")
                capture("after_language_drift.png")
                assertEquals("drifting off the language key typed a character",
                        FIELD_BEFORE_LANGUAGE_SWIPE, remaining)
                waitForLocale(LOCALE_NEXT)
            } finally {
                restoreLanguages(savedLanguages)
            }
        }
    }

    /**
     * Real IME coverage for the space-bar swipe. A horizontal swipe past the threshold changes the
     * selected subtype in the swipe direction and swallows the space, so the editor keeps its text.
     */
    @Test
    fun spaceBarSwipeChangesLanguageDirectionally() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            waitForKeyboard(scenario)
            val savedLanguages = prepareThreeLanguages()
            try {
                waitForKeyboard(scenario)
                scenario.onActivity { activity ->
                    activity.editText.setText(FIELD_BEFORE_LANGUAGE_SWIPE)
                    activity.editText.setSelection(activity.editText.text.length)
                }
                device.waitForIdle()
                Thread.sleep(CLEAR_SETTLE_MS)

                swipeSpace(scenario, -1)
                Log.d(TAG, "space swipe left -> ${currentLocale()}")
                waitForLocale(LOCALE_PREVIOUS)
                assertEquals("left space swipe inserted a space",
                        FIELD_BEFORE_LANGUAGE_SWIPE, readFieldRaw(scenario))

                selectMiddleLanguage()
                showKeyboard(scenario)
                waitForKeyboard(scenario)
                swipeSpace(scenario, 1)
                Log.d(TAG, "space swipe right -> ${currentLocale()}")
                waitForLocale(LOCALE_NEXT)
                assertEquals("right space swipe inserted a space",
                        FIELD_BEFORE_LANGUAGE_SWIPE, readFieldRaw(scenario))

                capture("after_space_swipe.png")
            } finally {
                restoreLanguages(savedLanguages)
            }
        }
    }

    /**
     * The top bar must carry one two-slot mic, the settings and emoji slots must be gone and
     * so must the old mic next to the space bar, because the space bar was widened by it.
     *
     * These are layout-only assertions: no model, no microphone, no permission dialog runs.
     */
    @Test
    fun topBarVoiceButtonReplacesTheBarIcons() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            val (keyboard, _) = waitForKeyboard(scenario)

            val oldMic = keyboard.getKey(Constants.CODE_SHORTCUT)
            Log.d(TAG, "old mic key next to the space bar: " +
                    (oldMic?.let { "${it.x}..${it.x + it.width}" } ?: "gone"))
            assertTrue("the mic next to the space bar is still on the keyboard", oldMic == null)

            val space = keyboard.getKey(Constants.CODE_SPACE)
                ?: throw AssertionError("no space bar on the current layout")
            val share = space.width.toFloat() / keyboard.mOccupiedWidth
            Log.d(TAG, "space bar share of the row: " + String.format("%.3f", share))
            assertTrue("the space bar did not get wider: $share", share in 0.40f..0.46f)

            var seen = false
            var voiceWidth = 0
            var oneSlot = 0
            val barDescriptions = mutableListOf<String>()
            instrumentation.runOnMainSync {
                val ime = ClipboardHistory.ime ?: return@runOnMainSync
                val decor = ime.window?.window?.decorView ?: return@runOnMainSync
                val voice = decor.findViewById<View>(com.android.inputmethod.latin.R.id.ivol_tb_voice)
                val logo = decor.findViewById<View>(com.android.inputmethod.latin.R.id.ivol_tb_logo)
                if (voice != null && logo != null) {
                    seen = true
                    voiceWidth = voice.width
                    oneSlot = logo.width
                }
                val middle = decor.findViewById<ViewGroup>(
                        com.android.inputmethod.latin.R.id.ivol_tb_middle)
                if (middle != null) {
                    for (i in 0 until middle.childCount) {
                        barDescriptions += middle.getChildAt(i).contentDescription?.toString() ?: ""
                    }
                }
            }
            Log.d(TAG, "top bar mic width=${voiceWidth}px, one slot=${oneSlot}px, " +
                    "middle row=$barDescriptions")
            assertTrue("no mic button in the top bar", seen)
            assertTrue(
                "the top-bar mic is not two slots wide: $voiceWidth vs $oneSlot",
                oneSlot > 0 && voiceWidth >= oneSlot * 3 / 2
            )
            assertTrue(
                "the settings slot is still in the bar: $barDescriptions",
                barDescriptions.none { it.equals("Settings", ignoreCase = true) }
            )
            assertTrue(
                "the emoji slot is still in the bar: $barDescriptions",
                barDescriptions.none { it.equals("Emoji", ignoreCase = true) }
            )

            // Emoji left the top bar, so it must be reachable from the symbols page instead.
            // Parsing that layout in the real IME is also the proof that the new key works.
            instrumentation.runOnMainSync { KeyboardSwitcher.getInstance()?.setSymbolsKeyboard() }
            var emojiKey: Key? = null
            val deadline = System.currentTimeMillis() + KEYBOARD_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline) {
                emojiKey = KeyboardSwitcher.getInstance()?.keyboard
                        ?.getKey(Constants.CODE_EMOJI)
                if (emojiKey != null) break
                Thread.sleep(POLL_MS)
            }
            instrumentation.runOnMainSync { KeyboardSwitcher.getInstance()?.setAlphabetKeyboard() }
            Log.d(TAG, "emoji key on the symbols page: " +
                    (emojiKey?.let { "${it.x}..${it.x + it.width}" } ?: "missing"))
            assertTrue("emoji is not reachable from the symbols page", emojiKey != null)
        }
    }

    /**
     * The voice control must read as a two-slot panel, not as a floating glyph. Inflate the real
     * selector under both night configurations, draw it into a bitmap and count opaque pixels:
     * a transparent default or a shrunken recording circle would leave most of the button empty.
     */
    @Test
    fun topBarVoicePanelFillsTwoSlotsInEveryState() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            waitForKeyboard(scenario)

            var liveWidth = 0
            var liveHeight = 0
            var nightMode = Configuration.UI_MODE_NIGHT_UNDEFINED
            var decor: View? = null
            var voice: ImageButton? = null
            instrumentation.runOnMainSync {
                val ime = ClipboardHistory.ime ?: return@runOnMainSync
                decor = ime.window?.window?.decorView ?: return@runOnMainSync
                val bar = decor ?: return@runOnMainSync
                voice = bar.findViewById<ImageButton>(
                    com.android.inputmethod.latin.R.id.ivol_tb_voice)
                liveWidth = voice?.width ?: 0
                liveHeight = voice?.height ?: 0
                nightMode = bar.context.resources.configuration.uiMode and
                        Configuration.UI_MODE_NIGHT_MASK
            }
            assertTrue("no live voice button in the top bar", liveWidth > 0 && liveHeight > 0)
            Log.d(TAG, "live voice button ${liveWidth}x${liveHeight}px, uiMode=$nightMode")

            val density = targetContext.resources.displayMetrics.density
            val shortHeight = Math.round(36 * density)
            val compactHeight = Math.round(24 * density)
            val heightPxList = listOf(liveHeight, shortHeight, compactHeight).distinct()
            Log.d(TAG, "panel heights px=$heightPxList dp=" +
                    heightPxList.map { String.format("%.1f", it / density) } +
                    " (live=${liveHeight}px, 36dp=$shortHeight, 24dp=$compactHeight)")
            assertTrue("compact height must be at least 2dp shorter than live height",
                liveHeight - compactHeight >= Math.round(2 * density))
            assertTrue("compact height must differ from the 36dp case",
                compactHeight != shortHeight)

            val states = listOf("default", "pressed", "selected")
            for (uiMode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                val configuration = Configuration(targetContext.resources.configuration)
                configuration.uiMode =
                    (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or uiMode
                val context = targetContext.createConfigurationContext(configuration)
                val theme = if (uiMode == Configuration.UI_MODE_NIGHT_YES) "night" else "day"
                val expectedFill = mapOf(
                    "default" to context.getColor(
                        com.android.inputmethod.latin.R.color.ivol_t_key),
                    "pressed" to context.getColor(
                        com.android.inputmethod.latin.R.color.ivol_t_key_pressed),
                    "selected" to context.getColor(
                        com.android.inputmethod.latin.R.color.ivol_t_accent)
                )

                for (heightPx in heightPxList) {
                    // A second button reproduces the MuMu setter coupling: clearing selected also
                    // clears pressed. A guard that assigns isPressed before isSelected would
                    // silently measure the default state on such a ROM.
                    val buttons = listOf(
                        ImageButton(context),
                        object : ImageButton(context) {
                            override fun setSelected(selected: Boolean) {
                                super.setSelected(selected)
                                if (!selected) super.setPressed(false)
                            }
                        }
                    )
                    for ((index, button) in buttons.withIndex()) {
                        val label = if (index == 0) "plain" else "coupled"
                        button.setBackgroundResource(
                            com.android.inputmethod.latin.R.drawable.ivol_toolbar_voice_bg)
                        button.measure(
                            View.MeasureSpec.makeMeasureSpec(liveWidth, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY)
                        )
                        button.layout(0, 0, button.measuredWidth, button.measuredHeight)
                        button.background.setBounds(
                            0, 0, button.measuredWidth, button.measuredHeight)

                        for (state in states) {
                            applyPanelState(button, state)
                            assertEquals("$label $theme $state pressed flag",
                                state == "pressed", button.isPressed)
                            assertEquals("$label $theme $state selected flag",
                                state == "selected", button.isSelected)
                            val span = visibleSpanPx(
                                button.background, button.measuredWidth, button.measuredHeight,
                                expectedFill[state]!!)
                            Log.d(TAG, "voice panel $label $theme h=${heightPx} $state " +
                                    "span=$span/$liveWidth")
                            assertTrue(
                                "voice panel $label $theme $state @${heightPx}px spans only " +
                                    "$span of $liveWidth px (need 90%)",
                                span >= liveWidth * 9 / 10
                            )
                        }
                    }
                }
            }

            // All geometry assertions pass. Draw the real IME decor into a bitmap for each state so
            // the evidence cannot show a stale compositor frame; selected tints the glyph too.
            val theme = if (nightMode == Configuration.UI_MODE_NIGHT_YES) "night" else "day"
            for (state in states) {
                captureVoiceState("voice_panel_${theme}_${state}.png", decor, voice, state)
            }
            instrumentation.runOnMainSync {
                val view = voice ?: return@runOnMainSync
                setVoiceStateOnMainThread(view, "default")
            }
        }
    }

    /**
     * The span guard must count the expected state fill, not any opaque pixel: a full-width
     * shadow behind a narrow fill would otherwise make a shrunken panel look full-size.
     */
    @Test
    fun visibleSpanIgnoresFullWidthShadow() {
        val width = 200
        val height = 64
        val fillLeft = 40
        val fillWidth = 50
        val expectedFill = Color.argb(255, 0x50, 0x64, 0xFF)
        val background = object : Drawable() {
            private val paint = Paint()
            override fun draw(canvas: Canvas) {
                val top = (height / 2 - 8).toFloat()
                val bottom = (height / 2 + 8).toFloat()
                paint.color = Color.argb(255, 0xC2, 0xC8, 0xCF) // day shadow token
                canvas.drawRect(0f, top, width.toFloat(), bottom, paint)
                paint.color = expectedFill
                canvas.drawRect(fillLeft.toFloat(), top, (fillLeft + fillWidth).toFloat(), bottom, paint)
            }
            override fun setAlpha(alpha: Int) { paint.alpha = alpha }
            override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
            override fun getOpacity(): Int = PixelFormat.OPAQUE
        }
        val span = visibleSpanPx(background, width, height, expectedFill)
        Log.d(TAG, "synthetic full-width shadow span=$span of $width, fill=$fillWidth")
        assertEquals("full-width shadow counted as panel fill", fillWidth, span)
    }

    /**
     * The panel must resolve the approved token for every state in both themes: neutral default,
     * pressed key colour, accent recording, with the icon outline only on default and pressed.
     * Rendering the real background into a bitmap makes the colour check deterministic: both a
     * freshly inflated selector and the live IME button must agree in both themes.
     */
    @Test
    fun topBarVoicePanelResolvesStateColorsInBothThemes() {
        assertIvolIsTheCurrentIme()

        ActivityScenario.launch(SwipeTestActivity::class.java).use { scenario ->
            showKeyboard(scenario)
            waitForKeyboard(scenario)

            val states = listOf("default", "pressed", "selected")
            var liveWidth = 0
            var liveHeight = 0
            var liveTheme = ""
            var voice: ImageButton? = null
            val expectedLive = mutableMapOf<String, Int>()
            instrumentation.runOnMainSync {
                val ime = ClipboardHistory.ime ?: return@runOnMainSync
                val decor = ime.window?.window?.decorView ?: return@runOnMainSync
                val button = decor.findViewById<ImageButton>(
                    com.android.inputmethod.latin.R.id.ivol_tb_voice) ?: return@runOnMainSync
                voice = button
                liveWidth = button.width
                liveHeight = button.height
                val night = decor.context.resources.configuration.uiMode and
                        Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                liveTheme = if (night) "night" else "day"
                val ctx = button.context
                expectedLive["default"] = ctx.getColor(
                    com.android.inputmethod.latin.R.color.ivol_t_key)
                expectedLive["pressed"] = ctx.getColor(
                    com.android.inputmethod.latin.R.color.ivol_t_key_pressed)
                expectedLive["selected"] = ctx.getColor(
                    com.android.inputmethod.latin.R.color.ivol_t_accent)
            }
            assertTrue("no live voice button in the top bar", liveWidth > 0 && liveHeight > 0)

            for (uiMode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                val configuration = Configuration(targetContext.resources.configuration)
                configuration.uiMode =
                    (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or uiMode
                val context = targetContext.createConfigurationContext(configuration)
                val theme = if (uiMode == Configuration.UI_MODE_NIGHT_YES) "night" else "day"
                val expected = mapOf(
                    "default" to context.getColor(
                        com.android.inputmethod.latin.R.color.ivol_t_key),
                    "pressed" to context.getColor(
                        com.android.inputmethod.latin.R.color.ivol_t_key_pressed),
                    "selected" to context.getColor(
                        com.android.inputmethod.latin.R.color.ivol_t_accent)
                )
                val outline = context.getColor(com.android.inputmethod.latin.R.color.ivol_t_icon)
                for (state in states) {
                    val actual = renderedPanelColors(context, liveWidth, liveHeight, state)
                    Log.d(TAG, "resolved $theme $state fill=${hex(actual.first)} " +
                            "edge=${hex(actual.second)} want=${hex(expected[state]!!)}")
                    assertEquals("panel $theme $state fill", expected[state]!!, actual.first)
                    assertEquals(
                        "panel $theme $state outline",
                        if (state == "selected") expected[state]!! else outline,
                        actual.second
                    )
                }

                // Regression for ROMs where setPressed(false) clears selected (LineageOS).
                // The synthetic path must still resolve accent for selected on such a ROM.
                val coupled = object : ImageButton(context) {
                    override fun setPressed(pressed: Boolean) {
                        super.setPressed(pressed)
                        if (!pressed) super.setSelected(false)
                    }
                }
                val coupledColors = renderedPanelColors(coupled, liveWidth, liveHeight, "selected")
                Log.d(TAG, "coupled $theme selected fill=${hex(coupledColors.first)} " +
                        "want=${hex(expected["selected"]!!)}")
                assertEquals("coupled $theme selected fill",
                    expected["selected"]!!, coupledColors.first)
            }

            // The live view's own background must honour the requested state too.
            for (state in listOf("default", "selected", "pressed")) {
                val liveRendered = IntArray(1)
                instrumentation.runOnMainSync {
                    val view = voice ?: return@runOnMainSync
                    setVoiceStateOnMainThread(view, state)
                    assertEquals("live $state selected flag", state == "selected", view.isSelected)
                    assertEquals("live $state pressed flag", state == "pressed", view.isPressed)
                    val bitmap = Bitmap.createBitmap(liveWidth, liveHeight, Bitmap.Config.ARGB_8888)
                    view.background.draw(Canvas(bitmap))
                    liveRendered[0] = bitmap.getPixel(8, liveHeight / 2)
                    bitmap.recycle()
                }
                Log.d(TAG, "live $liveTheme $state fill=${hex(liveRendered[0])} " +
                        "want=${hex(expectedLive[state]!!)}")
                assertEquals("live view $liveTheme $state fill", expectedLive[state]!!,
                    liveRendered[0])
            }
        }
    }

    /**
     * The real IME tints the mic glyph when recording; the panel state itself comes from the
     * shared helper so both the live view and synthetic buttons use the same robust ordering.
     */
    private fun setVoiceStateOnMainThread(view: ImageButton, state: String) {
        applyPanelState(view, state)
        if (state == "selected") {
            // The real IME tints the mic glyph, not the panel background.
            view.setColorFilter(
                view.context.getColor(com.android.inputmethod.latin.R.color.ivol_t_on_accent),
                PorterDuff.Mode.SRC_IN
            )
        } else {
            view.clearColorFilter()
        }
        view.invalidate()
    }

    /**
     * Sets the state and draws the live IME decor in one main-thread runnable. Neither an async
     * voice-state callback nor a stale compositor frame can make the evidence show another state.
     */
    private fun captureVoiceState(name: String, decor: View?, voice: ImageButton?, state: String) {
        val dir = targetContext.getExternalFilesDir(null) ?: return
        var bitmap: Bitmap? = null
        instrumentation.runOnMainSync {
            val target = decor ?: return@runOnMainSync
            val button = voice ?: return@runOnMainSync
            setVoiceStateOnMainThread(button, state)
            if (target.width == 0 || target.height == 0) return@runOnMainSync
            val image = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
            target.draw(Canvas(image))
            bitmap = image
        }
        val image = bitmap ?: throw AssertionError("could not draw $name")
        FileOutputStream(File(dir, name)).use { out ->
            image.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        image.recycle()
        Log.d(TAG, "captured $name")
    }

    /**
     * Clear both flags, then set only the requested one last. ROMs disagree about which setter
     * clears the other flag: MuMu clears pressed in setSelected(false), LineageOS clears selected
     * in setPressed(false). Setting the wanted flag last works on both.
     */
    private fun applyPanelState(view: ImageButton, state: String) {
        if (view.isPressed) view.isPressed = false
        if (view.isSelected) view.isSelected = false
        if (state == "selected") view.isSelected = true
        if (state == "pressed") view.isPressed = true
        view.refreshDrawableState()
    }

    /** Draws the real selector into a bitmap and returns (fill at left inset, edge at x=0). */
    private fun renderedPanelColors(
        context: android.content.Context, width: Int, height: Int, state: String
    ): Pair<Int, Int> = renderedPanelColors(ImageButton(context), width, height, state)

    private fun renderedPanelColors(
        button: ImageButton, width: Int, height: Int, state: String
    ): Pair<Int, Int> {
        button.setBackgroundResource(com.android.inputmethod.latin.R.drawable.ivol_toolbar_voice_bg)
        button.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        button.layout(0, 0, button.measuredWidth, button.measuredHeight)
        applyPanelState(button, state)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            button.background.setBounds(0, 0, width, height)
            button.background.draw(Canvas(bitmap))
            return bitmap.getPixel(8, height / 2) to bitmap.getPixel(0, height / 2)
        } finally {
            bitmap.recycle()
        }
    }

    private fun hex(color: Int) = String.format("#%08X", color)

    /**
     * Draws a background into a bitmap and counts pixels matching the expected state fill along
     * its centerline. Counting any opaque pixel would let a full-width shadow mask a shrunken
     * panel, so only the resolved fill token counts.
     */
    private fun visibleSpanPx(
        background: Drawable, width: Int, height: Int, expectedFill: Int
    ): Int {
        background.setBounds(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            background.draw(canvas)
            val y = height / 2
            var first = -1
            var last = -1
            for (x in 0 until width) {
                if (bitmap.getPixel(x, y) == expectedFill) {
                    if (first < 0) first = x
                    last = x
                }
            }
            return if (first < 0) 0 else last - first + 1
        } finally {
            bitmap.recycle()
        }
    }

    private val inputMethodManager: InputMethodManager
        get() = targetContext.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                as InputMethodManager

    private fun currentLocale(): String? = inputMethodManager.currentInputMethodSubtype?.locale

    /** Enables three known languages and makes the middle one current, so previous != next. */
    private fun prepareThreeLanguages(): Pair<Set<String>, InputMethodSubtype?> {
        val original = IvolLanguages.enabled(targetContext).toSet()
        val originalSubtype = inputMethodManager.currentInputMethodSubtype
        for (locale in THREE_LOCALES) IvolLanguages.setEnabled(targetContext, locale, true)
        for (locale in original) {
            if (locale !in THREE_LOCALES) IvolLanguages.setEnabled(targetContext, locale, false)
        }
        selectMiddleLanguage()
        return original to originalSubtype
    }

    private fun restoreLanguages(saved: Pair<Set<String>, InputMethodSubtype?>) {
        for (locale in IvolLanguages.enabled(targetContext).toSet()) {
            if (locale !in saved.first) IvolLanguages.setEnabled(targetContext, locale, false)
        }
        for (locale in saved.first) IvolLanguages.setEnabled(targetContext, locale, true)
        val subtype = saved.second
        if (subtype != null) {
            instrumentation.runOnMainSync { ClipboardHistory.ime?.switchLanguage(subtype) }
        }
    }

    private fun selectMiddleLanguage() {
        val middle = IvolLanguages.allSubtypes(targetContext).firstOrNull {
            it.locale == LOCALE_MIDDLE
        } ?: throw AssertionError("no $LOCALE_MIDDLE subtype declared")
        instrumentation.runOnMainSync { ClipboardHistory.ime?.switchLanguage(middle) }
        waitForLocale(LOCALE_MIDDLE)
    }

    /** The IME switches subtype asynchronously, so read the system value until it settles. */
    private fun waitForLocale(locale: String) {
        val deadline = System.currentTimeMillis() + LOCALE_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (currentLocale() == locale) return
            Thread.sleep(POLL_MS)
        }
        assertEquals("current language never became $locale", locale, currentLocale())
    }

    private fun languageKeyOn(scenario: ActivityScenario<SwipeTestActivity>): Pair<Key, IntArray> {
        val (keyboard, _) = waitForKeyboard(scenario)
        val key = keyboard.sortedKeys.firstOrNull {
            it.code == Constants.CODE_LANGUAGE_SWITCH
        } ?: throw AssertionError("no language key on the current layout")
        return key to stableKeyboardOffset()
    }

    /** Long press the language key, then move past the gesture threshold and release. */
    private fun holdLanguageAndSwipe(scenario: ActivityScenario<SwipeTestActivity>, direction: Int) {
        val (key, at) = languageKeyOn(scenario)
        val start = Point(at[0] + key.x + key.width / 2, at[1] + key.y + key.height / 2)
        val targetX = start.x + direction * (key.width * 0.30f).toInt()
        val downTime = SystemClock.uptimeMillis()
        try {
            dispatch(MotionEvent.ACTION_DOWN, start, at, downTime, downTime)
            Thread.sleep(HOLD_MS)
            dispatch(MotionEvent.ACTION_MOVE, Point(targetX, start.y), at, downTime,
                    SystemClock.uptimeMillis())
            dispatch(MotionEvent.ACTION_MOVE, Point(targetX, start.y), at, downTime,
                    SystemClock.uptimeMillis())
        } finally {
            dispatch(MotionEvent.ACTION_UP, Point(targetX, start.y), at, downTime,
                    SystemClock.uptimeMillis())
        }
        device.waitForIdle()
        Thread.sleep(COMMIT_SETTLE_MS)
    }

    /**
     * Long press the language key and drift straight down or up onto a key sharing its column.
     * Horizontal travel stays at zero so the 25 percent swipe threshold is never reached.
     */
    private fun holdLanguageAndDriftToNeighbor(scenario: ActivityScenario<SwipeTestActivity>) {
        val (keyboard, at) = waitForKeyboard(scenario)
        val key = keyboard.sortedKeys.firstOrNull {
            it.code == Constants.CODE_LANGUAGE_SWITCH
        } ?: throw AssertionError("no language key on the current layout")
        val localX = key.x + key.width / 2
        val localY = key.y + key.height / 2
        val neighbor = keyboard.sortedKeys.firstOrNull { other ->
            other.code != Constants.CODE_LANGUAGE_SWITCH &&
                    localX >= other.x && localX <= other.x + other.width &&
                    (other.y + other.height / 2) != localY
        } ?: throw AssertionError("no key in the language key column to drift onto")
        val start = Point(at[0] + localX, at[1] + localY)
        val drift = Point(at[0] + localX, at[1] + neighbor.y + neighbor.height / 2)
        val downTime = SystemClock.uptimeMillis()
        try {
            dispatch(MotionEvent.ACTION_DOWN, start, at, downTime, downTime)
            Thread.sleep(HOLD_MS)
            dispatch(MotionEvent.ACTION_MOVE, drift, at, downTime, SystemClock.uptimeMillis())
            dispatch(MotionEvent.ACTION_MOVE, drift, at, downTime, SystemClock.uptimeMillis())
        } finally {
            dispatch(MotionEvent.ACTION_UP, drift, at, downTime, SystemClock.uptimeMillis())
        }
        device.waitForIdle()
        Thread.sleep(COMMIT_SETTLE_MS)
    }

    /** Swipes the real space bar past the IvolSpaceSwipeState threshold in one direction. */
    private fun swipeSpace(scenario: ActivityScenario<SwipeTestActivity>, direction: Int) {
        val (keyboard, at) = waitForKeyboard(scenario)
        val space = keyboard.sortedKeys.firstOrNull {
            it.code == Constants.CODE_SPACE
        } ?: throw AssertionError("no space bar on the current layout")
        val start = Point(at[0] + space.x + space.width / 2, at[1] + space.y + space.height / 2)
        val targetX = start.x + direction * (space.width * 0.30f).toInt()
        val downTime = SystemClock.uptimeMillis()
        var eventTime = downTime
        try {
            dispatch(MotionEvent.ACTION_DOWN, start, at, downTime, downTime)
            for (step in 1..6) {
                eventTime += FRAME_MS
                val x = start.x + direction * (space.width * 0.05f * step).toInt()
                dispatch(MotionEvent.ACTION_MOVE, Point(x, start.y), at, downTime, eventTime)
            }
            eventTime += FRAME_MS
            dispatch(MotionEvent.ACTION_MOVE, Point(targetX, start.y), at, downTime, eventTime)
        } finally {
            dispatch(MotionEvent.ACTION_UP, Point(targetX, start.y), at, downTime,
                    SystemClock.uptimeMillis())
        }
        device.waitForIdle()
        Thread.sleep(COMMIT_SETTLE_MS)
    }

    /** Long press the language key and lift without moving, keeping the old next-language path. */
    private fun holdLanguageKeyThenRelease(scenario: ActivityScenario<SwipeTestActivity>) {
        val (key, at) = languageKeyOn(scenario)
        val point = Point(at[0] + key.x + key.width / 2, at[1] + key.y + key.height / 2)
        val downTime = SystemClock.uptimeMillis()
        dispatch(MotionEvent.ACTION_DOWN, point, at, downTime, downTime)
        Thread.sleep(HOLD_MS)
        dispatch(MotionEvent.ACTION_UP, point, at, downTime, SystemClock.uptimeMillis())
        device.waitForIdle()
        Thread.sleep(COMMIT_SETTLE_MS)
    }

    private fun clearField(scenario: ActivityScenario<SwipeTestActivity>) {
        scenario.onActivity { it.editText.setText("") }
        device.waitForIdle()
        Thread.sleep(CLEAR_SETTLE_MS)
    }

    private fun readField(scenario: ActivityScenario<SwipeTestActivity>): String {
        var typed = ""
        scenario.onActivity { typed = it.editText.text.toString().trim() }
        return typed
    }

    /** Untrimmed read, so a swallowed space cannot hide behind the trimmed helper. */
    private fun readFieldRaw(scenario: ActivityScenario<SwipeTestActivity>): String {
        var typed = ""
        scenario.onActivity { typed = it.editText.text.toString() }
        return typed
    }

    private fun assertIvolIsTheCurrentIme() {
        val current = Settings.Secure.getString(
            targetContext.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD
        )
        assertTrue(
            "current IME is \"$current\"; enable ivol first: " +
                "adb shell ime set ${targetContext.packageName}/com.android.inputmethod.latin.LatinIME",
            current != null && current.startsWith(targetContext.packageName)
        )
    }

    /**
     * Asks the IME to show itself right away. stateAlwaysVisible in the manifest is not
     * enough on every ROM: some emulators bind the IME but never request the input view.
     */
    private fun showKeyboard(scenario: ActivityScenario<SwipeTestActivity>) {
        scenario.onActivity { activity ->
            activity.editText.requestFocus()
            val imm = activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE)
                    as android.view.inputmethod.InputMethodManager
            val shown = imm.showSoftInput(
                activity.editText,
                android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT
            )
            if (!shown) {
                // Some ROMs answer the polite request with false; SHOW_FORCED is not refused.
                imm.toggleSoftInput(
                    android.view.inputmethod.InputMethodManager.SHOW_FORCED, 0
                )
            }
        }
        device.waitForIdle()
    }

    /** Waits until the switcher has a layout and the view it draws on is attached. */
    private fun waitForKeyboard(scenario: ActivityScenario<SwipeTestActivity>): Pair<Keyboard, IntArray> {
        val deadline = System.currentTimeMillis() + KEYBOARD_TIMEOUT_MS
        var polls = 0
        while (System.currentTimeMillis() < deadline) {
            val keyboard = KeyboardSwitcher.getInstance()?.keyboard
            val offset = screenOffsetOfKeyboardView()
            if (keyboard != null && offset != null) return keyboard to offset
            // Some ROMs ignore the first show request, so keep asking while we wait.
            if (polls++ % 5 == 0) showKeyboard(scenario)
            Thread.sleep(POLL_MS)
        }
        throw AssertionError("no ivol keyboard laid out within ${KEYBOARD_TIMEOUT_MS}ms")
    }

    /**
     * Keyboard coordinates are relative to the keyboard view, so its position on
     * screen has to be added. Returns null while the emoji palette or nothing else
     * is on screen.
     */
    private fun screenOffsetOfKeyboardView(): IntArray? {
        val switcher = KeyboardSwitcher.getInstance() ?: return null
        val view = switcher.visibleKeyboardView as? KeyboardView ?: return null
        if (view.width == 0 || view.height == 0) return null
        val offset = IntArray(2)
        view.getLocationOnScreen(offset)
        return offset
    }

    /** Polls the view offset until two reads in a row agree, i.e. the slide-in finished. */
    private fun stableKeyboardOffset(): IntArray {
        var previous = screenOffsetOfKeyboardView() ?: IntArray(2)
        repeat(OFFSET_SETTLE_POLLS) {
            Thread.sleep(POLL_MS)
            val current = screenOffsetOfKeyboardView() ?: return previous
            if (current.contentEquals(previous)) return current
            previous = current
        }
        return previous
    }

    private fun findKey(keyboard: Keyboard, label: String): Key =
        keyboard.sortedKeys.firstOrNull {
            it.code != 0 && it.label?.equals(label, ignoreCase = true) == true
        } ?: throw AssertionError("key \"$label\" not found on the current layout")

    /**
     * Sends the glide the way a finger would: a dense path of MOVE events with a real
     * time step between them.
     *
     * The events are dispatched straight into the keyboard view instead of being pushed
     * through {@code UiAutomation.injectInputEvent}. Injecting into the system input
     * pipeline is refused for IME windows on MIUI (the swipe then commits nothing at all,
     * not even a single tapped key) and the IME never lays a keyboard out on the Android TV
     * box used for the other run, so the system router is not usable evidence on either
     * device. Dispatching into the view still walks the whole real path behind a touch:
     * pointer tracker, batch input arbiter, gesture typing, decoder and commit.
     *
     * Coordinates handed to the view are view-local, hence the offset subtraction.
     */
    private fun swipeAlong(waypoints: List<Point>, offset: IntArray) {
        val path = densify(waypoints)
        val downTime = SystemClock.uptimeMillis()
        var eventTime = downTime
        dispatch(MotionEvent.ACTION_DOWN, path.first(), offset, downTime, downTime)
        for (point in path.drop(1)) {
            eventTime += FRAME_MS
            dispatch(MotionEvent.ACTION_MOVE, point, offset, downTime, eventTime)
        }
        dispatch(MotionEvent.ACTION_UP, path.last(), offset, downTime, eventTime + FRAME_MS)
    }

    private fun dispatch(
        action: Int, point: Point, offset: IntArray, downTime: Long, eventTime: Long
    ) {
        val event = MotionEvent.obtain(
            downTime, eventTime, action,
            (point.x - offset[0]).toFloat(), (point.y - offset[1]).toFloat(), 0
        )
        try {
            instrumentation.runOnMainSync {
                val view = KeyboardSwitcher.getInstance()?.visibleKeyboardView as? KeyboardView
                view?.dispatchTouchEvent(event)
            }
        } finally {
            event.recycle()
        }
    }

    /** Straight interpolation between waypoints keeps the turns short and even. */
    private fun densify(waypoints: List<Point>): List<Point> {
        val path = mutableListOf(waypoints.first())
        for (i in 1 until waypoints.size) {
            val from = waypoints[i - 1]
            val to = waypoints[i]
            val dx = (to.x - from.x).toFloat()
            val dy = (to.y - from.y).toFloat()
            val steps = Math.max(1, Math.round(sqrt(dx * dx + dy * dy) / STEP_PX))
            for (step in 1..steps) {
                val t = step / steps.toFloat()
                path += Point(from.x + (dx * t).toInt(), from.y + (dy * t).toInt())
            }
        }
        return path
    }

    /** Presses a key and keeps the finger down so the keyboard's own repeat timer fires. */
    private fun holdKey(key: Key, offset: IntArray, holdMs: Long) {
        val point = Point(offset[0] + key.x + key.width / 2, offset[1] + key.y + key.height / 2)
        val downTime = SystemClock.uptimeMillis()
        dispatch(MotionEvent.ACTION_DOWN, point, offset, downTime, downTime)
        Thread.sleep(holdMs)
        dispatch(MotionEvent.ACTION_UP, point, offset, downTime, SystemClock.uptimeMillis())
    }

    /** Screenshots let a failed run be diagnosed without re-running it. */
    private fun capture(name: String) {
        val dir = targetContext.getExternalFilesDir(null) ?: return
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val file = File(dir, name)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        Log.d(TAG, "captured $file")
    }

    private companion object {
        val WORDS_LATIN = listOf("hello", "world", "keyboard", "typing", "swipe", "thanks")
        val WORDS_CYRILLIC = listOf("привет", "спасибо", "хорошо", "москва", "работа", "время")
        const val FIELD_BEFORE_HOLD = "hello world "
        // The last sentence has two words so the sentence threshold has something to remove
        // after the word threshold already took the final word.
        const val FIELD_BEFORE_DELETE_SWIPE = "Hello world. Second sentence"
        const val FIELD_AFTER_DELETE_WORD = "Hello world. Second"
        const val FIELD_AFTER_DELETE_SENTENCE = "Hello world."
        const val FIELD_BEFORE_DELETE_TAP = "abcde"
        const val FIELD_AFTER_DELETE_TAP = "abcd"
        const val FIELD_BEFORE_RIGHT_SWIPE = "abcde"
        const val FIELD_BEFORE_LANGUAGE_SWIPE = "abc"
        val THREE_LOCALES = listOf("ru", "en_US", "en_GB")
        const val LOCALE_MIDDLE = "en_US"
        const val LOCALE_PREVIOUS = "ru"
        const val LOCALE_NEXT = "en_GB"
        const val LOCALE_TIMEOUT_MS = 8_000L
        const val TAG = "SwipeTest"
        const val STEP_PX = 12f
        const val DELETE_SWIPE_STEP_PX = 10
        const val FRAME_MS = 8L
        const val HOLD_MS = 700L
        const val COMMIT_SETTLE_MS = 1_200L
        const val CLEAR_SETTLE_MS = 300L
        const val KEYBOARD_TIMEOUT_MS = 15_000L
        const val POLL_MS = 100L
        const val OFFSET_SETTLE_POLLS = 6
    }
}
