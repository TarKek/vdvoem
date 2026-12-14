package app.vdvoem.core.sync

import app.vdvoem.core.domain.repository.PublishedEntry
import kotlinx.serialization.encodeToString

private const val MAX_CHANGES = 5_000
private const val MAX_BODY = 2_000_000

internal fun ChangesDto.pushBody(baseTime: Long): String =
    SyncApi.wireJson.encodeToString(PushRequestDto(baseTime, this)).also {
        require(size <= MAX_CHANGES && it.encodeToByteArray().size <= MAX_BODY) {
            "Превышен лимит размера пакета синхронизации"
        }
    }

/** Тот же JSON, что в POST, включая экранирование и UTF-8. Массивы уже есть в пустой обёртке. */
internal fun ChangesDto.batches() = sequence<ChangesDto> {
    val envelope = ChangesDto().pushBody(Long.MAX_VALUE).encodeToByteArray().size
    var batch = ChangesDto(pair = pair)
    var bytes = batch.pushBody(Long.MAX_VALUE).encodeToByteArray().size
    suspend fun <T> SequenceScope<ChangesDto>.append(
        rows: List<T>, serializer: kotlinx.serialization.KSerializer<T>, put: ChangesDto.(List<T>) -> ChangesDto
    ) {
        var start = 0
        for ((index, row) in rows.withIndex()) {
            val length = SyncApi.wireJson.encodeToString(serializer, row).encodeToByteArray().size
            val count = index - start
            if (batch.size + count >= MAX_CHANGES || bytes + length + (if (count > 0) 1 else 0) > MAX_BODY) {
                require(batch.size + count > 0) { "Слишком большая запись для синхронизации" }
                yield(batch.put(rows.subList(start, index)))
                batch = ChangesDto()
                bytes = envelope
                start = index
            }
            bytes += length + if (index > start) 1 else 0
            require(bytes <= MAX_BODY) { "Слишком большая запись для синхронизации" }
        }
        batch = batch.put(rows.subList(start, rows.size))
    }
    append(events, EventDto.serializer()) { copy(events = it) }
    append(wishes, WishDto.serializer()) { copy(wishes = it) }
    append(gifts, GiftDto.serializer()) { copy(gifts = it) }
    append(pokes, PokeDto.serializer()) { copy(pokes = it) }
    append(quizScores, QuizScoreDto.serializer()) { copy(quizScores = it) }
    append(lessons, LessonDto.serializer()) { copy(lessons = it) }
    append(tasks, TaskDto.serializer()) { copy(tasks = it) }
    append(cycleDays, CycleDayDto.serializer()) { copy(cycleDays = it) }
    append(cycleSettings, CycleSettingsDto.serializer()) { copy(cycleSettings = it) }
    append(diaryEntries, DiaryDto.serializer()) { copy(diaryEntries = it) }
    append(diaryReminders, DiaryReminderDto.serializer()) { copy(diaryReminders = it) }
    append(partnerPreferences, PartnerPreferencesDto.serializer()) { copy(partnerPreferences = it) }
    append(pairEntries, PublishedEntry.serializer()) { copy(pairEntries = it) }
    if (!batch.isEmpty) yield(batch)
}

internal fun List<PublishedEntry>.entryBatches() = ChangesDto(pairEntries = this).batches().map { it.pairEntries }
