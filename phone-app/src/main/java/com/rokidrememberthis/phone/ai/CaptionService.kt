package com.rokidrememberthis.phone.ai

data class VisionApiResult(val caption: String, val tags: List<String>)

/**
 * Thin boundary around whichever cloud vision API is configured (e.g.
 * Gemini). Production implementation wires in real HTTP + API key; not
 * part of this plan since it needs a real credential and is trivial once
 * an API key exists. Tests mock this interface.
 */
interface VisionApiClient {
    suspend fun describeImage(jpegBytes: ByteArray): VisionApiResult
}

/**
 * Captioning is an enhancement, never a hard dependency (spec: "No API
 * keys configured" must degrade, not crash) — any failure or missing
 * client returns null rather than throwing.
 */
class CaptionService(private val client: VisionApiClient?) {
    suspend fun caption(jpegBytes: ByteArray): VisionApiResult? {
        if (client == null) return null
        return try {
            client.describeImage(jpegBytes)
        } catch (e: Exception) {
            null
        }
    }
}
