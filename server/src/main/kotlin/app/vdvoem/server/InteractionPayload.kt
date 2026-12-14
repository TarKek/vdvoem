package app.vdvoem.server

import java.time.LocalDate
import kotlinx.serialization.json.*

internal fun PublishedEntry.validInteraction(fields: JsonObject): Boolean {
    fun string(key: String) = (fields[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    fun number(key: String) = (fields[key] as? JsonPrimitive)?.takeUnless { it.isString }
    fun text(key: String, limit: Int) = string(key)?.let { it.isNotBlank() && it.length <= limit } == true
    return when (kind) {
        "packing" -> {
            val date = string("date") ?: return false
            fields.keys.all { it in setOf("title", "assignment", "date", "lessonId") } &&
                text("title", 120) && ("lessonId" !in fields || text("lessonId", 128)) &&
                string("assignment") in setOf("OWNER", "OTHER", "BOTH", "NONE") &&
                date.length == 10 && runCatching { LocalDate.parse(date).year in 1900..2100 }.getOrDefault(false)
        }
        "packed" -> fields.size == 1 && number("packed")?.booleanOrNull != null
        "need" -> fields.size == 2 && string("choice") in setOf("LISTEN", "HUG", "HELP", "DISTRACT", "SPACE", "STAY") &&
            (string("note")?.length ?: 241) <= 240
        "needAck" -> fields.size == 1 && (number("version")?.longOrNull ?: 0) > 0
        "bingo" -> {
            val size = number("size")?.intOrNull ?: return false
            val tasks = fields["tasks"] as? JsonArray ?: return false
            val month = string("month") ?: return false
            fields.size == 3 && size in 3..5 && tasks.size == size * size &&
                Regex("[0-9]{4}-(0[1-9]|1[0-2])").matches(month) && !month.startsWith("0000") &&
                tasks.all { it is JsonPrimitive && it.isString && it.content.length in 1..200 && it.content == it.content.trim() } &&
                tasks.toSet().size == tasks.size
        }
        "bingoCell" -> fields.size == 3 && number("index")?.intOrNull in 0..24 && text("text", 200) &&
            number("done")?.booleanOrNull != null
        "drawing" -> {
            val paper = number("bg")?.intOrNull ?: return false
            val ink = string("ink") ?: return false
            // decodeDrawing читает только компактную ASCII-запись с фиксированным порядком полей.
            paper in 0..3 && payload.length <= 64_000 && validInk(ink) &&
                payload == """{"v":1,"bg":$paper,"ink":"$ink"}"""
        }
        else -> false
    }
}

/** Each stroke has a palette index, width, 12-bit point count, then pairs of 12-bit coordinates. */
private fun validInk(ink: String): Boolean {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    if (ink.any { it !in alphabet }) return false
    var offset = 0
    var points = 0
    var strokes = 0
    var visible = false
    while (offset < ink.length) {
        if (offset + 4 > ink.length || ++strokes > 256) return false
        val color = alphabet.indexOf(ink[offset])
        val count = alphabet.indexOf(ink[offset + 2]) * 64 + alphabet.indexOf(ink[offset + 3])
        if (color > 8 || alphabet.indexOf(ink[offset + 1]) > 2 || count == 0) return false
        if (color != 8) visible = true
        points += count
        if (points > 15_000) return false
        offset += 4 + count * 4
    }
    return visible && offset == ink.length
}
