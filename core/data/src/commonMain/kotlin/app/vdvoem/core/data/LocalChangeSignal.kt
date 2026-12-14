package app.vdvoem.core.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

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

    // Подавляем только записи из текущего прохода синхронизации и его дочерних корутин.
    private object Muted : AbstractCoroutineContextElement(Key) {
        object Key : CoroutineContext.Key<Muted>
    }

    suspend fun notifyLocalWrite() {
        if (coroutineContext[Muted.Key] == null) _changes.emit(Unit)
    }

    suspend fun <T> muted(block: suspend () -> T): T = withContext(Muted) { block() }
}
