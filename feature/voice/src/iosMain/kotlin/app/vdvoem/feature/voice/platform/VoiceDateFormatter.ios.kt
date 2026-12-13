package app.vdvoem.feature.voice.platform

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone

internal actual fun formatVoiceNoteTime(millis: Long): String = NSDateFormatter().apply {
    locale = NSLocale.currentLocale
    timeZone = NSTimeZone.localTimeZone
    dateFormat = "d MMM, HH:mm"
}.stringFromDate(NSDate.dateWithTimeIntervalSince1970(millis / 1_000.0))
