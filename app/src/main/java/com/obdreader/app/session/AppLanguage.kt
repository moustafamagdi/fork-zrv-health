package com.obdreader.app.session

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** In-app language: Arabic (default, RTL) or English (LTR), persisted. */
object AppLanguage {
    const val KEY = "app_language"
    fun current(ctx: Context): String =
        ctx.getSharedPreferences(AppPrefs.FILE, Context.MODE_PRIVATE).getString(KEY, "ar") ?: "ar"
    fun isArabic(ctx: Context): Boolean = current(ctx) == "ar"
    fun set(ctx: Context, lang: String) {
        ctx.getSharedPreferences(AppPrefs.FILE, Context.MODE_PRIVATE).edit().putString(KEY, lang).apply()
    }
    fun wrap(ctx: Context): Context {
        val locale = Locale(current(ctx))
        Locale.setDefault(locale)
        val config = Configuration(ctx.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return ctx.createConfigurationContext(config)
    }
    /** Pick a string for the current language (for hardcoded ZR-V screens). */
    fun t(ctx: Context, ar: String, en: String): String = if (isArabic(ctx)) ar else en
}
