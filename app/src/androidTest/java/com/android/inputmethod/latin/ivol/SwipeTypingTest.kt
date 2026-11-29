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
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.android.inputmethod.keyboard.Key
import com.android.inputmethod.keyboard.Keyboard
import com.android.inputmethod.keyboard.KeyboardSwitcher
import com.android.inputmethod.keyboard.KeyboardView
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
            val (keyboard, offset) = waitForKeyboard()
            Log.d(TAG, "offset=${offset[0]},${offset[1]}")

            val committed = WORDS.map { word ->
                clearField(scenario)
                val points = word.map { label ->
                    val key = findKey(keyboard, label.toString())
                    Point(offset[0] + key.x + key.width / 2, offset[1] + key.y + key.height / 2)
                }
                swipeAlong(points)
                device.waitForIdle()
                Thread.sleep(COMMIT_SETTLE_MS)
                readField(scenario).also { Log.d(TAG, "glide \"$word\" -> \"$it\"") }
            }
            capture("after_swipes.png")

            val hits = WORDS.zip(committed).count { (word, typed) ->
                typed.equals(word, ignoreCase = true)
            }
            Log.d(TAG, "top-1 $hits/${WORDS.size}: " + WORDS.zip(committed)
                    .joinToString { "${it.first}->${it.second}" })
            assertTrue(
                "glide injection committed nothing at all: $committed",
                committed.any { it.isNotBlank() }
            )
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

    /** Waits until the switcher has a layout and the view it draws on is attached. */
    private fun waitForKeyboard(): Pair<Keyboard, IntArray> {
        val deadline = System.currentTimeMillis() + KEYBOARD_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val keyboard = KeyboardSwitcher.getInstance()?.keyboard
            val offset = screenOffsetOfKeyboardView()
            if (keyboard != null && offset != null) return keyboard to offset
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

    private fun findKey(keyboard: Keyboard, label: String): Key =
        keyboard.sortedKeys.firstOrNull {
            it.code != 0 && it.label?.equals(label, ignoreCase = true) == true
        } ?: throw AssertionError("key \"$label\" not found on the current layout")

    /**
     * Injects the glide the way a finger would: a dense path of MOVE events with a
     * real time step between them. UiDevice.swipe() posts a coarse polyline with
     * sharp corners, and the decoder weighs direction changes by speed, so the
     * coarse path scores noticeably worse than a human one.
     */
    private fun swipeAlong(waypoints: List<Point>) {
        val path = densify(waypoints)
        val downTime = SystemClock.uptimeMillis()
        var eventTime = downTime
        injection(MotionEvent.ACTION_DOWN, path.first(), downTime, downTime)
        for (point in path.drop(1)) {
            eventTime += FRAME_MS
            injection(MotionEvent.ACTION_MOVE, point, downTime, eventTime)
        }
        injection(MotionEvent.ACTION_UP, path.last(), downTime, eventTime + FRAME_MS)
    }

    private fun injection(action: Int, point: Point, downTime: Long, eventTime: Long) {
        val event = MotionEvent.obtain(
            downTime, eventTime, action, point.x.toFloat(), point.y.toFloat(), 0
        )
        try {
            instrumentation.uiAutomation.injectInputEvent(event, true)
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
        val WORDS = listOf("hello", "world", "keyboard", "typing", "swipe", "thanks")
        const val TAG = "SwipeTest"
        const val STEP_PX = 12f
        const val FRAME_MS = 8L
        const val COMMIT_SETTLE_MS = 1_200L
        const val CLEAR_SETTLE_MS = 300L
        const val KEYBOARD_TIMEOUT_MS = 5_000L
        const val POLL_MS = 100L
    }
}
