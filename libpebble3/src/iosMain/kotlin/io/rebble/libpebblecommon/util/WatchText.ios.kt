package io.rebble.libpebblecommon.util

import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages

internal actual fun systemLanguage(): String = NSLocale.preferredLanguages.firstOrNull() as? String ?: "en"
