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

import android.graphics.Bitmap
import android.graphics.Point
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.inputmethod.keyboard.Key
import com.android.inputmethod.keyboard.Keyboard
import com.android.inputmethod.keyboard.KeyboardSwitcher
import com.android.inputmethod.keyboard.KeyboardView
import com.android.inputmethod.latin.common.Constants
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
        const val TAG = "SwipeTest"
        const val STEP_PX = 12f
        const val FRAME_MS = 8L
        const val HOLD_MS = 700L
        const val COMMIT_SETTLE_MS = 1_200L
        const val CLEAR_SETTLE_MS = 300L
        const val KEYBOARD_TIMEOUT_MS = 15_000L
        const val POLL_MS = 100L
        const val OFFSET_SETTLE_POLLS = 6
    }
}
