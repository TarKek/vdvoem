package app.vdvoem.sync

import app.vdvoem.core.domain.model.WishExperienceCodec
import app.vdvoem.core.domain.model.WishStepsCodec

import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.model.DiaryEntry
import app.vdvoem.core.domain.model.DiaryMood
import app.vdvoem.core.domain.model.DiaryReminder
import app.vdvoem.core.domain.model.Flow
import app.vdvoem.core.domain.model.Gift
import app.vdvoem.core.domain.model.GiftStatus
import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.Poke
import app.vdvoem.core.domain.model.QuizScore
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishStatus
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntry
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** JSON v1 с необязательными коллекциями. Состояние подключения в файл не попадает. */
object PairBackup {

    const val VERSION = 1

    private val json = Json

    data class Snapshot(
        val pair: Pair?,
        val events: List<CalendarEvent>,
        val wishes: List<Wish>,
        val gifts: List<Gift>,
        val pokes: List<Poke> = emptyList(),
        val quizScores: List<QuizScore> = emptyList(),
        val lessons: List<Lesson> = emptyList(),
        val tasks: List<SharedTask> = emptyList(),
        val cycleDays: List<CycleDay> = emptyList(),
        val diaryEntries: List<DiaryEntry> = emptyList(),
        /**
         * Напоминания дневника. В отличие от синхронизации ручная копия включает и личные
         * (`isPrivate`): она переносит данные пары на новое устройство целиком.
         */
        val diaryReminders: List<DiaryReminder> = emptyList(),
        val cycleSettings: CycleSettings? = null,
        val pairEntries: List<PairEntry> = emptyList()
    ) {
        /** Сколько записей реально переносится — для сообщения «Загружено записей». */
        val total: Int
            get() = events.size + wishes.size + gifts.size + pokes.size + quizScores.size +
                lessons.size + tasks.size + cycleDays.size + diaryEntries.size + diaryReminders.size +
                pairEntries.size + listOfNotNull(pair, cycleSettings).size
    }

    fun export(snapshot: Snapshot): String {
        val root = buildJsonObject {
            put("version", VERSION)
            put("exportedAt", currentTimeMillis())
            putJsonArray("pairEntries") {
                snapshot.pairEntries.forEach { row ->
                    addJsonObject {
                        put("id", row.id)
                        put("pairId", row.pairId)
                        put("ownerDeviceId", row.ownerDeviceId)
                        put("kind", row.kind)
                        put("parentId", row.parentId)
                        put("shared", row.shared)
                        put("payload", row.payload)
                        put("updatedAt", row.updatedAt)
                        put("version", row.version)
                    }
                }
            }

            snapshot.pair?.let { pair ->
                putJsonObject("pair") {
                    put("id", pair.id)
                    put("nameA", pair.nameA)
                    put("nameB", pair.nameB)
                    put("sinceMillis", pair.sinceMillis)
                    putNullable("birthdayA", pair.birthdayA)
                    putNullable("birthdayB", pair.birthdayB)
                    put("updatedAt", pair.updatedAt)
                }
            }

            putJsonArray("events") {
                snapshot.events.forEach { event ->
                    addJsonObject {
                        put("id", event.id)
                        put("pairId", event.pairId)
                        put("title", event.title)
                        put("dateMillis", event.dateMillis)
                        put("annual", event.annual)
                        put("updatedAt", event.updatedAt)
                        putNullable("deletedAt", event.deletedAt)
                    }
                }
            }

            putJsonArray("wishes") {
                snapshot.wishes.forEach { wish ->
                    addJsonObject {
                        put("id", wish.id)
                        put("pairId", wish.pairId)
                        put("title", wish.title)
                        put("note", wish.note)
                        putNullable("priceEstimate", wish.priceEstimate)
                        put("status", wish.status.name)
                        put("updatedAt", wish.updatedAt)
                        putNullable("deletedAt", wish.deletedAt)
                        put("priority", wish.priority)
                        put("url", wish.url)
                        put("surprise", wish.surprise)
                        put("ownerDeviceId", wish.ownerDeviceId)
                        WishExperienceCodec.encode(wish.experience)?.let { put("experience", it) }
                        if (wish.steps.isNotEmpty()) put("steps", WishStepsCodec.encode(wish.steps))
                    }
                }
            }

            putJsonArray("gifts") {
                snapshot.gifts.forEach { gift ->
                    addJsonObject {
                        put("id", gift.id)
                        put("pairId", gift.pairId)
                        put("title", gift.title)
                        put("note", gift.note)
                        putNullable("budget", gift.budget)
                        put("status", gift.status.name)
                        put("updatedAt", gift.updatedAt)
                        putNullable("deletedAt", gift.deletedAt)
                        putNullable("wishId", gift.wishId)
                        put("surprise", gift.surprise)
                        put("ownerDeviceId", gift.ownerDeviceId)
                        putNullable("boughtAt", gift.boughtAt)
                        putNullable("givenAt", gift.givenAt)
                    }
                }
            }

            putJsonArray("pokes") {
                snapshot.pokes.forEach { poke ->
                    addJsonObject {
                        put("id", poke.id)
                        put("pairId", poke.pairId)
                        put("text", poke.text)
                        put("createdAt", poke.createdAt)
                        put("updatedAt", poke.updatedAt)
                        putNullable("deletedAt", poke.deletedAt)
                    }
                }
            }

            putJsonArray("quizScores") {
                snapshot.quizScores.forEach { score ->
                    addJsonObject {
                        put("id", score.id)
                        put("pairId", score.pairId)
                        put("quizId", score.quizId)
                        put("percent", score.percent)
                        put("passedAt", score.passedAt)
                        put("updatedAt", score.updatedAt)
                        putNullable("deletedAt", score.deletedAt)
                    }
                }
            }

            putJsonArray("lessons") {
                snapshot.lessons.forEach { lesson ->
                    addJsonObject {
                        put("id", lesson.id)
                        put("pairId", lesson.pairId)
                        put("subject", lesson.subject)
                        put("weekday", lesson.weekday)
                        put("startMinute", lesson.startMinute)
                        put("endMinute", lesson.endMinute)
                        put("room", lesson.room)
                        put("teacher", lesson.teacher)
                        put("textbookBy", lesson.textbookBy)
                        put("updatedAt", lesson.updatedAt)
                        putNullable("deletedAt", lesson.deletedAt)
                    }
                }
            }

            putJsonArray("tasks") {
                snapshot.tasks.forEach { task ->
                    addJsonObject {
                        put("id", task.id)
                        put("pairId", task.pairId)
                        put("title", task.title)
                        put("note", task.note)
                        putNullable("dueAt", task.dueAt)
                        put("isCompleted", task.isCompleted)
                        put("createdBy", task.createdBy)
                        put("createdAt", task.createdAt)
                        put("updatedAt", task.updatedAt)
                        putNullable("deletedAt", task.deletedAt)
                        put("version", task.version)
                    }
                }
            }

            putJsonArray("cycleDays") {
                snapshot.cycleDays.forEach { day ->
                    addJsonObject {
                        put("id", day.id)
                        put("pairId", day.pairId)
                        put("dateMillis", day.dateMillis)
                        put("period", day.period)
                        put("flow", day.flow.name)
                        put("symptoms", JsonArray(day.symptoms.map { JsonPrimitive(it) }))
                        put("mood", day.mood)
                        putNullable("weight", day.weight?.takeIf { it.isFinite() && it in 20f..300f })
                        put("note", day.note)
                        put("updatedAt", day.updatedAt)
                        putNullable("deletedAt", day.deletedAt)
                    }
                }
            }

            putJsonArray("diaryEntries") {
                snapshot.diaryEntries.forEach { entry ->
                    addJsonObject {
                        put("id", entry.id)
                        put("pairId", entry.pairId)
                        put("dateMillis", entry.dateMillis)
                        put("mood", entry.mood.name)
                        put("title", entry.title)
                        put("body", entry.body)
                        put("updatedAt", entry.updatedAt)
                        putNullable("deletedAt", entry.deletedAt)
                    }
                }
            }

            putJsonArray("diaryReminders") {
                snapshot.diaryReminders.forEach { reminder ->
                    addJsonObject {
                        put("id", reminder.id)
                        put("pairId", reminder.pairId)
                        put("text", reminder.text)
                        put("remindAt", reminder.remindAt)
                        put("isPrivate", reminder.isPrivate)
                        putNullable("doneAt", reminder.doneAt)
                        put("updatedAt", reminder.updatedAt)
                        putNullable("deletedAt", reminder.deletedAt)
                    }
                }
            }

            snapshot.cycleSettings?.let { settings ->
                putJsonObject("cycleSettings") {
                    put("id", settings.id)
                    put("pairId", settings.pairId)
                    put("cycleLength", settings.cycleLength)
                    put("periodLength", settings.periodLength)
                    put("updatedAt", settings.updatedAt)
                    putNullable("deletedAt", settings.deletedAt)
                }
            }
        }

        return root.toString()
    }

    fun hasValidIds(snapshot: Snapshot): Boolean {
        val ids = buildList {
            snapshot.pair?.id?.takeUnless { it.isLegacy() }?.let { add(it) }
            snapshot.events.forEach { add(it.id) }
            snapshot.wishes.forEach { add(it.id) }
            snapshot.gifts.forEach { add(it.id) }
            snapshot.pokes.forEach { add(it.id) }
            snapshot.quizScores.forEach { add(it.id) }
            snapshot.lessons.forEach { add(it.id) }
            snapshot.tasks.forEach { add(it.id) }
            snapshot.cycleDays.forEach { add(it.id) }
            snapshot.diaryEntries.forEach { add(it.id) }
            snapshot.diaryReminders.forEach { add(it.id) }
            snapshot.cycleSettings?.id?.takeUnless { it.isLegacy() }?.let { add(it) }
            snapshot.pairEntries.forEach { add(it.id) }
        }
        return ids.all(::isUuid) && snapshot.gifts.all { it.wishId?.let(::isUuid) != false }
    }

    /** Старые копии могли содержать только строки или sentinel вместо UUID пары. */
    internal fun prepare(source: Snapshot, localId: String?, connectedId: String?): Snapshot? = with(source) {
        if (total == 0 || !hasValidIds(source)) return null
        val pairs = mutableSetOf<String>()
        fun accept(id: String?) {
            if (id != null && !id.isLegacy()) pairs += id
        }
        accept(localId)
        accept(connectedId)
        accept(pair?.id)
        fun <T> unique(rows: List<T>, id: (T) -> String, owner: (T) -> String): Boolean {
            val seen = mutableSetOf<String>()
            return rows.all { accept(owner(it)); seen.add(id(it).lowercase()) }
        }
        if (!unique(events, CalendarEvent::id, CalendarEvent::pairId) ||
            !unique(wishes, Wish::id, Wish::pairId) || !unique(gifts, Gift::id, Gift::pairId) ||
            !unique(pokes, Poke::id, Poke::pairId) || !unique(quizScores, QuizScore::id, QuizScore::pairId) ||
            !unique(lessons, Lesson::id, Lesson::pairId) || !unique(tasks, SharedTask::id, SharedTask::pairId) ||
            !unique(cycleDays, CycleDay::id, CycleDay::pairId) ||
            !unique(diaryEntries, DiaryEntry::id, DiaryEntry::pairId) ||
            !unique(diaryReminders, DiaryReminder::id, DiaryReminder::pairId) ||
            !unique(pairEntries, PairEntry::id, PairEntry::pairId)) return null
        accept(cycleSettings?.pairId)
        if (pairs.size > 1 || pairs.any { !isUuid(it) }) return null
        val target = pairs.singleOrNull() ?: randomUuid()
        if (pairEntries.any { it.pairId != target || !validEntry(it) }) return null
        return copy(
            pair = pair?.copy(id = target) ?: if (localId == null || localId.isLegacy())
                Pair(target, "", "", 0L, updatedAt = 0L) else null,
            events = events.map { it.copy(pairId = target) },
            wishes = wishes.map { it.copy(pairId = target) },
            gifts = gifts.map { it.copy(pairId = target) },
            pokes = pokes.map { it.copy(pairId = target) },
            quizScores = quizScores.map { it.copy(pairId = target) },
            lessons = lessons.map { it.copy(pairId = target) },
            tasks = tasks.map { it.copy(pairId = target) },
            cycleDays = cycleDays.map { it.copy(pairId = target) },
            diaryEntries = diaryEntries.map { it.copy(pairId = target) },
            diaryReminders = diaryReminders.map { it.copy(pairId = target) },
            cycleSettings = cycleSettings?.copy(id = cycleSettings.id.takeUnless { it.isLegacy() } ?: target, pairId = target)
        )
    }

    internal val parents = mapOf("topic" to "plan", "homeworkStatus" to "homework", "answer" to "round",
        "quizSheet" to "quizStart")
    internal val collaborative = setOf("date", "plan", "topic")
    internal val personal = setOf("mood", "support", "homework")
    internal val immutable = setOf("round", "answer", "quizStart", "quizSheet")
    internal val kinds = collaborative + personal + immutable + "homeworkStatus"

    internal fun validEntry(row: PairEntry): Boolean = with(row) {
        if (kind !in kinds || !isUuid(id) || !isUuid(pairId) || !isUuid(ownerDeviceId) ||
            version !in 1L until Long.MAX_VALUE || updatedAt !in 1L until Long.MAX_VALUE ||
            (!shared && kind !in personal) || (if (kind in parents) !isUuid(parentId) else parentId.isNotEmpty()) ||
            payload.encodeToByteArray().size > (if (kind == "homework") 1_500_000 else 128_000)) return false
        val fields = try { json.parseToJsonElement(payload) as? JsonObject } catch (_: IllegalArgumentException) { null }
            ?: return false
        fun index(value: JsonElement?, range: IntRange) = value is JsonPrimitive && !value.isString &&
            value.intOrNull?.let { it in range } == true
        when (kind) {
            "round" -> fields.size == 1 && index(fields["question"], 0..49)
            "answer" -> fields.size == 2 && index(fields["answer"], 0..3) && index(fields["guess"], 0..3)
            "quizStart" -> fields.size == 2 && index(fields["attempt"], 1..Int.MAX_VALUE) &&
                (fields["quizId"] as? JsonPrimitive)?.content in setOf("compatibility", "love_language", "who_is_who", "home_money", "future_plans")
            "quizSheet" -> fields.size == 1 && (fields["answers"] as? JsonArray)?.let { answers ->
                answers.size == 7 && answers.all { index(it, 0..3) }
            } == true
            else -> true
        }
    }

    internal fun quizKey(row: PairEntry): String {
        val fields = json.parseToJsonElement(row.payload) as JsonObject
        return """{"quizId":${fields["quizId"]},"attempt":${fields["attempt"]}}"""
    }

    /** Возвращает null, если файл не наш или повреждён. */
    fun parse(raw: String): Snapshot? {
        return try {
            val root = json.parseToJsonElement(raw) as? JsonObject ?: return null
            if ((root["version"] as? JsonPrimitive)?.content?.toIntOrNull() != VERSION) return null

        val pair = root.optJSONObject("pair")?.let { json ->
            Pair(
                id = json.getString("id"),
                nameA = json.getString("nameA"),
                nameB = json.getString("nameB"),
                sinceMillis = json.getLong("sinceMillis"),
                birthdayA = json.optLongOrNull("birthdayA"),
                birthdayB = json.optLongOrNull("birthdayB"),
                updatedAt = json.optLong("updatedAt", 0L)
            )
        }

        val snapshot = Snapshot(
            pair = pair,
            pairEntries = root.optJSONArray("pairEntries").mapObjects { row ->
                require(row.isNull("deletedAt"))
                PairEntry(row.getString("id"), row.getString("kind"), row.getString("payload"),
                    row.getString("ownerDeviceId"), row.getString("pairId"),
                    requireNotNull((row["shared"] as? JsonPrimitive)?.booleanOrNull),
                    requireNotNull((row["updatedAt"] as? JsonPrimitive)?.longOrNull),
                    requireNotNull((row["version"] as? JsonPrimitive)?.longOrNull), row.optString("parentId"))
            },
            events = root.optJSONArray("events").mapObjects { json ->
                CalendarEvent(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    title = json.getString("title"),
                    dateMillis = json.getLong("dateMillis"),
                    annual = json.optBoolean("annual", false),
                    updatedAt = json.optLong("updatedAt", 0L),
                    deletedAt = json.optLongOrNull("deletedAt")
                )
            },
            wishes = root.optJSONArray("wishes").mapObjects { json ->
                Wish(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    title = json.getString("title"),
                    note = json.optString("note"),
                    priceEstimate = json.optLongOrNull("priceEstimate"),
                    status = enumOrDefault(json.optString("status"), WishStatus.WANTED),
                    updatedAt = json.optLong("updatedAt", 0L),
                    priority = json.optInt("priority", Wish.PRIORITY_NORMAL),
                    experience = WishExperienceCodec.decode(json.optString("experience")),
                    steps = WishStepsCodec.decode(json.optString("steps")),
                    url = json.optString("url"),
                    surprise = json.optBoolean("surprise", false),
                    ownerDeviceId = json.optString("ownerDeviceId"),
                    deletedAt = json.optLongOrNull("deletedAt")
                )
            },
            gifts = root.optJSONArray("gifts").mapObjects { json ->
                Gift(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    title = json.getString("title"),
                    note = json.optString("note"),
                    budget = json.optLongOrNull("budget"),
                    status = enumOrDefault(json.optString("status"), GiftStatus.IDEA),
                    updatedAt = json.optLong("updatedAt", 0L),
                    wishId = if (json.isNull("wishId")) null else json.optString("wishId").ifBlank { null },
                    deletedAt = json.optLongOrNull("deletedAt"),
                    surprise = json.optBoolean("surprise", false),
                    ownerDeviceId = json.optString("ownerDeviceId"),
                    boughtAt = json.optLongOrNull("boughtAt"),
                    givenAt = json.optLongOrNull("givenAt")
                )
            },
            pokes = root.optJSONArray("pokes").mapObjects { json ->
                Poke(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    text = json.optString("text"),
                    createdAt = json.optLong("createdAt", 0L),
                    updatedAt = json.optLong("updatedAt", 0L),
                    deletedAt = json.optLongOrNull("deletedAt")
                )
            },
            quizScores = root.optJSONArray("quizScores").mapObjects { json ->
                QuizScore(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    quizId = json.optString("quizId"),
                    percent = json.optInt("percent", 0),
                    passedAt = json.optLong("passedAt", 0L),
                    updatedAt = json.optLong("updatedAt", 0L),
                    deletedAt = json.optLongOrNull("deletedAt")
                )
            },
            lessons = root.optJSONArray("lessons").mapObjects { json ->
                Lesson(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    subject = json.optString("subject"),
                    weekday = json.optInt("weekday", 1),
                    startMinute = json.optInt("startMinute", 0),
                    endMinute = json.optInt("endMinute", 0),
                    room = json.optString("room"),
                    teacher = json.optString("teacher"),
                    textbookBy = json.optString("textbookBy"),
                    updatedAt = json.optLong("updatedAt", 0L),
                    deletedAt = json.optLongOrNull("deletedAt")
                )
            },
            tasks = root.optJSONArray("tasks").mapObjects { json ->
                SharedTask(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    title = json.optString("title"),
                    note = json.optString("note"),
                    dueAt = json.optLongOrNull("dueAt"),
                    isCompleted = json.optBoolean("isCompleted", false),
                    createdBy = json.optString("createdBy"),
                    createdAt = json.optLong("createdAt", 0L),
                    updatedAt = json.optLong("updatedAt", 0L),
                    deletedAt = json.optLongOrNull("deletedAt"),
                    version = json.optLong("version", 1L).coerceAtLeast(1L)
                )
            },
            cycleDays = root.optJSONArray("cycleDays").mapObjects { json ->
                CycleDay(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    dateMillis = json.optLong("dateMillis", 0L),
                    period = json.optBoolean("period", false),
                    flow = enumOrDefault(json.optString("flow"), Flow.NONE),
                    symptoms = json.optJSONArray("symptoms").toStringList(),
                    mood = json.optString("mood"),
                    weight = if (json.isNull("weight")) null else
                        json.optDouble("weight", 0.0).toFloat().takeIf { it.isFinite() && it in 20f..300f },
                    note = json.optString("note"),
                    updatedAt = json.optLong("updatedAt", 0L),
                    deletedAt = json.optLongOrNull("deletedAt")
                )
            },
            diaryEntries = root.optJSONArray("diaryEntries").mapObjects { json ->
                DiaryEntry(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    dateMillis = json.optLong("dateMillis", 0L),
                    mood = enumOrDefault(json.optString("mood"), DiaryMood.CALM),
                    title = json.optString("title"),
                    body = json.optString("body"),
                    updatedAt = json.optLong("updatedAt", 0L),
                    deletedAt = json.optLongOrNull("deletedAt")
                )
            },
            diaryReminders = root.optJSONArray("diaryReminders").mapObjects { json ->
                DiaryReminder(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    text = json.optString("text"),
                    remindAt = json.optLong("remindAt", 0L),
                    isPrivate = json.optBoolean("isPrivate", false),
                    doneAt = json.optLongOrNull("doneAt"),
                    updatedAt = json.optLong("updatedAt", 0L),
                    deletedAt = json.optLongOrNull("deletedAt")
                )
            },
            cycleSettings = root.optJSONObject("cycleSettings")?.let { json ->
                CycleSettings(
                    id = json.getString("id"),
                    pairId = json.optString("pairId"),
                    cycleLength = json.optInt("cycleLength", 28),
                    periodLength = json.optInt("periodLength", 5),
                    updatedAt = json.optLong("updatedAt", 0L),
                    deletedAt = json.optLongOrNull("deletedAt")
                )
            }
        )
        snapshot
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

private fun String.isLegacy() = isEmpty() || this == "local"
private val uuid = Regex("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}")
private fun isUuid(value: String) = uuid.matches(value)

private fun JsonObjectBuilder.putNullable(key: String, value: Long?) {
    put(key, value?.let { JsonPrimitive(it) } ?: JsonNull)
}

private fun JsonObjectBuilder.putNullable(key: String, value: Float?) {
    put(key, value?.let { JsonPrimitive(it) } ?: JsonNull)
}

private fun JsonObjectBuilder.putNullable(key: String, value: String?) {
    put(key, value?.let { JsonPrimitive(it) } ?: JsonNull)
}

private fun <T> JsonArray?.mapObjects(transform: (JsonObject) -> T): List<T> {
    if (this == null) return emptyList()
    return buildList {
        for (element in this@mapObjects) {
            add(transform(requireNotNull(element as? JsonObject)))
        }
    }
}

private fun JsonObject.optLongOrNull(key: String): Long? =
    if (isNull(key)) null else getLong(key)

private fun JsonArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return mapNotNull { it.takeUnless { element -> element == JsonNull }?.stringValue()?.takeIf(String::isNotBlank) }
}

private inline fun <reified T : Enum<T>> enumOrDefault(name: String, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default

// Сохраняем преобразования opt/get из Android JSON v1, включая числа в строках.
private fun JsonObject.optJSONObject(key: String): JsonObject? =
    if (isNull(key)) null else requireNotNull(this[key] as? JsonObject)

private fun JsonObject.optJSONArray(key: String): JsonArray? =
    if (isNull(key)) null else requireNotNull(this[key] as? JsonArray)

private fun JsonObject.isNull(key: String): Boolean = this[key] == null || this[key] == JsonNull

private fun JsonElement.stringValue(): String =
    when (this) {
        JsonNull -> ""
        is JsonPrimitive -> contentOrNull.orEmpty()
        else -> toString()
    }

private fun JsonObject.getString(key: String): String {
    val value = this[key] as? JsonPrimitive
    return value?.contentOrNull ?: throw IllegalArgumentException("Отсутствует поле $key")
}

private fun JsonObject.optString(key: String): String =
    this[key]?.takeUnless { it == JsonNull }?.stringValue().orEmpty()

private fun JsonElement?.longValueOrNull(): Long? {
    val primitive = this as? JsonPrimitive ?: return null
    return if (primitive.isString) {
        primitive.content.toLongOrNull() ?: primitive.content.toDoubleOrNull()?.toLong()
    } else {
        primitive.longOrNull ?: primitive.doubleOrNull?.toLong()
    }
}

private fun JsonObject.getLong(key: String): Long =
    this[key].longValueOrNull() ?: throw IllegalArgumentException("Неверное число в поле $key")

private fun JsonObject.optLong(key: String, fallback: Long = 0L): Long =
    if (isNull(key)) fallback else getLong(key)

private fun JsonObject.optInt(key: String, fallback: Int = 0): Int {
    val primitive = this[key] as? JsonPrimitive ?: return fallback
    return if (primitive.isString) {
        primitive.content.toIntOrNull() ?: primitive.content.toDoubleOrNull()?.toInt() ?: fallback
    } else {
        primitive.longOrNull?.toInt() ?: primitive.doubleOrNull?.toInt() ?: fallback
    }
}

private fun JsonObject.optDouble(key: String, fallback: Double): Double =
    (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull() ?: fallback

private fun JsonObject.optBoolean(key: String, fallback: Boolean): Boolean =
    when ((this[key] as? JsonPrimitive)?.content?.lowercase()) {
        "true" -> true
        "false" -> false
        else -> fallback
    }
