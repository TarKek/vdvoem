package app.vdvoem.widget.drawing

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairFeed

// Цвета и толщина принадлежат самому рисунку. На двух устройствах палитра должна совпадать.
internal val papers = intArrayOf(0xfffffaf1.toInt(), 0xffffdfdf.toInt(), 0xffd6f5eb.toInt(), 0xff20223d.toInt())
internal val paints = intArrayOf(0xff182039.toInt(), 0xffd13658.toInt(), 0xffeb7034.toInt(), 0xffffc63b.toInt(),
    0xff00876f.toInt(), 0xff286bda.toInt(), 0xff8842ba.toInt(), 0xffffffff.toInt())
internal val widths = floatArrayOf(24f, 60f, 156f)
internal const val ERASER = 8
internal const val GRID = 4095
internal const val MAX_POINTS = 15000
internal const val MAX_LINES = 256
private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
private const val HEAD = "{\"v\":1,\"bg\":"
private const val BODY = ",\"ink\":\""
private const val END = "\"}"

internal data class Dot(val x: Int, val y: Int)
internal data class Line(val paint: Int, val width: Int, val points: List<Dot>) {
    fun color(paper: Int) = if (paint == ERASER) papers[paper] else paints[paint]

    // Средние точки соседних отрезков дают общую касательную в стыках кривых.
    inline fun trace(move: (Float, Float) -> Unit, curve: (Float, Float, Float, Float) -> Unit,
                     finish: (Float, Float) -> Unit) {
        move(points.first().x.toFloat(), points.first().y.toFloat())
        for (i in 1 until points.lastIndex) {
            val p = points[i]
            val next = points[i + 1]
            curve(p.x.toFloat(), p.y.toFloat(), (p.x + next.x) / 2f, (p.y + next.y) / 2f)
        }
        finish(points.last().x.toFloat(), points.last().y.toFloat())
    }
}

internal data class Drawing(val paper: Int = 0, val lines: List<Line> = emptyList()) {
    val pointCount = lines.sumOf { it.points.size }
    val full = pointCount >= MAX_POINTS || lines.size >= MAX_LINES
    val hasInk = lines.any { it.paint != ERASER }

    fun encode() = buildString {
        append(HEAD).append(paper).append(BODY)
        fun pair(value: Int) { append(ALPHABET[value shr 6]).append(ALPHABET[value and 63]) }
        for (line in lines) {
            append(ALPHABET[line.paint]).append(ALPHABET[line.width])
            pair(line.points.size)
            for (point in line.points) {
                pair(point.x)
                pair(point.y)
            }
        }
        append(END)
    }
}

/** Только канонический ASCII. Не передаём недоверенный ввод рекурсивному JSON-парсеру. */
internal fun decodeDrawing(payload: String, draft: Boolean = false): Drawing? {
    if (payload.length > 64000 || !payload.startsWith(HEAD) || !payload.endsWith(END) ||
        !payload.startsWith(BODY, HEAD.length + 1)) return null
    val paper = payload[HEAD.length] - '0'
    if (paper !in papers.indices) return null
    var cursor = HEAD.length + 1 + BODY.length
    val end = payload.length - END.length
    if ((end - cursor) % 4 != 0 || (cursor until end).any { payload[it] !in ALPHABET }) return null
    fun digit() = ALPHABET.indexOf(payload[cursor++])
    fun pair() = digit() * 64 + digit()
    val lines = mutableListOf<Line>()
    var remaining = MAX_POINTS
    while (cursor < end) {
        val paint = digit()
        val width = digit()
        val count = pair()
        if (lines.size >= MAX_LINES || paint > ERASER || width !in widths.indices ||
            count !in 1..remaining || count * 4 > end - cursor) return null
        remaining -= count
        lines += Line(paint, width, List(count) { Dot(pair(), pair()) })
    }
    return Drawing(paper, lines).takeIf { it.hasInk || draft && lines.isEmpty() }
}

internal fun PairFeed.local(kind: String) = entries.filter {
    it.kind == kind && !it.shared && it.ownerDeviceId == access.ownerDeviceId && it.parentId.isEmpty()
}.maxByOrNull { it.updatedAt }

internal fun PairFeed.incoming(): PairEntry? {
    if (!access.connected || access.ownerDeviceId.isBlank() || access.pairId.isBlank()) return null
    return entries.filter {
        it.kind == "drawing" && it.shared && it.parentId.isEmpty() && it.id.isNotBlank() &&
            it.pairId == access.pairId && it.ownerDeviceId.isNotBlank() && it.ownerDeviceId != access.ownerDeviceId
    }.maxWithOrNull(compareBy<PairEntry> { it.updatedAt }.thenBy { it.version })
}

internal fun PairEntry.hiddenToken() = """{"id":"$id","version":$version,"updatedAt":$updatedAt}"""

fun receivedDrawing(feed: PairFeed): String? {
    val latest = feed.incoming() ?: return null
    if (feed.local("drawingHidden")?.payload == latest.hiddenToken()) return null
    return latest.payload.takeIf { decodeDrawing(it) != null }
}
