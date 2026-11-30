package io.rebble.libpebblecommon.util

internal expect fun systemLanguage(): String

internal fun isKoreanLanguage(language: String): Boolean =
    language.substringBefore('-').substringBefore('_').equals("ko", ignoreCase = true)

public fun watchText(english: String, korean: String, language: String = systemLanguage()): String =
    if (isKoreanLanguage(language)) korean else english
