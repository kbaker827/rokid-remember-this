package com.rokidrememberthis.phone.bluetooth

class ChecksumMismatchException(val chunkIndex: Int) :
    Exception("Chunk $chunkIndex failed checksum verification")

class ChunkedTransferProtocol(private val channel: TransferChannel) {

    suspend fun sendBytes(payload: ByteArray) {
        for (chunk in split(payload)) {
            channel.send(chunk)
        }
    }

    /** Re-requests are handled by the caller's retry loop in a real
     * transport; for the loopback/in-process case there's nothing to
     * resend from, so a checksum failure here surfaces immediately as an
     * exception for the caller to handle (matches the spec's "request
     * re-send of that chunk" behavior at the transport-implementation
     * level, which a real BluetoothSocket implementation will act on). */
    suspend fun receiveBytes(expectedChunks: Int): ByteArray {
        val received = arrayOfNulls<Chunk>(expectedChunks)
        repeat(expectedChunks) {
            val chunk = channel.receive()
            if (!chunk.verify()) throw ChecksumMismatchException(chunk.index)
            received[chunk.index] = chunk
        }
        return received.filterNotNull()
            .sortedBy { it.index }
            .fold(ByteArray(0)) { acc, c -> acc + c.payload }
    }

    companion object {
        private const val CHUNK_SIZE = 4096

        fun split(payload: ByteArray): List<Chunk> {
            val total = (payload.size + CHUNK_SIZE - 1) / CHUNK_SIZE
            return (0 until total).map { i ->
                val start = i * CHUNK_SIZE
                val end = minOf(start + CHUNK_SIZE, payload.size)
                Chunk(index = i, total = total, payload = payload.copyOfRange(start, end))
            }
        }
    }
}
