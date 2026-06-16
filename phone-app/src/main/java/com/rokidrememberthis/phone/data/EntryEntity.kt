package com.rokidrememberthis.phone.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "entries")
data class EntryEntity(
    @PrimaryKey val captureId: String,
    val capturedAtEpochMillis: Long,
    val photoPath: String,
    val aiCaption: String?,
    val tagsCsv: String,
    val userNote: String,
    val rawTranscript: String,
    val needsCaption: Boolean,
)
