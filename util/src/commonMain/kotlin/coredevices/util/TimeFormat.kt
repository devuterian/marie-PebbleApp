package coredevices.util

import androidx.compose.ui.text.intl.Locale
import kotlinx.datetime.LocalDate
import localization.clockTimeForLanguage
import localization.hourForLanguage

expect fun isLocale24HourFormat(): Boolean

fun formatTimeOfDay(hour: Int, minute: Int, is24Hour: Boolean = isLocale24HourFormat()): String =
    formatTimeOfDay(hour, minute, is24Hour, Locale.current.language)

internal fun formatTimeOfDay(hour: Int, minute: Int, is24Hour: Boolean, language: String): String {
    if (!is24Hour) return clockTimeForLanguage(hour, minute, language)
    return "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
}

/** "14:00" or "2 PM". */
fun formatHourOfDay(hour: Int, is24Hour: Boolean = isLocale24HourFormat()): String =
    formatHourOfDay(hour, is24Hour, Locale.current.language)

internal fun formatHourOfDay(hour: Int, is24Hour: Boolean, language: String): String =
    if (is24Hour) formatTimeOfDay(hour, 0, is24Hour = true, language = language) else hourForLanguage(hour, language)

/** Formats [date] for the current locale from a CLDR skeleton, e.g. "yMMMd" -> "Mar 4, 2026" / "4 mar 2026". */
expect fun formatDate(date: LocalDate, skeleton: String): String
