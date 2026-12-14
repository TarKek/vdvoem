package app.vdvoem.widget.drawing

import app.vdvoem.core.domain.repository.*
import kotlin.test.*

internal class DrawingTest {
    private fun payload(data: String) = """{"v":1,"bg":0,"ink":"$data"}"""
    private val dot = "ABABAAAA"
    private val access = PreferenceAccess("me", "pair", true)
    private val incoming = PairEntry("id", "drawing", payload(dot), "partner", "pair", true, 10, 1)

    @Test fun contractAndEraserFollowPaper() {
        val image = assertNotNull(decodeDrawing(payload(dot + "ICAB____")))
        assertEquals(listOf(Dot(0, 0)), image.lines.first().points)
        assertEquals(listOf(Dot(4095, 4095)), image.lines.last().points)
        assertEquals(papers[3], image.lines.last().color(3))
        assertEquals(payload(dot + "ICAB____"), image.encode())
        assertNull(decodeDrawing(payload("")))
        assertEquals(Drawing(), decodeDrawing(payload(""), draft = true))
    }

    @Test fun rejectsMalformedAndOversize() {
        for (ink in listOf("AAAA", "ABACAAAA", "ABABAA", "ABABAAA+", "ABABAAÀA", "JBABAAAA",
            "ADABAAAA", "ICABAAAA", dot + "AAAA", dot.repeat(257), dot.repeat(8000))) {
            assertNull(decodeDrawing(payload(ink)))
        }
        val valid = payload(dot)
        for (length in valid.indices) assertNull(decodeDrawing(valid.take(length)))
        assertNull(decodeDrawing(valid.replace("0", "4")))
        assertNull(decodeDrawing(valid.replace("1", "2")))
        assertNull(decodeDrawing(valid + " "))
    }

    @Test fun limitsHoldTogether() {
        val points = List(4095) { Dot(it, GRID - it) }
        val lines = List(3) { Line(0, 0, points) } + Line(1, 1, points.take(2463)) +
            List(252) { Line(2, 2, points.take(1)) }
        val image = Drawing(3, lines)
        assertEquals(15000, image.pointCount)
        assertTrue(image.encode().encodeToByteArray().size <= 64000)
        assertEquals(image, decodeDrawing(image.encode()))
        val overflow = lines.dropLast(1) + Line(0, 1, points.take(2))
        assertNull(decodeDrawing(Drawing(3, overflow).encode()))
    }

    @Test fun visibilityIsBoundToRecipientPairAndRevision() {
        val hidden = incoming.copy(id = "hide", kind = "drawingHidden", ownerDeviceId = "me",
            shared = false, pairId = "local", payload = incoming.hiddenToken())
        val feed = PairFeed(access, listOf(incoming, hidden))
        assertNull(receivedDrawing(feed))
        assertEquals(incoming.payload, receivedDrawing(feed.copy(entries = feed.entries + incoming.copy(version = 2))))
        val visible = PairFeed(access, listOf(incoming, hidden.copy(ownerDeviceId = "partner")))
        assertEquals(incoming.payload, receivedDrawing(visible))
        assertNull(receivedDrawing(visible.copy(access = access.copy(connected = false))))
        for (bad in listOf(incoming.copy(ownerDeviceId = "me"), incoming.copy(pairId = "old"),
            incoming.copy(shared = false), incoming.copy(parentId = "other"), incoming.copy(payload = "{}"))) {
            assertNull(receivedDrawing(PairFeed(access, listOf(bad))))
        }
    }

    @Test fun smoothTraceKeepsEndpoints() {
        val line = Line(0, 1, listOf(Dot(0, 100), Dot(200, 300), Dot(400, 600)))
        val commands = mutableListOf<List<Float>>()
        line.trace({ x, y -> commands.add(listOf(x, y)) },
            { a, b, x, y -> commands.add(listOf(a, b, x, y)) }, { x, y -> commands.add(listOf(x, y)) })
        assertEquals(listOf(listOf(0f, 100f), listOf(200f, 300f, 300f, 450f), listOf(400f, 600f)), commands)
    }
}
