package com.rokidrememberthis.phone.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Input for a newly-captured entry, before/without AI processing applied. */
data class NewEntry(
    val captureId: String,
    val capturedAtEpochMillis: Long,
    val photoPath: String,
    val aiCaption: String?,
    val tags: List<String>,
    val userNote: String,
    val rawTranscript: String,
)

data class Entry(
    val captureId: String,
    val capturedAtEpochMillis: Long,
    val photoPath: String,
    val aiCaption: String?,
    val tags: List<String>,
    val userNote: String,
    val rawTranscript: String,
    val needsCaption: Boolean,
)

private fun EntryEntity.toEntry() = Entry(
    captureId, capturedAtEpochMillis, photoPath, aiCaption,
    tagsCsv.split(",").filter { it.isNotBlank() }, userNote, rawTranscript, needsCaption,
)

class EntryRepository(private val dao: EntryDao) {

    suspend fun save(entry: NewEntry) {
        dao.insert(
            EntryEntity(
                captureId = entry.captureId,
                capturedAtEpochMillis = entry.capturedAtEpochMillis,
                photoPath = entry.photoPath,
                aiCaption = entry.aiCaption,
                tagsCsv = entry.tags.joinToString(","),
                userNote = entry.userNote,
                rawTranscript = entry.rawTranscript,
                needsCaption = entry.aiCaption == null,
            )
        )
    }

    suspend fun applyCaption(captureId: String, caption: String, tags: List<String>) {
        dao.updateCaption(captureId, caption, tags.joinToString(","))
    }

    suspend fun entriesNeedingCaption(): List<Entry> =
        dao.findNeedingCaption().map { it.toEntry() }

    fun observeAll(): Flow<List<Entry>> = dao.observeAll().map { list -> list.map { it.toEntry() } }

    fun search(query: String): Flow<List<Entry>> = dao.search(query).map { list -> list.map { it.toEntry() } }
}
