package com.obdreader.app.session

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** In-app language: Arabic (default, RTL) or English (LTR), persisted. */
object AppLanguage {
    const val KEY = "app_language"
    @Volatile var lang: String = "ar"
        private set
    fun current(ctx: Context): String =
        (ctx.getSharedPreferences(AppPrefs.FILE, Context.MODE_PRIVATE).getString(KEY, "ar") ?: "ar")
            .also { lang = it }
    fun isArabic(ctx: Context): Boolean = current(ctx) == "ar"
    fun isArabic(): Boolean = lang == "ar"
    /** Unit tests assert English labels; they pin the language without a Context. */
    fun setForTest(language: String) { lang = language }
    fun set(ctx: Context, language: String) {
        lang = language
        ctx.getSharedPreferences(AppPrefs.FILE, Context.MODE_PRIVATE).edit().putString(KEY, language).apply()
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
    fun t(ar: String, en: String): String = if (isArabic()) ar else en
}
