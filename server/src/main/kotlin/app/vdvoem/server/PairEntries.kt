package app.vdvoem.server

import java.sql.Connection
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class PublishedEntry(
    val id: String, val kind: String, val payload: String, val ownerDeviceId: String,
    val pairId: String, val updatedAt: Long, val version: Long,
    val parentId: String = "", val deletedAt: Long? = null
)

private val collaborative = setOf("plan", "topic", "date", "packing")
private val parentKinds = mapOf(
    "answer" to "round", "topic" to "plan", "homeworkStatus" to "homework", "quizSheet" to "quizStart",
    "packed" to "packing", "needAck" to "need", "bingoCell" to "bingo"
)
private val immutable = setOf("round", "answer", "quizStart", "quizSheet", "bingo", "bingoCell")
private val allowed = collaborative + parentKinds.keys + immutable + setOf("mood", "support", "homework", "need", "drawing")
private val quizIds = setOf("compatibility", "love_language", "who_is_who", "home_money", "future_plans")

private fun quizKey(quiz: String, attempt: Int) = """{"quizId":"$quiz","attempt":$attempt}"""

internal fun PublishedEntry.validFor(pair: String, device: String): Boolean {
    if (pairId != pair || strictUuid(id) == null || strictUuid(ownerDeviceId) == null ||
        kind !in allowed || (device != ownerDeviceId && kind !in collaborative) ||
        version !in 1..Long.MAX_VALUE - 1 || updatedAt < 1 ||
        (if (kind in parentKinds) strictUuid(parentId) == null else parentId.isNotEmpty())) return false
    if (deletedAt != null) return deletedAt == updatedAt && payload.isEmpty() && kind !in immutable
    if (payload.toByteArray().size > (if (kind == "homework") 1_500_000 else 128_000)) return false
    val fields = runCatching { Json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return false
    fun validIndex(key: String, range: IntRange): Boolean {
        val value = fields[key] as? JsonPrimitive ?: return false
        return !value.isString && value.intOrNull?.let { it in range } == true
    }
    return when (kind) {
        "need", "needAck", "packing", "packed", "bingo", "bingoCell", "drawing" -> validInteraction(fields)
        "quizStart" -> fields.keys == setOf("quizId", "attempt") &&
            (fields["quizId"] as? JsonPrimitive)?.content in quizIds && validIndex("attempt", 1..Int.MAX_VALUE)
        "quizSheet" -> {
            val answers = fields["answers"] as? JsonArray ?: return false
            fields.size == 1 && answers.size == 7 && answers.all {
                it is JsonPrimitive && !it.isString && it.intOrNull in 0..3
            }
        }
        "round" -> fields.keys == setOf("question") && validIndex("question", 0..49)
        "answer" -> fields.keys == setOf("answer", "guess") && validIndex("answer", 0..3) && validIndex("guess", 0..3)
        else -> true
    }
}

private fun Connection.authorized(pair: UUID, device: String, hash: String?): Boolean {
    if (hash == null || strictUuid(device) == null) return false
    return prepareStatement("""
        SELECT 1 FROM devices d JOIN pairs p ON p.id=d.pair_id
        WHERE d.pair_id=? AND d.token_hash=? AND d.preferences_owner_device_id=?
          AND lower(d.device_key)=lower(?) AND p.deleted_at IS NULL
    """).use {
        it.setObject(1, pair)
        it.setString(2, hash)
        it.setObject(3, UUID.fromString(device))
        it.setString(4, device)
        it.executeQuery().use { rows -> rows.next() }
    }
}

internal fun Connection.pullEntries(pairId: String, device: String, hash: String?, since: Long): List<PublishedEntry> {
    val pair = UUID.fromString(pairId)
    if (!authorized(pair, device, hash)) return emptyList()
    // Чужой ответ доступен только участнику, уже зафиксировавшему обе части своего ответа.
    return prepareStatement("""
        SELECT e.* FROM pair_entries e WHERE e.pair_id=? AND e.revision>?
        AND (e.kind <> 'answer' OR e.owner_device_id=? OR EXISTS (
            SELECT 1 FROM pair_entries mine WHERE mine.pair_id=e.pair_id AND mine.parent_id=e.parent_id
              AND mine.kind='answer' AND mine.owner_device_id=? AND mine.deleted_at IS NULL))
        AND (e.kind <> 'quizSheet' OR e.deleted_at IS NOT NULL OR e.owner_device_id=? OR EXISTS (
            SELECT 1 FROM pair_entries theirs
            JOIN pair_entries mine ON mine.pair_id=theirs.pair_id AND mine.payload=theirs.payload
                AND mine.kind='quizStart' AND mine.deleted_at IS NULL AND mine.owner_device_id=?
            JOIN pair_entries sheet ON sheet.pair_id=mine.pair_id AND sheet.parent_id=mine.id
                AND sheet.kind='quizSheet' AND sheet.deleted_at IS NULL
            WHERE theirs.pair_id=e.pair_id AND theirs.id=e.parent_id AND theirs.deleted_at IS NULL))
        ORDER BY e.revision, e.parent_id NULLS FIRST
    """).use { sql ->
        sql.setObject(1, pair)
        sql.setLong(2, since)
        sql.setObject(3, UUID.fromString(device))
        sql.setObject(4, UUID.fromString(device))
        sql.setObject(5, UUID.fromString(device))
        sql.setObject(6, UUID.fromString(device))
        sql.executeQuery().use { rows -> buildList {
            while (rows.next()) add(PublishedEntry(
                rows.getString("id"), rows.getString("kind"), rows.getString("payload"),
                rows.getString("owner_device_id"), pairId, rows.getLong("updated_at"), rows.getLong("version"),
                rows.getString("parent_id").orEmpty(), rows.getLong("deleted_at").takeUnless { rows.wasNull() }
            ))
        } }
    }
}

/** Вызывается после блокировки строки пары, поэтому проверка родителя и запись атомарны. */
internal fun Connection.pushEntries(pairId: String, device: String, hash: String?, entries: List<PublishedEntry>): Int {
    val pair = UUID.fromString(pairId)
    if (!authorized(pair, device, hash)) return 0
    var count = 0
    for (entry in entries.sortedBy { it.parentId.isNotEmpty() }) {
        if (!entry.validFor(pairId, device)) continue
        val parent = entry.parentId.takeIf { it.isNotBlank() }?.let(UUID::fromString)
        val id = UUID.fromString(entry.id)
        if (parent != null && !prepareStatement("""
            SELECT owner_device_id, payload FROM pair_entries WHERE pair_id=? AND id=? AND kind=? AND deleted_at IS NULL
        """).use {
            it.setObject(1, pair)
            it.setObject(2, parent)
            it.setString(3, parentKinds.getValue(entry.kind))
            it.executeQuery().use { rows -> rows.next() && when (entry.kind) {
                "needAck" -> rows.getString(1) != device
                "bingoCell" -> {
                    val size = Json.parseToJsonElement(rows.getString(2)).jsonObject.getValue("size").jsonPrimitive.int
                    Json.parseToJsonElement(entry.payload).jsonObject.getValue("index").jsonPrimitive.int < size * size
                }
                else -> true
            } }
        }) continue
        var payload = entry.payload
        if (entry.kind == "quizStart") {
            val start = Json.parseToJsonElement(payload).jsonObject
            val quiz = start.getValue("quizId").jsonPrimitive.content
            val attempt = start.getValue("attempt").jsonPrimitive.int
            // Один и тот же ключ при одновременном старте с двух телефонов, независимо от часов.
            payload = quizKey(quiz, attempt)
            if (quizCount(pair, payload, completed = false) >= 2 ||
                attempt > 1 && quizCount(pair, quizKey(quiz, attempt - 1), completed = true) != 2) continue
        }
        if (entry.kind == "quizSheet") {
            val key = prepareStatement("""
                SELECT payload FROM pair_entries WHERE pair_id=? AND id=? AND owner_device_id=?
            """).use {
                it.setObject(1, pair)
                it.setObject(2, parent)
                it.setObject(3, UUID.fromString(device))
                it.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
            } ?: continue
            val answers = Json.parseToJsonElement(payload).jsonObject.getValue("answers").jsonArray
            if (Json.parseToJsonElement(key).jsonObject.getValue("quizId").jsonPrimitive.content == "compatibility" &&
                (answers[1].jsonPrimitive.int == 3 || answers[5].jsonPrimitive.int == 3)) continue
        }
        val inserted = if (entry.ownerDeviceId != device) 0 else prepareStatement("""
            INSERT INTO pair_entries(id,pair_id,owner_device_id,kind,parent_id,payload,updated_at,version,deleted_at)
            SELECT ?,?,?,?,?,?,?,?,? WHERE ? <> 'answer' OR
                (SELECT count(*) FROM pair_entries WHERE pair_id=? AND parent_id=? AND kind='answer') < 2
            ON CONFLICT DO NOTHING
        """).use {
            it.setObject(1, id)
            it.setObject(2, pair)
            it.setObject(3, UUID.fromString(device))
            it.setString(4, entry.kind)
            it.setObject(5, parent)
            it.setString(6, payload)
            it.setLong(7, entry.updatedAt)
            it.setLong(8, entry.version)
            it.setObject(9, entry.deletedAt)
            it.setString(10, entry.kind)
            it.setObject(11, pair)
            it.setObject(12, parent)
            it.executeUpdate()
        }
        val changed = if (inserted == 1 || entry.kind in immutable) inserted else prepareStatement("""
            UPDATE pair_entries SET payload=?,updated_at=?,version=?,deleted_at=?
            WHERE pair_id=? AND id=? AND owner_device_id=? AND kind=? AND parent_id IS NOT DISTINCT FROM ?
              AND (version,updated_at)<(?,?) AND (deleted_at IS NULL OR kind IN ('mood','support','homework'))
        """).use {
            it.setString(1, entry.payload)
            it.setLong(2, entry.updatedAt)
            it.setLong(3, entry.version)
            it.setObject(4, entry.deletedAt)
            it.setObject(5, pair)
            it.setObject(6, id)
            it.setObject(7, UUID.fromString(entry.ownerDeviceId))
            it.setString(8, entry.kind)
            it.setObject(9, parent)
            it.setLong(10, entry.version)
            it.setLong(11, entry.updatedAt)
            it.executeUpdate()
        }
        count += changed
        if (changed > 0 && entry.kind == "quizSheet") {
            // Поднимаем ревизию первого листа, даже если второй клиент уже прошёл его курсор.
            prepareStatement("""
                UPDATE pair_entries sheet SET revision=sheet.revision FROM pair_entries start, pair_entries other
                WHERE start.pair_id=? AND start.id=? AND other.pair_id=start.pair_id
                  AND other.kind='quizStart' AND other.payload=start.payload AND other.deleted_at IS NULL
                  AND sheet.pair_id=start.pair_id AND sheet.parent_id=other.id AND sheet.kind='quizSheet'
            """).use {
                it.setObject(1, pair)
                it.setObject(2, parent)
                it.executeUpdate()
            }
        }
        if (changed > 0 && entry.kind == "answer") {
            // Первая строка могла оказаться до курсора второго участника. Поднимаем обе ревизии.
            prepareStatement("UPDATE pair_entries SET revision=revision WHERE pair_id=? AND parent_id=? AND kind='answer'").use {
                it.setObject(1, pair)
                it.setObject(2, parent)
                it.executeUpdate()
            }
        }
        if (changed > 0 && entry.deletedAt != null) prepareStatement("""
            UPDATE pair_entries SET payload='',deleted_at=GREATEST(updated_at+1,?),updated_at=GREATEST(updated_at+1,?),version=version+1
            WHERE pair_id=? AND parent_id=? AND deleted_at IS NULL
        """).use {
            it.setLong(1, entry.updatedAt)
            it.setLong(2, entry.updatedAt)
            it.setObject(3, pair)
            it.setObject(4, id)
            it.executeUpdate()
        }
    }
    return count
}

private fun Connection.quizCount(pair: UUID, key: String, completed: Boolean): Int = prepareStatement("""
    SELECT count(*) FROM pair_entries s WHERE s.pair_id=? AND s.kind='quizStart' AND s.payload=?
      AND s.deleted_at IS NULL AND (NOT ? OR EXISTS (SELECT 1 FROM pair_entries sheet
        WHERE sheet.pair_id=s.pair_id AND sheet.parent_id=s.id AND sheet.kind='quizSheet' AND sheet.deleted_at IS NULL))
""").use {
    it.setObject(1, pair)
    it.setString(2, key)
    it.setBoolean(3, completed)
    it.executeQuery().use { rows -> rows.next(); rows.getInt(1) }
}

internal fun Connection.revokeEntries(pairId: String, owner: UUID) {
    prepareStatement("""
        UPDATE pair_entries SET payload='',deleted_at=updated_at+1,updated_at=updated_at+1,version=version+1
        WHERE pair_id=? AND deleted_at IS NULL AND
        ((owner_device_id=? AND kind IN ('mood','support','homework','homeworkStatus')) OR
         parent_id IN (SELECT id FROM pair_entries WHERE pair_id=? AND owner_device_id=? AND kind='homework') OR
          kind IN ('answer','round','quizStart','quizSheet','need','needAck','drawing','packing','packed','bingo','bingoCell'))
    """).use {
        it.setObject(1, UUID.fromString(pairId))
        it.setObject(2, owner)
        it.setObject(3, UUID.fromString(pairId))
        it.setObject(4, owner)
        it.executeUpdate()
    }
}
