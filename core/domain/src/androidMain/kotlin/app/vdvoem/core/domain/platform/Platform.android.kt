package app.vdvoem.core.domain.platform

import java.util.Locale
import java.util.UUID

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun randomUuid(): String = UUID.randomUUID().toString()

actual fun platformLocaleLanguage(): String = Locale.getDefault().language
