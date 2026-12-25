package app.tvguard.settings

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import java.util.Locale

/** The language of every screen, alert, and phone page. The constants' names are stored. */
enum class AppLanguage {
    /** The first language of the box that TV Guard has, or else English. */
    SAME_AS_BOX,
    ENGLISH,
    CHINESE,
}

/** The same context, with texts and dates in [language]. */
fun Context.inLanguage(language: AppLanguage): Context {
    val locale = when (language) {
        AppLanguage.SAME_AS_BOX -> localeFrom(resources.configuration.locales)
        AppLanguage.ENGLISH -> Locale.ENGLISH
        AppLanguage.CHINESE -> Locale.SIMPLIFIED_CHINESE
    }
    return createConfigurationContext(Configuration().apply { setLocale(locale) })
}

private fun localeFrom(boxLocales: LocaleList): Locale {
    val locale = (0 until boxLocales.size()).map(boxLocales::get)
        .firstOrNull { it.language == Locale.ENGLISH.language || it.language == Locale.CHINESE.language }
        ?: return Locale.ENGLISH
    // Android does not count Simplified as a match for a box in Traditional Chinese, and would show English.
    return if (locale.language == Locale.CHINESE.language) Locale.SIMPLIFIED_CHINESE else locale
}
