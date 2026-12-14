package app.vdvoem.ci

import android.content.Intent
import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.vdvoem.MainActivity
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.core.domain.module.ModuleRegistry
import app.vdvoem.core.domain.module.ModuleScope
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.mood.MoodRepository
import app.vdvoem.feature.mood.MoodViewModel
import app.vdvoem.feature.quizzes.QuizzesViewModel
import app.vdvoem.feature.quizzes.guess.GuessViewModel
import app.vdvoem.feature.support.SupportRepository
import app.vdvoem.feature.support.SupportViewModel
import app.vdvoem.feature.wishes.WishesModule
import kotlinx.coroutines.flow.flowOf
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/** Opt-in QA only. Opens the production graph and forms without saving demo rows. */
@RunWith(AndroidJUnit4::class)
class PairFeaturesScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val folder by lazy { File(context.getExternalFilesDir(null), "eight").apply { mkdirs() } }

    @Test
    fun modulesOpenInBothLanguagesAndThemes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("eightScreens") == "1")
        check(context.packageName == "app.vdvoem.kmpqa")
        val original = Locale.getDefault()
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val activity = instrumentation.startActivitySync(intent) as MainActivity
        val registry = GlobalContext.get().get<ModuleRegistry>()
        val paired = InstrumentationRegistry.getArguments().getString("pairedScreens") == "1"
        val quizOnly = InstrumentationRegistry.getArguments().getString("quizScreens") == "1"
        val samples = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        try {
            val largeOnly = InstrumentationRegistry.getArguments().getString("eightLargeOnly") == "1"
            if (largeOnly) check(context.resources.configuration.fontScale >= 2f)
            for (english in if (largeOnly) listOf(true) else listOf(false, true)) {
                instrumentation.runOnMainSync {
                    samples.viewModelStore.clear()
                    val entries = PairedSamples(english)
                    val provider = ViewModelProvider(samples, viewModelFactory {
                        initializer { MoodViewModel(MoodRepository(entries)) }
                        initializer { SupportViewModel(SupportRepository(entries)) }
                        initializer { QuizzesViewModel(GlobalContext.get().get(), GlobalContext.get().get(), entries) }
                        initializer { GuessViewModel(entries) }
                    })
                    provider[MoodViewModel::class.java]
                    provider[SupportViewModel::class.java]
                    provider[QuizzesViewModel::class.java]
                    provider[GuessViewModel::class.java]
                }
                val locale = Locale.forLanguageTag(if (english) "en" else "ru")
                val prefix = (if (english) "en-dark-large" else "ru-light") + if (paired) "-paired" else ""
                fun show(module: AppModule) {
                    val laidOut = CountDownLatch(1)
                    instrumentation.runOnMainSync {
                        Locale.setDefault(locale)
                        activity.setContent {
                            key(prefix, module.route) {
                                val config = Configuration(LocalConfiguration.current).apply { setLocale(locale) }
                                val density = Density(LocalDensity.current.density, if (english) 2f else 1f)
                                CompositionLocalProvider(LocalConfiguration provides config, LocalDensity provides density) {
                                    VdvoemTheme(darkTheme = english) {
                                        Surface(Modifier.fillMaxSize()) {
                                            Box(Modifier.systemBarsPadding().onGloballyPositioned { laidOut.countDown() }) {
                                                // Незаконченный раунд на устройстве иначе откроется вместо стартового экрана.
                                                if (paired || module.route == "quizzes") CompositionLocalProvider(LocalViewModelStoreOwner provides samples) {
                                                    module.Screen(Modifier.fillMaxSize())
                                                } else module.Screen(Modifier.fillMaxSize())
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    assertTrue(module.route, laidOut.await(5, TimeUnit.SECONDS))
                    instrumentation.waitForIdleSync()
                    device.waitForIdle()
                }
                for (route in listOf("mood", "support", "dates", "quizzes", "timetable", "wishes")) {
                    if (quizOnly && route != "quizzes") continue
                    if (paired && route !in setOf("mood", "support", "quizzes")) continue
                    val module = if (route == "wishes") WishesModule() else checkNotNull(registry.byRoute(route)) { route }
                    if (paired) check(module.manifest.scope == ModuleScope.SHARED)
                    show(module)
                    val ready = when (route) {
                        "mood" -> if (english) "How are you feeling?" else "Как настроение?"
                        "support" -> if (english) "My guide" else "Моя памятка"
                        "dates" -> if (english) "Add idea" else "Добавить идею"
                        "quizzes" -> if (english) "Guess my answer" else "Угадай мой ответ"
                        "timetable" -> if (english) "Lessons" else "Уроки"
                        else -> if (english) "Wish" else "Желание"
                    }
                    awaitLabel(ready)
                    if (paired && route == "quizzes") {
                        val back = if (english) "Back to quizzes" else "К списку тестов"
                        assertTrue(device.wait(Until.gone(By.text(if (english) "Loading quizzes…" else "Загружаем тесты…")), 5000))
                        val title = if (english) "Compare answers" else "Сравнить ответы"
                        scrollTo(title)
                        capture("$prefix-quiz-list")
                        openQuizCard(title)
                        awaitLabel(if (english) "You matched on 4 of 7 questions" else "Ответы совпали в 4 из 7 вопросов")
                        capture("$prefix-quiz-result")
                        scrollTo(if (english) "Question 2 · Different answers" else "Вопрос 2 · Ответы различаются")
                        capture("$prefix-quiz-answers")
                        device.pressBack()
                        awaitLabel(title)
                        val waiting = if (english) "Love language" else "Язык любви"
                        scrollTo(waiting)
                        openQuizCard(waiting)
                        awaitLabel(if (english) "Waiting for your partner" else "Ждём партнёра")
                        capture("$prefix-quiz-waiting")
                        scrollTo(back)
                        tap(back)
                        val ongoing = if (english) "Continue quiz" else "Продолжить тест"
                        scrollTo(ongoing)
                        openQuizCard(ongoing)
                        awaitLabel(if (english) "Question 1 of 7" else "Вопрос 1 из 7")
                        capture("$prefix-quiz-question")
                        continue
                    }
                    if (paired) {
                        if (route == "mood") {
                            awaitLabel(if (english) "Tea together?" else "Выпьем чаю?")
                            awaitLabel(if (english) "Yes!" else "Да!")
                        } else {
                            awaitLabel(if (english) "Listen to me" else "Выслушай меня")
                            capture("$prefix-my-guide")
                            tap(if (english) "Partner’s guide" else "Памятка партнёра")
                            awaitLabel(if (english) "Hug me" else "Обними меня")
                            check(!device.hasObject(By.text(if (english) "Edit answer" else "Изменить ответ")))
                        }
                    }
                    capture("$prefix-$route")
                    if (route == "quizzes") {
                        tap(if (english) "Guess my answer" else "Угадай мой ответ")
                        awaitLabel(if (english) "Start a round" else "Начать раунд")
                        capture("$prefix-guess")
                    }
                    if (route == "dates") {
                        tap(ready)
                        checkEditor("$prefix-new-date")
                    }
                    if (route == "wishes") {
                        tap(if (english) "Wish" else "Желание")
                        tap(if (english) "Experience" else "Впечатление")
                        capture("$prefix-experience")
                        val addStep = if (english) "Add step" else "Добавить шаг"
                        scrollTo(addStep)
                        capture("$prefix-steps")
                        tap(addStep)
                        capture("$prefix-step-editor")
                        device.pressBack()
                        device.waitForIdle()
                        device.pressBack()
                    }
                    if (route == "timetable") {
                        tap(if (english) "Homework" else "Задания")
                        val add = if (english) "Add assignment" else "Добавить задание"
                        awaitLabel(add)
                        capture("$prefix-homework")
                        tap(add)
                        checkEditor("$prefix-new-homework")
                        tap(if (english) "Study plans" else "Подготовка")
                        val create = if (english) "Create plan" else "Создать план"
                        awaitLabel(create)
                        capture("$prefix-preparation")
                        tap(create)
                        checkEditor("$prefix-new-plan")
                    }
                }
            }
        } finally {
            Locale.setDefault(original)
            instrumentation.runOnMainSync {
                samples.viewModelStore.clear()
                activity.finish()
            }
        }
    }

    /** Both views use real feature repositories with a read-only paired feed, isolated from the installed data. */
    private class PairedSamples(english: Boolean) : PairEntryRepository {
        val access = PreferenceAccess("me", "pair", true)
        val rows = listOf("me", "partner").flatMap { owner ->
            val mine = owner == "me"
            val comment = if (english) (if (mine) "Tea together?" else "Yes!") else (if (mine) "Выпьем чаю?" else "Да!")
            val guide = if (english) (if (mine) "Listen to me" else "Hug me") else (if (mine) "Выслушай меня" else "Обними меня")
            val mood = if (mine) "GOOD" else "GREAT"
            listOf(
                PairEntry("m-$owner", "mood", """{"date":"${Dates.today()}","mood":"$mood","comment":"$comment"}""",
                    owner, access.pairId, true, 1, 1),
                PairEntry("s-$owner", "support", """{"answers":{"SAD":"$guide"}}""", owner, access.pairId, true, 1, 1)
            )
        } + listOf("compatibility", "love_language", "who_is_who").flatMap { quiz ->
            listOf("me", "partner").flatMap { owner ->
                val id = "$quiz-$owner"
                val answers = if (owner == "me") "0,0,0,0,0,0,0" else "0,1,0,1,0,1,0"
                buildList {
                    add(PairEntry(id, "quizStart", """{"quizId":"$quiz","attempt":1}""", owner, access.pairId, true, 1, 1))
                    if (quiz == "compatibility" || quiz == "love_language" && owner == "me") {
                        add(PairEntry("sheet-$id", "quizSheet", """{"answers":[$answers]}""", owner, access.pairId,
                            true, 2, 1, id))
                    }
                }
            }
        }
        override fun observe(vararg kinds: String) = flowOf(PairFeed(access, rows.filter { it.kind in kinds }))
        override suspend fun save(kind: String, id: String, payload: String, shared: Boolean, access: PreferenceAccess,
                                  parentId: String): Boolean = error("Read only")
        override suspend fun remove(id: String, access: PreferenceAccess): Boolean = error("Read only")
    }

    private fun openQuizCard(label: String) {
        val card = By.clickable(true).hasDescendant(By.text(label))
        checkNotNull(device.wait(Until.findObject(card), 4000)) { label }.click()
        if (!device.wait(Until.gone(card), 1500)) {
            // Первый тап во время инерционной прокрутки останавливает список.
            checkNotNull(device.findObject(card)) { label }.click()
        }
        assertTrue(label, device.wait(Until.gone(card), 4000))
        instrumentation.waitForIdleSync()
        device.waitForIdle()
    }

    private fun scrollTo(text: String) {
        repeat(10) {
            if (device.hasObject(By.text(text)) || device.hasObject(By.desc(text))) return
            val area = checkNotNull(device.findObjects(By.scrollable(true)).lastOrNull()) { text }.visibleBounds
            device.swipe(area.centerX(), area.bottom - area.height() / 5,
                area.centerX(), area.top + area.height() / 5, 20)
            device.waitForIdle()
        }
        error("Cannot reach $text")
    }

    private fun awaitLabel(text: String) = checkNotNull(device.wait(Until.findObject(By.text(text).enabled(true)), 5000)
        ?: device.wait(Until.findObject(By.desc(text).enabled(true)), 2000)) { text }

    private fun checkEditor(name: String) {
        val field = By.pkg(context.packageName).clazz("android.widget.EditText")
        val input = checkNotNull(device.wait(Until.findObject(field), 5000)) { name }
        capture(name)
        input.click()
        val keyboard = android.provider.Settings.Secure.getString(context.contentResolver,
            android.provider.Settings.Secure.DEFAULT_INPUT_METHOD).substringBefore('/')
        assertTrue(name, device.wait(Until.hasObject(By.pkg(keyboard)), 5000))
        device.waitForIdle()
        val focused = checkNotNull(device.findObject(field.focused(true))) { name }.visibleBounds
        val top = device.findObjects(By.pkg(keyboard)).map { it.visibleBounds }.filter { it.height() > 0 }.minOf { it.top }
        capture("$name-ime")
        assertTrue("$name: $focused / $top", focused.centerY() < top)
        device.pressBack()
        device.wait(Until.gone(By.pkg(keyboard)), 4000)
        device.pressBack()
        device.waitForIdle()
    }

    private fun tap(text: String) {
        awaitLabel(text).click()
        device.waitForIdle()
    }

    private fun capture(name: String) {
        assertTrue(name, device.wait(Until.hasObject(By.pkg(context.packageName)), 5000))
        device.waitForIdle()
        assertTrue(name, device.takeScreenshot(File(folder, "$name.png")))
    }
}
