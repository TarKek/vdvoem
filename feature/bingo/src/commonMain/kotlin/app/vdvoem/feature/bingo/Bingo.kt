package app.vdvoem.feature.bingo

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairFeed
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val ROOT = "bingo"
internal const val CELL = "bingoCell"
internal const val TASK_LIMIT = 200
private val monthPattern = Regex("[0-9]{4}-(0[1-9]|1[0-2])")

internal fun validTask(text: String) = text.isNotBlank() && text.length <= TASK_LIMIT && text == text.trim()

@Serializable
internal data class BingoSeed(val month: String, val size: Int, val tasks: List<String>) {
    init {
        require(monthPattern.matches(month) && !month.startsWith("0000"))
        require(size in 3..5 && tasks.size == size * size && tasks.all(::validTask))
        require(tasks.toSet().size == tasks.size)
    }
}

internal fun generate(
    month: String, size: Int, pool: List<String>, custom: List<String>, random: Random = Random.Default
): BingoSeed {
    require(size in 3..5 && custom.size <= size * size)
    val used = custom.map { it.lowercase() }.toSet()
    require(used.size == custom.size)
    val extra = pool.filter { it.lowercase() !in used }.distinctBy { it.lowercase() }
        .shuffled(random).take(size * size - custom.size)
    return BingoSeed(month, size, (custom + extra).shuffled(random))
}

@Serializable
internal data class BingoCell(val index: Int, val text: String, val done: Boolean) {
    init { require(index in 0..24 && validTask(text)) }
}

internal data class Board(val id: String, val month: String, val size: Int, val cells: List<BingoCell>) {
    val count = cells.count { it.done }
    val full = count == cells.size
    val lines = buildList<List<Int>> {
        val side = this@Board.size
        repeat(side) { n ->
            add(List(side) { n * side + it })
            add(List(side) { it * side + n })
        }
        add(List(side) { it * side + it })
        add(List(side) { (it + 1) * (side - 1) })
    }.filter { line -> line.all { cells[it].done } }
    val highlighted = lines.flatten().toSet()
}

private inline fun <reified T> PairEntry.decode(): T? = try {
    Json.decodeFromString<T>(payload)
} catch (_: IllegalArgumentException) { null }

/** Порядок выдачи Room и порядок получения записей из сети не влияют на поле. */
internal fun PairFeed.boards(): Map<String, Board> {
    if (!access.connected || access.pairId.isBlank()) return emptyMap()
    val visible = entries.filter { it.shared && it.pairId == access.pairId }
    val children = visible.filter { it.kind == CELL }.groupBy { it.parentId }
    return visible.filter { it.kind == ROOT && it.parentId.isEmpty() }
        .mapNotNull { root -> root.decode<BingoSeed>()?.let { root.id to it } }
        .sortedBy { it.first }.distinctBy { it.second.month }
        .associate { (id, seed) ->
            val changes = children[id].orEmpty().sortedWith(compareBy({ it.updatedAt }, { it.id }))
                .mapNotNull { it.decode<BingoCell>() }.associateBy { it.index }
            seed.month to Board(id, seed.month, seed.size, seed.tasks.mapIndexed { index, task ->
                changes[index] ?: BingoCell(index, task, false)
            })
        }
}
