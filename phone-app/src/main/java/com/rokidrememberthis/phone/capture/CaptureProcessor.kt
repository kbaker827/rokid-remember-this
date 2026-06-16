package com.rokidrememberthis.phone.capture

import com.rokidrememberthis.phone.ai.CaptionService
import com.rokidrememberthis.phone.ai.TranscriptionService
import com.rokidrememberthis.phone.data.EntryRepository
import com.rokidrememberthis.phone.data.NewEntry
import com.rokidrememberthis.phone.transcript.TranscriptParser
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async

/**
 * Orchestrates a single capture from raw bytes to a stored Entry: runs
 * captioning and transcription in parallel (data flow step 5 in the
 * spec), strips the trigger phrase from the transcript, and always saves
 * something even if both AI calls fail (data flow step 8 / error
 * handling: never lose a capture).
 */
class CaptureProcessor(
    private val repository: EntryRepository,
    private val captionService: CaptionService,
    private val transcriptionService: TranscriptionService,
) {
    suspend fun process(
        captureId: String,
        capturedAtEpochMillis: Long,
        photoPath: String,
        jpegBytes: ByteArray,
        pcmBytes: ByteArray,
    ) = coroutineScope {
        val captionDeferred = async { captionService.caption(jpegBytes) }
        val transcriptDeferred = async { transcriptionService.transcribe(pcmBytes) }

        val captionResult = captionDeferred.await()
        val rawTranscript = transcriptDeferred.await() ?: ""
        val note = if (rawTranscript.isNotBlank()) TranscriptParser.extractNote(rawTranscript) else ""

        repository.save(
            NewEntry(
                captureId = captureId,
                capturedAtEpochMillis = capturedAtEpochMillis,
                photoPath = photoPath,
                aiCaption = captionResult?.caption,
                tags = captionResult?.tags.orEmpty(),
                userNote = note,
                rawTranscript = rawTranscript,
            )
        )
    }
}
