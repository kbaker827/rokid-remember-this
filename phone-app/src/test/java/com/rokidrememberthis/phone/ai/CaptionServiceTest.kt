package com.rokidrememberthis.phone.ai

import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptionServiceTest {

    @Test
    fun `returns caption result when api client succeeds`() = runBlocking {
        val client = mockk<VisionApiClient>()
        coEvery { client.describeImage(any()) } returns
            VisionApiResult(caption = "A sunset over a lake", tags = listOf("sunset", "lake"))
        val service = CaptionService(client)

        val result = service.caption(ByteArray(10))

        assertEquals("A sunset over a lake", result?.caption)
        assertEquals(listOf("sunset", "lake"), result?.tags)
    }

    @Test
    fun `returns null when api client throws`() = runBlocking {
        val client = mockk<VisionApiClient>()
        coEvery { client.describeImage(any()) } throws RuntimeException("timeout")
        val service = CaptionService(client)

        val result = service.caption(ByteArray(10))

        assertNull(result)
    }
}
