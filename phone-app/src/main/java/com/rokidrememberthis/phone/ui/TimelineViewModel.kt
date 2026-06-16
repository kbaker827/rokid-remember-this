package com.rokidrememberthis.phone.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rokidrememberthis.phone.data.Entry
import com.rokidrememberthis.phone.data.EntryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class TimelineViewModel(
    private val repository: EntryRepository,
    private val scope: CoroutineScope? = null
) : ViewModel() {
    private val _visibleEntries = MutableStateFlow<List<Entry>>(emptyList())
    val visibleEntries: StateFlow<List<Entry>> = _visibleEntries

    fun setQuery(query: String) {
        val source = if (query.isBlank()) repository.observeAll() else repository.search(query)
        val targetScope = scope ?: viewModelScope
        targetScope.launch {
            source.collectLatest { _visibleEntries.value = it }
        }
    }
}
