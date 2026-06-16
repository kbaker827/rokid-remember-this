package com.rokidrememberthis.phone.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EntryRepositoryTest {

    private fun newRepository(): EntryRepository {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        return EntryRepository(db.entryDao())
    }

    @Test
    fun `saved entry is retrievable and marked needs_caption when caption missing`() = runBlocking {
        val repo = newRepository()
        val entry = NewEntry(
            captureId = "abc123",
            capturedAtEpochMillis = 1_000L,
            photoPath = "/data/photos/abc123.jpg",
            aiCaption = null,
            tags = emptyList(),
            userNote = "great sunset",
            rawTranscript = "remember this, great sunset",
        )

        repo.save(entry)
        val entries = repo.observeAll().first()

        assertEquals(1, entries.size)
        assertEquals("great sunset", entries[0].userNote)
        assertTrue(entries[0].needsCaption)
    }

    @Test
    fun `entry with caption is not marked needs_caption`() = runBlocking {
        val repo = newRepository()
        repo.save(
            NewEntry(
                captureId = "def456",
                capturedAtEpochMillis = 2_000L,
                photoPath = "/data/photos/def456.jpg",
                aiCaption = "A sunset over a lake",
                tags = listOf("sunset", "lake"),
                userNote = "",
                rawTranscript = "remember this",
            )
        )

        val entries = repo.observeAll().first()
        assertEquals(false, entries[0].needsCaption)
    }

    @Test
    fun `search matches caption text`() = runBlocking {
        val repo = newRepository()
        repo.save(
            NewEntry("a", 1L, "/p/a.jpg", "A sunset over a lake", listOf("sunset"), "", "remember this")
        )
        repo.save(
            NewEntry("b", 2L, "/p/b.jpg", "A cat on a windowsill", listOf("cat"), "", "remember this")
        )

        val results = repo.search("sunset").first()

        assertEquals(1, results.size)
        assertEquals("a", results[0].captureId)
    }
}
