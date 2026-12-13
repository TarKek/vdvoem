package app.vdvoem.feature.dates

import app.vdvoem.feature.dates.resources.*
import app.vdvoem.feature.dates.resources.Res as R
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource

/** Бюджет идеи свидания — фильтр на экране «Идеи свиданий». */
enum class Budget(val labelRes: StringResource) {
    /** Бесплатно / дома. */
    HOME(R.string.dates_budget_home),

    /** До 1500 ₽. */
    CHEAP(R.string.dates_budget_cheap),

    /** До 5000 ₽. */
    MEDIUM(R.string.dates_budget_medium),

    /** Без лимита. */
    SPLURGE(R.string.dates_budget_splurge)
}

@Serializable
enum class DateCategory(val label: StringResource) {
    FOOD(R.string.dates_food),
    CULTURE(R.string.dates_culture),
    ACTIVE(R.string.dates_active),
    RELAX(R.string.dates_relax),
    CREATIVE(R.string.dates_creative),
    GAMES(R.string.dates_games),
    TRAVEL(R.string.dates_travel),
    OTHER(R.string.dates_other)
}

sealed interface DateOption {
    val id: String
    val budget: Budget
    val category: DateCategory
    val atHome: Boolean
}

/** Встроенная идея остаётся локализованной даже при добавлении в избранное. */
data class DateIdea(
    override val id: String,
    val titleRes: StringResource,
    val textRes: StringResource,
    override val budget: Budget,
    val emoji: String,
    override val category: DateCategory,
    override val atHome: Boolean = false
) : DateOption

/**
 * Курируемый список идей для пары. Статичная коллекция: без сети, без синка,
 * без пользовательских данных — поэтому живёт прямо в коде модуля.
 */
object DateIdeas {

    val all: List<DateIdea> = listOf(
        DateIdea("home_cinema", R.string.dates_idea_home_cinema_title, R.string.dates_idea_home_cinema_text, Budget.HOME, "🍿", DateCategory.CULTURE, atHome = true),
        DateIdea("evening_walk", R.string.dates_idea_evening_walk_title, R.string.dates_idea_evening_walk_text, Budget.HOME, "🌆", DateCategory.ACTIVE),
        DateIdea("picnic", R.string.dates_idea_picnic_title, R.string.dates_idea_picnic_text, Budget.CHEAP, "🧺", DateCategory.FOOD),
        DateIdea("board_games", R.string.dates_idea_board_games_title, R.string.dates_idea_board_games_text, Budget.HOME, "🎲", DateCategory.GAMES, atHome = true),
        DateIdea("cook_together", R.string.dates_idea_cook_together_title, R.string.dates_idea_cook_together_text, Budget.CHEAP, "🍳", DateCategory.FOOD, atHome = true),
        DateIdea("spa_evening", R.string.dates_idea_spa_evening_title, R.string.dates_idea_spa_evening_text, Budget.HOME, "🛁", DateCategory.RELAX, atHome = true),
        DateIdea("day_trip", R.string.dates_idea_day_trip_title, R.string.dates_idea_day_trip_text, Budget.MEDIUM, "🚗", DateCategory.TRAVEL),
        DateIdea("concert", R.string.dates_idea_concert_title, R.string.dates_idea_concert_text, Budget.MEDIUM, "🎶", DateCategory.CULTURE),
        DateIdea("exhibition", R.string.dates_idea_exhibition_title, R.string.dates_idea_exhibition_text, Budget.CHEAP, "🖼", DateCategory.CULTURE),
        DateIdea("skating", R.string.dates_idea_skating_title, R.string.dates_idea_skating_text, Budget.CHEAP, "⛸", DateCategory.ACTIVE),
        DateIdea("breakfast_bed", R.string.dates_idea_breakfast_bed_title, R.string.dates_idea_breakfast_bed_text, Budget.HOME, "🥐", DateCategory.FOOD, atHome = true),
        DateIdea("photoshoot", R.string.dates_idea_photoshoot_title, R.string.dates_idea_photoshoot_text, Budget.CHEAP, "📸", DateCategory.CREATIVE),
        DateIdea("quest", R.string.dates_idea_quest_title, R.string.dates_idea_quest_text, Budget.MEDIUM, "🔍", DateCategory.GAMES),
        DateIdea("masterclass", R.string.dates_idea_masterclass_title, R.string.dates_idea_masterclass_text, Budget.MEDIUM, "🎨", DateCategory.CREATIVE),
        DateIdea("bike_ride", R.string.dates_idea_bike_ride_title, R.string.dates_idea_bike_ride_text, Budget.CHEAP, "🚲", DateCategory.ACTIVE),
        DateIdea("planetarium", R.string.dates_idea_planetarium_title, R.string.dates_idea_planetarium_text, Budget.CHEAP, "🪐", DateCategory.CULTURE),
        DateIdea("oceanarium", R.string.dates_idea_oceanarium_title, R.string.dates_idea_oceanarium_text, Budget.MEDIUM, "🐠", DateCategory.CULTURE),
        DateIdea("karaoke", R.string.dates_idea_karaoke_title, R.string.dates_idea_karaoke_text, Budget.CHEAP, "🎤", DateCategory.CREATIVE),
        DateIdea("bowling", R.string.dates_idea_bowling_title, R.string.dates_idea_bowling_text, Budget.CHEAP, "🎳", DateCategory.ACTIVE),
        DateIdea("bookstore", R.string.dates_idea_bookstore_title, R.string.dates_idea_bookstore_text, Budget.CHEAP, "📚", DateCategory.CULTURE),
        DateIdea("hotel_night", R.string.dates_idea_hotel_night_title, R.string.dates_idea_hotel_night_text, Budget.SPLURGE, "🏨", DateCategory.RELAX),
        DateIdea("stargazing", R.string.dates_idea_stargazing_title, R.string.dates_idea_stargazing_text, Budget.HOME, "✨", DateCategory.RELAX, atHome = true),
        DateIdea("museum_evening", R.string.dates_idea_museum_evening_title, R.string.dates_idea_museum_evening_text, Budget.CHEAP, "🏛", DateCategory.CULTURE),
        DateIdea("sushi_home", R.string.dates_idea_sushi_home_title, R.string.dates_idea_sushi_home_text, Budget.CHEAP, "🍣", DateCategory.FOOD, atHome = true),
        DateIdea("pottery", R.string.dates_idea_pottery_title, R.string.dates_idea_pottery_text, Budget.MEDIUM, "🏺", DateCategory.CREATIVE),
        DateIdea("cafe_breakfast", R.string.dates_idea_cafe_breakfast_title, R.string.dates_idea_cafe_breakfast_text, Budget.CHEAP, "☕", DateCategory.FOOD),
        DateIdea("theatre", R.string.dates_idea_theatre_title, R.string.dates_idea_theatre_text, Budget.MEDIUM, "🎭", DateCategory.CULTURE),
        DateIdea("sauna", R.string.dates_idea_sauna_title, R.string.dates_idea_sauna_text, Budget.CHEAP, "🧖", DateCategory.RELAX),
        DateIdea("sunrise", R.string.dates_idea_sunrise_title, R.string.dates_idea_sunrise_text, Budget.HOME, "🌅", DateCategory.RELAX),
        DateIdea("train_weekend", R.string.dates_idea_train_weekend_title, R.string.dates_idea_train_weekend_text, Budget.SPLURGE, "🚂", DateCategory.TRAVEL)
    )

    /** Идеи под выбранный бюджет; `null` — весь список. */
    fun byBudget(budget: Budget?): List<DateIdea> = when (budget) {
        null -> all
        else -> all.filter { it.budget == budget }
    }
}
