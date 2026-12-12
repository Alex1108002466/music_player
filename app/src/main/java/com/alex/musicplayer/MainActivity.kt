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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

class MainActivity : ComponentActivity() {

    private val vm: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // заставка держится, пока не загружены настройки и список — без «мигания» пустого экрана
        splash.setKeepOnScreenCondition { !vm.ui.value.ready }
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
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var origin by remember { mutableStateOf(TransformOrigin.Center) }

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

    BackHandler(enabled = showPlayer || showSettings) {
        if (showSettings) showSettings = false else showPlayer = false
    }

    Box(Modifier.fillMaxSize().onSizeChanged { rootSize = it }) {
        LibraryScreen(
            state = state,
            vm = vm,
            onPickFolder = pickFolder,
            onOpenPlayer = { showPlayer = true },
            onOpenSettings = { center ->
                if (rootSize.width > 0 && rootSize.height > 0) {
                    origin = TransformOrigin(center.x / rootSize.width, center.y / rootSize.height)
                }
                showSettings = true
            }
        )

        // Плеер выезжает снизу
        AnimatedVisibility(
            visible = showPlayer,
            enter = slideInVertically(animationSpec = tween(380), initialOffsetY = { it }),
            exit = slideOutVertically(animationSpec = tween(320), targetOffsetY = { it })
        ) {
            Surface(Modifier.fillMaxSize()) {
                PlayerScreen(state, vm, onBack = { showPlayer = false })
            }
        }

        // Настройки раскрываются из кнопки на весь экран
        AnimatedVisibility(
            visible = showSettings,
            enter = scaleIn(animationSpec = tween(380), initialScale = 0.05f, transformOrigin = origin) +
                fadeIn(animationSpec = tween(220)),
            exit = scaleOut(animationSpec = tween(300), targetScale = 0.05f, transformOrigin = origin) +
                fadeOut(animationSpec = tween(260))
        ) {
            Surface(Modifier.fillMaxSize()) {
                SettingsScreen(
                    state = state,
                    vm = vm,
                    onPickFolder = pickFolder,
                    onBack = { showSettings = false }
                )
            }
        }
    }
}
