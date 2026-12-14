package app.vdvoem.ci

import android.content.Intent
import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.vdvoem.MainActivity
import app.vdvoem.core.domain.module.ModuleRegistry
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.*
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.bingo.BingoViewModel
import app.vdvoem.feature.support.NeedHomeAction
import app.vdvoem.feature.support.NeedViewModel
import app.vdvoem.ui.presents.PreferencesScreen
import app.vdvoem.ui.presents.PreferencesViewModel
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.koin.core.context.GlobalContext

/** Opt-in screenshots. No writes to a user's card, drawing, photo library or paired feed. */
class InteractionScreensDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val folder by lazy { File(context.getExternalFilesDir(null), "six").apply { mkdirs() } }

    @Test fun openSixFeatures() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("sixScreens") == "1")
        check(context.packageName == "app.vdvoem.kmpqa")
        val registry = GlobalContext.get().get<ModuleRegistry>()
        check(registry.modules.distinctBy { it.route }.size == registry.modules.size)
        val original = Locale.getDefault()
        val activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        val samples = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        try {
            for (large in listOf(false, true)) {
                val locale = Locale.forLanguageTag(if (large) "en" else "ru")
                val prefix = if (large) "en-dark-2x" else "ru-light"
                val repo = SampleEntries(large)
                instrumentation.runOnMainSync {
                    samples.viewModelStore.clear()
                    val factory = ViewModelProvider(samples, viewModelFactory {
                        initializer { BingoViewModel(repo) }
                        initializer { NeedViewModel(repo) }
                        initializer { PreferencesViewModel(SampleCards) }
                    })
                    factory[BingoViewModel::class.java]
                    factory[NeedViewModel::class.java]
                    factory[PreferencesViewModel::class.java]
                }
                for (route in listOf("bingo", "photos", "drawing", "need", "timetable", "preferences")) {
                    instrumentation.runOnMainSync {
                        Locale.setDefault(locale)
                        activity.setContent {
                            key(prefix, route) {
                                val config = Configuration(LocalConfiguration.current).apply { setLocale(locale) }
                                val density = Density(LocalDensity.current.density, if (large) 2f else 1f)
                                CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides density) {
                                    VdvoemTheme(darkTheme = large, dynamicColor = false) {
                                        Surface(Modifier.fillMaxSize()) {
                                            Box(Modifier.systemBarsPadding().then(if (large) Modifier.widthIn(max = 320.dp) else Modifier)) {
                                                when (route) {
                                                    "need", "bingo" -> CompositionLocalProvider(LocalViewModelStoreOwner provides samples) {
                                                        if (route == "need") NeedHomeAction() else registry.byRoute(route)!!.Screen(Modifier)
                                                    }
                                                    "preferences" -> CompositionLocalProvider(LocalViewModelStoreOwner provides samples) {
                                                        PreferencesScreen(onBack = {})
                                                    }
                                                    else -> registry.byRoute(route)!!.Screen(Modifier)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    instrumentation.waitForIdleSync()
                    device.waitForIdle()
                    when (route) {
                        "bingo" -> label(if (large) "3 of 9 done · Lines completed 1" else "Выполнено 3 из 9 · Линий 1")
                        "photos" -> label(if (large) "Where to show photos" else "Где показывать фото")
                        "drawing" -> label(if (large) "Your drawing" else "Ваш рисунок")
                        "need" -> {
                            label(if (large) "Right now I need…" else "Мне сейчас нужно…").click()
                            label(if (large) "Listen to me" else "Выслушай меня")
                        }
                        "timetable" -> {
                            label(if (large) "Who brings what tomorrow" else "Кто что берёт завтра").click()
                            label(if (large) "Back to timetable" else "К расписанию")
                        }
                        "preferences" -> {
                            label(if (large) "My preferences" else "Мои предпочтения")
                            find(By.text(if (large) "Edit preferences" else "Изменить предпочтения")).click()
                            val group = if (large) "Rings and other sizes" else "Кольца и другие размеры"
                            find(By.text(group)).click()
                            find(By.textContains(if (large) "Ring sizes" else "Размеры колец"))
                        }
                    }
                    device.waitForIdle()
                    assertTrue(device.takeScreenshot(File(folder, "$prefix-$route.png")))
                    if (route == "need" || route == "preferences") device.pressBack()
                }
            }
        } finally {
            Locale.setDefault(original)
            instrumentation.runOnMainSync { samples.viewModelStore.clear(); activity.finish() }
        }
    }

    private fun label(text: String) = checkNotNull(device.wait(Until.findObject(By.text(text)), 6000)) { text }
    private fun find(selector: androidx.test.uiautomator.BySelector): androidx.test.uiautomator.UiObject2 {
        repeat(10) {
            device.waitForIdle()
            device.findObject(selector)?.let { return it }
            device.swipe(device.displayWidth / 2, device.displayHeight * 4 / 5,
                device.displayWidth / 2, device.displayHeight * 2 / 5, 22)
        }
        error("Missing $selector")
    }

    private object SampleCards : PartnerPreferencesRepository {
        private val card = PartnerPreferences("card", "pair", "me", PreferenceFields(clothingSize = "M", shoeSize = "39"), 1)
        override fun observe() = flowOf(PreferenceCards(own = card, access = PreferenceAccess("me", "pair", true)))
        override fun observeAllIncludingDeleted() = flowOf(listOf(card))
        override suspend fun saveOwn(fields: PreferenceFields, expectedOwnerDeviceId: String) = error("Read only")
        override suspend fun mergeRemote(items: List<PartnerPreferences>, access: PreferenceAccess) = error("Read only")
        override suspend fun attachOwn(pairId: String) = error("Read only")
        override suspend fun detachPartner() = error("Read only")
    }

    private class SampleEntries(english: Boolean) : PairEntryRepository {
        val titles = if (english) listOf("Bake cookies", "A walk", "Sunset", "Pick a film", "Picnic", "Play cards", "Our song", "Try a dessert", "Date night")
            else listOf("Испечь печенье", "Прогулка", "Закат", "Выбрать фильм", "Пикник", "Сыграть в карты", "Наша песня", "Новый десерт", "Свидание")
        val month = Dates.today().toString().take(7)
        val seed = """{"month":"$month","size":3,"tasks":["${titles.joinToString("\",\"")}"]}"""
        val rows = listOf(PairEntry("board", "bingo", seed, "me", "pair", true, 1, 1)) + (0..2).map {
            PairEntry("cell-$it", "bingoCell", """{"index":$it,"text":"${titles[it]}","done":true}""", "me", "pair", true, 2, 1, "board")
        }
        override fun observe(vararg kinds: String) = flowOf(PairFeed(PreferenceAccess("me", "pair", true), rows.filter { it.kind in kinds }))
        override suspend fun save(kind: String, id: String, payload: String, shared: Boolean, access: PreferenceAccess, parentId: String) = error("Read only")
        override suspend fun remove(id: String, access: PreferenceAccess) = error("Read only")
    }
}
