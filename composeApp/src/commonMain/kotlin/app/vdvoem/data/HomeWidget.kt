package app.vdvoem.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put

/**
 * Экземпляр виджета на главном экране. В отличие от простого списка типов,
 * каждый виджет имеет свой id и настройки — так на главной может быть
 * несколько отсчётов с разными целями.
 */
data class HomeWidget(
    val id: String,
    val type: String,
    val config: CountdownConfig = CountdownConfig()
)

/** Настройки виджета-отсчёта: что считать и в какую сторону. */
data class CountdownConfig(
    val target: String = TARGET_NEAREST,
    val eventId: String? = null,
    val direction: String = DIRECTION_UNTIL,
    val title: String? = null
) {
    val isSince: Boolean get() = direction == DIRECTION_SINCE

    companion object {
        const val TARGET_NEAREST = "nearest"
        const val TARGET_EVENT = "event"
        const val TARGET_PAIR = "pair"
        const val TARGET_BIRTHDAY_A = "birthday_a"
        const val TARGET_BIRTHDAY_B = "birthday_b"

        const val DIRECTION_UNTIL = "until"
        const val DIRECTION_SINCE = "since"
    }
}

/** JSON-кодек для списка виджетов: без лишних зависимостей, терпим к битым данным. */
object HomeWidgetCodec {

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(widgets: List<HomeWidget>): String {
        return buildJsonArray {
            widgets.forEach { widget ->
                add(buildJsonObject {
                    put("id", widget.id)
                    put("type", widget.type)
                    put("config", buildJsonObject {
                        put("target", widget.config.target)
                        widget.config.eventId?.let { put("eventId", it) }
                        put("direction", widget.config.direction)
                        widget.config.title?.let { put("title", it) }
                    })
                })
            }
        }.toString()
    }

    fun decode(text: String): List<HomeWidget> = runCatching {
        json.parseToJsonElement(text).jsonArray.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item.nonBlankString("id") ?: return@mapNotNull null
            val type = item.nonBlankString("type") ?: return@mapNotNull null
            val config = item["config"] as? JsonObject
            HomeWidget(
                id = id,
                type = type,
                config = CountdownConfig(
                    target = config?.nonBlankString("target") ?: CountdownConfig.TARGET_NEAREST,
                    eventId = config?.nonBlankString("eventId"),
                    direction = config?.nonBlankString("direction") ?: CountdownConfig.DIRECTION_UNTIL,
                    title = config?.nonBlankString("title")
                )
            )
        }
    }.getOrDefault(emptyList())

    /** Как legacy JSONObject.optString: значение другого типа не сбрасывает весь список. */
    private fun JsonObject.nonBlankString(key: String): String? = get(key)?.let { value ->
        (if (value is JsonPrimitive) value.content else value.toString()).takeIf { it.isNotBlank() }
    }

    /** Миграция со старого формата «набор типов»: порядок — как в справочнике. */
    fun fromTypes(types: Collection<String>, known: List<String>): List<HomeWidget> =
        known.filter { it in types }.map { type -> HomeWidget(id = type, type = type) }
}
