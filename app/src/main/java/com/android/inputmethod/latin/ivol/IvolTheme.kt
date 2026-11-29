package com.android.inputmethod.latin.ivol

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.View

/**
 * IVOL: light / dark theme choice for the keyboard and our screens.
 * Colors live in res/values (dark, Yandex dark) and res/values-notnight (light, Yandex light);
 * the choice is applied as a uiMode override, so resources pick the right variant.
 */
object IvolTheme {
    const val SYSTEM = "system"
    const val LIGHT = "light"
    const val DARK = "dark"
    private const val KEY = "theme"

    @JvmField val VALUES = arrayOf(SYSTEM, LIGHT, DARK)
    @JvmField val LABELS = arrayOf("Как в системе", "Светлая", "Тёмная")

    /** Stored in IvolPrefs, so a change triggers the live keyboard rebuild. */
    @JvmStatic fun mode(ctx: Context): String =
        IvolPrefs.prefs(ctx).getString(KEY, SYSTEM) ?: SYSTEM

    @JvmStatic fun setMode(ctx: Context, mode: String) {
        IvolPrefs.prefs(ctx).edit().putString(KEY, mode).apply()
    }

    @JvmStatic fun label(ctx: Context): String = LABELS[VALUES.indexOf(mode(ctx)).coerceAtLeast(0)]

    /** True if our UI should be dark for [base] (its configuration = system night mode). */
    @JvmStatic fun isDark(ctx: Context, base: Configuration): Boolean = when (mode(ctx)) {
        LIGHT -> false
        DARK -> true
        else -> (base.uiMode and Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_NO
    }

    /** Override configuration that only forces night / not-night. */
    @JvmStatic fun overrideConfig(ctx: Context, base: Configuration): Configuration {
        val night = if (isDark(ctx, base)) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        return Configuration().apply {
            uiMode = (base.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        }
    }

    /** Keyboard theme context: style [styleId] + forced night mode. */
    @JvmStatic fun themedContext(base: Context, styleId: Int): ContextThemeWrapper =
        ContextThemeWrapper(base, styleId).apply {
            applyOverrideConfiguration(overrideConfig(base, base.resources.configuration))
        }

    /** Color from the current theme of [ctx] (its resources already carry the override). */
    @JvmStatic fun color(ctx: Context, id: Int): Int = ctx.getColor(id)

    /**
     * IVOL: opt [view] out of the vendor / system force-dark feature.
     *
     * MIUI 12 (Android 10) applies force dark to the IME as if it were a light-mode app: it
     * inverts low-luminance fills, so our dark keys (#242B30) turned into #E3ECF3 while the
     * light labels were left alone — light-on-light, unreadable. We paint the palette ourselves,
     * so the feature must stay away from the keyboard.
     */
    @JvmStatic fun disableForceDark(view: View) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            view.isForceDarkAllowed = false
        }
    }
}
