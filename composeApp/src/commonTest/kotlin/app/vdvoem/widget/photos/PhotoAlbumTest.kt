package app.vdvoem.widget.photos

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PhotoAlbumTest {
    private val album = Album(listOf("a", "b", "c", "d"), minutes = 30, start = 10, first = 1)
    private val library = PhotoLibrary(mapOf(0 to album))
    private val tick = 1_800_000L

    @Test fun intervalBoundariesAndPausedSelection() {
        assertEquals("b", album.current(0))
        assertEquals("b", album.current(9 + tick))
        assertEquals("c", album.current(10 + tick))
        assertEquals("a", album.current(10 + tick * 7))
        val paused = album.edit(PhotoEdit.Interval(0, "d"), 100)
        assertEquals("d", paused.current(Long.MAX_VALUE))
        assertFailsWith<IllegalArgumentException> { album.edit(PhotoEdit.Interval(45, "a"), 0) }
        assertNull(Album().current(0))
    }

    @Test fun shuffledRoundSurvivesRestartWithoutDuplicates() {
        val shuffled = album.edit(PhotoEdit.Order(true, "c"), 0)
        val restored = Json.decodeFromString<Album>(Json.encodeToString(shuffled))
        val sequence = (0..3).map { shuffled.current(tick * it) }
        assertEquals("c", sequence.first())
        assertEquals(album.photos.toSet(), sequence.filterNotNull().toSet())
        assertEquals(sequence, (0..3).map { restored.current(tick * it) })
        assertEquals("c", restored.current(4 * tick))
    }

    @Test fun tapOpensLastSuccessfulFrameEvenAfterMissedRefresh() {
        val frame = library.render(42, 10) { if (it == "b") null else it }
        assertEquals("a", frame?.second)
        val saved = library.publish(42, frame) { assertEquals("a", it) }
        val restored = Json.decodeFromString<PhotoLibrary>(Json.encodeToString(saved))
        assertEquals("a", restored.selected(42, null, tick + 10))
        assertEquals("c", restored.selected(43, null, tick + 10))
        assertNull(restored.selected(42, "unknown", 10))
        assertNull(library.render<String>(42, 10) { null })
    }

    @Test fun independentAlbumAndReset() {
        val edited = library.album(7).edit(PhotoEdit.Remove("b"), 20)
        val custom = library.replace(7, edited).publish(7, "c" to 1) {}.publish(8, "b" to 2) {}
        assertEquals("c", custom.selected(7, null, 20))
        assertEquals(album, custom.album(8))
        val defaults = custom.replace(0, Album())
        assertNull(defaults.selected(8, null, 20))
        assertEquals("c", defaults.shown[7])
        assertEquals(listOf("a", "c", "d"), defaults.album(7).photos)
        assertNull(defaults.replace(7, null).selected(7, null, 20))
    }

    @Test fun failedPublicationKeepsPreviousFrameUntilSuccessfulRetryOrClear() {
        var saved = library.publish(42, library.render(42, 10) { it }) {}
        val next = library.render(42, tick + 10) { it }
        assertFailsWith<IllegalStateException> {
            saved = saved.publish(42, next) {
                assertEquals("c", it)
                error("launcher rejected update")
            }
        }
        assertEquals("b", saved.selected(42, null, tick + 10, publishedOnly = true))
        saved = saved.publish(42, next) {}
        assertEquals("c", saved.shown[42])
        saved = saved.publish<String>(42, null) { assertNull(it) }
        assertNull(saved.selected(42, null, tick + 10, publishedOnly = true))
        assertEquals("c", saved.selected(42, null, tick + 10))
    }

    @Test fun removingOrReplacingShownPhotoNeverOpensAnUnpublishedSuccessor() {
        val saved = library.publish(42, "b" to 1) {}.publish(43, "b" to 1) {}
        val replaced = album.copy(photos = listOf("a", "new", "c", "d"))
        val removed = album.edit(PhotoEdit.Remove("b"), 10)
        for (change in listOf(replaced, removed)) {
            val changed = saved.replace(42, change)
            assertNull(changed.selected(42, null, 10, publishedOnly = true))
            assertEquals("b", changed.shown[43])
            assertNull(saved.replace(0, change).shown[43])
        }
        val otherRemoved = album.edit(PhotoEdit.Remove("a"), 10)
        assertEquals("b", otherRemoved.current(10))
        assertEquals("c", otherRemoved.current(tick + 10))
        assertEquals("b", saved.replace(42, otherRemoved).shown[42])
        assertNull(saved.deleted(42).shown[42])
        assertEquals("b", saved.deleted(42).shown[43])
    }

    @Test fun launcherCanAcceptEmptyViewAfterRejectingBitmap() {
        val saved = library.publish(42, "b" to 1) {}
        val attempts = mutableListOf<Int?>()
        val cleared = saved.publishOrClear(42, "c" to 2) {
            attempts.add(it)
            if (it != null) error("bitmap rejected")
        }
        assertEquals(listOf(2, null), attempts.toList())
        assertNull(cleared.shown[42])
        val rejected = saved.publishOrClear(42, "c" to 2) { error("launcher unavailable") }
        assertEquals("b", rejected.shown[42])
    }
}
