package app.vdvoem.core.sync

import app.vdvoem.core.data.LocalChangeSignal
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.model.DiaryEntry
import app.vdvoem.core.domain.model.DiaryReminder
import app.vdvoem.core.domain.model.Gift
import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.Poke
import app.vdvoem.core.domain.model.QuizScore
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.repository.DiaryRepository
import app.vdvoem.core.domain.repository.DiaryReminderRepository
import app.vdvoem.core.domain.repository.GiftRepository
import app.vdvoem.core.domain.repository.LessonRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.PartnerPreferencesRepository
import app.vdvoem.core.domain.repository.PokeRepository
import app.vdvoem.core.domain.repository.PublishedEntry
import app.vdvoem.core.domain.repository.QuizScoreRepository
import app.vdvoem.core.domain.repository.TaskRepository
import app.vdvoem.core.domain.repository.WishRepository
import app.vdvoem.core.sync.SyncMappers.toDomain
import app.vdvoem.core.sync.SyncMappers.toDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Движок синхронизации: один проход = pull → применить (LWW) → push локальных изменений.
 *
 * Правила:
 * - `since` — непрозрачная серверная ревизия из `serverTime`, не часы телефона;
 * - при равном `updatedAt` канонична серверная запись;
 * - локальные изменения хранятся до подтверждения конкретной версии каждого ID;
 * - после успеха курсор обновляется, повторный проход не отправляет то же самое.
 *
 * Проходы сериализованы [mutex]: параллельные вызовы (воркер и кнопка «Синхронизировать сейчас»)
 * не дублируют запросы.
 */
class SyncEngine(
    private val settingsStore: SyncSettingsStore,
    private val api: SyncApi,
    private val pairRepository: PairRepository,
    private val calendarRepository: CalendarRepository,
    private val wishRepository: WishRepository,
    private val giftRepository: GiftRepository,
    private val pokeRepository: PokeRepository,
    private val quizScoreRepository: QuizScoreRepository,
    private val lessonRepository: LessonRepository,
    private val taskRepository: TaskRepository,
    private val cycleRepository: CycleRepository,
    private val diaryRepository: DiaryRepository,
    private val diaryReminderRepository: DiaryReminderRepository,
    private val statusHolder: SyncStatusHolder,
    /** Колбэк «пришло новое сердечко от партнёра»: уведомление рисует слой приложения. */
    private val pokeReceiver: suspend (List<Poke>) -> Unit = {},
    private val preferencesRepository: PartnerPreferencesRepository? = null,
    private val entries: app.vdvoem.core.domain.repository.PairEntryExchange? = null,
    private val quizReceiver: IncomingQuizHandler = IncomingQuizHandler { },
    private val transaction: suspend (suspend () -> Unit) -> Unit = { it() }
) {

    private val mutex = Mutex()

    private val _lastResult = MutableStateFlow<SyncResult?>(null)
    val lastResult: StateFlow<SyncResult?> = _lastResult.asStateFlow()

    /** Ждёт завершения текущего прохода перед сменой credentials. */
    suspend fun awaitIdle() {
        mutex.withLock { }
    }

    /** Создание сериализовано с pull/push; только первичная локальная пара переносит свои строки. */
    internal suspend fun createServerPair(
        nameA: String,
        nameB: String,
        sinceMillis: Long,
        birthdayA: Long?,
        birthdayB: Long?
    ) = mutex.withLock {
        withContext(NonCancellable) { finishPendingPreferenceDetach() }
        check(settingsStore.pendingPairJoin() == null) { "Сначала завершите подключение пары синхронизацией" }
        // Повтор после ошибки DataStore завершает уже созданную пару без второго POST /pairs.
        if (settingsStore.pendingPairCreation() != null) {
            withContext(NonCancellable) { finishPendingPairCreation() }
            return@withLock
        }
        val credentials = api.createPair(nameA, nameB, sinceMillis, birthdayA, birthdayB)
        // После ответа сервера отмена не должна оставить Room и credentials в разных состояниях.
        withContext(NonCancellable) {
            val source = pairRepository.getOrCreateLocal()
            val replacement = Pair(
                id = credentials.pairId,
                nameA = nameA,
                nameB = nameB,
                sinceMillis = sinceMillis,
                birthdayA = birthdayA,
                birthdayB = birthdayB
            )
            settingsStore.stagePairCreation(PendingPairCreation(source.id, replacement.toDto(), credentials))
            finishPendingPairCreation()
        }
    }

    /** Общие локальные записи не переносятся; своя карточка предпочтений следует за автором. */
    internal suspend fun useJoinedPair(credentials: PairCredentialsDto) = mutex.withLock {
        withContext(NonCancellable) {
            finishPendingPreferenceDetach()
            check(settingsStore.pendingPairCreation() == null) {
                "Сначала завершите создание текущей пары повторной синхронизацией"
            }
            settingsStore.stagePairJoin(credentials)
            settingsStore.finishPairJoin(credentials)
            preferencesRepository?.attachOwn(credentials.pairId)
        }
    }

    internal suspend fun resumeJoinedPair(): Boolean = mutex.withLock {
        withContext(NonCancellable) { finishPendingPreferenceDetach() }
        val pending = settingsStore.pendingPairJoin() ?: return@withLock false
        withContext(NonCancellable) {
            settingsStore.finishPairJoin(pending)
            preferencesRepository?.attachOwn(pending.pairId)
        }
        true
    }

    private suspend fun finishPendingPairCreation() {
        val creation = settingsStore.pendingPairCreation() ?: return
        val current = pairRepository.current()
        if (current?.id != creation.replacement.id) {
            check(current?.id == creation.sourceId) { "Локальная пара изменилась до завершения переноса" }
            if (settingsStore.wasServerPair(creation.sourceId)) {
                // После leave старые общие и локальные записи сохраняют прежний pairId.
                // Решение восстанавливается из durable settings и при повторе журнала.
                pairRepository.save(creation.replacement.toDomain())
            } else {
                pairRepository.promoteLocalPair(creation.sourceId, creation.replacement.toDomain())
            }
        }
        settingsStore.finishPairCreation(creation)
        preferencesRepository?.attachOwn(creation.credentials.pairId)
    }

    /** До любых запросов новой пары восстанавливает незавершённую очистку старой. */
    internal suspend fun resumePreferenceDetach() = mutex.withLock {
        withContext(NonCancellable) { finishPendingPreferenceDetach() }
    }

    private suspend fun finishPendingPreferenceDetach() {
        if (!settingsStore.pendingPreferenceDetach()) return
        settingsStore.clearCredentials()
        preferencesRepository?.detachPartner()
        entries?.detach()
        settingsStore.finishPreferenceDetach()
    }

    private suspend fun forgetPairLocked() = withContext(NonCancellable) {
        settingsStore.stagePreferenceDetach()
        finishPendingPreferenceDetach()
    }

    /** Credentials и удаление чужого кэша меняются под тем же lock, что pull/push. */
    internal suspend fun forgetPair() = mutex.withLock {
        forgetPairLocked()
    }

    internal suspend fun leaveServerPair() = mutex.withLock {
        val credentials = settingsStore.current()
        withContext(NonCancellable) { settingsStore.stagePreferenceDetach() }
        try {
            if (credentials.isConfigured) api.leavePair(credentials)
        } finally {
            withContext(NonCancellable) {
                finishPendingPreferenceDetach()
            }
        }
    }

    suspend fun syncOnce(): SyncResult = mutex.withLock {
        try {
            withContext(NonCancellable) {
                finishPendingPreferenceDetach()
                settingsStore.pendingPairJoin()?.let { settingsStore.finishPairJoin(it) }
                finishPendingPairCreation()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = "Не удалось завершить перенос данных пары: ${error.message.orEmpty()}"
            statusHolder.set(SyncStatus.Error(message))
            return@withLock SyncResult.Error(message, error).also { _lastResult.value = it }
        }
        settingsStore.deviceId()
        val settings = settingsStore.current()
        if (!settings.isConfigured) {
            statusHolder.set(SyncStatus.Error(NOT_CONFIGURED))
            return@withLock SyncResult.NotConfigured.also { _lastResult.value = it }
        }

        statusHolder.set(SyncStatus.Running)
        val pairId = settings.pairId

        try {
            LocalChangeSignal.muted {
            var pulled = 0
            var applied = 0

            val since = if (settingsStore.needsDateReconciliation()) 0L else settings.lastServerTime
            val remote = api.pull(since, settings)
            ensureCurrentPair(settings)
            preferencesRepository?.attachOwn(pairId)
            pulled += remote.size

            applied += applyRemote(remote, settings)
            val outgoing = collectLocalChanges(pairId)
            var serverTime = remote.serverTime.takeIf { it > 0L } ?: since
            for (batch in outgoing.batches()) {
                ensureCurrentPair(settings)
                val response = pushChanges(batch, remote.partnerPreferences, settings.copy(lastServerTime = serverTime))
                pulled += response.size
                applied += applyRemote(response, settings)
                serverTime = response.serverTime.takeIf { it > 0L } ?: serverTime

                // POST возвращает дельту. Отклонённая правка может проиграть строке до baseTime.
                // Не подтверждаем отправленный снимок, применяем только данные самого сервера.
                val sent = settingsStore.versionStamps(pairId, batch.copy(partnerPreferences = emptyList()))
                val returned = settingsStore.versionStamps(pairId, response)
                if (sent.any { (key, stamp) -> (returned[key] ?: Long.MIN_VALUE) < stamp }) {
                    val snapshot = api.pull(0, settings)
                    ensureCurrentPair(settings)
                    pulled += snapshot.size
                    applied += applyRemote(snapshot, settings)
                    serverTime = snapshot.serverTime.takeIf { it > 0L } ?: serverTime
                }
            }

            // Не продвигаем общий курсор по ответам отдельных пакетов. Следующий pull
            // должен получить также параллельные изменения старых типов сущностей.
            val pending = entries?.pending(settings.preferenceAccess()).orEmpty()
            for (batch in pending.entryBatches()) {
                ensureCurrentPair(settings)
                val reply = api.push(ChangesDto(pairEntries = batch), settings.copy(lastServerTime = serverTime))
                ensureCurrentPair(settings)
                applied += applyEntries(reply.pairEntries, settings)
                pulled += reply.pairEntries.size
            }
            ensureCurrentPair(settings)
            settingsStore.setLastServerTime(serverTime)

            val result = SyncResult.Success(pulled = pulled, applied = applied, serverTime = serverTime)
            _lastResult.value = result
            statusHolder.set(SyncStatus.Success(serverTime))
            result
            }
        } catch (cancelled: CancellationException) {
            statusHolder.set(SyncStatus.Idle)
            throw cancelled
        } catch (error: Exception) {
            if (error is SyncException && error.statusCode == 401) {
                try {
                    forgetPairLocked()
                } catch (cleanupError: Exception) {
                    error.addSuppressed(cleanupError)
                }
            }
            val message = error.message ?: "Ошибка синхронизации"
            val result = SyncResult.Error(message = message, cause = error)
            _lastResult.value = result
            statusHolder.set(SyncStatus.Error(message))
            result
        }
    }

    // --- применение серверных изменений (LWW) ---

    private suspend fun applyRemote(remote: ChangesDto, settings: SyncSettings): Int {
        val pairId = settings.pairId
        val incoming = mutableListOf<Poke>()
        var applied = 0
        var confirmed = remote.copy(partnerPreferences = emptyList())
        if (confirmed.size > confirmed.pairEntries.size) transaction {
            applied += applyPair(remote.pair)
            applied += applyEvents(remote.events, pairId)
            applied += applyWishes(remote.wishes, pairId)
            applied += applyGifts(remote.gifts, pairId)
            applied += applyPokes(remote.pokes, pairId, incoming)
            applied += applyQuizScores(remote.quizScores, pairId)
            applied += applyLessons(remote.lessons, pairId)
            applied += applyTasks(remote.tasks, pairId)
            applied += applyCycleDays(remote.cycleDays, pairId)
            applied += applyCycleSettings(remote.cycleSettings, pairId)
            applied += applyDiaryEntries(remote.diaryEntries, pairId)
            applied += applyDiaryReminders(remote.diaryReminders, pairId)
            confirmed = confirmed.copy(wishes = confirmedWishes(remote.wishes))
        }
        settingsStore.markPushed(pairId, confirmed)
        if (incoming.isNotEmpty()) pokeReceiver(incoming)
        applied += applyPreferences(remote.partnerPreferences, settings)
        applied += applyEntries(remote.pairEntries, settings)
        return applied
    }

    // Room 9→10 перенёс дату в UTC без изменения версии. Для той же версии берём
    // проверенную дату устройства, не вычисляя часовой пояс автора по текущему поясу.
    private fun migratedDate(remote: Long?, local: Long?): Long? {
        val day = 86_400_000L
        return if (local != null && remote != null && local % day == 0L && remote % day != 0L &&
            remote in (local - day + 1) until (local + day)) local else remote
    }

    private suspend fun applyPair(remote: PairDto?): Int {
        if (remote == null) return 0
        val local = pairRepository.current()
        // LWW сравнивает версии одного профиля; вступление в другую пару меняет сам профиль.
        if (local == null || local.id != remote.id || remote.updatedAt >= local.updatedAt && local.toDto() != remote) {
            val corrected = if (local?.id == remote.id && local.updatedAt == remote.updatedAt) {
                remote.copy(
                    sinceMillis = migratedDate(remote.sinceMillis, local.sinceMillis) ?: remote.sinceMillis,
                    birthdayA = migratedDate(remote.birthdayA, local.birthdayA),
                    birthdayB = migratedDate(remote.birthdayB, local.birthdayB)
                )
            } else remote
            val profile = corrected.toDomain()
            pairRepository.save(if (corrected == remote) profile else profile.copy(updatedAt = remote.updatedAt + 1))
            return 1
        }
        return 0
    }

    private suspend fun applyEvents(remote: List<EventDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        val localById = calendarRepository.observeEventsIncludingDeleted().first().associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            val event = dto.toDomain(fallbackPairId = pairId)
            if (local == null || dto.updatedAt >= local.updatedAt && event != local) {
                val date = if (local?.updatedAt == event.updatedAt && event.deletedAt == null)
                    migratedDate(event.dateMillis, local.dateMillis) else null
                calendarRepository.upsert(if (date != null && date != event.dateMillis)
                    event.copy(dateMillis = date, updatedAt = event.updatedAt + 1) else event)
                applied++
            }
        }
        return applied
    }

    private suspend fun applyWishes(remote: List<WishDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        // Tombstone тоже читаем: иначе удалённое желание «оживало» бы от старой копии.
        val localById = wishRepository.observeWishesIncludingDeleted().first().associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            // Пустой tombstone при отзыве видимости важнее офлайн-правки партнёра.
            val revoked = dto.deletedAt != null && dto.title.isEmpty() && local?.deletedAt == null
            if (revoked || shouldApplyRemote(local?.updatedAt, local?.deletedAt, dto.updatedAt)) {
                val wish = dto.toDomain(fallbackPairId = pairId)
                val merged = wish.copy(
                    experience = if (dto.experience == null && dto.deletedAt == null) local?.experience else wish.experience,
                    steps = if (dto.steps == null && dto.deletedAt == null) local?.steps.orEmpty() else wish.steps
                )
                if (merged != local) {
                    wishRepository.upsert(merged)
                    applied++
                }
            }
        }
        return applied
    }

    private suspend fun applyGifts(remote: List<GiftDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        val localById = giftRepository.observeGiftsIncludingDeleted().first().associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            if (shouldApplyRemote(local?.updatedAt, local?.deletedAt, dto.updatedAt)) {
                val gift = dto.toDomain(fallbackPairId = pairId)
                if (gift == local) return@forEach
                giftRepository.upsert(gift)
                applied++
            }
        }
        return applied
    }

    private suspend fun applyPokes(remote: List<PokeDto>, pairId: String, incoming: MutableList<Poke>): Int {
        if (remote.isEmpty()) return 0
        val byId = pokeRepository.observeIncludingDeleted().first().associateByTo(mutableMapOf()) { it.id }
        var applied = 0
        for (dto in remote) {
            val local = byId[dto.id]
            val poke = dto.toDomain(pairId)
            if (local == poke || local != null && local.updatedAt > dto.updatedAt) continue
            pokeRepository.save(poke)
            byId[dto.id] = poke
            if (local == null && poke.deletedAt == null) incoming += poke
            applied++
        }
        return applied
    }

    /** Только первый приём старта после записи в Room вызывает уведомление. */
    private suspend fun applyEntries(remote: List<PublishedEntry>, settings: SyncSettings): Int {
        val merged = entries?.merge(remote, settings.preferenceAccess()) ?: return 0
        for (start in merged.newQuizStarts) {
            try {
                quizReceiver.onStarted(start)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Уведомление не должно прерывать синхронизацию. Старт уже виден в списке тестов.
            }
        }
        return merged.applied
    }

    private suspend fun applyQuizScores(remote: List<QuizScoreDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        val localById = quizScoreRepository.observeIncludingDeleted().first().associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            val score = dto.toDomain(fallbackPairId = pairId)
            if (local == null || dto.updatedAt >= local.updatedAt && score != local) {
                quizScoreRepository.save(score)
                applied++
            }
        }
        return applied
    }

    /** Применяет уроки партнёра; возвращает число новых записей. */
    private suspend fun applyLessons(remote: List<LessonDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        val localById = lessonRepository.observeIncludingDeleted().first().associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            val lesson = dto.toDomain(fallbackPairId = pairId)
            if (local == null || dto.updatedAt >= local.updatedAt && lesson != local) {
                lessonRepository.save(lesson)
                applied++
            }
        }
        return applied
    }

    /** Применяет общие дела партнёра; tombstone не даёт воскресить удалённое. */
    private suspend fun applyTasks(remote: List<TaskDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        val localById = taskRepository.observeIncludingDeleted().first().associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            if (shouldApplyRemote(local?.updatedAt, local?.deletedAt, dto.updatedAt)) {
                val task = dto.toDomain(fallbackPairId = pairId)
                if (task == local) return@forEach
                taskRepository.save(task)
                applied++
            }
        }
        return applied
    }

    /** Применяет дни цикла партнёра; tombstone важнее старых локальных копий. */
    private suspend fun applyCycleDays(remote: List<CycleDayDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        val localById = cycleRepository.observeDaysIncludingDeleted().first().associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            if (shouldApplyRemote(local?.updatedAt, local?.deletedAt, dto.updatedAt)) {
                val day = dto.toDomain(fallbackPairId = pairId)
                if (day.toDto() == local?.toDto()) return@forEach
                val date = if (local?.updatedAt == day.updatedAt && day.deletedAt == null)
                    migratedDate(day.dateMillis, local.dateMillis) else null
                cycleRepository.saveDay(if (date != null && date != day.dateMillis)
                    day.copy(dateMillis = date, updatedAt = day.updatedAt + 1) else day)
                applied++
            }
        }
        return applied
    }

    /** Применяет настройки цикла пары; запись одна, конфликт решается по `updatedAt`. */
    private suspend fun applyCycleSettings(remote: List<CycleSettingsDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        val localById = cycleRepository.observeSettingsIncludingDeleted().first().associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            if (shouldApplyRemote(local?.updatedAt, local?.deletedAt, dto.updatedAt)) {
                val settings = dto.toDomain(fallbackPairId = pairId)
                if (settings == local) return@forEach
                cycleRepository.saveSettings(settings)
                applied++
            }
        }
        return applied
    }

    /** Применяет записи дневника партнёра; tombstone важнее старых локальных копий. */
    private suspend fun applyDiaryEntries(remote: List<DiaryDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        val localById = diaryRepository.observeEntriesIncludingDeleted().first().associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            val entry = dto.toDomain(fallbackPairId = pairId)
            if (local == null || dto.updatedAt >= local.updatedAt && entry != local) {
                diaryRepository.upsert(entry)
                applied++
            }
        }
        return applied
    }

    /**
     * Применяет общие напоминания дневника партнёра. Личные напоминания на сервер
     * не попадают и с сервера не приходят, поэтому конфликтовать с ними не могут.
     */
    private suspend fun applyDiaryReminders(remote: List<DiaryReminderDto>, pairId: String): Int {
        if (remote.isEmpty()) return 0
        val localById = diaryReminderRepository.observeRemindersIncludingDeleted().first()
            .associateBy { it.id }
        var applied = 0
        remote.forEach { dto ->
            val local = localById[dto.id]
            if (shouldApplyRemote(local?.updatedAt, local?.deletedAt, dto.updatedAt)) {
                val reminder = dto.toDomain(fallbackPairId = pairId)
                if (reminder == local) return@forEach
                diaryReminderRepository.upsert(reminder)
                applied++
            }
        }
        return applied
    }

    private suspend fun applyPreferences(returned: List<PartnerPreferencesDto>, settings: SyncSettings): Int {
        val repository = preferencesRepository ?: return 0
        // После rejoin сервер может вернуть прежний UUID той же пары и автора.
        val cachedByOwner = if (returned.any { !it.hasAllPreferenceFields && it.deletedAt == null }) {
            repository.observeAllIncludingDeleted().first()
                .filter { it.pairId == settings.pairId && it.deletedAt == null }
                .associate { it.ownerDeviceId to it.fields }
        } else emptyMap()
        val incoming = returned.map { dto ->
            val cached = if (dto.pairId == settings.pairId && dto.deletedAt == null) {
                cachedByOwner[dto.ownerDeviceId]
            } else null
            dto.toPreferenceDomain(cached)
        }
        repository.mergeRemote(incoming, settings.preferenceAccess())
        if (returned.isEmpty()) return 0

        // Поля, подставленные из Room, не подтверждают доставку. Сравниваем с исходным DTO.
        val current = repository.observeAllIncludingDeleted().first().associateBy { it.id }
        val confirmed = returned.filter { dto ->
            dto.pairId == settings.pairId && current[dto.id]?.toPreferenceDto() == dto
        }
        settingsStore.markPushed(settings.pairId, ChangesDto(partnerPreferences = confirmed))
        return returned.size
    }

    private fun WishDto.hasDetails() = !experience.isNullOrBlank() || !steps.isNullOrBlank() && steps != "[]"

    private suspend fun confirmedWishes(remote: List<WishDto>): List<WishDto> {
        if (remote.none { it.experience == null || it.steps == null }) return remote
        val cached = wishRepository.observeWishesIncludingDeleted().first().associateBy { it.id }
        return remote.filter { dto ->
            dto.deletedAt != null || (dto.experience != null && dto.steps != null) || cached[dto.id]?.toDto()?.hasDetails() != true
        }
    }

    // --- сбор локальных изменений ---

    private suspend fun pushChanges(
        outgoing: ChangesDto, pulled: List<PartnerPreferencesDto>, settings: SyncSettings
    ): ChangesDto {
        val response = api.push(outgoing, settings)
        ensureCurrentPair(settings)
        val sent = outgoing.partnerPreferences.singleOrNull() ?: return response
        fun own(dto: PartnerPreferencesDto) = dto.pairId == sent.pairId && dto.ownerDeviceId == sent.ownerDeviceId
        // Старый сервер мог принять эту версию без части полей. После обновления повтор
        // той же версии не меняет ревизию, и карточка может отсутствовать в обеих дельтах.
        val echoed = response.partnerPreferences.singleOrNull(::own)
        val stored = echoed ?: pulled.singleOrNull(::own) ?: run {
            if (settings.lastServerTime == 0L) return response
            val snapshot = api.pull(0, settings)
            ensureCurrentPair(settings)
            snapshot.partnerPreferences.singleOrNull(::own) ?: return response
        }
        if (!stored.hasAllPreferenceFields || !stored.sameLegacyRevisionAs(sent)) return response
        if (stored.copy(id = sent.id) == sent) {
            if (echoed != null) return response
            return response.copy(partnerPreferences = response.partnerPreferences + stored)
        }

        // Отличаются только расширения v16/v17. Не переотправляем поверх новой правки пользователя.
        if (sent.deletedAt != null || sent.version == Long.MAX_VALUE) return response
        val current = preferencesRepository?.observeAllIncludingDeleted()?.first()?.singleOrNull { it.id == sent.id }
        if (current?.toPreferenceDto() != sent) return response
        val retry = sent.copy(id = stored.id, version = sent.version + 1)
        val reply = api.push(ChangesDto(partnerPreferences = listOf(retry)), settings)
        ensureCurrentPair(settings)
        // Остальные изменения после первого push придут следующим pull с его курсора.
        val retried = reply.partnerPreferences.filter(::own)
        if (retried.isEmpty()) return response
        return response.copy(partnerPreferences = response.partnerPreferences.filterNot(::own) + retried)
    }

    private suspend fun collectLocalChanges(pairId: String): ChangesDto {
        val acknowledged = settingsStore.acknowledgements(pairId)
        val ownerId = settingsStore.deviceId()
        val preferences = preferencesRepository?.observeAllIncludingDeleted()?.first().orEmpty()
            .filter { it.pairId == pairId && it.ownerDeviceId == ownerId &&
                isPendingVersion(acknowledged, pairId, "preferences", it.id, it.updatedAt) }
        fun isPending(type: String, id: String, updatedAt: Long): Boolean =
            isPendingVersion(acknowledged, pairId, type, id, updatedAt)

        val localPair: Pair? = pairRepository.current()
            ?.takeIf { it.id == pairId && isPending("pair", it.id, it.updatedAt) }
        val events: List<CalendarEvent> = calendarRepository.observeEventsIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("event", it.id, it.updatedAt) }
        val wishes: List<Wish> = wishRepository.observeWishesIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("wish", it.id, it.updatedAt) }
        val gifts: List<Gift> = giftRepository.observeGiftsIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("gift", it.id, it.updatedAt) }
        val pokes: List<Poke> = pokeRepository.observeIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("poke", it.id, it.updatedAt) }
        val quizScores: List<QuizScore> = quizScoreRepository.observeIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("quiz", it.id, it.updatedAt) }
        val lessons: List<Lesson> = lessonRepository.observeIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("lesson", it.id, it.updatedAt) }
        val tasks: List<SharedTask> = taskRepository.observeIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("task", it.id, it.updatedAt) }
        val cycleDays: List<CycleDay> = cycleRepository.observeDaysIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("cycleDay", it.id, it.updatedAt) }
        val cycleSettings: List<CycleSettings> = cycleRepository.observeSettingsIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("cycleSettings", it.id, it.updatedAt) }
        val diaryEntries: List<DiaryEntry> = diaryRepository.observeEntriesIncludingDeleted().first()
            .filter { it.pairId == pairId && isPending("diary", it.id, it.updatedAt) }
        // Приватные напоминания — только на этом устройстве: в синк не уходят никогда.
        val diaryReminders: List<DiaryReminder> =
            diaryReminderRepository.observeRemindersIncludingDeleted().first()
                .filter { it.pairId == pairId && !it.isPrivate && isPending("diaryReminder", it.id, it.updatedAt) }

        return ChangesDto(
            pair = localPair?.toDto(),
            events = events.map { it.toDto() },
            wishes = wishes.map { it.toDto() },
            gifts = gifts.map { it.toDto() },
            pokes = pokes.map { it.toDto() },
            quizScores = quizScores.map { it.toDto() },
            lessons = lessons.map { it.toDto() },
            tasks = tasks.map { it.toDto() },
            cycleDays = cycleDays.map { it.toDto() },
            cycleSettings = cycleSettings.map { it.toDto() },
            diaryEntries = diaryEntries.map { it.toDto() },
            diaryReminders = diaryReminders.map { it.toDto() },
            partnerPreferences = preferences.map { it.toPreferenceDto() }
        )
    }

    private suspend fun ensureCurrentPair(snapshot: SyncSettings) {
        val current = settingsStore.current()
        check(
            current.pairId == snapshot.pairId &&
                current.deviceToken == snapshot.deviceToken &&
                current.baseUrl == snapshot.baseUrl
        ) { "Пара изменилась во время синхронизации; проход отменён" }
    }

    private companion object {
        const val NOT_CONFIGURED = "Синхронизация не настроена"
    }
}
