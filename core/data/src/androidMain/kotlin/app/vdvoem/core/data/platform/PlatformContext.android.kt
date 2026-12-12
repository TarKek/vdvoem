package app.vdvoem.core.data.platform

import android.content.Context

/** Keep Android Context direct for existing hosts and platform integrations. */
actual typealias PlatformContext = Context

fun unwrapPlatformContext(context: PlatformContext): Context = context

actual fun appFilesDirectory(context: PlatformContext): String =
    context.applicationContext.filesDir.absolutePath

actual fun databasePath(context: PlatformContext, name: String): String =
    context.applicationContext.getDatabasePath(name).apply {
        check(parentFile?.let { it.isDirectory || it.mkdirs() } == true) {
            "Не удалось создать каталог базы данных"
        }
    }.absolutePath

internal actual class PlatformLock actual constructor() {
    private val monitor = Any()

    actual fun <T> withLock(block: () -> T): T = synchronized(monitor, block)
}
