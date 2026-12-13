package app.vdvoem.ci

import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import app.vdvoem.core.domain.settings.AppSettingsRepository
import app.vdvoem.core.domain.settings.ThemeMode
import java.io.File
import java.util.regex.Pattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/** Opt-in shipped QA Activity: only view cards and focus unchanged drafts; never press Save. */
@RunWith(AndroidJUnit4::class)
class PreferencesScreenDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val appSettings get() = GlobalContext.get().get<AppSettingsRepository>()
    private val screenshots = mutableListOf<String>()

    @Test
    fun ownAndReadOnlyPartnerCardsThemesLargeFontAndKeyboardWithoutSaving() {
        assumeTrue("Requires the explicit QA UI invocation",
            InstrumentationRegistry.getArguments().getString("preferencesQaUi") == "1")
        assertEquals("Use the isolated QA installation", QA_PACKAGE, context.packageName)
        val originalDeviceSettings = DeviceSettings.capture(device)
        var originalTheme: ThemeMode? = null
        var result = "RUNNING"
        try {
            originalTheme = runBlocking(Dispatchers.IO) {
                withTimeout(TIMEOUT) { appSettings.settings.first().themeMode }
            }
            device.setOrientationNatural()
            setFontScale("1.0")
            setTheme(ThemeMode.LIGHT)
            launchAndOpenPreferences()
            assertOwnCard()
            screenshot("01-own-light")
            assertPartnerReadOnly()
            screenshot("02-partner-light")
            openUnchangedOwnDraft()
            assertKeyboardAndReachableActions("03-editor-light-keyboard")
            closeDraft()

            setTheme(ThemeMode.DARK)
            assertOwnCard()
            screenshot("04-own-dark")
            assertPartnerReadOnly()
            screenshot("05-partner-dark")
            openUnchangedOwnDraft()
            assertKeyboardAndReachableActions("06-editor-dark-keyboard")
            closeDraft()

            setFontScale("2.0")
            assertOwnCard()
            screenshot("07-own-dark-font-2")
            assertPartnerReadOnly()
            screenshot("08-partner-dark-font-2")
            setTheme(ThemeMode.LIGHT)
            selectCard(OWN_TEXT, "Own card at large font size")
            assertOwnCard()
            screenshot("09-own-light-font-2")
            openUnchangedOwnDraft()
            assertKeyboardAndReachableActions("10-editor-light-font-2-keyboard")
            closeDraft()

            device.setOrientationLeft()
            device.waitForIdle()
            assertQaUi()
            assertTrue("Landscape orientation must be applied", device.displayWidth > device.displayHeight)
            assertOwnCard()
            screenshot("11-own-light-landscape-font-2")
            assertPartnerReadOnly()
            screenshot("12-partner-light-landscape-font-2")
            openUnchangedOwnDraft()
            assertKeyboardAndReachableActions("13-editor-light-landscape-font-2-keyboard")
            closeDraft()
            assertOwnCard()
            click(BACK_TO_PRESENTS, "Return to wishes and gifts")
            assertTrue(device.wait(Until.gone(qa(By.text(BACK_TO_PRESENTS))), TIMEOUT))
            result = "PASS: own/partner cards, partner read-only, light/dark, font 2.0, portrait/landscape and IME; no field changes or saves"
        } catch (failure: Throwable) {
            // Keep evidence free of card text, accessibility dumps, tokens and server settings.
            result = "FAIL: ${failure::class.java.simpleName}"
            if (device.currentPackageName == QA_PACKAGE) runCatching {
                screenshot("failure")
            }
            throw failure
        } finally {
            try {
                hideKeyboard()
                if (device.hasObject(qa(By.clazz(EDIT_TEXT)))) device.pressBack()
            } finally {
                try {
                    originalTheme?.let(::setTheme)
                } finally {
                    try {
                        originalDeviceSettings.restore(device)
                    } finally {
                        writeReport(result)
                    }
                }
            }
        }
    }

    private fun launchAndOpenPreferences() {
        val intent = context.packageManager.getLaunchIntentForPackage(QA_PACKAGE)
        assertNotNull("QA launch intent", intent)
        assertEquals("Use the shipped Activity", "app.vdvoem.MainActivity", intent!!.component?.className)
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertQaUi()
        assertTrue("Bottom navigation must be visible", device.wait(Until.hasObject(qa(By.text(MORE_TEXT))), TIMEOUT))
        // The sheet lists overflow modules only; pinned Wishes must be opened from the bottom bar.
        if (!clickBottomNavigation(PRESENTS_TEXT)) {
            assertTrue("More bottom navigation must be reachable", clickBottomNavigation(MORE_TEXT))
            click(ALL_SECTIONS_TEXT, "All sections")
            click(PRESENTS_TEXT, "Wishes and gifts overflow module")
        }
        click(PREFERENCES_TEXT, "Preferences entry point")
        scrollTo(By.text(BACK_TO_PRESENTS), "Preferences back button")
    }

    private fun clickBottomNavigation(text: Pattern): Boolean {
        for (attempt in 0..2) {
            try {
                assertQaUi()
                // Compose can merge each label into its selectable parent. The lowest visible
                // matching label belongs to the navigation bar; dashboard duplicates sit above it.
                val item = device.findObjects(qa(By.text(text)))
                    .filter { it.visibleBounds.width() > 0 && it.visibleBounds.height() > 0 &&
                        it.visibleBounds.top > device.displayHeight / 2 }
                    .maxByOrNull { it.visibleBounds.bottom } ?: return false
                item.click()
                device.waitForIdle()
                return true
            } catch (stale: StaleObjectException) {
                if (attempt == 2) throw stale
                device.waitForIdle()
            }
        }
        return false
    }

    private fun assertOwnCard() {
        assertQaUi()
        assertTrue("Own card is not an editor", device.wait(Until.gone(qa(By.clazz(EDIT_TEXT))), TIMEOUT))
        scrollTo(By.text(OWN_ACTION), "Fill, edit or resume own preferences")
    }

    private fun assertPartnerReadOnly() {
        selectCard(PARTNER_TEXT, "Partner card selector")
        scrollTo(By.text(PARTNER_READ_ONLY), "Partner ownership explanation")
        assertTrue("Partner card must not expose an editable field", device.wait(Until.gone(qa(By.clazz(EDIT_TEXT))), TIMEOUT))
        // Inspect the whole scrollable card to catch an edit action below a populated card.
        for (direction in listOf(Direction.DOWN, Direction.UP)) {
            for (attempt in 0 until MAX_SCROLLS) {
                assertFalse("Only the author can edit a partner card", device.hasObject(qa(By.text(OWN_ACTION))))
                val scrollable = device.findObjects(qa(By.scrollable(true))).lastOrNull() ?: break
                val moved = scrollable.scroll(direction, SCROLL_FRACTION)
                device.waitForIdle()
                assertFalse("Partner view cannot show a form", device.hasObject(qa(By.clazz(EDIT_TEXT))))
                if (!moved) break
            }
        }
        scrollTo(By.text(PARTNER_READ_ONLY), "Partner explanation after scrolling")
    }

    private fun openUnchangedOwnDraft() {
        selectCard(OWN_TEXT, "Own card selector")
        assertOwnCard()
        click(OWN_ACTION, "Open own draft without editing")
        scrollTo(By.clazz(EDIT_TEXT), "First preference text field")
    }

    private fun assertKeyboardAndReachableActions(evidence: String) {
        scrollTo(By.clazz(EDIT_TEXT), "Focusable preference text field").click()
        val keyboard = keyboardPackage()
        assertNotNull("Default input method", keyboard)
        assertTrue("The software keyboard must open", device.wait(Until.hasObject(By.pkg(keyboard!!)), TIMEOUT))
        device.waitForIdle()
        screenshot(evidence)
        val focused = device.findObject(qa(By.clazz(EDIT_TEXT).focused(true)))
        assertNotNull("The focused size field must remain on screen while typing", focused)
        val bounds = focused!!.visibleBounds
        val keyboardTop = device.findObjects(By.pkg(keyboard)).map { it.visibleBounds }
            .filter { it.width() > 0 && it.height() > 0 }.minOf { it.top }
        assertTrue("Size field must have a visible area above the keyboard", bounds.height() > 0 && bounds.top < keyboardTop)
        hideKeyboard()
        // Do not call setText or click Save, even if a pre-existing card is displayed.
        scrollTo(By.text(SAVE_TEXT), "Save action remains reachable; never click")
        scrollTo(By.text(CLOSE_DRAFT), "Close action remains reachable")
        screenshot("$evidence-actions")
    }

    private fun closeDraft() {
        hideKeyboard()
        click(CLOSE_DRAFT, "Close unchanged draft")
        assertTrue("Editor closes without saving", device.wait(Until.gone(qa(By.clazz(EDIT_TEXT))), TIMEOUT))
    }

    private fun setTheme(theme: ThemeMode) {
        runBlocking(Dispatchers.IO) {
            withTimeout(TIMEOUT) {
                appSettings.setThemeMode(theme)
                appSettings.settings.first { it.themeMode == theme }
            }
        }
        instrumentation.waitForIdleSync()
        device.waitForIdle()
    }

    private fun setFontScale(scale: String) {
        device.executeShellCommand("settings put system font_scale $scale")
        device.waitForIdle()
    }

    private fun keyboardPackage(): String? = Settings.Secure.getString(
        context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD
    )?.substringBefore('/')

    private fun hideKeyboard() {
        val keyboard = keyboardPackage() ?: return
        if (device.hasObject(By.pkg(keyboard))) {
            device.pressBack()
            assertTrue("Keyboard closes", device.wait(Until.gone(By.pkg(keyboard)), TIMEOUT))
        }
    }

    private fun assertQaUi() {
        assertTrue(device.wait(Until.hasObject(By.pkg(QA_PACKAGE)), TIMEOUT))
        assertEquals("Foreground Activity belongs to QA", QA_PACKAGE, device.currentPackageName)
    }

    private fun click(text: Pattern, description: String) {
        for (attempt in 0..2) {
            try {
                val target = scrollTo(By.text(text), description, requireClickable = true)
                // Click exactly the visible label point validated below. UiObject2.click on
                // the full parent can land outside the viewport when the button is clipped.
                val bounds = target.visibleBounds
                assertTrue("$description accepts a tap", device.click(bounds.centerX(), bounds.centerY()))
                device.waitForIdle()
                return
            } catch (stale: StaleObjectException) {
                if (attempt == 2) throw stale
            }
        }
    }

    private fun selectCard(text: Pattern, description: String) {
        scrollTo(By.text(text), description, requireClickable = true)
        // Compose may move a clipped selector while the scroll settles. Activate the
        // same accessible button directly; the rest of the flow still exercises taps.
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.packageName?.toString() == QA_PACKAGE &&
                text.matcher(node.text?.toString().orEmpty()).matches()) {
                var control: AccessibilityNodeInfo? = node
                while (control != null && !control.isClickable && !control.isScrollable) control = control.parent
                if (control?.isClickable == true) return control
            }
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let { find(it) }?.let { return it }
            }
            return null
        }
        val root = instrumentation.uiAutomation.rootInActiveWindow
        val control = root?.let(::find)
        assertNotNull("$description exposes an accessible button", control)
        assertTrue("$description can be activated", control!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
        device.waitForIdle()
    }

    private fun scrollTo(selector: BySelector, description: String, requireClickable: Boolean = false): UiObject2 {
        val scoped = qa(selector)
        device.wait(Until.findObject(scoped), 2_000L)
        visible(scoped, requireClickable)?.let { return it }
        for (direction in listOf(Direction.DOWN, Direction.UP)) {
            for (attempt in 0 until MAX_SCROLLS) {
                val scrollable = device.findObjects(qa(By.scrollable(true))).lastOrNull() ?: break
                scrollable.setGestureMargin((minOf(scrollable.visibleBounds.width(), scrollable.visibleBounds.height()) * 0.15f).toInt())
                scrollable.swipe(if (direction == Direction.DOWN) Direction.UP else Direction.DOWN, SCROLL_FRACTION, 500)
                device.waitForIdle()
                visible(scoped, requireClickable)?.let { return it }
            }
        }
        throw AssertionError("$description must be reachable")
    }

    private fun visible(selector: BySelector, requireClickable: Boolean): UiObject2? = device.findObjects(selector).firstOrNull { node ->
        try {
            val bounds = node.visibleBounds
            if (requireClickable) {
                var control: UiObject2? = node
                while (control != null && !control.isClickable && !control.isScrollable) control = control.parent
                if (control == null || !control.isClickable ||
                    !control.visibleBounds.contains(bounds.centerX(), bounds.centerY())) return@firstOrNull false
            }
            var ancestor = node.parent
            while (ancestor != null && !ancestor.isScrollable) ancestor = ancestor.parent
            val viewport = ancestor?.visibleBounds
            bounds.width() > 0 && bounds.height() > 0 &&
                (viewport == null || viewport.contains(bounds.centerX(), bounds.centerY()))
        } catch (_: StaleObjectException) { false }
    }

    private fun qa(selector: BySelector): BySelector = selector.pkg(QA_PACKAGE)

    private fun screenshot(name: String) {
        val directory = File(context.getExternalFilesDir(null), "preferences-qa").apply { mkdirs() }
        val file = File(directory, "$name.png")
        assertTrue("Screenshot $name", device.takeScreenshot(file))
        screenshots += file.name
    }

    private fun writeReport(result: String) {
        val directory = File(context.getExternalFilesDir(null), "preferences-qa").apply { mkdirs() }
        File(directory, "report.txt").writeText(buildString {
            appendLine("PreferencesScreenDeviceTest: $result")
            appendLine("Package: ${context.packageName}")
            appendLine("Writes: only temporary themeMode, font_scale and orientation; restored in finally")
            appendLine("Preferences: no text entry, Save, synthetic cards or credential changes")
            appendLine("Card selectors: Android Accessibility ACTION_CLICK; other controls: visible-point taps")
            appendLine("Coverage: current RU/EN locale, both themes, 1.0/2.0 font, portrait/landscape, keyboard and reachable actions")
            screenshots.forEach { appendLine(it) }
        })
    }

    private data class DeviceSettings(
        val fontScale: String,
        val accelerometerRotation: String,
        val userRotation: String,
        val displayRotation: Int
    ) {
        fun restore(device: UiDevice) {
            try {
                restoreSetting(device, "font_scale", fontScale)
            } finally {
                try {
                    InstrumentationRegistry.getInstrumentation().uiAutomation.setRotation(displayRotation)
                } finally {
                    device.unfreezeRotation()
                    restoreSetting(device, "user_rotation", userRotation)
                    restoreSetting(device, "accelerometer_rotation", accelerometerRotation)
                    device.waitForIdle()
                }
            }
        }

        companion object {
            fun capture(device: UiDevice) = DeviceSettings(
                fontScale = readSetting(device, "font_scale", Regex("[0-9]+(?:\\.[0-9]+)?")),
                accelerometerRotation = readSetting(device, "accelerometer_rotation", Regex("[0-9]+")),
                userRotation = readSetting(device, "user_rotation", Regex("[0-9]+")),
                displayRotation = device.displayRotation
            )

            private fun readSetting(device: UiDevice, key: String, pattern: Regex): String =
                device.executeShellCommand("settings get system $key").trim().also {
                    check(it == "null" || it.matches(pattern)) { "Cannot preserve $key" }
                }

            private fun restoreSetting(device: UiDevice, key: String, value: String) {
                device.executeShellCommand(if (value == "null") "settings delete system $key" else "settings put system $key $value")
            }
        }
    }

    private companion object {
        const val QA_PACKAGE = "app.vdvoem.kmpqa"
        const val EDIT_TEXT = "android.widget.EditText"
        const val TIMEOUT = 20_000L
        const val MAX_SCROLLS = 12
        const val SCROLL_FRACTION = 0.7f
        val MORE_TEXT = Pattern.compile("(?iu)^(Ещё|Еще|More)$")
        val ALL_SECTIONS_TEXT = Pattern.compile("(?iu)^(Все разделы|All sections)$")
        val PRESENTS_TEXT = Pattern.compile("(?iu)^(Желания и подарки|Wishes and gifts|Желания|Wishes)$")
        val PREFERENCES_TEXT = Pattern.compile("(?iu)^(Предпочтения|Preferences)$")
        val OWN_TEXT = Pattern.compile("(?iu)^(Мои предпочтения|My preferences)$")
        val PARTNER_TEXT = Pattern.compile("(?iu)^(Предпочтения партнёра|Partner preferences)$")
        val PARTNER_READ_ONLY = Pattern.compile("(?iu)^(Эту карточку заполняет партнёр\\..*|Your partner fills in this card\\..*)$")
        val OWN_ACTION = Pattern.compile("(?iu)^(Заполнить предпочтения|Изменить предпочтения|Продолжить черновик|Fill in preferences|Edit preferences|Continue draft)$")
        val SAVE_TEXT = Pattern.compile("(?iu)^(Сохранить предпочтения|Повторить сохранение|Save preferences|Try saving again)$")
        val CLOSE_DRAFT = Pattern.compile("(?iu)^(Назад к карточке, сохранив черновик|Back to card and keep draft)$")
        val BACK_TO_PRESENTS = Pattern.compile("(?iu)^(Назад к желаниям и подаркам|Back to wishes and gifts)$")
    }
}
