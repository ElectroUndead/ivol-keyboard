package com.android.inputmethod.latin.ivol

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.android.inputmethod.latin.R
import com.android.inputmethod.latin.utils.UncachedInputMethodManagerUtils

/**
 * IVOL: first screen (launcher icon). Replaces the old AOSP setup wizard with our look:
 * 1) enable the keyboard in system settings, 2) pick it as the current one, then our settings.
 * Follows the light / dark theme choice.
 */
class IvolSetupActivity : Activity() {

    private lateinit var imm: InputMethodManager
    private val main = Handler(Looper.getMainLooper())
    private var dark = true
    private var root: LinearLayout? = null
    private var waitingForEnable = false

    private val bg by lazy { getColor(R.color.ivol_t_bg) }
    private val card by lazy { getColor(R.color.ivol_t_card) }
    private val cText by lazy { getColor(R.color.ivol_t_text) }
    private val sub by lazy { getColor(R.color.ivol_t_sub) }
    private val accent by lazy { getColor(R.color.ivol_t_accent) }
    private val onAccent by lazy { getColor(R.color.ivol_t_on_accent) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        dark = IvolTheme.isDark(newBase, newBase.resources.configuration)
        applyOverrideConfiguration(IvolTheme.overrideConfig(newBase, newBase.resources.configuration))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(if (dark) android.R.style.Theme_DeviceDefault_NoActionBar
            else android.R.style.Theme_DeviceDefault_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (!dark) {
            var flags = window.decorView.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (android.os.Build.VERSION.SDK_INT >= 26) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = flags
        }
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }
        root = r
        setContentView(ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
            addView(r)
        })
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) render() // back from the input method picker
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun enabled() = UncachedInputMethodManagerUtils.isThisImeEnabled(this, imm)
    private fun current() = UncachedInputMethodManagerUtils.isThisImeCurrent(this, imm)

    /** While the user is in the system list, come back here as soon as our keyboard is enabled. */
    private val poll = object : Runnable {
        override fun run() {
            if (!waitingForEnable) return
            if (enabled()) {
                waitingForEnable = false
                startActivity(Intent(this@IvolSetupActivity, IvolSetupActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                return
            }
            main.postDelayed(this, 300)
        }
    }

    private fun render() {
        val r = root ?: return
        r.removeAllViews()
        val isEnabled = enabled()
        val isCurrent = isEnabled && current()

        r.addView(ImageView(this).apply {
            setImageResource(R.drawable.ivol_ic_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(64), dp(64)).apply { bottomMargin = dp(20) })
        r.addView(TextView(this).apply {
            text = getString(R.string.english_ime_name)
            setTextColor(cText)
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
        })
        r.addView(TextView(this).apply {
            text = "Голосовой ввод на телефоне, подсказки, перевод и волшебная палочка. " +
                "Два шага — и можно печатать."
            setTextColor(sub)
            textSize = 15f
            setPadding(0, dp(8), 0, dp(28))
        })

        r.addView(step(1, "Включите клавиатуру",
            "Откроется список клавиатур системы — включите «${getString(R.string.english_ime_name)}».",
            done = isEnabled, active = !isEnabled, action = "Открыть настройки") {
            waitingForEnable = true
            main.removeCallbacks(poll)
            main.postDelayed(poll, 300)
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addCategory(Intent.CATEGORY_DEFAULT))
        })
        r.addView(step(2, "Выберите её основной",
            "В окне выбора отметьте «${getString(R.string.english_ime_name)}».",
            done = isCurrent, active = isEnabled && !isCurrent, action = "Выбрать клавиатуру") {
            imm.showInputMethodPicker()
        })

        if (isCurrent) {
            r.addView(TextView(this).apply {
                text = "Готово! Клавиатура включена."
                setTextColor(cText)
                textSize = 16f
                setPadding(0, dp(12), 0, dp(12))
            })
            r.addView(bigButton("Открыть настройки клавиатуры", true) {
                startActivity(Intent(this, IvolSettingsActivity::class.java))
                finish()
            })
        }
    }

    private fun step(
        n: Int, title: String, hint: String, done: Boolean, active: Boolean, action: String,
        onClick: () -> Unit,
    ): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply { setColor(card); cornerRadius = dp(16).toFloat() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            alpha = if (done || active) 1f else 0.5f
        }
        box.addView(TextView(this).apply {
            text = if (done) "✓" else n.toString()
            gravity = Gravity.CENTER
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (done || active) onAccent else cText)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (done || active) accent else bg)
            }
        }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(14) })
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = title; setTextColor(cText); textSize = 17f; typeface = Typeface.DEFAULT_BOLD
        })
        texts.addView(TextView(this).apply {
            text = if (done) "Сделано" else hint; setTextColor(sub); textSize = 14f
            setPadding(0, dp(4), 0, 0)
        })
        if (active) texts.addView(bigButton(action, true, onClick).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12)
        })
        box.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return box
    }

    private fun bigButton(label: String, primary: Boolean, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 16f
            setTextColor(if (primary) onAccent else cText)
            background = GradientDrawable().apply {
                setColor(if (primary) accent else card); cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50))
            setOnClickListener { onClick() }
        }
}
