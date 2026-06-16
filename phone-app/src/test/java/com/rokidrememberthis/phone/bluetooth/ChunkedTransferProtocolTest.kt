package com.rokidrememberthis.phone.bluetooth

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.LinkedList

/** In-memory loopback channel standing in for a real BluetoothServerSocket. */
class LoopbackChannel : TransferChannel {
    val sent = LinkedList<Chunk>()
    private val toReceive = LinkedList<Chunk>()

    fun enqueueIncoming(chunks: List<Chunk>) = toReceive.addAll(chunks)

    override suspend fun send(chunk: Chunk) {
        sent.add(chunk)
    }

    override suspend fun receive(): Chunk =
        toReceive.poll() ?: error("no more chunks queued")
}

class ChunkedTransferProtocolTest {

    @Test
    fun `sendBytes splits payload into 4KB chunks with correct total`() = runBlocking {
        val channel = LoopbackChannel()
        val protocol = ChunkedTransferProtocol(channel)
        val payload = ByteArray(10_000) { it.toByte() }

        protocol.sendBytes(payload)

        assertArrayEquals(intArrayOf(0, 1, 2), channel.sent.map { it.index }.toIntArray())
        assert(channel.sent.all { it.total == 3 })
    }

    @Test
    fun `receiveBytes reassembles chunks back into original payload`() = runBlocking {
        val channel = LoopbackChannel()
        val protocol = ChunkedTransferProtocol(channel)
        val original = ByteArray(10_000) { it.toByte() }
        val chunks = ChunkedTransferProtocol.split(original)
        channel.enqueueIncoming(chunks)

        val result = protocol.receiveBytes(expectedChunks = chunks.size)

        assertArrayEquals(original, result)
    }

    @Test
    fun `receiveBytes throws if a chunk fails checksum verification`() = runBlocking {
        val channel = LoopbackChannel()
        val protocol = ChunkedTransferProtocol(channel)
        val chunks = ChunkedTransferProtocol.split(ByteArray(10) { it.toByte() })
        val corrupted = chunks[0].copy(payload = byteArrayOf(0, 0, 0))
        channel.enqueueIncoming(listOf(corrupted) + chunks.drop(1))

        try {
            protocol.receiveBytes(expectedChunks = chunks.size)
            error("expected ChecksumMismatchException")
        } catch (e: ChecksumMismatchException) {
            assertEquals(0, e.chunkIndex)
        }
    }
}
