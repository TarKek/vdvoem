package app.vdvoem.core.domain.repository

import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface PairRepository {
    fun observe(): Flow<Pair?>
    suspend fun save(pair: Pair)
    suspend fun current(): Pair?

    /**
     * Стабильная локальная пара перед первой общей записью.
     * Room переопределяет метод транзакцией БД; default сериализует создание в простых fakes.
     */
    suspend fun getOrCreateLocal(): Pair = localPairCreationMutex.withLock {
        val existing = current()
        if (existing != null && existing.id.isNotEmpty() && existing.id != "local") {
            existing
        } else {
            val now = currentTimeMillis()
            val id = randomUuid()
            val created = existing?.copy(id = id) ?: Pair(
                id = id,
                nameA = "Я",
                nameB = "Партнёр",
                sinceMillis = now,
                updatedAt = now
            )
            save(created)
            created
        }
    }

    /**
     * Атомарно переносит все записи sourceId (включая tombstones) и заменяет профиль.
     * Хранилище без транзакционной реализации обязано явно отклонить операцию.
     */
    suspend fun promoteLocalPair(sourceId: String, replacement: Pair) {
        throw UnsupportedOperationException("Atomic pair promotion is not supported by this repository")
    }
}

private val localPairCreationMutex = Mutex()
