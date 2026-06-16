package com.rokidrememberthis.phone.capture

import com.rokidrememberthis.phone.ai.CaptionService
import com.rokidrememberthis.phone.ai.TranscriptionService
import com.rokidrememberthis.phone.ai.VisionApiResult
import com.rokidrememberthis.phone.data.EntryDao
import com.rokidrememberthis.phone.data.EntryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test

class CaptureProcessorTest {

    @Test
    fun `happy path saves entry with caption and parsed note`() = runBlocking {
        val dao = mockk<EntryDao>(relaxed = true)
        val repo = EntryRepository(dao)
        val captionService = mockk<CaptionService>()
        val transcriptionService = mockk<TranscriptionService>()
        coEvery { captionService.caption(any()) } returns
            VisionApiResult("A sunset over a lake", listOf("sunset"))
        coEvery { transcriptionService.transcribe(any()) } returns "remember this, great view"

        val processor = CaptureProcessor(repo, captionService, transcriptionService)
        processor.process(
            captureId = "c1",
            capturedAtEpochMillis = 123L,
            photoPath = "/p/c1.jpg",
            jpegBytes = ByteArray(4),
            pcmBytes = ByteArray(4),
        )

        coVerify {
            dao.insert(match {
                it.aiCaption == "A sunset over a lake" &&
                    it.userNote == "great view" &&
                    !it.needsCaption
            })
        }
    }

    @Test
    fun `degraded path saves entry with needsCaption true when caption service returns null`() = runBlocking {
        val dao = mockk<EntryDao>(relaxed = true)
        val repo = EntryRepository(dao)
        val captionService = mockk<CaptionService>()
        val transcriptionService = mockk<TranscriptionService>()
        coEvery { captionService.caption(any()) } returns null
        coEvery { transcriptionService.transcribe(any()) } returns null

        val processor = CaptureProcessor(repo, captionService, transcriptionService)
        processor.process(
            captureId = "c2",
            capturedAtEpochMillis = 456L,
            photoPath = "/p/c2.jpg",
            jpegBytes = ByteArray(4),
            pcmBytes = ByteArray(4),
        )

        coVerify {
            dao.insert(match { it.needsCaption && it.userNote == "" })
        }
    }
}
