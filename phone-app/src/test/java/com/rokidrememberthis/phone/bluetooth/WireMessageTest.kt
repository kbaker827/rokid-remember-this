package com.rokidrememberthis.phone.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Test
import java.security.MessageDigest

class WireMessageTest {

    @Test
    fun `chunk checksum matches sha256 of payload`() {
        val payload = byteArrayOf(1, 2, 3, 4)
        val chunk = Chunk(index = 0, total = 1, payload = payload)

        val expected = MessageDigest.getInstance("SHA-256").digest(payload)
        assertEquals(expected.toList(), chunk.checksum.toList())
    }

    @Test
    fun `chunk verify returns false when payload is corrupted`() {
        val chunk = Chunk(index = 0, total = 1, payload = byteArrayOf(1, 2, 3, 4))
        val corrupted = chunk.copy(payload = byteArrayOf(9, 9, 9, 9))

        assertEquals(false, corrupted.verify())
    }

    @Test
    fun `chunk verify returns true for untouched chunk`() {
        val chunk = Chunk(index = 0, total = 1, payload = byteArrayOf(1, 2, 3, 4))
        assertEquals(true, chunk.verify())
    }
}
