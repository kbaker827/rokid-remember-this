package com.rokidrememberthis.phone.bluetooth

import java.security.MessageDigest

/**
 * One chunk of a chunked binary transfer (photo or audio bytes).
 * `checksum` is computed at construction time from `payload` and is what
 * gets sent over the wire; `verify()` recomputes it on the receiving side
 * to detect corruption from a partial/garbled transfer.
 */
data class Chunk(
    val index: Int,
    val total: Int,
    val payload: ByteArray,
) {
    val checksum: ByteArray = sha256(payload)

    fun verify(): Boolean = sha256(payload).contentEquals(checksum)

    private companion object {
        fun sha256(bytes: ByteArray): ByteArray =
            MessageDigest.getInstance("SHA-256").digest(bytes)
    }
}

/** Metadata sent alongside the chunked photo+audio transfer. */
data class CapturePackage(
    val captureId: String,
    val capturedAtEpochMillis: Long,
    val photoChunkCount: Int,
    val audioChunkCount: Int,
)
