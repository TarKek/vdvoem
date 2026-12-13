package app.vdvoem.core.domain.settings

import kotlin.test.Test
import kotlin.test.assertEquals

class ColorClipboardTest {

    @Test
    fun `recent color is first and duplicate moves instead of cloning`() {
        val existing = listOf(0x00112233L, 0xFF445566L, 0xFF112233L, 0xFF778899L)

        assertEquals(
            listOf(0xFF445566L, 0xFF112233L, 0xFF778899L),
            existing.withRecentColor(0x80445566L)
        )
    }

    @Test
    fun `recent palette is capped and colors are opaque`() {
        val existing = (0..MAX_COLOR_CLIPBOARD_SIZE).map { it.toLong() }

        val result = existing.withRecentColor(0x00123456L)

        assertEquals(MAX_COLOR_CLIPBOARD_SIZE, result.size)
        assertEquals(0xFF123456L, result.first())
        assertEquals(result.size, result.distinct().size)
        assertEquals(
            listOf(0xFF123456L) + (0..MAX_COLOR_CLIPBOARD_SIZE - 2).map { 0xFF000000L + it },
            result
        )
    }

    @Test
    fun `persisted palette is normalized deduplicated and capped`() {
        val raw = listOf(0x00112233L, 0xFF112233L) + (0..MAX_COLOR_CLIPBOARD_SIZE).map { it.toLong() }

        assertEquals(
            listOf(0xFF112233L, 0xFF000000L, 0xFF000001L),
            raw.normalizedColorClipboard().take(3)
        )
        assertEquals(MAX_COLOR_CLIPBOARD_SIZE, raw.normalizedColorClipboard().size)
    }

    @Test
    fun `signed ARGB and values wider than 32 bits normalize to opaque RGB`() {
        assertEquals(
            listOf(0xFFABCDEF.toLong() and 0xFFFFFFFFL, 0xFF010203.toLong() and 0xFFFFFFFFL),
            listOf(0x123456FFABCDEF, -16711165L).normalizedColorClipboard()
        )
    }

    @Test
    fun `empty palette accepts first color`() {
        assertEquals(listOf(0xFF010203L), emptyList<Long>().withRecentColor(0x00010203L))
        assertEquals(emptyList(), emptyList<Long>().normalizedColorClipboard())
    }
}
