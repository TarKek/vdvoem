package app.vdvoem.core.domain.platform

import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.NSUUID
import platform.Foundation.currentLocale
import platform.Foundation.languageCode
import platform.Foundation.timeIntervalSince1970

actual fun currentTimeMillis(): Long = (NSDate().timeIntervalSince1970 * 1_000).toLong()

actual fun randomUuid(): String = NSUUID().UUIDString.lowercase()

actual fun platformLocaleLanguage(): String = NSLocale.currentLocale.languageCode ?: "en"
