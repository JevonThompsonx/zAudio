package com.jsquared.zaudio.ui.screens.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantScreen(
    state: AssistantState,
    authHeaders: Map<String, String>,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenServers: () -> Unit,
) {
    val tabs = listOf("What next", "Ask", "Tidy up", "Get books")
    var selected by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(state) {
        state.load()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Assistant") },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            ScrollableTabRow(
                selectedTabIndex = selected,
                edgePadding = 16.dp,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selected == index,
                        onClick = { selected = index },
                        text = { Text(title) },
                    )
                }
            }
            when (selected) {
                0 -> WhatNextTab(state = state, authHeaders = authHeaders, onOpenItem = onOpenItem)
                1 -> AskTab(state = state, authHeaders = authHeaders, onOpenItem = onOpenItem)
                2 -> TidyTab(state = state, authHeaders = authHeaders, onOpenItem = onOpenItem)
                3 -> GetBooksTab(state = state, onOpenServers = onOpenServers)
            }
        }
    }
}
