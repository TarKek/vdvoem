package app.vdvoem.core.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Сигнал «на устройстве изменились данные».
 *
 * Репозитории дёргают [notifyLocalWrite] после каждой записи, а слой приложения
 * отправляет синхронизацию. Так правка уезжает на сервер сразу, а не через 15 минут.
 *
 * Записи, которые делает сам движок синка, оборачиваются в [muted] — иначе
 * применённые с сервера данные вызывали бы новый проход по кругу.
 */
object LocalChangeSignal {

    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val changes: SharedFlow<Unit> = _changes.asSharedFlow()

    private val muteMutex = Mutex()
    private var muteDepth = 0

    suspend fun notifyLocalWrite() {
        val isMuted = muteMutex.withLock { muteDepth > 0 }
        if (!isMuted) _changes.emit(Unit)
    }

    suspend fun <T> muted(block: suspend () -> T): T {
        muteMutex.withLock { muteDepth++ }
        return try {
            block()
        } finally {
            muteMutex.withLock {
                check(muteDepth > 0) { "LocalChangeSignal mute depth underflow" }
                muteDepth--
            }
        }
    }
}
