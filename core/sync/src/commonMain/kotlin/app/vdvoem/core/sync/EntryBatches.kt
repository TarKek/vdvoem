package app.vdvoem.core.sync

import app.vdvoem.core.domain.repository.PublishedEntry
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Сохраняем порядок родителей и детей, оставляем запас для обёртки запроса. */
internal fun List<PublishedEntry>.entryBatches() = sequence<List<PublishedEntry>> {
    var batch = mutableListOf<PublishedEntry>()
    var size = 0
    for (entry in this@entryBatches) {
        val length = Json.encodeToString(entry).length + 64
        if (batch.isNotEmpty() && (size + length > 1_950_000 || batch.size >= 4_900)) {
            yield(batch)
            batch = mutableListOf()
            size = 0
        }
        batch += entry
        size += length
    }
    if (batch.isNotEmpty()) yield(batch)
}
