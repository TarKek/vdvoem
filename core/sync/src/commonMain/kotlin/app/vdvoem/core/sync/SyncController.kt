package app.vdvoem.core.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Фасад для UI: настройки, вход в пару, разовая синхронизация.
 * Экрану не нужно знать ни про Ktor, ни про WorkManager.
 */
class SyncController(
    private val settingsStore: SyncSettingsStore,
    private val api: SyncApi,
    private val engine: SyncEngine,
    private val scheduler: SyncScheduling,
    private val statusHolder: SyncStatusHolder,
    private val pendingChanges: PendingChanges
) {
    private val transitions = Mutex()

    val settings: Flow<SyncSettings> = settingsStore.settings

    val status: Flow<SyncStatus> = statusHolder.state

    /** «Не отправлено N»: локальные правки, которые ещё не уехали на сервер. */
    val pendingCount: StateFlow<Int> = pendingChanges.pending

    /** Пересчитать число неотправленных записей (вызывается вручную, если нужно сразу). */
    suspend fun refreshPending(): Int = pendingChanges.refresh()

    suspend fun currentSettings(): SyncSettings = settingsStore.current()

    suspend fun setServerUrl(url: String) = transitions.withLock {
        val previous = settingsStore.current()
        if (previous.baseUrl != url.trim().trimEnd('/') && previous.isConfigured) engine.forgetPair()
        settingsStore.setServerUrl(url)
        if (settingsStore.current().isConfigured) scheduler.schedulePeriodic()
    }

    suspend fun setEnabled(enabled: Boolean) {
        settingsStore.setEnabled(enabled)
        if (enabled && settingsStore.current().isConfigured) {
            scheduler.schedulePeriodic()
            scheduler.syncNow()
        } else if (!enabled) {
            scheduler.cancelPeriodic()
        }
    }

    /** Создать пару: сохраняет токен и включает фоновую синхронизацию. */
    suspend fun createPair(
        nameA: String,
        nameB: String,
        sinceMillis: Long = 0L,
        birthdayA: Long? = null,
        birthdayB: Long? = null
    ): SyncResult = transitions.withLock {
        createPairLocked(nameA, nameB, sinceMillis, birthdayA, birthdayB)
    }

    private suspend fun createPairLocked(
        nameA: String, nameB: String, sinceMillis: Long, birthdayA: Long?, birthdayB: Long?
    ): SyncResult {
        try {
            engine.resumePreferenceDetach()
            engine.createServerPair(
                nameA = nameA,
                nameB = nameB,
                sinceMillis = sinceMillis,
                birthdayA = birthdayA,
                birthdayB = birthdayB
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return SyncResult.Error(error.message ?: "Не удалось создать пару", error)
        }
        scheduler.schedulePeriodic()
        return engine.syncOnce()
    }

    /** Вступить в пару по коду приглашения. */
    suspend fun joinPair(code: String): SyncResult = transitions.withLock { joinPairLocked(code) }

    private suspend fun joinPairLocked(code: String): SyncResult {
        try {
            engine.resumePreferenceDetach()
            if (engine.resumeJoinedPair()) {
                scheduler.schedulePeriodic()
                return engine.syncOnce()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return SyncResult.Error(error.message ?: "Не удалось завершить подключение пары", error)
        }
        val credentials = try {
            api.joinPair(code)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return SyncResult.Error(error.message ?: "Не удалось вступить в пару", error)
        }
        try {
            engine.useJoinedPair(credentials)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return SyncResult.Error(error.message ?: "Не удалось вступить в пару", error)
        }
        scheduler.schedulePeriodic()
        return engine.syncOnce()
    }

    /** Выход из пары на этом устройстве: задачи сняты, пара забыта, адрес сервера остаётся. */
    suspend fun leavePair() = transitions.withLock {
        scheduler.cancelPeriodic()
        engine.leaveServerPair()
    }

    /** Запустить синхронизацию в фоне (не дожидаясь результата). */
    fun syncInBackground() {
        scheduler.syncNow()
    }

    /** Синхронизировать прямо сейчас и дождаться итога. */
    suspend fun syncNow(): SyncResult {
        val result = engine.syncOnce()
        pendingChanges.refresh()
        return result
    }
}
