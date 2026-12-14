package app.vdvoem.sync

import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.model.DiaryEntry
import app.vdvoem.core.domain.model.DiaryMood
import app.vdvoem.core.domain.model.DiaryReminder
import app.vdvoem.core.domain.model.Flow
import app.vdvoem.core.domain.model.Gift
import app.vdvoem.core.domain.model.GiftStatus
import app.vdvoem.core.domain.model.Lesson
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.Poke
import app.vdvoem.core.domain.model.QuizScore
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import app.vdvoem.core.data.db.PairEntryEntity
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.ui.sync.exportEntries
import app.vdvoem.ui.sync.exportReminders
import app.vdvoem.ui.sync.restoreEntries
import app.vdvoem.ui.sync.isNewer

/**
 * Резервная копия пары: экспорт в JSON и разбор обратно. Проверяем, что файл,
 * выгруженный на одном устройстве, восстанавливается на другом без потерь.
 */
class PairBackupTest {
    private val pairId = "123e4567-e89b-12d3-a456-426614174000"
    private val owner = pairId.dropLast(1) + "1"
    private val other = pairId.dropLast(1) + "2"
    private val access = PreferenceAccess(owner, pairId, true)
    private val plan = PairEntry(pairId.dropLast(1) + "3", "plan", "{}", owner, pairId, true, 20, 2)
    private val topic = plan.copy(id = pairId.dropLast(1) + "4", kind = "topic", parentId = plan.id)

    private fun PairEntry.entity() = PairEntryEntity(id, kind, payload, ownerDeviceId, pairId, parentId,
        shared, updatedAt, version, null, pending = false, attached = true)

    @Test
    fun `profile mismatch mixed pairs and duplicate ids fail before restore`() {
        val event = CalendarEvent(plan.id, pairId, "test", 1)
        val source = snapshot(Pair(pairId, "A", "B", 1), events = listOf(event))
        assertNull(PairBackup.prepare(source, other, null))
        assertNull(PairBackup.prepare(source, null, other))
        assertNull(PairBackup.prepare(source.copy(diaryReminders = listOf(DiaryReminder(topic.id, other, "x", 1))), pairId, null))
        assertNull(PairBackup.prepare(source.copy(events = listOf(event, event.copy(updatedAt = 10))), null, null))
        assertNull(PairBackup.prepare(source.copy(pairEntries = listOf(plan, plan)), null, null))
        assertNull(PairBackup.prepare(source.copy(events = listOf(event.copy(id = "1-2-3-4-5"))), null, null))
        assertNull(PairBackup.prepare(snapshot(), null, null))
        assertNull(PairBackup.parse("""{"version":1,"events":[null]}"""))
        assertNull(PairBackup.parse("""{"version":1,"wishes":{}}"""))
    }

    @Test
    fun `old rows without a profile use one stable id on a clean install`() {
        val legacy = assertNotNull(PairBackup.parse("""{"version":"1","pokes":[{"id":"${plan.id}"}],
            "diaryReminders":[{"id":"${topic.id}","pairId":"local"}]}"""))
        val prepared = assertNotNull(PairBackup.prepare(legacy, null, null))
        val id = assertNotNull(prepared.pair).id
        assertEquals(id, prepared.pokes.single().pairId)
        assertEquals(id, prepared.diaryReminders.single().pairId)
        assertEquals(2, legacy.total)
        assertEquals(id, PairBackup.prepare(legacy, id, null)?.pokes?.single()?.pairId)
        val rows = legacy.copy(pokes = listOf(legacy.pokes.single().copy(pairId = pairId)))
        assertEquals(pairId, PairBackup.prepare(rows, null, null)?.pair?.id)
    }

    @Test
    fun `entry roundtrip counts profile settings and children without sync flags`() {
        val original = snapshot(Pair(pairId, "A", "B", 1), cycleSettings = CycleSettings(pairId, pairId))
            .copy(pairEntries = listOf(topic, plan))
        val raw = PairBackup.export(original)
        assertFalse("attached" in raw || "pending" in raw)
        val decoded = assertNotNull(PairBackup.parse(raw))
        assertEquals(original, PairBackup.prepare(decoded, null, null))
        assertEquals(4, decoded.total)
        val restored = restoreEntries(decoded.pairEntries, emptyMap(), pairId, access)
        assertEquals(listOf(plan.id, topic.id), restored.map { it.id })
        assertTrue(restoreEntries(decoded.pairEntries, restored.associateBy { it.id }, pairId, access).isEmpty())
    }

    @Test
    fun `deletion wins over stale copy and parked changes survive detach`() {
        assertFalse(isNewer(20, null, 10, 30))
        assertFalse(isNewer(30, null, 30, 30))
        assertTrue(isNewer(30, 30, 30, null))
        val deleted = plan.entity().copy(deletedAt = 40, version = 1)
        val parked = plan.entity().copy(kind = "parked:plan", attached = false, pending = true)
        for (old in listOf(deleted, parked)) {
            assertTrue(restoreEntries(listOf(topic, plan), mapOf(old.id to old), pairId, access).isEmpty())
        }
        val mood = plan.copy(kind = "mood")
        val private = mood.entity().copy(shared = false, attached = false, version = 1)
        assertTrue(restoreEntries(listOf(mood), mapOf(private.id to private), pairId, access).isEmpty())
    }

    @Test
    fun `reminder snapshot retains completed private reminders only for current pair`() {
        val reminder = DiaryReminder(plan.id, pairId, "test", 1, isPrivate = true, doneAt = 10)
        val rows = listOf(reminder, reminder.copy(id = topic.id, pairId = other), reminder.copy(id = owner, deletedAt = 10))
        assertEquals(listOf(reminder), exportReminders(rows, pairId))
    }

    @Test
    fun `parked records stay out of the file and cannot be overwritten or used as parents after leave`() {
        val date = plan.copy(kind = "date", id = pairId.dropLast(1) + "5")
        val incoming = listOf(plan, topic, date)
        val parked = incoming.map { it.entity().copy(kind = "parked:${it.kind}", version = 1, pending = true, attached = false) }
        for (session in listOf(access, PreferenceAccess(owner), access.copy(pairId = other))) {
            assertTrue(exportEntries(parked, pairId, session).isEmpty())
            assertTrue(restoreEntries(incoming, parked.associateBy { it.id }, pairId, session).isEmpty())
            assertTrue(restoreEntries(listOf(topic), mapOf(plan.id to parked.first()), pairId, session).isEmpty())
            assertTrue(restoreEntries(listOf(topic), mapOf(plan.id to plan.entity(), topic.id to parked[1]), pairId, session).isEmpty())
        }
        assertNull(PairBackup.prepare(snapshot().copy(pairEntries = listOf(plan.copy(kind = "parked:plan"))), pairId, null))
    }

    @Test
    fun `disconnected restore never attaches or queues rows and protects authorship`() {
        val mood = plan.copy(kind = "mood")
        val offline = PreferenceAccess(owner)
        val personal = restoreEntries(listOf(mood), emptyMap(), pairId, offline).single()
        assertFalse(personal.attached || personal.pending || personal.shared)
        val rows = restoreEntries(listOf(topic, plan), emptyMap(), pairId, offline)
        assertEquals(2, rows.size)
        assertTrue(rows.none { it.attached || it.pending })
        val partner = plan.copy(ownerDeviceId = other)
        assertTrue(restoreEntries(listOf(partner), emptyMap(), pairId, offline).isEmpty())
        assertFalse(restoreEntries(listOf(partner), emptyMap(), pairId, access).single().pending)
        assertTrue(restoreEntries(listOf(mood.copy(ownerDeviceId = other)), emptyMap(), pairId, access).isEmpty())
        assertTrue(restoreEntries(listOf(topic), emptyMap(), pairId, access).isEmpty())
    }

    @Test
    fun `export omits private foreign detached deleted hidden and orphaned rows`() {
        val old = plan.entity()
        val hidden = listOf(old.copy(pairId = other), old.copy(deletedAt = 20), old.copy(kind = "quizDraft"),
            old.copy(kind = "favorite"), old.copy(ownerDeviceId = other, attached = false),
            old.copy(kind = "homework", ownerDeviceId = other, shared = false),
            old.copy(kind = "mood", ownerDeviceId = other), topic.entity())
        assertTrue(exportEntries(hidden, pairId, access).isEmpty())
        assertEquals(listOf(plan, topic), exportEntries(listOf(old, topic.entity()), pairId, access))
        assertTrue(exportEntries(listOf(old), pairId, PreferenceAccess(owner)).isEmpty())
    }

    @Test
    fun `homework status needs a visible synced parent and allows updating only the same response`() {
        val homework = plan.copy(kind = "homework", ownerDeviceId = other)
        val status = topic.copy(kind = "homeworkStatus", payload = """{"status":"DONE"}""")
        val local = mapOf(plan.id to homework.entity(), status.id to status.entity().copy(version = 1))
        assertEquals(status.id, restoreEntries(listOf(status), local, pairId, access).single().id)
        assertTrue(restoreEntries(listOf(status.copy(id = other)), local, pairId, access).isEmpty())
        assertTrue(restoreEntries(listOf(homework, status), emptyMap(), pairId, access).isEmpty())
        assertTrue(restoreEntries(listOf(status), local + (plan.id to homework.entity().copy(shared = false)), pairId, access).isEmpty())
    }

    @Test
    fun `guess answers are immutable unique and private even in a shared round`() {
        val round = plan.copy(kind = "round", ownerDeviceId = other, payload = """{"question":49}""")
        val answer = topic.copy(kind = "answer", payload = """{"answer":2,"guess":1}""")
        val restored = restoreEntries(listOf(answer, round, answer.copy(id = other)), emptyMap(), pairId, access)
        assertEquals(listOf(round.id, answer.id), restored.map { it.id })
        assertFalse(restored.first().pending)
        assertTrue(restored.last().pending)
        assertEquals(listOf(round), exportEntries(listOf(round.entity(), answer.entity().copy(ownerDeviceId = other)), pairId, access))
        assertFalse(PairBackup.validEntry(answer.copy(payload = """{"answer":1,"guess":4}""")))
    }

    @Test
    fun `quiz sheets require own start and valid seven answers and cannot be replaced`() {
        val start = plan.copy(kind = "quizStart", payload = """{"quizId":"compatibility","attempt":1}""")
        val sheet = topic.copy(kind = "quizSheet", payload = """{"answers":[0,1,2,3,2,1,0]}""")
        val rows = listOf(start, sheet)
        assertEquals(2, restoreEntries(rows, emptyMap(), pairId, access).size)
        assertTrue(restoreEntries(rows, emptyMap(), pairId, PreferenceAccess(owner)).isEmpty())
        assertFalse(PairBackup.validEntry(sheet.copy(payload = """{"answers":[0,1,2,3,2,1,4]}""")))
        assertFalse(PairBackup.validEntry(start.copy(payload = """{"quizId":"future_plans","attempt":0}""")))
        val existing = rows.associate { it.id to it.entity() }
        assertTrue(restoreEntries(listOf(sheet.copy(version = 4), sheet.copy(id = other)), existing, pairId, access).isEmpty())
        assertTrue(restoreEntries(listOf(start.copy(id = other)), existing, pairId, access).isEmpty())
        assertEquals(listOf(start), exportEntries(listOf(start.entity(), sheet.entity().copy(ownerDeviceId = other)), pairId, access))
    }

    @Test
    fun `experience steps and legacy items coexist in one backup`() {
        val item = Wish("item", "pair", "Book")
        val trip = item.copy(id = "trip", title = "Trip", experience = app.vdvoem.core.domain.model.WishExperience("Sea"),
            steps = listOf(app.vdvoem.core.domain.model.WishStep("first", "Pick a city", done = true),
                app.vdvoem.core.domain.model.WishStep("next", "Book tickets")))
        val original = snapshot(wishes = listOf(item, trip))
        assertEquals(original.wishes, PairBackup.parse(PairBackup.export(original))?.wishes)
    }

    private fun snapshot(
        pair: Pair? = null,
        events: List<CalendarEvent> = emptyList(),
        wishes: List<Wish> = emptyList(),
        gifts: List<Gift> = emptyList(),
        pokes: List<Poke> = emptyList(),
        quizScores: List<QuizScore> = emptyList(),
        lessons: List<Lesson> = emptyList(),
        tasks: List<SharedTask> = emptyList(),
        cycleDays: List<CycleDay> = emptyList(),
        diaryEntries: List<DiaryEntry> = emptyList(),
        diaryReminders: List<DiaryReminder> = emptyList(),
        cycleSettings: CycleSettings? = null
    ) = PairBackup.Snapshot(
        pair = pair,
        events = events,
        wishes = wishes,
        gifts = gifts,
        pokes = pokes,
        quizScores = quizScores,
        lessons = lessons,
        tasks = tasks,
        cycleDays = cycleDays,
        diaryEntries = diaryEntries,
        diaryReminders = diaryReminders,
        cycleSettings = cycleSettings
    )

    @Test
    fun `empty snapshot survives round trip`() {
        val original = snapshot()

        val restored = PairBackup.parse(PairBackup.export(original))

        assertEquals(original, restored)
        assertNull(restored?.pair)
        assertEquals(emptyList(), restored?.events)
        assertEquals(emptyList(), restored?.wishes)
        assertEquals(emptyList(), restored?.gifts)
        assertEquals(emptyList(), restored?.pokes)
        assertEquals(emptyList(), restored?.quizScores)
        assertEquals(emptyList(), restored?.lessons)
        assertEquals(emptyList(), restored?.tasks)
    }

    @Test
    fun `full snapshot survives round trip`() {
        val original = snapshot(
            pair = Pair(
                id = "pair-1",
                nameA = "Аня",
                nameB = "Борис",
                sinceMillis = 1_600_000_000_000L,
                updatedAt = 1_700_000_000_000L
            ),
            events = listOf(
                CalendarEvent(
                    id = "event-1",
                    pairId = "pair-1",
                    title = "Годовщина",
                    dateMillis = 1_650_000_000_000L,
                    annual = true,
                    updatedAt = 1_700_000_000_001L
                ),
                CalendarEvent(
                    id = "event-2",
                    pairId = "pair-1",
                    title = "Поездка",
                    dateMillis = 1_660_000_000_000L,
                    annual = false,
                    updatedAt = 1_700_000_000_002L
                )
            ),
            wishes = listOf(
                Wish(
                    id = "wish-1",
                    pairId = "pair-1",
                    title = "Наушники",
                    note = "чёрные",
                    priceEstimate = 15_000L,
                    status = WishStatus.RESERVED,
                    updatedAt = 1_700_000_000_003L
                ),
                Wish(
                    id = "wish-2",
                    pairId = "pair-1",
                    title = "Книга",
                    note = "",
                    priceEstimate = null,
                    status = WishStatus.DONE,
                    updatedAt = 1_700_000_000_004L
                )
            ),
            gifts = listOf(
                Gift(
                    id = "gift-1",
                    pairId = "pair-1",
                    title = "Свитер",
                    note = "размер M",
                    budget = 5_000L,
                    status = GiftStatus.BOUGHT,
                    updatedAt = 1_700_000_000_005L
                ),
                Gift(
                    id = "gift-2",
                    pairId = "pair-1",
                    title = "Цветы",
                    note = "",
                    budget = null,
                    status = GiftStatus.IDEA,
                    updatedAt = 1_700_000_000_006L
                )
            ),
            pokes = listOf(
                Poke(
                    id = "poke-1",
                    pairId = "pair-1",
                    text = "Доброе утро",
                    createdAt = 1_700_000_000_007L,
                    updatedAt = 1_700_000_000_007L
                )
            ),
            quizScores = listOf(
                QuizScore(
                    id = "score-1",
                    pairId = "pair-1",
                    quizId = "who-am-i",
                    percent = 87,
                    passedAt = 1_700_000_000_008L,
                    updatedAt = 1_700_000_000_008L
                )
            ),
            lessons = listOf(
                Lesson(
                    id = "lesson-1",
                    pairId = "pair-1",
                    subject = "Математика",
                    weekday = 1,
                    startMinute = 540,
                    endMinute = 585,
                    room = "204",
                    teacher = "Иванова",
                    updatedAt = 1_700_000_000_009L
                )
            )
        )

        val raw = PairBackup.export(original)
        val restored = PairBackup.parse(raw)

        assertTrue(raw.contains("\"version\""))
        assertEquals(original, restored)
        assertEquals(2, restored?.events?.size)
        assertEquals(2, restored?.wishes?.size)
        assertEquals(2, restored?.gifts?.size)
        assertEquals(WishStatus.RESERVED, restored?.wishes?.first()?.status)
        assertEquals(GiftStatus.BOUGHT, restored?.gifts?.first()?.status)
        assertEquals(1, restored?.pokes?.size)
        assertEquals(1, restored?.quizScores?.size)
        assertEquals(1, restored?.lessons?.size)
    }

    @Test
    fun `null price estimate and budget stay null after round trip`() {
        val original = snapshot(
            wishes = listOf(Wish(id = "w", pairId = "p", title = "Без цены")),
            gifts = listOf(Gift(id = "g", pairId = "p", title = "Без бюджета"))
        )

        val restored = PairBackup.parse(PairBackup.export(original))

        assertNull(restored?.wishes?.first()?.priceEstimate)
        assertNull(restored?.gifts?.first()?.budget)
        assertEquals(original, restored)
    }

    @Test
    fun `exported json contains pair and lists`() {
        val raw = PairBackup.export(
            snapshot(
                pair = Pair(id = "p", nameA = "A", nameB = "B", sinceMillis = 1L, updatedAt = 2L),
                events = listOf(
                    CalendarEvent(id = "e", pairId = "p", title = "t", dateMillis = 3L, updatedAt = 4L)
                )
            )
        )

        assertTrue(raw.contains("\"pair\""))
        assertTrue(raw.contains("\"events\""))
        assertTrue(raw.contains("\"wishes\""))
        assertTrue(raw.contains("\"gifts\""))
        assertTrue(raw.contains("\"pokes\""))
        assertTrue(raw.contains("\"quizScores\""))
        assertTrue(raw.contains("\"lessons\""))
        assertTrue(raw.contains("\"A\""))
    }

    @Test
    fun `pokes scores and lessons survive round trip in both directions`() {
        val original = snapshot(
            pokes = listOf(Poke(id = "p1", pairId = "pair", text = "Скучаю")),
            quizScores = listOf(QuizScore(id = "s1", pairId = "pair", quizId = "q1", percent = 100)),
            lessons = listOf(
                Lesson(id = "l1", pairId = "pair", subject = "Физика", weekday = 3, startMinute = 600, endMinute = 645)
            )
        )

        val restored = PairBackup.parse(PairBackup.export(original))

        assertEquals(original, restored)
        assertEquals("Скучаю", restored?.pokes?.first()?.text)
        assertEquals(100, restored?.quizScores?.first()?.percent)
        assertEquals(3, restored?.lessons?.first()?.weekday)
        assertEquals("10:00–10:45", restored?.lessons?.first()?.timeRange)
    }

    @Test
    fun `tombstones and optional fields are preserved`() {
        val original = snapshot(
            pokes = listOf(
                Poke(id = "p1", pairId = "pair", text = "Удалено", deletedAt = 1_700_000_000_010L)
            ),
            quizScores = listOf(
                QuizScore(
                    id = "s1",
                    pairId = "pair",
                    quizId = "q1",
                    percent = 40,
                    passedAt = 1_700_000_000_011L,
                    updatedAt = 1_700_000_000_012L,
                    deletedAt = 1_700_000_000_012L
                )
            ),
            lessons = listOf(
                Lesson(
                    id = "l1",
                    pairId = "pair",
                    subject = "Химия",
                    weekday = 5,
                    startMinute = 480,
                    endMinute = 525,
                    updatedAt = 1_700_000_000_013L,
                    deletedAt = 1_700_000_000_013L
                )
            )
        )

        val restored = PairBackup.parse(PairBackup.export(original))

        assertEquals(original, restored)
        assertEquals(1_700_000_000_010L, restored?.pokes?.first()?.deletedAt)
        assertEquals(1_700_000_000_012L, restored?.quizScores?.first()?.deletedAt)
        assertEquals(1_700_000_000_013L, restored?.lessons?.first()?.deletedAt)
    }

    @Test
    fun `old file without new lists still imports`() {
        // Файл, выгруженный до появления сердечек, тестов и уроков.
        val raw = """
            {
              "version": 1,
              "exportedAt": 1700000000000,
              "pair": {
                "id": "p1",
                "nameA": "Аня",
                "nameB": "Борис",
                "sinceMillis": 1600000000000,
                "birthdayA": null,
                "birthdayB": 1610000000000,
                "updatedAt": 1700000000000
              },
              "events": [
                {"id": "e1", "pairId": "p1", "title": "Годовщина", "dateMillis": 1650000000000, "annual": true, "updatedAt": 1700000000001}
              ],
              "wishes": [
                {"id": "w1", "pairId": "p1", "title": "Наушники", "note": "чёрные", "priceEstimate": 15000, "status": "RESERVED", "updatedAt": 1700000000002}
              ],
              "gifts": [
                {"id": "g1", "pairId": "p1", "title": "Свитер", "note": "", "budget": null, "status": "BOUGHT", "updatedAt": 1700000000003}
              ]
            }
        """.trimIndent()

        val restored = PairBackup.parse(raw)

        assertEquals("p1", restored?.pair?.id)
        assertEquals(1, restored?.events?.size)
        assertEquals(1, restored?.wishes?.size)
        assertEquals(1, restored?.gifts?.size)
        assertEquals(emptyList(), restored?.pokes)
        assertEquals(emptyList(), restored?.quizScores)
        assertEquals(emptyList(), restored?.lessons)
    }

    @Test
    fun `new entities tolerate missing optional fields`() {
        val raw = """
            {
              "version": 1,
              "pokes": [
                {"id": "p1"}
              ],
              "quizScores": [
                {"id": "s1"}
              ],
              "lessons": [
                {"id": "l1"}
              ]
            }
        """.trimIndent()

        val restored = PairBackup.parse(raw)

        val poke = restored?.pokes?.single()
        assertEquals("", poke?.pairId)
        assertEquals("", poke?.text)
        assertEquals(0L, poke?.createdAt)
        assertEquals(0L, poke?.updatedAt)
        assertNull(poke?.deletedAt)

        val score = restored?.quizScores?.single()
        assertEquals("", score?.quizId)
        assertEquals(0, score?.percent)
        assertNull(score?.deletedAt)

        val lesson = restored?.lessons?.single()
        assertEquals("", lesson?.subject)
        assertEquals(1, lesson?.weekday)
        assertEquals(0, lesson?.startMinute)
        assertEquals(0, lesson?.endMinute)
        assertNull(lesson?.deletedAt)
    }

    @Test
    fun `wish extras and gift link survive round trip`() {
        val original = snapshot(
            wishes = listOf(
                Wish(
                    id = "w1",
                    pairId = "pair",
                    title = "Сюрприз",
                    note = "не подглядывать",
                    priceEstimate = 9_000L,
                    status = WishStatus.WANTED,
                    updatedAt = 1_700_000_000_020L,
                    priority = Wish.PRIORITY_HIGH,
                    url = "https://example.com/gift",
                    surprise = true,
                    ownerDeviceId = "device-1"
                )
            ),
            gifts = listOf(
                Gift(
                    id = "g1",
                    pairId = "pair",
                    title = "Из желания",
                    note = "Из желаний",
                    budget = 9_000L,
                    status = GiftStatus.IDEA,
                    updatedAt = 1_700_000_000_021L,
                    wishId = "w1"
                )
            )
        )

        val restored = PairBackup.parse(PairBackup.export(original))

        assertEquals(original, restored)
        val wish = restored?.wishes?.single()
        assertEquals(Wish.PRIORITY_HIGH, wish?.priority)
        assertEquals("https://example.com/gift", wish?.url)
        assertEquals(true, wish?.surprise)
        assertEquals("device-1", wish?.ownerDeviceId)
        assertEquals("w1", restored?.gifts?.single()?.wishId)
    }

    @Test
    fun `wish and gift tombstones survive round trip`() {
        val original = snapshot(
            wishes = listOf(
                Wish(
                    id = "w1",
                    pairId = "pair",
                    title = "Удалённое желание",
                    updatedAt = 1_700_000_000_030L,
                    deletedAt = 1_700_000_000_030L
                )
            ),
            gifts = listOf(
                Gift(
                    id = "g1",
                    pairId = "pair",
                    title = "Удалённый подарок",
                    updatedAt = 1_700_000_000_031L,
                    deletedAt = 1_700_000_000_031L
                )
            )
        )

        val restored = PairBackup.parse(PairBackup.export(original))

        assertEquals(original, restored)
        assertEquals(1_700_000_000_030L, restored?.wishes?.single()?.deletedAt)
        assertEquals(1_700_000_000_031L, restored?.gifts?.single()?.deletedAt)
    }

    @Test
    fun `cycle days and settings survive round trip`() {
        val original = snapshot(
            cycleDays = listOf(
                CycleDay(
                    id = "day-1",
                    pairId = "pair",
                    dateMillis = 1_762_000_000_000L,
                    period = true,
                    flow = Flow.MEDIUM,
                    symptoms = listOf("cramps", "headache"),
                    mood = "irritable",
                    weight = 61.4f,
                    note = "тяжело",
                    updatedAt = 1_762_000_000_100L
                ),
                CycleDay(
                    id = "day-2",
                    pairId = "pair",
                    dateMillis = 1_762_086_400_000L,
                    updatedAt = 1_762_000_000_200L,
                    deletedAt = 1_762_000_000_200L
                )
            ),
            cycleSettings = CycleSettings(
                id = "pair",
                pairId = "pair",
                cycleLength = 30,
                periodLength = 6,
                updatedAt = 1_762_000_000_300L
            )
        )

        val restored = PairBackup.parse(PairBackup.export(original))

        assertEquals(original, restored)
        val day = restored?.cycleDays?.first()
        assertEquals(Flow.MEDIUM, day?.flow)
        assertEquals(listOf("cramps", "headache"), day?.symptoms)
        assertEquals("irritable", day?.mood)
        assertEquals(61.4f, day?.weight)
        assertEquals("тяжело", day?.note)
        assertEquals(1_762_000_000_200L, restored?.cycleDays?.last()?.deletedAt)
        assertEquals(30, restored?.cycleSettings?.cycleLength)
        assertEquals(6, restored?.cycleSettings?.periodLength)
    }

    @Test
    fun `legacy diary entries keep their content and deletion markers in backups`() {
        val original = snapshot(
            diaryEntries = listOf(
                DiaryEntry(
                    id = "entry-1",
                    pairId = "pair",
                    dateMillis = 1_762_000_000_000L,
                    mood = DiaryMood.JOY,
                    title = "Поездка вдвоём",
                    body = "Встретили рассвет\nИ погуляли у моря",
                    updatedAt = 1_762_000_000_100L
                ),
                DiaryEntry(
                    id = "entry-2",
                    pairId = "pair",
                    dateMillis = 1_762_086_400_000L,
                    updatedAt = 1_762_100_000_000L,
                    deletedAt = 1_762_100_000_000L
                )
            )
        )

        val restored = PairBackup.parse(PairBackup.export(original))

        assertEquals(original, restored)
        assertEquals(2, restored?.total)
    }

    @Test
    fun `diary reminders including private survive round trip`() {
        val original = snapshot(
            diaryReminders = listOf(
                DiaryReminder(
                    id = "reminder-1",
                    pairId = "pair",
                    text = "Обсудить поездку",
                    remindAt = 1_763_000_000_000L,
                    updatedAt = 1_762_000_000_000L
                ),
                DiaryReminder(
                    id = "reminder-2",
                    pairId = "pair",
                    text = "Купить подарок",
                    remindAt = 1_763_100_000_000L,
                    isPrivate = true,
                    doneAt = 1_763_050_000_000L,
                    updatedAt = 1_763_050_000_000L
                ),
                DiaryReminder(
                    id = "reminder-3",
                    pairId = "pair",
                    text = "Удалённое",
                    remindAt = 1_762_000_000_000L,
                    updatedAt = 1_762_500_000_000L,
                    deletedAt = 1_762_500_000_000L
                )
            )
        )

        val restored = PairBackup.parse(PairBackup.export(original))

        assertEquals(original, restored)
        val private = restored?.diaryReminders?.first { it.id == "reminder-2" }
        assertEquals(true, private?.isPrivate)
        assertEquals(1_763_050_000_000L, private?.doneAt)
        assertEquals(1_762_500_000_000L, restored?.diaryReminders?.last()?.deletedAt)
    }

    @Test
    fun `diary reminders count towards the import total`() {
        val original = snapshot(
            diaryReminders = listOf(
                DiaryReminder(id = "r1", pairId = "pair", text = "Раз", remindAt = 1L),
                DiaryReminder(id = "r2", pairId = "pair", text = "Два", remindAt = 2L)
            )
        )

        assertEquals(2, original.total)
        assertEquals(2, PairBackup.parse(PairBackup.export(original))?.total)
    }

    @Test
    fun `cycle data counts towards the import total`() {
        val original = snapshot(
            cycleDays = listOf(CycleDay(id = "d1", pairId = "pair", dateMillis = 1L)),
            cycleSettings = CycleSettings(id = "pair", pairId = "pair")
        )

        assertEquals(2, original.total)
        assertEquals(2, PairBackup.parse(PairBackup.export(original))?.total)
    }

    @Test
    fun `old file without cycle data imports with empty defaults`() {
        val raw = """
            {
              "version": 1,
              "events": [
                {"id": "e1", "pairId": "p1", "title": "Годовщина", "dateMillis": 1650000000000, "annual": true, "updatedAt": 1700000000001}
              ]
            }
        """.trimIndent()

        val restored = PairBackup.parse(raw)

        assertEquals(emptyList(), restored?.cycleDays)
        assertNull(restored?.cycleSettings)
        assertEquals(1, restored?.events?.size)
    }

    @Test
    fun `legacy diary fixture keeps content private reminder and tombstones`() {
        val raw = """
            {
              "version": 1,
              "exportedAt": 1700000000000,
              "diaryEntries": [
                {
                  "id": "entry-legacy",
                  "pairId": "pair-legacy",
                  "dateMillis": 1762000000000,
                  "mood": "JOY",
                  "title": "Рассвет",
                  "body": "Сохраняется без поддержки UI\nИ с переносом строк",
                  "updatedAt": 1762000000100,
                  "deletedAt": null
                },
                {
                  "id": "entry-deleted",
                  "pairId": "pair-legacy",
                  "dateMillis": 1762086400000,
                  "mood": "CALM",
                  "title": "Удалённая запись",
                  "body": "tombstone",
                  "updatedAt": 1762100000000,
                  "deletedAt": 1762100000000
                }
              ],
              "diaryReminders": [
                {
                  "id": "reminder-private",
                  "pairId": "pair-legacy",
                  "text": "Личное напоминание",
                  "remindAt": 1763100000123,
                  "isPrivate": true,
                  "doneAt": null,
                  "updatedAt": 1762000000200,
                  "deletedAt": null
                },
                {
                  "id": "reminder-deleted",
                  "pairId": "pair-legacy",
                  "text": "Удалено",
                  "remindAt": 1763100000456,
                  "isPrivate": false,
                  "doneAt": 1763100000400,
                  "updatedAt": 1763100000500,
                  "deletedAt": 1763100000500
                }
              ]
            }
        """.trimIndent()

        val restored = PairBackup.parse(raw)
        val roundTripped = restored?.let(PairBackup::export)?.let(PairBackup::parse)

        assertEquals(restored, roundTripped)
        assertEquals("Сохраняется без поддержки UI\nИ с переносом строк", restored?.diaryEntries?.first()?.body)
        assertEquals(1762100000000L, restored?.diaryEntries?.last()?.deletedAt)
        assertEquals(true, restored?.diaryReminders?.first()?.isPrivate)
        assertEquals(1763100000123L, restored?.diaryReminders?.first()?.remindAt)
        assertEquals(1763100000500L, restored?.diaryReminders?.last()?.deletedAt)
    }

    @Test
    fun `cycle records tolerate missing fields`() {
        val raw = """
            {
              "version": 1,
              "cycleDays": [
                {"id": "d1"}
              ],
              "cycleSettings": {
                "id": "pair"
              }
            }
        """.trimIndent()

        val restored = PairBackup.parse(raw)

        val day = restored?.cycleDays?.single()
        assertEquals("", day?.pairId)
        assertEquals(0L, day?.dateMillis)
        assertEquals(false, day?.period)
        assertEquals(Flow.NONE, day?.flow)
        assertEquals(emptyList(), day?.symptoms)
        assertEquals("", day?.mood)
        assertNull(day?.weight)
        assertNull(day?.deletedAt)

        val settings = restored?.cycleSettings
        assertEquals(28, settings?.cycleLength)
        assertEquals(5, settings?.periodLength)
        assertEquals("", settings?.pairId)
        assertNull(settings?.deletedAt)
    }

    @Test
    fun `shared task survives round trip with due date and completion`() {
        val task = SharedTask(
            id = "4bf8dc52-6f19-4fd7-9da3-5f9e9f3cb6a1",
            pairId = "pair",
            title = "Купить продукты",
            note = "Сыр и хлеб",
            dueAt = 1_762_086_400_000L,
            isCompleted = true,
            createdBy = "device-a",
            createdAt = 1_762_000_000_000L,
            updatedAt = 1_762_000_000_100L,
            version = 3L
        )
        val original = snapshot(tasks = listOf(task))

        val restored = PairBackup.parse(PairBackup.export(original))

        assertEquals(original, restored)
        assertEquals(1, restored?.total)
        assertEquals(task, restored?.tasks?.single())
    }

    @Test
    fun `hasValidIds accepts canonical UUIDs and rejects non UUID ids`() {
        val valid = snapshot(
            pair = Pair("123e4567-e89b-12d3-a456-426614174000", "A", "B", 1L),
            diaryEntries = listOf(
                DiaryEntry("123e4567-e89b-12d3-a456-426614174001", "pair", 2L)
            )
        )
        val invalid = valid.copy(diaryEntries = listOf(DiaryEntry("entry-1", "pair", 2L)))

        assertTrue(PairBackup.hasValidIds(valid))
        assertTrue(!PairBackup.hasValidIds(invalid))
    }

    @Test
    fun `corrupted json returns null`() {
        assertNull(PairBackup.parse(""))
        assertNull(PairBackup.parse("   "))
        assertNull(PairBackup.parse("это не json"))
        assertNull(PairBackup.parse("{"))
        assertNull(PairBackup.parse("{\"version\":1,"))
    }

    @Test
    fun `foreign version returns null`() {
        assertNull(PairBackup.parse("{\"version\":99,\"events\":[]}"))
        assertNull(PairBackup.parse("{\"version\":0}"))
        assertNull(PairBackup.parse("{\"events\":[]}"))
    }

    @Test
    fun `missing optional fields fall back to defaults`() {
        val raw = """
            {
              "version": 1,
              "wishes": [
                {"id": "w1", "pairId": "p1", "title": "Мечта", "status": "НЕТ_ТАКОГО"}
              ],
              "gifts": [
                {"id": "g1", "pairId": "p1", "title": "Идея", "status": "???"}
              ]
            }
        """.trimIndent()

        val restored = PairBackup.parse(raw)

        assertEquals(emptyList(), restored?.events)
        assertEquals(1, restored?.wishes?.size)
        assertEquals(1, restored?.gifts?.size)

        val wish = restored?.wishes?.first()
        assertEquals("", wish?.note)
        assertNull(wish?.priceEstimate)
        assertEquals(WishStatus.WANTED, wish?.status)
        assertEquals(0L, wish?.updatedAt)

        val gift = restored?.gifts?.first()
        assertEquals("", gift?.note)
        assertNull(gift?.budget)
        assertEquals(GiftStatus.IDEA, gift?.status)
        assertEquals(0L, gift?.updatedAt)
    }
}
