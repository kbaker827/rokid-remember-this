package com.rokidrememberthis.phone

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.rokidrememberthis.phone.ai.CaptionService
import com.rokidrememberthis.phone.ai.TranscriptionService
import com.rokidrememberthis.phone.ai.VisionApiClient
import com.rokidrememberthis.phone.ai.VisionApiResult
import com.rokidrememberthis.phone.bluetooth.Chunk
import com.rokidrememberthis.phone.bluetooth.ChunkedTransferProtocol
import com.rokidrememberthis.phone.bluetooth.TransferChannel
import com.rokidrememberthis.phone.capture.CaptureProcessor
import com.rokidrememberthis.phone.data.AppDatabase
import com.rokidrememberthis.phone.data.EntryRepository
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.LinkedList

@RunWith(RobolectricTestRunner::class)
class IntegrationTest {

    private class LoopbackChannel : TransferChannel {
        private val queue = LinkedList<Chunk>()
        fun enqueue(chunks: List<Chunk>) = queue.addAll(chunks)
        override suspend fun send(chunk: Chunk) { queue.add(chunk) }
        override suspend fun receive(): Chunk = queue.poll() ?: error("no chunks queued")
    }

    @Test
    fun `simulated glasses transfer ends up as a searchable entry`() = runBlocking {
        // Simulate the glasses sending a photo over the wire protocol.
        val channel = LoopbackChannel()
        val protocol = ChunkedTransferProtocol(channel)
        val fakeJpeg = ByteArray(9000) { it.toByte() }
        val chunks = ChunkedTransferProtocol.split(fakeJpeg)
        channel.enqueue(chunks)
        val receivedJpeg = protocol.receiveBytes(expectedChunks = chunks.size)
        assertEquals(fakeJpeg.toList(), receivedJpeg.toList())

        // Process the received capture through the full pipeline.
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(), AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        val repository = EntryRepository(db.entryDao())

        val visionClient = mockk<VisionApiClient>()
        coEvery { visionClient.describeImage(any()) } returns
            VisionApiResult("A lakeside sunset", listOf("sunset", "lake"))
        val captionService = CaptionService(visionClient)
        val transcriptionService = TranscriptionService(client = null) // simulate no STT configured

        val processor = CaptureProcessor(repository, captionService, transcriptionService)
        processor.process(
            captureId = "integration-1",
            capturedAtEpochMillis = 999L,
            photoPath = "/data/photos/integration-1.jpg",
            jpegBytes = receivedJpeg,
            pcmBytes = ByteArray(0),
        )

        val results = repository.search("sunset").first()
        assertEquals(1, results.size)
        assertEquals("A lakeside sunset", results[0].aiCaption)
        assertEquals(false, results[0].needsCaption)
    }
}
