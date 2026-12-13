package app.vdvoem.ci

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import app.vdvoem.MainActivity
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.PartnerPreferencesRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceCards
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.ui.presents.PreferencesScreen
import app.vdvoem.ui.presents.PreferencesViewModel
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real common screen with synthetic cards. Never enters text into the installed user's card. */
@RunWith(AndroidJUnit4::class)
class PreferencePairsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val options = InstrumentationRegistry.getArguments()
    private lateinit var owner: SemanticsOwner
    private lateinit var composition: CoroutineScope
    private lateinit var view: android.view.View

    @Test
    fun allPairsShareOneGridAndCanBeClearedAndSavedIndependently() {
        assumeTrue(options.getString("preferencesQaUi") == "1")
        assertEquals("app.vdvoem.kmpqa", context.packageName)
        val locale = Locale.getDefault()
        val intent = Intent(context, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        )
        val rotate = options.getString("landscapeOnly") == "1"
        val originalRotation = device.displayRotation
        var activity = instrumentation.startActivitySync(intent) as MainActivity
        try {
            if (rotate) {
                device.setOrientationLeft()
                device.waitForIdle()
                // The system recreates the host on rotation. Reopen it before setting the test content.
                activity = instrumentation.startActivitySync(intent) as MainActivity
                device.waitForIdle()
            }
            val landscape = device.displayWidth > device.displayHeight
            val large = context.resources.configuration.fontScale >= 2f
            if (options.getString("largeOnly") == "1") assertTrue("System font scale must be 2×", large)
            if (rotate) assertTrue("Landscape required", landscape)
            if (landscape) {
                checkPairs(activity, "landscape", dark = false)
            } else {
                if (!large) {
                    checkPairs(activity, "light", dark = false)
                    checkPairs(activity, "dark", dark = true)
                }
                if (options.getString("smallOnly") == "1") {
                    checkPairs(activity, "small", dark = false, narrow = true, fontScale = 1f)
                } else if (options.getString("normalOnly") != "1") {
                    checkPairs(activity, "narrow", dark = false, narrow = true)
                    checkPairs(activity, "narrow-dark-en", dark = true, narrow = true, english = true)
                }
            }
        } finally {
            Locale.setDefault(locale)
            if (rotate) {
                instrumentation.uiAutomation.setRotation(originalRotation)
                device.unfreezeRotation()
            }
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun checkPairs(
        activity: MainActivity, name: String, dark: Boolean, narrow: Boolean = false, english: Boolean = false,
        fontScale: Float = if (narrow) 2f else context.resources.configuration.fontScale
    ) {
        val locale = Locale.forLanguageTag(if (english) "en" else "ru")
        val titles = if (english) listOf("Treats", "Flowers", "Fragrances") else listOf("Угощения", "Цветы", "Ароматы")
        val like = if (english) "Likes" else "Нравится"
        val dislike = if (english) "Dislikes" else "Не нравится"
        val fields = if (english) PreferenceFields(
            clothingSize = "M / 46", shoeSize = "39", treats = "Chocolate, fruit jellies", dislikedTreats = "Halva",
            flowers = "Peonies, tulips", dislikedFlowers = "Lilies", fragrances = "Vanilla, citrus",
            dislikedFragrances = "Tobacco, musk", avoid = "Gift cards", note = "No wrapping"
        ) else PreferenceFields(
            clothingSize = "M / 46", shoeSize = "39", treats = "Шоколад, мармелад", dislikedTreats = "Халва, зефир",
            flowers = "Пионы, тюльпаны", dislikedFlowers = "Лилии, гвоздики", fragrances = "Ваниль, цитрус",
            dislikedFragrances = "Табак, мускус", avoid = "Подарочные карты", note = "Без упаковки"
        )
        val model = PreferencesViewModel(SampleCards(fields))
        try {
            fun render(editing: Boolean) {
                val laidOut = CountDownLatch(1)
                instrumentation.runOnMainSync {
                    Locale.setDefault(locale)
                    if (editing) model.editOwn() else model.closeEditor()
                    activity.setContent {
                        key(name, editing) {
                            val configuration = Configuration(LocalConfiguration.current).apply { setLocale(locale) }
                            view = LocalView.current
                            owner = (view as ViewRootForTest).semanticsOwner
                            composition = rememberCoroutineScope()
                            val density = LocalDensity.current.let {
                                if (it.fontScale != fontScale) Density(it.density, fontScale) else it
                            }
                            CompositionLocalProvider(LocalConfiguration provides configuration, LocalDensity provides density) {
                                VdvoemTheme(darkTheme = dark) {
                                    Box(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.TopCenter) {
                                        val size = if (narrow) Modifier.widthIn(max = 320.dp) else Modifier
                                        PreferencesScreen(onBack = {}, viewModel = model, modifier = size.onGloballyPositioned {
                                            laidOut.countDown()
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
                assertTrue("New screen must be laid out", laidOut.await(5, TimeUnit.SECONDS))
                instrumentation.waitForIdleSync()
                device.waitForIdle()
            }
            fun verifyReadCard() = inspect { nodes ->
                assertTrue(nodes.editors().isEmpty())
                val cards = fields.values().map { value -> nodes.single { value in it.texts } }
                assertGrid(cards)
                titles.forEachIndexed { index, title ->
                    val heading = nodes.single { title in it.texts }
                    val left = cards[2 + index * 2]
                    assertTrue(heading.positionInRoot.y < left.positionInRoot.y)
                    assertTrue(like in left.texts)
                    assertTrue(dislike in cards[3 + index * 2].texts)
                }
            }
            render(editing = false)
            verifyReadCard()
            click(if (english) "Partner preferences" else "Предпочтения партнёра")
            verifyReadCard()
            inspect { nodes -> assertFalse(nodes.any { (if (english) "Edit preferences" else "Изменить предпочтения") in it.texts }) }
            show("$name-partner") { nodes -> nodes.single { fields.clothingSize in it.texts } }
            if (narrow) show("$name-partner-end") { nodes -> nodes.single { titles.last() in it.texts } }

            render(editing = true)
            val heights = inspect { nodes ->
                val cells = nodes.editors()
                assertGrid(cells)
                assertEquals(fields.values(), cells.map { it.config[SemanticsProperties.EditableText].text })
                titles.forEachIndexed { index, title ->
                    assertTrue("$title, $like" in cells[2 + index * 2].texts)
                    assertTrue("$title, $dislike" in cells[3 + index * 2].texts)
                }
                cells.map { it.size.height }
            }
            show("$name-edit") { it.editors().first() }
            if (options.getString("keyboard") == "1") {
                show("$name-treats") { nodes -> nodes.single { titles.first() in it.texts } }
                verifyKeyboard("$name-keyboard")
            }
            if (narrow) show("$name-edit-end") { nodes -> nodes.single { titles.last() in it.texts } }
            val longer = if (english) "Halva\nHoney\nRaisins\nDates\nFigs" else "Халва\nЗефир\nИзюм\nФиники\nИнжир"
            setText(0 to MULTILINE, 3 to longer)
            assertEquals(fields.copy(clothingSize = MULTILINE, dislikedTreats = longer), model.state.value.draft?.fields)
            inspect { nodes ->
                val cells = nodes.editors()
                assertGrid(cells)
                assertTrue(cells[1].size.height > heights[1])
                assertTrue(cells[2].size.height > heights[2])
            }
            show("$name-multiline") { nodes -> nodes.single { titles.first() in it.texts } }
            setText(0 to fields.clothingSize, 3 to "", 4 to "", 6 to "", 7 to "")
            val partial = fields.copy(dislikedTreats = "", flowers = "", fragrances = "", dislikedFragrances = "")
            assertEquals(partial, model.state.value.draft?.fields)
            inspect { assertGrid(it.editors()) }
            show("$name-empty-edit") { nodes -> nodes.single { titles.first() in it.texts } }
            click(if (english) "Save preferences" else "Сохранить предпочтения")
            assertEquals(partial, model.state.value.own?.fields)
            inspect { nodes ->
                assertTrue(nodes.editors().isEmpty())
                assertFalse(nodes.any { titles.last() in it.texts })
                val dashes = nodes.filter { "—" in it.texts }.sortedBy { it.positionInRoot.y }
                assertEquals(2, dashes.size)
                assertTrue(dislike in dashes[0].texts && like in dashes[1].texts)
                assertTrue(dashes[0].positionInRoot.x > dashes[1].positionInRoot.x)
            }
            show("$name-partial") { nodes -> nodes.single { titles.first() in it.texts } }
            click(if (english) "Edit preferences" else "Изменить предпочтения")
            inspect { assertGrid(it.editors()) }
            setText(3 to fields.dislikedTreats, 4 to fields.flowers, 6 to fields.fragrances, 7 to fields.dislikedFragrances)
            click(if (english) "Save preferences" else "Сохранить предпочтения")
            assertEquals(fields, model.state.value.own?.fields)
            verifyReadCard()
        } catch (failure: Throwable) {
            if (device.currentPackageName == context.packageName) runCatching { capture("$name-failure") }
            throw failure
        } finally {
            model.viewModelScope.cancel()
        }
    }

    private fun PreferenceFields.values() = listOf(
        clothingSize, shoeSize, treats, dislikedTreats, flowers, dislikedFlowers,
        fragrances, dislikedFragrances, avoid, note
    )

    private val SemanticsNode.texts get() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun List<SemanticsNode>.editors() = filter { SemanticsActions.SetText in it.config }

    // Inspect actual layout bounds, including offscreen rows, rather than clipped accessibility rectangles.
    private fun assertGrid(cells: List<SemanticsNode>) {
        assertEquals(10, cells.size)
        val left = cells[0].positionInRoot.x
        val right = cells[1].positionInRoot.x
        val width = cells[0].size.width
        assertTrue(left + width < right)
        cells.take(8).chunked(2).forEach { (a, b) ->
            assertEquals(left, a.positionInRoot.x)
            assertEquals(right, b.positionInRoot.x)
            assertEquals(width, a.size.width)
            assertEquals(a.size, b.size)
            assertEquals(a.positionInRoot.y, b.positionInRoot.y)
        }
        cells.takeLast(2).forEach {
            assertEquals(left, it.positionInRoot.x)
            assertEquals(right + width, left + it.size.width)
        }
    }

    private fun <T> inspect(block: (List<SemanticsNode>) -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching { block(owner.getAllSemanticsNodes(mergingEnabled = true)) } }
        return checkNotNull(result).getOrThrow()
    }

    private fun click(label: String) {
        inspect { nodes ->
            val button = nodes.single { label in it.texts && SemanticsActions.OnClick in it.config }
            assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
        }
        awaitLayout()
    }

    // Multiple changes before recomposition must not replace sibling values with stale text.
    private fun setText(vararg changes: Pair<Int, String>) {
        inspect { nodes ->
            val editors = nodes.editors()
            changes.forEach { (index, value) ->
                assertTrue(editors[index].config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value)))
            }
        }
        awaitLayout()
    }

    private fun awaitLayout() {
        val drawn = CountDownLatch(1)
        view.postOnAnimation { view.postOnAnimation { drawn.countDown() } }
        assertTrue("Compose must lay out the new state", drawn.await(5, TimeUnit.SECONDS))
        device.waitForIdle()
    }

    private fun verifyKeyboard(name: String) {
        val keyboard = checkNotNull(Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD))
            .substringBefore('/')
        val field = inspect { it.editors()[3].boundsInWindow }
        assertTrue(!field.isEmpty)
        assertTrue(device.click(field.center.x.toInt(), field.center.y.toInt()))
        assertTrue("Open keyboard", device.wait(Until.hasObject(By.pkg(keyboard)), 5_000L))
        try {
            awaitLayout()
            capture(name)
            val keyboardTop = device.findObjects(By.pkg(keyboard)).map { it.visibleBounds }
                .filterNot { it.isEmpty }.minOf { it.top }
            inspect { nodes ->
                val active = nodes.editors()[3]
                assertTrue(active.config[SemanticsProperties.Focused])
                assertTrue("Active field visible above IME", !active.boundsInWindow.isEmpty && active.boundsInWindow.top < keyboardTop)
            }
        } finally {
            device.pressBack()
            assertTrue(device.wait(Until.gone(By.pkg(keyboard)), 5_000L))
            awaitLayout()
        }
    }

    private fun show(name: String, target: (List<SemanticsNode>) -> SemanticsNode) {
        val scrolled = CountDownLatch(1)
        inspect { nodes ->
            val scroll = nodes.first { SemanticsActions.ScrollByOffset in it.config }
            val dy = target(nodes).positionInRoot.y - scroll.positionInRoot.y - scroll.size.height / 40f
            composition.launch {
                scroll.config[SemanticsActions.ScrollByOffset].invoke(Offset(0f, dy))
                scrolled.countDown()
            }
        }
        assertTrue("Scroll to $name", scrolled.await(5, TimeUnit.SECONDS))
        awaitLayout()
        capture(name)
    }

    private fun capture(name: String) {
        assertEquals(context.packageName, device.currentPackageName)
        val run = options.getString("pairsRun")?.takeIf { it.matches(Regex("[a-zA-Z0-9-]+")) } ?: "latest"
        val directory = File(context.getExternalFilesDir(null), "preference-pairs/$run").apply { mkdirs() }
        val screen = instrumentation.uiAutomation.takeScreenshot()
        File(directory, "$name.png").outputStream().use { assertTrue(screen.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        screen.recycle()
    }

    private companion object {
        const val MULTILINE = "M / 46\nEU 40\nUK 12"
    }

    private class SampleCards(fields: PreferenceFields) : PartnerPreferencesRepository {
        private val card = PartnerPreferences("me", "pair", "me", fields, 1L)
        private val cards = MutableStateFlow(PreferenceCards(
            own = card, partner = card.copy(id = "other", ownerDeviceId = "other"),
            access = PreferenceAccess("me", "pair", true)
        ))
        override fun observe() = cards
        override fun observeAllIncludingDeleted() = cards.map { listOfNotNull(it.own, it.partner) }
        override suspend fun saveOwn(fields: PreferenceFields, expectedOwnerDeviceId: String): PartnerPreferences {
            check(expectedOwnerDeviceId == card.ownerDeviceId)
            return card.copy(fields = fields).also { cards.value = cards.value.copy(own = it) }
        }
        override suspend fun mergeRemote(items: List<PartnerPreferences>, access: PreferenceAccess) = error("Preview only")
        override suspend fun attachOwn(pairId: String) = error("Preview only")
        override suspend fun detachPartner() = error("Preview only")
    }
}
