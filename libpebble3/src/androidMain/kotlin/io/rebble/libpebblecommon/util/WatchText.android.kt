package io.rebble.libpebblecommon.util

import java.util.Locale

internal actual fun systemLanguage(): String = Locale.getDefault().language
