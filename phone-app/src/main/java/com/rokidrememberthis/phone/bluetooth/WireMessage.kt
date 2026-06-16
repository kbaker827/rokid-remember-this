package com.rokidrememberthis.phone.bluetooth

import java.security.MessageDigest

/**
 * One chunk of a chunked binary transfer (photo or audio bytes).
 * `checksum` defaults to SHA-256 of `payload` at construction time and is
 * what gets sent over the wire; `verify()` recomputes it from the current
 * `payload` to detect corruption from a partial/garbled transfer.
 *
 * `checksum` is a constructor property (not computed in an init block) so
 * that `copy(payload = corrupted)` carries the *original* checksum forward
 * unchanged — Kotlin's generated `copy()` passes through current field
 * values for parameters you don't override, it does not re-evaluate
 * defaults. If checksum were computed from `payload` in the class body
 * instead, every `copy()` would silently recompute it from the new
 * payload, defeating corruption detection entirely.
 */
data class Chunk(
    val index: Int,
    val total: Int,
    val payload: ByteArray,
    val checksum: ByteArray = sha256(payload),
) {
    fun verify(): Boolean = sha256(payload).contentEquals(checksum)

    companion object {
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
