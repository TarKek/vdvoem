package app.vdvoem.ci

import android.content.Intent
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import app.vdvoem.core.domain.settings.AppSettingsRepository
import app.vdvoem.core.domain.settings.ThemeMode
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.regex.Pattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * Existing cycle/calendar data is only viewed. Saves are attempted with future/invalid dates only.
 * No seeding, CRUD, pair/sync changes or data clearing. Only the app theme mode is temporarily
 * changed; its original value is restored without rewriting appearance or other preferences.
 */
@RunWith(AndroidJUnit4::class)
class CycleScreenDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = instrumentation.targetContext
    private val appSettings get() = GlobalContext.get().get<AppSettingsRepository>()
    private val screenshots = mutableListOf<String>()

    @Test
    fun cycleCanBeViewedAndFutureDraftIsNeverSaved() {
        assertEquals("Run this device test only against the isolated QA install", QA_PACKAGE, context.packageName)
        assertEquals("Use the authorized Samsung device", QA_SERIAL, device.executeShellCommand("getprop ro.serialno").trim())
        val originalSettings = DeviceSettings.capture(device)
        var originalAppTheme: ThemeMode? = null
        var result = "RUNNING"

        try {
            launchQaApp()
            originalAppTheme = runBlocking(Dispatchers.IO) {
                withTimeout(TIMEOUT) { appSettings.settings.first().themeMode }
            }
            setFontScale("1.0")
            setNightMode("no")
            setAppTheme(ThemeMode.LIGHT)
            device.setOrientationNatural()
            device.waitForIdle()
            openCycleFromHome()
            assertQaUi()
            screenshot("01-cycle-current-actual-forecast")

            val initialMonth = showCalendarAndGetMonth()
            screenshot("02-cycle-calendar-current-actual-forecast")
            showMonth(YearMonth.of(2026, 1), initialMonth)
            screenshot("03-cycle-january-2026-actual-forecast")
            showMonth(YearMonth.of(2026, 2), YearMonth.of(2026, 1))
            screenshot("04-cycle-february-2026-actual-forecast")
            showMonth(initialMonth, YearMonth.of(2026, 2))

            // Do not seed or edit history: existing QA/user records may contain these dates.
            openPeriodEditor()
            ensureEndUnknown()
            val tomorrow = LocalDate.now().plusDays(1).toString()
            val startField = scrollTo(By.clazz(EDIT_TEXT), "Period start field")
            startField.click()
            startField.setText(tomorrow)
            assertTrue("The software keyboard should open for the date field", keyboardIsVisible())
            screenshot("05-cycle-editor-keyboard-future-draft")

            hideKeyboard()
            val save = scrollToText(SAVE_TEXT, "Save button")
            assertNotNull("Save button should remain reachable after hiding the keyboard", save)
            save!!.click()
            device.waitForIdle()

            assertNotNull(
                "A future actual period date must show the validation error",
                scrollToText(FUTURE_DATE_ERROR, "Future date validation error")
            )
            assertEquals(
                "Validation must keep the rejected date in the unsaved draft",
                tomorrow,
                scrollTo(By.clazz(EDIT_TEXT), "Period start field after validation").text
            )
            screenshot("06-cycle-editor-future-validation")

            // A malformed draft is also rejected. Never submit a valid existing date.
            val invalidField = scrollTo(By.clazz(EDIT_TEXT), "Period start field for invalid date")
            invalidField.click()
            invalidField.setText(INVALID_DATE)
            hideKeyboard()
            clickText(SAVE_TEXT, "Validate malformed date")
            assertNotNull(scrollToText(INVALID_DATE_ERROR, "Malformed date validation error"))
            assertEquals(INVALID_DATE, scrollTo(By.clazz(EDIT_TEXT), "Retained invalid draft").text)
            screenshot("06b-cycle-editor-invalid-date-validation")

            cancelPeriodEditor("Cancel period draft")
            assertCycleScreen()
            scrollTo(By.text(ADD_PERIOD_TEXT), "Add period after cancelling the invalid draft")

            // Back also closes a fresh draft without creating a period record.
            openPeriodEditor()
            device.pressBack()
            assertCycleScreen()

            setNightMode("no")
            setAppTheme(ThemeMode.LIGHT)
            assertCycleScreen()
            screenshot("07-cycle-light")
            setNightMode("yes")
            setAppTheme(ThemeMode.DARK)
            assertCycleScreen()
            screenshot("08-cycle-dark")
            openPeriodEditor()
            screenshot("08b-cycle-editor-dark")
            cancelPeriodEditor("Cancel dark theme draft")
            assertCycleScreen()

            setFontScale("1.0")
            assertCycleScreen()
            screenshot("09-cycle-font-1")
            setFontScale("2.0")
            assertCycleScreen()
            screenshot("10-cycle-font-2")
            setNightMode("no")
            setAppTheme(ThemeMode.LIGHT)
            assertCycleScreen()
            screenshot("10b-cycle-light-font-2")

            openPeriodEditor()
            scrollTo(By.clazz(EDIT_TEXT), "Period start field at large font size")
            device.setOrientationLeft()
            device.waitForIdle()
            assertQaUi()
            scrollTo(By.clazz(EDIT_TEXT), "Period start field in landscape")
            screenshot("11-cycle-editor-landscape-font-2")

            scrollTo(By.clazz(EDIT_TEXT), "Period start field in landscape").click()
            assertTrue("The keyboard should open in the landscape editor", keyboardIsVisible())
            screenshot("12-cycle-editor-landscape-keyboard-font-2")
            hideKeyboard()
            scrollTo(By.text(SAVE_TEXT), "Save button reachable in landscape; do not click")
            assertNotNull(scrollToText(CANCEL_TEXT, "Cancel button in landscape editor"))
            cancelPeriodEditor("Cancel landscape draft")
            assertCycleScreen()

            result = "PASS: viewed existing cycle/calendar state; rejected and cancelled future/invalid drafts; no history, pair or sync changes; app light/dark theme modes exercised."
        } catch (failure: Throwable) {
            result = "FAIL: ${failure::class.java.simpleName}: ${failure.message}"
            if (device.currentPackageName == QA_PACKAGE) runCatching { screenshot("failure") }
            throw failure
        } finally {
            try {
                // Dismiss an unfinished editor if an assertion failed; never press Save here.
                if (device.currentPackageName == QA_PACKAGE && device.hasObject(qa(By.clazz(EDIT_TEXT)))) {
                    hideKeyboard()
                    device.pressBack()
                }
            } finally {
                try {
                    originalAppTheme?.let { setAppTheme(it) }
                } catch (themeFailure: Throwable) {
                    result += "\nAPP THEME RESTORE FAILED: ${themeFailure.message}"
                    throw themeFailure
                } finally {
                    try {
                        originalSettings.restore(device)
                    } catch (failure: Throwable) {
                        result += "\nSYSTEM RESTORE FAILED: ${failure::class.java.simpleName}: ${failure.message}"
                        throw failure
                    } finally {
                        writeReport(result)
                    }
                }
            }
        }
    }

    private fun launchQaApp() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        assertNotNull("QA app launch intent", intent)
        assertEquals("Launch the actual shipped Activity", "app.vdvoem.MainActivity", intent!!.component?.className)
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertQaUi()
        assertNotNull("Home should be visible", waitForText(HOME_TEXT))
    }

    private fun openCycleFromHome() {
        clickText(MORE_TEXT, "More / Ещё navigation item")
        clickText(ALL_SECTIONS_TEXT, "All sections / Все разделы")
        clickText(CYCLE_TEXT, "Cycle / Цикл module")
        assertCycleScreen()
    }

    private fun assertCycleScreen() {
        assertQaUi()
        assertTrue("Period editor should be closed", device.wait(Until.gone(qa(By.clazz(EDIT_TEXT))), TIMEOUT))
        scrollTo(By.desc(PREVIOUS_MONTH_DESC), "Cycle calendar month navigation")
    }

    private fun showCalendarAndGetMonth(): YearMonth {
        scrollTo(By.desc(PREVIOUS_MONTH_DESC), "Previous month button")
        return currentMonth()
    }

    private fun showMonth(target: YearMonth, startingAt: YearMonth) {
        var month = startingAt
        var steps = 0
        while (month != target && steps < MAX_MONTH_STEPS) {
            val backwards = month > target
            clickDescription(
                if (backwards) PREVIOUS_MONTH_DESC else NEXT_MONTH_DESC,
                if (backwards) "Previous month" else "Next month"
            )
            month = currentMonth()
            steps++
        }
        assertEquals("Calendar month navigation should reach $target", target, month)
    }

    private fun currentMonth(): YearMonth {
        val title = requireObject(By.text(MONTH_TITLE), "Visible calendar month title").text
        val monthNumber = MONTHS.entries.firstOrNull { (name, _) ->
            title.contains(name, ignoreCase = true)
        }?.value
        val year = YEAR.find(title)?.value?.toIntOrNull()
        assertNotNull("Could not read the calendar month from '$title'", monthNumber)
        assertNotNull("Could not read the calendar year from '$title'", year)
        return YearMonth.of(year!!, monthNumber!!)
    }

    private fun openPeriodEditor() {
        repeat(3) {
            clickText(ADD_PERIOD_TEXT, "Add menstruation / Add period")
            if (device.wait(Until.hasObject(qa(By.clazz(EDIT_TEXT))), 3_000L)) {
                assertQaUi()
                return
            }
        }
        assertNotNull("Period editor start field", waitForObject(By.clazz(EDIT_TEXT)))
        assertQaUi()
    }

    private fun ensureEndUnknown() {
        // Add may open today's existing record; only its unsaved draft is changed here.
        val ongoing = scrollTo(By.checkable(true), "End unknown switch")
        if (!ongoing.isChecked) ongoing.click()
        device.waitForIdle()
        assertTrue("End remains unknown in this draft", scrollTo(By.checkable(true), "End unknown switch").isChecked)
    }

    private fun cancelPeriodEditor(description: String) {
        repeat(3) {
            clickText(CANCEL_TEXT, description)
            if (device.wait(Until.gone(qa(By.clazz(EDIT_TEXT))), 3_000L)) return
        }
        assertTrue("Cancel should close the period editor", device.wait(Until.gone(qa(By.clazz(EDIT_TEXT))), TIMEOUT))
    }

    private fun setNightMode(mode: String) {
        device.executeShellCommand("cmd uimode night $mode")
        device.waitForIdle()
    }

    private fun setAppTheme(mode: ThemeMode) {
        runBlocking(Dispatchers.IO) {
            withTimeout(TIMEOUT) {
                // Dedicated setter touches only themeMode; keep every current appearance setting.
                appSettings.setThemeMode(mode)
                appSettings.settings.first { it.themeMode == mode }
            }
        }
        instrumentation.waitForIdleSync()
        device.waitForIdle()
    }

    private fun setFontScale(scale: String) {
        device.executeShellCommand("settings put system font_scale $scale")
        device.waitForIdle()
    }

    private fun assertQaUi() {
        assertTrue(
            "Visible UI should belong to the QA application package",
            device.wait(Until.hasObject(By.pkg(QA_PACKAGE)), TIMEOUT)
        )
        assertEquals("The foreground application must be QA", QA_PACKAGE, device.currentPackageName)
    }

    private fun keyboardIsVisible(): Boolean {
        val inputMethod = keyboardPackage() ?: return false
        return device.wait(Until.hasObject(By.pkg(inputMethod)), TIMEOUT)
    }

    private fun keyboardPackage(): String? = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        )?.substringBefore('/')

    private fun hideKeyboard() {
        val inputMethod = keyboardPackage() ?: return
        if (device.hasObject(By.pkg(inputMethod))) {
            device.pressBack()
            assertTrue("Keyboard should close", device.wait(Until.gone(By.pkg(inputMethod)), TIMEOUT))
        }
    }

    private fun clickText(pattern: Pattern, description: String) {
        for (attempt in 0..2) {
            try {
                scrollToText(pattern, description).click()
                break
            } catch (stale: StaleObjectException) {
                if (attempt == 2) throw stale
            }
        }
        device.waitForIdle()
    }

    private fun clickDescription(pattern: Pattern, description: String) {
        scrollTo(By.desc(pattern), description).click()
        device.waitForIdle()
    }

    private fun scrollToText(pattern: Pattern, description: String): UiObject2 {
        return scrollTo(By.text(pattern), description)
    }

    private fun scrollTo(selector: BySelector, description: String): UiObject2 {
        val scoped = qa(selector)
        device.waitForIdle()
        // A sheet transition can be idle before its Compose accessibility nodes appear.
        device.wait(Until.findObject(scoped), 2_000L)
        visibleObject(scoped)?.let { return it }
        // Reacquire nodes after each scroll, and search both ways after prior screens/drafts.
        for (direction in listOf(Direction.DOWN, Direction.UP)) {
            for (attempt in 0 until MAX_SCROLLS) {
                val scrollable = device.findObjects(qa(By.scrollable(true))).lastOrNull() ?: break
                scrollable.setGestureMargin((minOf(scrollable.visibleBounds.width(), scrollable.visibleBounds.height()) * 0.15f).toInt())
                scrollable.swipe(if (direction == Direction.DOWN) Direction.UP else Direction.DOWN, SCROLL_FRACTION, 500)
                device.waitForIdle()
                visibleObject(scoped)?.let { return it }
            }
        }
        throw AssertionError("$description must be reachable in the QA UI within $MAX_SCROLLS scrolls per direction")
    }

    private fun qa(selector: BySelector): BySelector = selector.pkg(QA_PACKAGE)

    private fun visibleObject(selector: BySelector): UiObject2? =
        device.findObjects(selector).firstOrNull { node ->
            try {
                val bounds = node.visibleBounds
                bounds.width() > 0 && bounds.height() > 0
            } catch (_: StaleObjectException) {
                false
            }
        }

    private fun waitForText(pattern: Pattern): UiObject2? =
        device.wait(Until.findObject(qa(By.text(pattern))), TIMEOUT)

    private fun waitForObject(selector: BySelector): UiObject2? =
        device.wait(Until.findObject(qa(selector)), TIMEOUT)

    private fun requireObject(selector: BySelector, description: String): UiObject2 =
        waitForObject(selector).also { assertNotNull(description, it) }!!

    private fun screenshot(name: String) {
        val directory = File(context.getExternalFilesDir(null), "cycle-qa").apply { mkdirs() }
        val file = File(directory, "$name.png")
        assertTrue("Screenshot $name", device.takeScreenshot(file))
        screenshots += file.name
    }

    private fun writeReport(result: String) {
        val directory = File(context.getExternalFilesDir(null), "cycle-qa").apply { mkdirs() }
        File(directory, "report.txt").writeText(
            buildString {
                appendLine("CycleScreenDeviceTest: $result")
                appendLine("Package: ${context.packageName}")
                appendLine("Authorized device: $QA_SERIAL")
                appendLine("Dates: existing calendar state viewed; no synthetic dates inserted")
                appendLine("Writes: no period history, pair or sync changes; only app themeMode temporarily changed")
                appendLine("Theme coverage: explicit app LIGHT/DARK via AppSettingsRepository; appearance overrides preserved")
                appendLine("CRUD/forecast correctness: not asserted; parent session owns safe history seeding/CRUD")
                appendLine("Device settings: restoration of original font, night mode and rotation attempted in finally")
                appendLine("App settings: original themeMode restored through its dedicated setter in finally")
                appendLine("Screenshots:")
                screenshots.forEach { appendLine("- $it") }
            }
        )
    }

    private data class DeviceSettings(
        val fontScale: String,
        val nightMode: String,
        val accelerometerRotation: String,
        val userRotation: String,
        val displayRotation: Int
    ) {
        fun restore(device: UiDevice) {
            val actions: List<() -> Unit> = listOf(
                { restoreSetting(device, "font_scale", fontScale) },
                { device.executeShellCommand("cmd uimode night $nightMode"); Unit },
                { instrumentationRotation(device) },
                { restoreSetting(device, "user_rotation", userRotation) },
                { restoreSetting(device, "accelerometer_rotation", accelerometerRotation) }
            )
            var failure: Throwable? = null
            actions.forEach { action ->
                try {
                    action()
                } catch (error: Throwable) {
                    if (failure == null) failure = error else failure!!.addSuppressed(error)
                }
            }
            device.waitForIdle()
            failure?.let { throw it }
        }

        private fun instrumentationRotation(device: UiDevice) {
            try {
                InstrumentationRegistry.getInstrumentation().uiAutomation.setRotation(displayRotation)
            } finally {
                device.unfreezeRotation()
            }
        }

        companion object {
            fun capture(device: UiDevice): DeviceSettings {
                val output = device.executeShellCommand("cmd uimode night").trim()
                val night = NIGHT_MODE.find(output)?.value?.lowercase()
                    ?: throw AssertionError("Cannot preserve original night mode: $output")
                return DeviceSettings(
                    fontScale = readSetting(device, "font_scale", DECIMAL_SETTING),
                    nightMode = night,
                    accelerometerRotation = readSetting(device, "accelerometer_rotation", INTEGER_SETTING),
                    userRotation = readSetting(device, "user_rotation", INTEGER_SETTING),
                    displayRotation = device.displayRotation
                )
            }

            private fun readSetting(device: UiDevice, key: String, pattern: Pattern): String =
                device.executeShellCommand("settings get system $key").trim().also { value ->
                    assertTrue("Cannot preserve system setting $key: $value", value == "null" || pattern.matcher(value).matches())
                }

            private fun restoreSetting(device: UiDevice, key: String, value: String) {
                device.executeShellCommand(
                    if (value == "null") "settings delete system $key" else "settings put system $key $value"
                )
            }
        }
    }

    private companion object {
        const val QA_PACKAGE = "app.vdvoem.kmpqa"
        val QA_SERIAL: String
            get() = InstrumentationRegistry.getArguments().getString("cycleQaDeviceSerial").orEmpty()
        const val INVALID_DATE = "2026-02-30"
        const val EDIT_TEXT = "android.widget.EditText"
        const val TIMEOUT = 20_000L
        const val MAX_SCROLLS = 12
        const val MAX_MONTH_STEPS = 36
        const val SCROLL_FRACTION = 0.7f

        val HOME_TEXT = Pattern.compile("^(Главная|Home)$", Pattern.CASE_INSENSITIVE)
        val MORE_TEXT = Pattern.compile("^(Ещё|Еще|More)$", Pattern.CASE_INSENSITIVE)
        val ALL_SECTIONS_TEXT = Pattern.compile("^(Все разделы|All sections)$", Pattern.CASE_INSENSITIVE)
        val CYCLE_TEXT = Pattern.compile("^(Цикл|Cycle)$", Pattern.CASE_INSENSITIVE)
        val ADD_PERIOD_TEXT = Pattern.compile("^(Добавить месячные|Add period)$", Pattern.CASE_INSENSITIVE)
        val SAVE_TEXT = Pattern.compile("^(Сохранить|Save)$", Pattern.CASE_INSENSITIVE)
        val CANCEL_TEXT = Pattern.compile("^(Отмена|Cancel)$", Pattern.CASE_INSENSITIVE)
        val FUTURE_DATE_ERROR = Pattern.compile(
            "^(Фактическая дата не может быть в будущем.*|An actual date cannot be in the future.*)$",
            Pattern.CASE_INSENSITIVE
        )
        val INVALID_DATE_ERROR = Pattern.compile(
            "^(Введите даты в формате.*|Enter dates as YYYY-MM-DD.*)$",
            Pattern.CASE_INSENSITIVE
        )
        val PREVIOUS_MONTH_DESC = Pattern.compile("^(Предыдущий месяц|Previous month)$", Pattern.CASE_INSENSITIVE)
        val NEXT_MONTH_DESC = Pattern.compile("^(Следующий месяц|Next month)$", Pattern.CASE_INSENSITIVE)
        val MONTH_TITLE = Pattern.compile("(?iu).*(январь|февраль|март|апрель|май|июнь|июль|август|сентябрь|октябрь|ноябрь|декабрь|january|february|march|april|may|june|july|august|september|october|november|december).*\\d{4}.*")
        val YEAR = Regex("\\d{4}")
        val MONTHS = mapOf(
            "январь" to 1, "january" to 1,
            "февраль" to 2, "february" to 2,
            "март" to 3, "march" to 3,
            "апрель" to 4, "april" to 4,
            "май" to 5, "may" to 5,
            "июнь" to 6, "june" to 6,
            "июль" to 7, "july" to 7,
            "август" to 8, "august" to 8,
            "сентябрь" to 9, "september" to 9,
            "октябрь" to 10, "october" to 10,
            "ноябрь" to 11, "november" to 11,
            "декабрь" to 12, "december" to 12
        )
        val NIGHT_MODE = Regex("\\b(yes|no|auto|custom)\\b", RegexOption.IGNORE_CASE)
        val INTEGER_SETTING = Pattern.compile("\\d+")
        val DECIMAL_SETTING = Pattern.compile("\\d+(?:\\.\\d+)?")
    }
}
