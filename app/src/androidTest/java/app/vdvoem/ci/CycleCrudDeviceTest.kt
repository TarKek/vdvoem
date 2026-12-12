package app.vdvoem.ci

import android.content.Intent
import android.provider.Settings
import androidx.room.useReaderConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import app.vdvoem.core.data.db.CyclePeriodEntity
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.sync.SyncSettings
import app.vdvoem.core.sync.SyncSettingsStore
import java.io.File
import java.time.LocalDate
import java.util.regex.Pattern
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * Actual MainActivity CRUD on an initially empty QA cycle history. All writes, including cleanup,
 * go through the period editor and its delete confirmation. Room/Koin access below is read-only.
 * Activity recreation is tested here; process death/force-stop belongs to the parent session.
 */
@RunWith(AndroidJUnit4::class)
class CycleCrudDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val database get() = GlobalContext.get().get<VdvoemDatabase>()
    private val syncStore get() = GlobalContext.get().get<SyncSettingsStore>()
    private val ownedIds = linkedSetOf<String>()
    private val creationDrafts = linkedSetOf<PeriodDates>()
    private val screenshots = mutableListOf<String>()
    private var baseline: Baseline? = null

    @Test
    fun emptyQaHistorySupportsPeriodCrudWithoutChangingSharedData() {
        assertEquals("Only the isolated QA install is authorized", QA_PACKAGE, context.packageName)
        assertEquals("Only the authorized Samsung is allowed", QA_SERIAL, device.executeShellCommand("getprop ro.serialno").trim())
        var failure: Throwable? = null
        try {
            launchHome()
            // Application/Koin are initialized. Inspect the real singleton, never reopen/close it.
            baseline = captureEmptyBaseline()
            openCycle()
            screenshot("01-empty-history")

            val first = createPeriod(FIRST)
            val second = createPeriod(SECOND)
            assertEquals("Exactly two periods were created through UI", 2, activePeriods().size)
            listOf(first, second).forEach { row ->
                assertEquals("Stored start/end include five actual days", 5, row.endEpochDay!! - row.startEpochDay + 1)
            }
            find(By.text(DAYS_28), "28-day interval in the actual cycle UI")
            screenshot("02-two-periods-28-days")
            find(By.text(expectedStartText()), "Forecast derived from the recorded starts")
            find(By.text(DURATION_5), "Visible estimate of five inclusive period days")
            screenshot("03-forecast-february-26")

            restartActivity()
            openCycle()
            assertEquals("The same records survive finishing and relaunching Activity", setOf(first, second), activePeriods().toSet())
            openRecord(first)
            assertDraft(FIRST)
            cancelDraft()
            openRecord(second)
            assertDraft(SECOND)
            screenshot("04-record-persisted-after-activity-relaunch")
            cancelDraft()

            rejectDraft(PeriodDates(LocalDate.now().plusDays(1).toString(), null), FUTURE_ERROR, "05-future-rejected")
            rejectDraft(PeriodDates("2026-01-03", "2026-01-07"), OVERLAP_ERROR, "06-overlap-rejected")
            // UI validation rejects a duplicate before the repository's idempotent save path.
            rejectDraft(FIRST, OVERLAP_ERROR, "07-duplicate-rejected")

            openRecord(second)
            fillDraft(SECOND_EDITED)
            saveDraft()
            val edited = awaitPeriod(second.id) { it.deletedAt == null && it.matches(SECOND_EDITED) }
            assertEquals("Editing keeps the original UUID", second.id, edited.id)
            find(By.text(recordText(SECOND_EDITED.start)), "Edited period in the records list")
            screenshot("08-edited-start-and-end")

            val ongoing = createPeriod(ONGOING)
            assertNull("An unknown end is persisted as null", ongoing.endEpochDay)
            openRecord(ongoing)
            assertDraft(ONGOING)
            screenshot("09-ongoing-null-end")
            fillDraft(FINISHED)
            saveDraft()
            val finished = awaitPeriod(ongoing.id) { it.deletedAt == null && it.matches(FINISHED) }
            assertEquals("Finishing an ongoing period keeps its UUID", ongoing.id, finished.id)
            assertEquals("Finishing records the actual inclusive end", epoch("2026-03-05"), finished.endEpochDay)
            screenshot("10-ongoing-finished")
            deleteRecord(finished)
            assertProtectedData()
        } catch (error: Throwable) {
            failure = error
            if (device.currentPackageName == QA_PACKAGE) runCatching { screenshot("failure") }
        } finally {
            if (baseline != null) {
                try {
                    cleanupOwnedPeriods()
                    assertProtectedData()
                    screenshot("11-history-empty-after-ui-cleanup")
                } catch (cleanupError: Throwable) {
                    if (failure == null) failure = cleanupError else failure!!.addSuppressed(cleanupError)
                }
            }
            try {
                report(failure)
            } catch (reportError: Throwable) {
                if (failure == null) failure = reportError else failure!!.addSuppressed(reportError)
            }
        }
        failure?.let { throw it }
    }

    private fun captureEmptyBaseline(): Baseline = readDb {
        assertTrue("Synthetic dates must already be in the past", LocalDate.now().isAfter(LocalDate.parse(FINISHED.end!!)))
        val periods = allPeriods()
        // Check every pair, including orphan rows, rather than only the selected pair's flow.
        assertTrue("REFUSED: active cycle_periods must be empty before UI CRUD", periods.none { it.deletedAt == null })
        val days = database.cycleDayDao().observeAllIncludingDeleted().first()
        assertTrue("REFUSED: active legacy cycle_days with period=true must be empty", days.none { it.deletedAt == null && it.period })
        val pair = database.pairDao().observe().first()
        assertNotNull("REFUSED: an existing pair is required; this test must not create one", pair)
        Baseline(pair!!.id, periods.associateBy { it.id }, protectedRows(), syncStore.settings.first())
    }

    private fun createPeriod(dates: PeriodDates): CyclePeriodEntity {
        assertProtectedData()
        assertOwnedHistory()
        editorReady { click(ADD, "Add period") }
        fillDraft(dates)
        // Register the signature before Save so finally can recover a commit before a failed wait.
        creationDrafts += dates
        saveDraft()
        val row = readDb {
            database.cyclePeriodDao().observePeriods().first { rows ->
                rows.any { it.deletedAt == null && it.matches(dates) && it.id !in baseline!!.periods }
            }.single { it.deletedAt == null && it.matches(dates) }
        }
        assertTrue("A UI-created UUID must be new", row.id !in baseline!!.periods)
        ownedIds += row.id
        assertDraftStored(row, dates)
        find(By.text(recordText(dates.start)), "Created period in the actual records list")
        return row
    }

    private fun rejectDraft(dates: PeriodDates, error: Pattern, shot: String) {
        val before = activePeriods().toSet()
        click(ADD, "Add a validation-only draft")
        editorReady()
        fillDraft(dates)
        creationDrafts += dates
        click(SAVE, "Validate draft")
        find(By.text(error), "Expected period validation error")
        assertDraft(dates)
        assertEquals("Rejected draft must not alter persisted periods", before, activePeriods().toSet())
        screenshot(shot)
        cancelDraft()
    }

    private fun fillDraft(dates: PeriodDates) {
        setDate(START_LABEL, dates.start, "Start date field")
        val ongoing = find(By.checkable(true), "End unknown switch")
        val wantOngoing = dates.end == null
        if (ongoing.isChecked != wantOngoing) ongoing.click()
        device.waitForIdle()
        assertEquals("End unknown switch must settle before filling the end", wantOngoing, find(By.checkable(true), "End unknown switch").isChecked)
        dates.end?.let { end ->
            setDate(END_LABEL, end, "Inclusive end date field")
        }
        assertDraft(dates)
    }

    private fun dateField(label: Pattern): BySelector =
        By.clazz(EDIT_TEXT).hasDescendant(By.text(label))

    private fun setDate(label: Pattern, value: String, description: String) {
        val field = find(dateField(label), description)
        assertEquals("$description must be identified by a unique semantic label", 1, device.findObjects(qa(dateField(label))).size)
        field.click()
        field.setText(value)
        // Compose may publish the updated text after setText returns. Reacquire the labelled
        // field and await its exact value before toggling or interacting with another field.
        val updated = device.wait(Until.findObject(qa(dateField(label).text(value))), TIMEOUT)
        assertNotNull("$description must read back '$value' after input", updated)
        assertEquals("$description exact input readback", value, updated!!.text)
        hideKeyboard()
    }

    private fun assertDraft(dates: PeriodDates) {
        find(dateField(START_LABEL).text(dates.start), "Retained start date ${dates.start}")
        assertEquals("Unknown end switch state", dates.end == null, find(By.checkable(true), "End unknown switch").isChecked)
        dates.end?.let { find(dateField(END_LABEL).text(it), "Retained inclusive end date $it") }
    }

    private fun assertDraftStored(row: CyclePeriodEntity, dates: PeriodDates) {
        assertEquals("Stored period ownership", baseline!!.pairId, row.pairId)
        assertTrue("Stored dates must match the values entered through UI", row.matches(dates))
        assertNull("A saved period is active", row.deletedAt)
    }

    private fun openRecord(row: CyclePeriodEntity) {
        assertTrue("Only this invocation's synthetic UUIDs may be edited/deleted", row.id in ownedIds)
        assertEquals("Record must still belong to the original pair", baseline!!.pairId, row.pairId)
        editorReady { click(recordText(date(row.startEpochDay)), "Synthetic record in period list") }
        find(dateField(START_LABEL).text(date(row.startEpochDay)), "Opened synthetic record start")
    }

    private fun deleteRecord(row: CyclePeriodEntity) {
        openRecord(row)
        click(DELETE, "Delete this synthetic period")
        assertNotNull("Delete confirmation must open", device.wait(Until.findObject(qa(By.text(DELETE_TITLE))), TIMEOUT))
        val confirm = device.wait(Until.findObjects(qa(By.text(DELETE))), TIMEOUT)?.lastOrNull()
        assertNotNull("Delete confirmation action", confirm)
        confirm!!.click()
        editorClosed()
        awaitPeriod(row.id) { it.deletedAt != null }
    }

    private fun saveDraft() {
        click(SAVE, "Save synthetic period")
        editorClosed()
    }

    private fun cancelDraft() {
        hideKeyboard()
        click(CANCEL, "Cancel unsaved period draft")
        editorClosed()
    }

    private fun editorReady(open: (() -> Unit)? = null) {
        if (open != null) {
            repeat(3) {
                open()
                if (device.wait(Until.hasObject(qa(dateField(START_LABEL))), 3_000L)) return
            }
        }
        assertNotNull("Period editor should open with a labelled start field", device.wait(Until.findObject(qa(dateField(START_LABEL))), TIMEOUT))
    }

    private fun editorClosed() {
        assertTrue("Period editor should close", device.wait(Until.gone(qa(By.clazz(EDIT_TEXT))), TIMEOUT))
        device.waitForIdle()
    }

    private fun cleanupOwnedPeriods() {
        // Relaunch clears any unsaved sheet/confirmation without submitting it or killing instrumentation.
        restartActivity()
        openCycle()
        val current = readDb { allPeriods() }
        current.filter { row -> row.id !in baseline!!.periods && row.pairId == baseline!!.pairId && creationDrafts.any { row.matches(it) } }
            .forEach { ownedIds += it.id }
        var failure: Throwable? = null
        current.filter { it.deletedAt == null && it.id in ownedIds }.forEach { row ->
            try {
                assertTrue("Cleanup refuses an unexpected edit of a synthetic period", creationDrafts.any { row.matches(it) } || row.matches(SECOND_EDITED) || row.matches(FINISHED))
                deleteRecord(row)
            } catch (error: Throwable) {
                if (failure == null) failure = error else failure!!.addSuppressed(error)
                // Reopen the list for other owned records even if one cleanup attempt failed.
                runCatching { restartActivity(); openCycle() }
            }
        }
        try {
            val after = readDb { allPeriods() }
            assertTrue("Every created synthetic record must have a UI-created tombstone", after.none { it.id in ownedIds && it.deletedAt == null })
            assertTrue("No foreign active periods may be attributed to the test", after.none { it.deletedAt == null })
            assertTrue("Original tombstones/history must remain unchanged", baseline!!.periods.values.all { it in after })
        } catch (error: Throwable) {
            if (failure == null) failure = error else failure!!.addSuppressed(error)
        }
        failure?.let { throw it }
    }

    private fun assertOwnedHistory() {
        assertTrue("REFUSED: foreign history appeared during UI CRUD", activePeriods().all { it.id in ownedIds })
    }

    private fun assertProtectedData() = readDb {
        assertTrue("Pair, daily records and cycle settings must remain unchanged", protectedRows() == baseline!!.protectedRowsSnapshot)
        val before = baseline!!.sync
        val after = syncStore.settings.first()
        // Passive sync may advance its cursors; never write/reset any of its preferences or secrets.
        assertTrue("Sync connection preferences must remain unchanged", after.copy(lastServerTime = before.lastServerTime, lastPushedAt = before.lastPushedAt) == before)
    }

    private fun activePeriods(): List<CyclePeriodEntity> = readDb { allPeriods().filter { it.deletedAt == null } }

    private fun awaitPeriod(id: String, predicate: (CyclePeriodEntity) -> Boolean): CyclePeriodEntity = readDb {
        database.cyclePeriodDao().observePeriods().first { rows -> rows.any { it.id == id && predicate(it) } }.single { it.id == id }
    }

    private suspend fun allPeriods(): List<CyclePeriodEntity> = database.useReaderConnection { connection ->
        connection.usePrepared("SELECT id, pairId, startEpochDay, endEpochDay, updatedAt, deletedAt FROM cycle_periods ORDER BY id") { statement ->
            buildList {
                while (statement.step()) add(CyclePeriodEntity(
                    id = statement.getText(0), pairId = statement.getText(1),
                    startEpochDay = statement.getLong(2).toInt(),
                    endEpochDay = if (statement.isNull(3)) null else statement.getLong(3).toInt(),
                    updatedAt = statement.getLong(4),
                    deletedAt = if (statement.isNull(5)) null else statement.getLong(5)
                ))
            }
        }
    }

    private suspend fun protectedRows(): Map<String, List<List<String>>> = database.useReaderConnection { connection ->
        PROTECTED_TABLES.associateWith { table ->
            val columns = connection.usePrepared("PRAGMA table_info(`$table`)") { statement ->
                buildList { while (statement.step()) add(statement.getText(1)) }
            }
            val expressions = columns.map { "quote(`$it`)" } + if (table == "cycle_days") listOf("hex(CAST(note AS BLOB))") else emptyList()
            connection.usePrepared("SELECT ${expressions.joinToString()} FROM `$table` ORDER BY id") { statement ->
                buildList { while (statement.step()) add(expressions.indices.map { statement.getText(it) }) }
            }
        }
    }

    private fun <T> readDb(block: suspend () -> T): T = runBlocking(Dispatchers.IO) { withTimeout(TIMEOUT) { block() } }

    private fun launchHome() {
        val intent = context.packageManager.getLaunchIntentForPackage(QA_PACKAGE)
        assertEquals("Launch the actual MainActivity", "app.vdvoem.MainActivity", intent?.component?.className)
        context.startActivity(intent!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue("QA Activity must reach the foreground", device.wait(Until.hasObject(By.pkg(QA_PACKAGE)), TIMEOUT))
        device.waitForIdle()
        assertNotNull("Home navigation should appear", device.wait(Until.findObject(qa(By.text(HOME))), TIMEOUT))
        assertEquals("QA UI must be foreground", QA_PACKAGE, device.currentPackageName)
    }

    private fun restartActivity() {
        // CLEAR_TASK finishes the previous Activity as part of starting the new one.
        // A separate asynchronous finish() can race that launch back to the launcher.
        launchHome()
    }

    private fun openCycle() {
        click(MORE, "More / Ещё")
        click(ALL_SECTIONS, "All sections sheet")
        click(CYCLE, "Cycle in the sections sheet")
        find(By.desc(PREVIOUS_MONTH), "Cycle calendar")
    }

    private fun click(text: Pattern, description: String) {
        for (attempt in 0..2) {
            try {
                find(By.text(text), description).click()
                break
            } catch (stale: StaleObjectException) {
                if (attempt == 2) throw stale
            }
        }
        device.waitForIdle()
    }

    private fun find(selector: BySelector, description: String): UiObject2 {
        val scoped = qa(selector)
        // Await Compose sheet nodes before deciding they are offscreen and starting to scroll.
        device.wait(Until.findObject(scoped), 2_000L)
        visibleObject(scoped)?.let { return it }
        assertEquals("Scroll/search only inside the QA app", QA_PACKAGE, device.currentPackageName)
        for (direction in listOf(Direction.DOWN, Direction.UP)) {
            for (attempt in 0 until MAX_SCROLLS) {
                val container = device.findObjects(qa(By.scrollable(true))).lastOrNull() ?: break
                // Compose scroll actions can report an edge before the gesture moves content.
                // Keep the swipe inside the content bounds and reacquire nodes afterwards.
                container.setGestureMargin((minOf(container.visibleBounds.width(), container.visibleBounds.height()) * 0.15f).toInt())
                container.swipe(if (direction == Direction.DOWN) Direction.UP else Direction.DOWN, 0.65f, 500)
                device.waitForIdle()
                visibleObject(scoped)?.let { return it }
            }
        }
        throw AssertionError("$description must be reachable within $MAX_SCROLLS scrolls per direction")
    }

    private fun hideKeyboard() {
        val keyboard = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/') ?: return
        if (device.hasObject(By.pkg(keyboard))) {
            device.pressBack()
            assertTrue("Keyboard must close", device.wait(Until.gone(By.pkg(keyboard)), TIMEOUT))
        }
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

    private fun screenshot(name: String) {
        assertEquals("Capture the QA app, never another foreground app", QA_PACKAGE, device.currentPackageName)
        val file = File(outputDirectory(), "$name.png")
        assertTrue("Screenshot $name", device.takeScreenshot(file))
        screenshots += file.name
    }

    private fun outputDirectory() = File(context.getExternalFilesDir(null), "cycle-qa/crud").apply { mkdirs() }

    private fun report(failure: Throwable?) {
        File(outputDirectory(), "report.txt").writeText(buildString {
            appendLine("CycleCrudDeviceTest: ${if (failure == null) "PASS" else "FAIL"}")
            appendLine("Target: $QA_PACKAGE on $QA_SERIAL")
            appendLine("Empty real history guard: ${if (baseline != null) "passed" else "not passed; no UI writes authorized"}")
            appendLine("All writes use UI; cleanup uses owned UUIDs and delete confirmation; tombstones retained.")
            appendLine("Coverage: two 5-day records, 28-day interval/forecast, Activity finish/relaunch, edit, future/overlap/duplicate, unknown end then finish, delete.")
            appendLine("Five-day inclusion checked in persisted dates and in the visible period duration estimate.")
            appendLine("Process death/force-stop, themes and device settings are not exercised by this CRUD test.")
            failure?.let { appendLine("Failure: ${it.message}"); it.suppressed.forEach { error -> appendLine("Cleanup/report failure: ${error.message}") } }
            appendLine("Screenshots:")
            screenshots.forEach { appendLine("- $it") }
        })
    }

    private data class Baseline(
        val pairId: String,
        val periods: Map<String, CyclePeriodEntity>,
        val protectedRowsSnapshot: Map<String, List<List<String>>>,
        val sync: SyncSettings
    )

    private data class PeriodDates(val start: String, val end: String?)

    private fun CyclePeriodEntity.matches(dates: PeriodDates) =
        startEpochDay == epoch(dates.start) && endEpochDay == dates.end?.let(::epoch)

    private fun recordText(iso: String): Pattern = Pattern.compile(
        "(?isu)^(?:${Pattern.quote("Начало: ${ruDate(iso)}")}|${Pattern.quote("Start: ${enDate(iso)}")})(?:\\s.*)?$"
    )

    private fun expectedStartText(): Pattern = Pattern.compile(
        "(?isu).*(?:${Pattern.quote("Ожидались ${ruDate("2026-02-26")}")}|" +
            "${Pattern.quote("Expected on ${enDate("2026-02-26")}")}|" +
            "${Pattern.quote("Ориентировочная дата начала: ${ruDate("2026-02-26")}")}|" +
            "${Pattern.quote("Approximate start date: ${enDate("2026-02-26")}")}).*"
    )

    private companion object {
        const val QA_PACKAGE = "app.vdvoem.kmpqa"
        val QA_SERIAL: String
            get() = InstrumentationRegistry.getArguments().getString("cycleQaDeviceSerial").orEmpty()
        const val EDIT_TEXT = "android.widget.EditText"
        const val TIMEOUT = 20_000L
        const val MAX_SCROLLS = 14
        val FIRST = PeriodDates("2026-01-01", "2026-01-05")
        val SECOND = PeriodDates("2026-01-29", "2026-02-02")
        val SECOND_EDITED = PeriodDates("2026-01-30", "2026-02-03")
        val ONGOING = PeriodDates("2026-03-01", null)
        val FINISHED = PeriodDates("2026-03-01", "2026-03-05")
        val PROTECTED_TABLES = listOf("pair", "cycle_days", "cycle_settings", "cycle_forecast_settings")
        fun labels(ru: String, en: String) = Pattern.compile("^(?:${Pattern.quote(ru)}|${Pattern.quote(en)})$", Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)
        val HOME = labels("Главная", "Home")
        val MORE = labels("Ещё", "More")
        val ALL_SECTIONS = labels("Все разделы", "All sections")
        val CYCLE = labels("Цикл", "Cycle")
        val ADD = labels("Добавить месячные", "Add period")
        val START_LABEL = labels("Первый день (ГГГГ-ММ-ДД)", "First day (YYYY-MM-DD)")
        val END_LABEL = labels("Последний день включительно (ГГГГ-ММ-ДД)", "Last day, inclusive (YYYY-MM-DD)")
        val SAVE = labels("Сохранить", "Save")
        val CANCEL = labels("Отмена", "Cancel")
        val DELETE = labels("Удалить месячные", "Delete period")
        val DELETE_TITLE = labels("Удалить запись месячных?", "Delete this period record?")
        val PREVIOUS_MONTH = labels("Предыдущий месяц", "Previous month")
        val DAYS_28 = Pattern.compile("^(?:Цикл длился 28 дней|Cycle lasted 28 days|28 дней|28 days)$")
        val DURATION_5 = Pattern.compile("(?su)^(?:Оценка длительности: 5 дней \\(.*\\)|Estimated period duration: 5 days \\(.*\\))$")
        val FUTURE_ERROR = Pattern.compile("(?su)^(?:Фактическая дата не может быть в будущем.*|An actual date cannot be in the future.*)$")
        val OVERLAP_ERROR = Pattern.compile("(?su)^(?:Эти даты пересекаются.*|These dates overlap another period record.*)$")
        val RU_MONTHS = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
        val EN_MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        fun epoch(iso: String): Int = LocalDate.parse(iso).toEpochDay().toInt()
        fun date(epochDay: Int): String = LocalDate.ofEpochDay(epochDay.toLong()).toString()
        fun ruDate(iso: String): String = LocalDate.parse(iso).let { "${it.dayOfMonth} ${RU_MONTHS[it.monthValue - 1]} ${it.year}" }
        fun enDate(iso: String): String = LocalDate.parse(iso).let { "${it.dayOfMonth} ${EN_MONTHS[it.monthValue - 1]} ${it.year}" }
    }
}
