package app.vdvoem.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.vdvoem.data.HomePreferences.Companion.DEFAULT_WIDGETS
import app.vdvoem.data.HomePreferences.Companion.WIDGET_COUNTDOWN
import app.vdvoem.data.HomePreferences.Companion.WIDGET_EVENT
import app.vdvoem.data.HomePreferences.Companion.WIDGET_GIFTS
import app.vdvoem.data.HomePreferences.Companion.WIDGET_PRODUCTIVITY
import app.vdvoem.data.HomePreferences.Companion.WIDGET_WISHES
import app.vdvoem.data.HomePreferences.Companion.migrateProductivityWidgets
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePreferencesTest {
    @Test
    fun historyRetainsLegacyAndNewSendersAfterTwoHundredHearts() = runTest {
        val store = object : DataStore<Preferences> {
            override val data = MutableStateFlow(preferencesOf(stringSetPreferencesKey("sent_poke_ids") to setOf("old")))
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                transform(data.value).also { data.value = it }
        }
        val home = HomePreferences(store)
        repeat(250) { home.addSentPokeId("heart-$it") }
        home.addSentPokeId("heart-0")
        val sent = HomePreferences(store).sentPokeIds.first()
        assertEquals(251, sent.size)
        assertTrue("old" in sent && "heart-0" in sent && "heart-249" in sent)
    }


    private val productivity = HomeWidget(id = WIDGET_PRODUCTIVITY, type = WIDGET_PRODUCTIVITY)

    @Test
    fun `productivity is supported by default and legacy diary is unsupported`() {
        assertTrue(WIDGET_PRODUCTIVITY in HomePreferences.ALL_WIDGETS)
        assertFalse("diary" in HomePreferences.ALL_WIDGETS)
        assertEquals(1, DEFAULT_WIDGETS.count { it.type == WIDGET_PRODUCTIVITY })
        assertFalse(DEFAULT_WIDGETS.any { it.type == "diary" })
    }

    @Test
    fun `migration removes obsolete tiles and preserves other ids configs and order`() {
        val gifts = HomeWidget(id = "gifts-custom", type = WIDGET_GIFTS)
        val firstCountdown = HomeWidget(
            id = "countdown-first",
            type = WIDGET_COUNTDOWN,
            config = CountdownConfig(
                target = CountdownConfig.TARGET_EVENT,
                eventId = "event-trip",
                direction = CountdownConfig.DIRECTION_SINCE,
                title = "После поездки"
            )
        )
        val secondCountdown = HomeWidget(
            id = "countdown-second",
            type = WIDGET_COUNTDOWN,
            config = CountdownConfig(target = CountdownConfig.TARGET_PAIR, title = "Вместе")
        )
        val storedWidgets = listOf(
            HomeWidget(id = "diary-first", type = "diary"),
            gifts,
            firstCountdown,
            HomeWidget(id = "diary-second", type = "diary"),
            HomeWidget(id = "obsolete", type = "unknown"),
            secondCountdown
        )

        assertEquals(
            listOf(gifts, firstCountdown, secondCountdown, productivity),
            migrateProductivityWidgets(storedWidgets)
        )
    }

    @Test
    fun `existing productivity keeps its id config and position without a duplicate`() {
        val event = HomeWidget(id = "event-custom", type = WIDGET_EVENT)
        val existingProductivity = HomeWidget(
            id = "productivity-custom",
            type = WIDGET_PRODUCTIVITY,
            config = CountdownConfig(title = "Моя плитка")
        )
        val gifts = HomeWidget(id = "gifts-custom", type = WIDGET_GIFTS)

        assertEquals(
            listOf(event, existingProductivity, gifts),
            migrateProductivityWidgets(
                listOf(event, existingProductivity, HomeWidget(id = "diary", type = "diary"), gifts)
            )
        )
    }

    @Test
    fun `diary only configuration becomes productivity without restoring other defaults`() {
        assertEquals(
            listOf(productivity),
            migrateProductivityWidgets(listOf(HomeWidget(id = "diary-old", type = "diary")))
        )
    }

    @Test
    fun `missing settings use the new defaults`() {
        assertEquals(DEFAULT_WIDGETS, migrateProductivityWidgets(storedWidgets = null))
    }

    @Test
    fun `empty saved configuration only receives the new tile`() {
        assertEquals(listOf(productivity), migrateProductivityWidgets(emptyList()))
    }

    @Test
    fun `empty saved configuration keeps removed tiles absent even when legacy settings remain`() {
        assertEquals(
            listOf(productivity),
            migrateProductivityWidgets(emptyList(), legacyWidgetIds = setOf(WIDGET_WISHES))
        )
    }

    @Test
    fun `empty legacy settings keep removed tiles absent`() {
        assertEquals(
            listOf(productivity),
            migrateProductivityWidgets(storedWidgets = null, legacyWidgetIds = emptySet())
        )
    }

    @Test
    fun `legacy settings remove diary and retain the registry order`() {
        assertEquals(
            listOf(
                HomeWidget(id = WIDGET_COUNTDOWN, type = WIDGET_COUNTDOWN),
                HomeWidget(id = WIDGET_WISHES, type = WIDGET_WISHES),
                productivity
            ),
            migrateProductivityWidgets(
                storedWidgets = null,
                legacyWidgetIds = linkedSetOf(WIDGET_WISHES, "diary", WIDGET_COUNTDOWN)
            )
        )
    }

    @Test
    fun `legacy diary only settings do not restore other defaults`() {
        assertEquals(
            listOf(productivity),
            migrateProductivityWidgets(storedWidgets = null, legacyWidgetIds = setOf("diary"))
        )
    }

    @Test
    fun `saved configuration takes precedence over legacy settings`() {
        val event = HomeWidget(id = "event-custom", type = WIDGET_EVENT)

        assertEquals(
            listOf(event, productivity),
            migrateProductivityWidgets(listOf(event), legacyWidgetIds = setOf(WIDGET_COUNTDOWN))
        )
    }

    @Test
    fun `repeating the list migration leaves the result unchanged`() {
        val widgets = migrateProductivityWidgets(
            listOf(HomeWidget(id = "countdown-custom", type = WIDGET_COUNTDOWN))
        )

        assertEquals(widgets, migrateProductivityWidgets(widgets))
    }
}
