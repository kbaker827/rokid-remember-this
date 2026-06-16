package com.rokidrememberthis.phone.retry

import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.TestListenableWorkerBuilder
import com.rokidrememberthis.phone.ai.CaptionService
import com.rokidrememberthis.phone.ai.VisionApiResult
import com.rokidrememberthis.phone.data.Entry
import com.rokidrememberthis.phone.data.EntryRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CaptionRetryWorkerTest {

    @Test
    fun `retries captioning for entries needing caption and applies result on success`() = runBlocking {
        val repository = mockk<EntryRepository>()
        val captionService = mockk<CaptionService>()
        val pendingEntry = Entry(
            captureId = "c1", capturedAtEpochMillis = 1L, photoPath = "/p/c1.jpg",
            aiCaption = null, tags = emptyList(), userNote = "", rawTranscript = "remember this",
            needsCaption = true,
        )
        coEvery { repository.entriesNeedingCaption() } returns listOf(pendingEntry)
        coEvery { captionService.caption(any()) } returns VisionApiResult("A dog in a park", listOf("dog"))
        coEvery { repository.applyCaption(any(), any(), any()) } returns Unit

        val worker = TestListenableWorkerBuilder<CaptionRetryWorker>(
            ApplicationProvider.getApplicationContext()
        ).build().also {
            it.repository = repository
            it.captionService = captionService
            it.photoBytesLoader = { ByteArray(4) }
        }

        worker.doWork()

        coVerify { repository.applyCaption("c1", "A dog in a park", listOf("dog")) }
    }
}
