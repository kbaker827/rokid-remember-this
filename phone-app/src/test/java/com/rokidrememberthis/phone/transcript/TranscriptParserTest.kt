package com.rokidrememberthis.phone.transcript

import org.junit.Assert.assertEquals
import org.junit.Test

class TranscriptParserTest {

    @Test
    fun `extracts note after trigger phrase and comma`() {
        val result = TranscriptParser.extractNote(
            "remember this, great sunset over the lake"
        )
        assertEquals("great sunset over the lake", result)
    }

    @Test
    fun `extracts note after trigger phrase with no comma`() {
        val result = TranscriptParser.extractNote("remember this great sunset")
        assertEquals("great sunset", result)
    }

    @Test
    fun `returns empty string when only trigger phrase was said`() {
        val result = TranscriptParser.extractNote("remember this")
        assertEquals("", result)
    }

    @Test
    fun `is case insensitive on the trigger phrase`() {
        val result = TranscriptParser.extractNote("Remember This, lunch with Sam")
        assertEquals("lunch with Sam", result)
    }

    @Test
    fun `returns whole transcript when trigger phrase is missing`() {
        val result = TranscriptParser.extractNote("just some unrelated speech")
        assertEquals("just some unrelated speech", result)
    }
}
