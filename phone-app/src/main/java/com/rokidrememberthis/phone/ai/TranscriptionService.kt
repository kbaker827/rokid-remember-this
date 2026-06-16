package com.rokidrememberthis.phone.ai

/**
 * Thin boundary around the cloud STT API. Same degrade-on-failure contract
 * as CaptionService. Production HTTP implementation deferred until a real
 * STT API key exists.
 */
interface SpeechApiClient {
    suspend fun transcribe(pcmBytes: ByteArray): String
}

/**
 * Transcription is an enhancement, never a hard dependency (spec: "No API
 * keys configured" must degrade, not crash) — any failure or missing
 * client returns null rather than throwing.
 */
class TranscriptionService(private val client: SpeechApiClient?) {
    suspend fun transcribe(pcmBytes: ByteArray): String? {
        if (client == null) return null
        return try {
            client.transcribe(pcmBytes)
        } catch (e: Exception) {
            null
        }
    }
}
