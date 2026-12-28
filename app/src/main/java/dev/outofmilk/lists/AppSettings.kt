package dev.outofmilk.lists

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

internal enum class AppLanguage(val label: Int, val locale: Locale? = null) {
    SYSTEM(R.string.language_system),
    RUSSIAN(R.string.language_russian, Locale.forLanguageTag("ru")),
    ENGLISH(R.string.language_english, Locale.ENGLISH)
}

internal enum class AppTheme(val label: Int) {
    SYSTEM(R.string.theme_system),
    LIGHT(R.string.theme_light),
    DARK(R.string.theme_dark)
}

internal val LocalDarkTheme = staticCompositionLocalOf { false }

internal fun Context.settings() = getSharedPreferences("app_settings", Context.MODE_PRIVATE)

internal fun Context.appLanguage() = AppLanguage.entries.firstOrNull {
    it.name == settings().getString("language", null)
} ?: AppLanguage.SYSTEM

internal fun Context.appTheme() = AppTheme.entries.firstOrNull {
    it.name == settings().getString("theme", null)
} ?: AppTheme.SYSTEM

internal fun Context.localized(language: AppLanguage): Context {
    val locale = language.locale ?: return this
    return createConfigurationContext(Configuration().apply { setLocale(locale) })
}
