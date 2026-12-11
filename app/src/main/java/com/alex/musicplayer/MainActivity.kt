package com.alex.musicplayer

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

enum class Screen { LIBRARY, PLAYER, SETTINGS }

class MainActivity : ComponentActivity() {

    private val vm: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by vm.ui.collectAsState()
            AppTheme(state.settings.theme) {
                App(state, vm)
            }
        }
    }
}

@Composable
fun AppTheme(mode: String, content: @Composable () -> Unit) {
    val dark = when (mode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val scheme = if (Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (dark) darkColorScheme() else lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun App(state: UiState, vm: PlayerViewModel) {
    var screen by rememberSaveable { mutableStateOf(Screen.LIBRARY) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) vm.setFolder(uri)
    }
    val pickFolder = { folderLauncher.launch(null) }

    BackHandler(enabled = screen != Screen.LIBRARY) { screen = Screen.LIBRARY }

    when (screen) {
        Screen.LIBRARY -> LibraryScreen(
            state = state,
            vm = vm,
            onPickFolder = pickFolder,
            onOpenPlayer = { screen = Screen.PLAYER },
            onOpenSettings = { screen = Screen.SETTINGS }
        )
        Screen.PLAYER -> PlayerScreen(state, vm, onBack = { screen = Screen.LIBRARY })
        Screen.SETTINGS -> SettingsScreen(
            state = state,
            vm = vm,
            onPickFolder = pickFolder,
            onBack = { screen = Screen.LIBRARY }
        )
    }
}
