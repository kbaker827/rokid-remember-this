package com.rokidrememberthis.phone.ui

import com.rokidrememberthis.phone.data.Entry
import com.rokidrememberthis.phone.data.EntryRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)

class TimelineViewModelTest {

    private val sunset = Entry("a", 2L, "/p/a.jpg", "A sunset", listOf("sunset"), "", "remember this", false)
    private val cat = Entry("b", 1L, "/p/b.jpg", "A cat", listOf("cat"), "", "remember this", false)

    @Test
    fun `shows all entries when query is blank`() = runTest {
        val repo = mockk<EntryRepository>()
        every { repo.observeAll() } returns flowOf(listOf(sunset, cat))
        every { repo.search(any()) } returns flowOf(emptyList())

        val viewModel = TimelineViewModel(repo, scope = this)
        viewModel.setQuery("")
        advanceUntilIdle()

        assertEquals(listOf(sunset, cat), viewModel.visibleEntries.value)
    }

    @Test
    fun `delegates to search when query is non-blank`() = runTest {
        val repo = mockk<EntryRepository>()
        every { repo.observeAll() } returns flowOf(listOf(sunset, cat))
        every { repo.search("sunset") } returns flowOf(listOf(sunset))

        val viewModel = TimelineViewModel(repo, scope = this)
        viewModel.setQuery("sunset")
        advanceUntilIdle()

        assertEquals(listOf(sunset), viewModel.visibleEntries.value)
    }
}
