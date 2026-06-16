package com.rokidrememberthis.phone.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

@Composable
fun TimelineScreen(viewModel: TimelineViewModel) {
    var query by remember { mutableStateOf("") }
    val entries by viewModel.visibleEntries.collectAsState()

    Column {
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                viewModel.setQuery(it)
            },
            label = { Text("Search") },
        )
        LazyColumn {
            items(entries) { entry ->
                Text(entry.aiCaption ?: entry.userNote.ifBlank { "Uncaptioned moment" })
            }
        }
    }
}
