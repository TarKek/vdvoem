package app.vdvoem.feature.mood

import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val KIND = "mood"
internal const val COMMENT_LIMIT = 200
private val json = Json { ignoreUnknownKeys = true }

@Serializable
internal enum class Mood { VERY_LOW, LOW, NEUTRAL, GOOD, GREAT }

/** Календарный день автора не меняется из-за смены часового пояса или правки записи. */
@Serializable
private data class MoodPayload(val date: LocalDate, val mood: Mood, val comment: String = "")

internal data class MoodEntry(
    val id: String,
    val date: LocalDate,
    val mood: Mood,
    val comment: String,
    val shared: Boolean,
    val mine: Boolean,
    val version: Long
)

internal data class MoodDay(val date: LocalDate, val own: MoodEntry?, val partner: MoodEntry?)

internal data class MoodFeed(val access: PreferenceAccess, val days: List<MoodDay>) {
    fun own(date: LocalDate) = days.firstOrNull { it.date == date }?.own
}

private fun PairEntry.decode(access: PreferenceAccess): MoodEntry? {
    if (kind != KIND || parentId.isNotEmpty() || ownerDeviceId.isBlank() || access.ownerDeviceId.isBlank()) return null
    val mine = ownerDeviceId == access.ownerDeviceId
    if (!mine && (!shared || !access.connected || pairId.isBlank() || pairId != access.pairId)) return null
    val data = try {
        json.decodeFromString<MoodPayload>(payload)
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (data.comment.length > COMMENT_LIMIT) return null
    return MoodEntry(id, data.date, data.mood, data.comment, shared, mine, version)
}

private fun PairFeed.toMoods(): MoodFeed {
    val days = entries.sortedByDescending { it.updatedAt }
        .mapNotNull { it.decode(access) }
        .groupBy { it.date }
        .map { (date, marks) -> MoodDay(date, marks.firstOrNull { it.mine }, marks.firstOrNull { !it.mine }) }
        .sortedByDescending { it.date }
    return MoodFeed(access, days)
}

/** Один экземпляр на приложение. Главная и экран могут одновременно отметить один день. */
class MoodRepository(private val entries: PairEntryRepository) {
    private val writes = Mutex()

    internal fun observe(): Flow<MoodFeed> = entries.observe(KIND).map { it.toMoods() }.flowOn(Dispatchers.Default)

    internal suspend fun mark(access: PreferenceAccess, date: LocalDate, mood: Mood): Boolean = writes.withLock {
        // Повторный тап может прийти до доставки предыдущего изменения обоим экранам.
        val current = observe().first()
        if (current.access != access || access.ownerDeviceId.isBlank()) return@withLock false
        val old = current.own(date)
        // Личную запись, в том числе после выхода из пары, публикует только редактор.
        if (old?.shared == false) return@withLock false
        if (old?.mood == mood) return@withLock true
        save(access, old?.id ?: randomUuid(), MoodPayload(date, mood, old?.comment.orEmpty()))
    }

    internal suspend fun edit(
        access: PreferenceAccess, original: MoodEntry, mood: Mood, comment: String
    ): Boolean = writes.withLock {
        if (comment.length > COMMENT_LIMIT || !isCurrent(access, original)) return@withLock false
        save(access, original.id, MoodPayload(original.date, mood, comment.trim()))
    }

    internal suspend fun remove(access: PreferenceAccess, original: MoodEntry): Boolean = writes.withLock {
        isCurrent(access, original) && entries.remove(original.id, access)
    }

    private suspend fun isCurrent(access: PreferenceAccess, original: MoodEntry): Boolean {
        if (!original.mine) return false
        val current = observe().first()
        return current.access == access && current.own(original.date) == original
    }

    private suspend fun save(access: PreferenceAccess, id: String, payload: MoodPayload) =
        entries.save(KIND, id, json.encodeToString(payload), shared = true, access = access)
}
