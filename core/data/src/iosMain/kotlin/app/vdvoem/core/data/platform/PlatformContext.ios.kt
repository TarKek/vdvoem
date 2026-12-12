@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.core.data.platform

import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSUserDomainMask

/** Пути вычисляются внутри sandbox; они не зависят от временного каталога или процесса. */
actual abstract class PlatformContext {
    internal val applicationSupportPath: String by lazy {
        val directory = NSFileManager.defaultManager.URLForDirectory(
            directory = NSApplicationSupportDirectory,
            inDomain = NSUserDomainMask,
            appropriateForURL = null,
            create = true,
            error = null
        )
        requireNotNull(directory?.path) { "Не найден Application Support" } + "/vdvoem"
    }
}

/** Создаёт корневой iOS-контекст для регистрации общего DI. */
fun platformContext(): PlatformContext = object : PlatformContext() {}

/** Старое имя оставлено как source-compatible alias для iOS host. */
fun createPlatformContext(): PlatformContext = platformContext()

actual fun appFilesDirectory(context: PlatformContext): String =
    ensureDirectory("${context.applicationSupportPath}/files")

actual fun databasePath(context: PlatformContext, name: String): String =
    "${ensureDirectory("${context.applicationSupportPath}/databases")}/$name"

private fun ensureDirectory(path: String): String {
    check(
        NSFileManager.defaultManager.createDirectoryAtPath(
            path = path,
            withIntermediateDirectories = true,
            attributes = null,
            error = null
        )
    ) { "Не удалось создать каталог $path" }
    return path
}

internal actual class PlatformLock actual constructor() {
    private val lock = NSRecursiveLock()

    actual fun <T> withLock(block: () -> T): T {
        lock.lock()
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }
}
