package com.rokidrememberthis.phone.transcript

object TranscriptParser {
    private const val TRIGGER_PHRASE = "remember this"

    fun extractNote(rawTranscript: String): String {
        val trimmed = rawTranscript.trim()
        val lower = trimmed.lowercase()
        val triggerIndex = lower.indexOf(TRIGGER_PHRASE)
        if (triggerIndex == -1) return trimmed

        val afterTrigger = trimmed.substring(triggerIndex + TRIGGER_PHRASE.length)
        return afterTrigger.trimStart(',', ' ').trim()
    }
}
