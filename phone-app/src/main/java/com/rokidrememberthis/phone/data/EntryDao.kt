package com.rokidrememberthis.phone.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EntryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: EntryEntity)

    @Query("SELECT * FROM entries ORDER BY capturedAtEpochMillis DESC")
    fun observeAll(): Flow<List<EntryEntity>>

    @Query(
        "SELECT * FROM entries WHERE aiCaption LIKE '%' || :query || '%' " +
        "OR tagsCsv LIKE '%' || :query || '%' OR userNote LIKE '%' || :query || '%' " +
        "OR rawTranscript LIKE '%' || :query || '%' ORDER BY capturedAtEpochMillis DESC"
    )
    fun search(query: String): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries WHERE needsCaption = 1")
    suspend fun findNeedingCaption(): List<EntryEntity>

    @Query("UPDATE entries SET aiCaption = :caption, tagsCsv = :tagsCsv, needsCaption = 0 WHERE captureId = :captureId")
    suspend fun updateCaption(captureId: String, caption: String, tagsCsv: String)
}
