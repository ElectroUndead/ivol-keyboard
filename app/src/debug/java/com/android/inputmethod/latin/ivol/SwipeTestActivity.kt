/*
 * IVOL: debug-only host activity for the instrumented swipe checks.
 *
 * Swipe typing can only be verified for real through instrumentation: UiAutomation
 * injects touch events without root, while `adb shell input` cannot build the
 * multi-point path a glide needs (and `sendevent` is blocked by SELinux on MIUI).
 * This activity is a plain text field, so a test can swipe across the IME and read
 * back what the keyboard committed.
 */

package com.android.inputmethod.latin.ivol

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout

class SwipeTestActivity : Activity() {
    lateinit var editText: EditText
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        editText = EditText(this).apply {
            isSingleLine = true
            gravity = Gravity.TOP or Gravity.START
            setPadding(24, 24, 24, 24)
            hint = "swipe target"
        }
        val root = FrameLayout(this)
        root.addView(
            editText,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        setContentView(root)
        editText.requestFocus()
    }
}
