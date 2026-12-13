package app.vdvoem.feature.timetable

import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.plusDays
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val HOMEWORK = "homework"
private const val STATUS = "homeworkStatus"
internal const val HOMEWORK_BYTES = 1_500_000
internal const val HOMEWORK_PHOTOS = 4
internal const val JPEG_BYTES = 255_000
internal const val PHOTO_EDGE = 1600
private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }

@Serializable
internal enum class HomeworkStatus { TODO, IN_PROGRESS, DONE }

@Serializable
private data class StatusPayload(val status: HomeworkStatus)

/** Дата выдачи относится к конкретному повтору урока, срок сдачи меняется независимо. */
@Serializable
internal data class HomeworkPayload(
    val subject: String,
    val text: String,
    val dueDate: LocalDate,
    val dueMinute: Int? = null,
    val lessonId: String? = null,
    val lessonDate: LocalDate? = null,
    val photos: List<String> = emptyList(),
    val status: HomeworkStatus = HomeworkStatus.TODO
) {
    fun valid() = subject.isNotBlank() && (text.isNotBlank() || photos.isNotEmpty()) &&
        (dueMinute == null || dueMinute in 0..1439) && dueDate.year in 1900..2100 &&
        (lessonId == null && lessonDate == null || !lessonId.isNullOrBlank() && lessonDate != null) &&
        photos.size <= HOMEWORK_PHOTOS && photos.all { it.startsWith("/9j/") && it.length % 4 == 0 }

    fun belongsTo(lesson: Lesson, date: LocalDate) = lessonId == lesson.id && lessonDate == date
}

internal data class Homework(
    val id: String,
    val payload: HomeworkPayload,
    val mine: Boolean,
    val shared: Boolean,
    val response: HomeworkStatus? = null,
    val responseId: String? = null
) {
    val myStatus get() = if (mine) payload.status else response ?: HomeworkStatus.TODO
    val partnerStatus get() = if (mine) response else payload.status

    fun overdue(now: LocalDateTime): Boolean = myStatus != HomeworkStatus.DONE &&
        (payload.dueDate < now.date || payload.dueDate == now.date &&
            (payload.dueMinute ?: 1440) < now.hour * 60 + now.minute)
}

internal enum class HomeworkPeriod { ALL, TODAY, TOMORROW, OVERDUE }

internal fun List<Homework>.filtered(period: HomeworkPeriod, subject: String?, now: LocalDateTime) =
    filter { item ->
        (subject == null || item.payload.subject == subject) && when (period) {
            HomeworkPeriod.ALL -> true
            HomeworkPeriod.TODAY -> item.payload.dueDate == now.date
            HomeworkPeriod.TOMORROW -> item.payload.dueDate == now.date.plusDays(1)
            HomeworkPeriod.OVERDUE -> item.overdue(now)
        }
    }.sortedWith(compareBy({ it.myStatus == HomeworkStatus.DONE }, { it.payload.dueDate },
        { it.payload.dueMinute ?: 1440 }, { it.payload.subject }, { it.id }))

internal data class HomeworkFeed(val access: PreferenceAccess, val items: List<Homework>)

private inline fun <reified T> PairEntry.decode(): T? =
    runCatching { codec.decodeFromString<T>(payload) }.getOrNull()

private fun PairFeed.homework(): HomeworkFeed {
    val me = access.ownerDeviceId
    val responses = entries.filter { it.kind == STATUS && it.shared && it.parentId.isNotBlank() }
        .groupBy { it.parentId }
    val items = entries.mapNotNull { row ->
        if (row.kind != HOMEWORK || row.parentId.isNotEmpty()) return@mapNotNull null
        val mine = row.ownerDeviceId == me
        if (!mine && (!row.shared || !access.connected || row.pairId != access.pairId)) return@mapNotNull null
        val payload = row.decode<HomeworkPayload>()?.takeIf { it.valid() } ?: return@mapNotNull null
        val response = if (!row.shared || !access.connected || row.pairId != access.pairId) null else {
            responses[row.id].orEmpty().filter {
                it.pairId == row.pairId && it.ownerDeviceId != row.ownerDeviceId && (mine || it.ownerDeviceId == me)
            }.maxWithOrNull(compareBy({ it.updatedAt }, { it.version }, { it.id }))
        }
        Homework(row.id, payload, mine, row.shared, response?.decode<StatusPayload>()?.status, response?.id)
    }
    return HomeworkFeed(access, items)
}

internal enum class HomeworkResult { SAVED, TOO_LARGE, FAILED }

class HomeworkRepository(private val entries: PairEntryRepository) {
    private val writes = Mutex()

    internal fun observe(): Flow<HomeworkFeed> = entries.observe(HOMEWORK, STATUS)
        .map { it.homework() }.flowOn(Dispatchers.Default)

    internal suspend fun save(
        id: String, payload: HomeworkPayload, shared: Boolean, access: PreferenceAccess, editing: Boolean
    ): HomeworkResult = writes.withLock {
        val feed = observe().first()
        val old = feed.items.find { it.id == id }
        if (access != feed.access || !payload.valid() || (if (editing) old?.mine != true else old != null)) {
            return@withLock HomeworkResult.FAILED
        }
        write(id, payload, shared, access)
    }

    private suspend fun write(id: String, payload: HomeworkPayload, shared: Boolean, access: PreferenceAccess) =
        withContext(Dispatchers.Default) {
            val json = codec.encodeToString(payload)
            when {
                json.encodeToByteArray().size > HOMEWORK_BYTES -> HomeworkResult.TOO_LARGE
                entries.save(HOMEWORK, id, json, shared, access) -> HomeworkResult.SAVED
                else -> HomeworkResult.FAILED
            }
        }

    // Повторное нажатие до обновления UI должно менять уже созданный ответ.
    internal suspend fun setStatus(id: String, status: HomeworkStatus, access: PreferenceAccess) = writes.withLock {
        val feed = observe().first()
        val item = feed.items.find { it.id == id }
        when {
            feed.access != access || item == null -> HomeworkResult.FAILED
            item.mine -> write(id, item.payload.copy(status = status), item.shared, access)
            entries.save(STATUS, item.responseId ?: randomUuid(), codec.encodeToString(StatusPayload(status)),
                shared = true, access = access, parentId = id) -> HomeworkResult.SAVED
            else -> HomeworkResult.FAILED
        }
    }

    internal suspend fun remove(id: String, access: PreferenceAccess) = writes.withLock {
        val feed = observe().first()
        if (feed.access == access && feed.items.any { it.id == id && it.mine } && entries.remove(id, access)) {
            HomeworkResult.SAVED
        } else HomeworkResult.FAILED
    }
}
