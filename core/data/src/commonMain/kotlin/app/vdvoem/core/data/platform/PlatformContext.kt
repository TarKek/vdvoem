package app.vdvoem.core.data.platform

/** Платформенный контейнер постоянных каталогов приложения. */
expect abstract class PlatformContext

/** Постоянные файлы приложения; на Android это существующий Context.filesDir. */
expect fun appFilesDirectory(context: PlatformContext): String

/** Полный путь к БД; Android сохраняет Context.getDatabasePath(name). */
expect fun databasePath(context: PlatformContext, name: String): String

/** Короткая синхронная блокировка для единственного DataStore на каждый файл. */
internal expect class PlatformLock() {
    fun <T> withLock(block: () -> T): T
}
