package app.vdvoem.feature.voice.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class VoiceNoteMetadataTest {
    @Test
    fun roundTripKeepsLegacyFieldNamesAndAbsolutePaths() {
        val notes = listOf(
            VoiceNote(
                id = "legacy-id",
                title = "",
                filePath = "/data/user/0/app.vdvoem/files/voice/voice_123.m4a",
                durationMs = 2_500L,
                createdAt = 42L
            )
        )

        val raw = VoiceNoteMetadata.serialize(notes)

        assertTrue(raw.contains("\"path\":\"/data/user/0/app.vdvoem/files/voice/voice_123.m4a\""))
        assertTrue(raw.contains("\"createdAt\":42"))
        assertEquals(notes, VoiceNoteMetadata.parse(raw))
    }

    @Test
    fun malformedAndIncompleteEntriesAreIgnored() {
        val notes = VoiceNoteMetadata.parse(
            "[{\"id\":\"ok\",\"path\":\"voice/a.m4a\",\"duration\":7,\"createdAt\":8}," +
                "{\"id\":\"missing-path\"},{\"path\":\"missing-id\"},null]"
        )

        assertEquals(1, notes.size)
        assertEquals("ok", notes.single().id)
    }
}
