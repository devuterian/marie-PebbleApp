package coredevices.util

import localization.hourForLanguage
import kotlin.test.Test
import kotlin.test.assertEquals

class TimeFormatTest {
    @Test
    fun twentyFourHour() {
        assertEquals("00:05", formatTimeOfDay(0, 5, is24Hour = true, language = "en"))
        assertEquals("23:32", formatTimeOfDay(23, 32, is24Hour = true, language = "en"))
    }

    @Test
    fun twelveHour() {
        assertEquals("12:05 AM", formatTimeOfDay(0, 5, is24Hour = false, language = "en"))
        assertEquals("12:00 PM", formatTimeOfDay(12, 0, is24Hour = false, language = "en"))
        assertEquals("11:32 PM", formatTimeOfDay(23, 32, is24Hour = false, language = "en"))
    }

    @Test
    fun twelveHourKorean() {
        assertEquals("오전 12:05", formatTimeOfDay(0, 5, is24Hour = false, language = "ko"))
        assertEquals("오후 11:32", formatTimeOfDay(23, 32, is24Hour = false, language = "ko"))
    }

    @Test
    fun hourOfDay() {
        assertEquals("00:00", formatHourOfDay(0, is24Hour = true, language = "en"))
        assertEquals("18:00", formatHourOfDay(18, is24Hour = true, language = "en"))
        assertEquals("12 AM", formatHourOfDay(0, is24Hour = false, language = "en"))
        assertEquals("12 PM", formatHourOfDay(12, is24Hour = false, language = "en"))
        assertEquals("6 PM", formatHourOfDay(18, is24Hour = false, language = "en"))
    }

    @Test
    fun hourOfDayByLanguage() {
        assertEquals("12 AM", hourForLanguage(0, "en"))
        assertEquals("6 PM", hourForLanguage(18, "en"))
        assertEquals("오전 12시", hourForLanguage(0, "ko"))
        assertEquals("오후 6시", hourForLanguage(18, "ko"))
    }
}
