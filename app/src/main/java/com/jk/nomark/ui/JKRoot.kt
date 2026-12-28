package com.jk.nomark.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

@Composable
fun JKRoot(vm: AppViewModel) {
    var screen by rememberSaveable { mutableStateOf("home") }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.messages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    BackHandler(enabled = screen != "home") {
        screen = "home"
    }

    Box(Modifier.fillMaxSize().imePadding()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { inner ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inner)
            ) {
                when (screen) {
                    "history" -> HistoryScreen(vm = vm, onBack = { screen = "home" })
                    "settings" -> SettingsScreen(vm = vm, onBack = { screen = "home" })
                    else -> HomeScreen(
                        vm = vm,
                        onOpenHistory = { screen = "history" },
                        onOpenSettings = { screen = "settings" }
                    )
                }
            }
        }
    }
}
