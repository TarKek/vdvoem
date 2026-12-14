package app.vdvoem.feature.voice.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VoiceNoteStoreTest {
    private val preferences = FakePreferences()
    private val removed = mutableListOf<String>()
    private var failDelete = false
    private val store = VoiceNoteStore(preferences, object : VoiceFiles {
        override fun delete(filePath: String) {
            check(!failDelete)
            removed += filePath
        }
    })
    private val note = VoiceNote("1", "", "voice/one.m4a", 1000L, 10L)

    @Test
    fun failedSaveOnlyRemovesUnreferencedFiles() = runTest {
        store.save(note)
        preferences.failure = IllegalStateException("disk full")
        assertFailsWith<IllegalStateException> { store.save(note.copy(id = "2")) }
        val next = note.copy(id = "2", filePath = "/files/voice/two.m4a")
        assertFailsWith<IllegalStateException> { store.save(next) }
        assertEquals(listOf(next.filePath), removed)
        assertEquals(listOf(note), store.notes.first())
    }

    @Test
    fun cancelledCallerBeforeTransformCleansOnlyNewFile() = runTest {
        store.save(note)
        val gate = CompletableDeferred<Unit>()
        preferences.beforeTransform = gate
        val next = note.copy(id = "2", filePath = "voice/two.m4a")
        val saving = launch(start = CoroutineStart.UNDISPATCHED) { store.save(next) }
        saving.cancel()
        gate.complete(Unit)
        saving.join()
        assertTrue(saving.isCancelled)
        assertEquals(listOf(next.filePath), removed)
        assertEquals(listOf(note), store.notes.first())
    }

    @Test
    fun cancellationBeforeCommitRemovesFile() = runTest {
        preferences.failure = CancellationException("cancelled")
        assertFailsWith<CancellationException> { store.save(note) }
        assertEquals(listOf(note.filePath), removed)
    }

    @Test
    fun cancellationAfterCommitPreservesFile() = runTest {
        preferences.afterCommit = true
        preferences.failure = CancellationException("cancelled")
        assertFailsWith<CancellationException> { store.save(note) }
        assertTrue(removed.isEmpty())
        assertEquals(listOf(note), store.notes.first())
    }

    @Test
    fun deleteFailuresLeaveRecordingAvailableForRetry() = runTest {
        store.save(note)
        preferences.failure = IllegalStateException("disk full")
        assertFailsWith<IllegalStateException> { store.delete(note) }
        assertTrue(removed.isEmpty())
        preferences.failure = null
        failDelete = true
        assertFailsWith<IllegalStateException> { store.delete(note) }
        assertEquals(listOf(note), store.notes.first())
        failDelete = false
        store.delete(note)
        assertEquals(listOf(note.filePath), removed)
        assertTrue(store.notes.first().isEmpty())
    }

    @Test
    fun staleAndSharedPathsArePreserved() = runTest {
        store.save(note)
        val other = note.copy(id = "2")
        store.save(other)
        store.delete(note.copy(filePath = "voice/stale.m4a"))
        assertEquals(2, store.notes.first().size)
        store.delete(note)
        assertTrue(removed.isEmpty())
        assertEquals(listOf(other), store.notes.first())
    }

    private class FakePreferences : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        var failure: Exception? = null
        var beforeTransform: CompletableDeferred<Unit>? = null
        var afterCommit = false

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            beforeTransform?.await()
            if (!afterCommit) failure?.let { throw it }
            data.value = transform(data.value)
            failure?.let { throw it }
            return data.value
        }
    }
}
