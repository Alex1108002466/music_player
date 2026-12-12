package com.alex.musicplayer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay

/** Состояние перетаскивания трека в списке. */
private class ReorderState {
    var draggingKey by mutableStateOf<String?>(null)
    var dragOffset by mutableFloatStateOf(0f)
    var startTop = 0
    var pendingIndex = -1
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: UiState,
    vm: PlayerViewModel,
    onPickFolder: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenSettings: (Offset) -> Unit
) {
    val listState = rememberLazyListState()
    val reorder = remember { ReorderState() }
    val haptic = LocalHapticFeedback.current
    var settingsCenter by remember { mutableStateOf(Offset.Zero) }

    // Один шаг перетаскивания: если центр трека зашёл на соседний — меняем их местами.
    val step: () -> Unit = {
        val key = reorder.draggingKey
        if (key != null) {
            val infos = listState.layoutInfo.visibleItemsInfo
            val dragged = infos.firstOrNull { it.key == key }
            if (dragged != null) {
                if (reorder.pendingIndex == dragged.index) reorder.pendingIndex = -1
                if (reorder.pendingIndex == -1) {
                    val center = reorder.startTop + reorder.dragOffset + dragged.size / 2f
                    val target = infos.firstOrNull {
                        it.key != key && center >= it.offset && center < it.offset + it.size
                    }
                    if (target != null) {
                        reorder.pendingIndex = target.index
                        vm.move(dragged.index, target.index)
                    }
                }
            }
        }
    }

    val endDrag: () -> Unit = {
        if (reorder.draggingKey != null) {
            reorder.draggingKey = null
            reorder.dragOffset = 0f
            vm.finishDrag()
        }
    }

    // Автопрокрутка, пока трек держат у верхнего/нижнего края.
    LaunchedEffect(reorder.draggingKey) {
        if (reorder.draggingKey == null) return@LaunchedEffect
        while (true) {
            val info = listState.layoutInfo
            val dragged = info.visibleItemsInfo.firstOrNull { it.key == reorder.draggingKey }
            if (dragged != null) {
                val top = reorder.startTop + reorder.dragOffset
                val bottom = top + dragged.size
                val height = info.viewportSize.height
                val delta = when {
                    top < 100f -> -14f
                    bottom > height - 100f -> 14f
                    else -> 0f
                }
                if (delta != 0f) {
                    listState.dispatchRawDelta(delta)
                    step()
                }
            }
            delay(16)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Мой плеер") },
                actions = {
                    IconButton(onClick = { vm.rescanNow() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Обновить список")
                    }
                    IconButton(
                        onClick = { onOpenSettings(settingsCenter) },
                        modifier = Modifier.onGloballyPositioned { settingsCenter = it.boundsInRoot().center }
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = "Настройки")
                    }
                }
            )
        },
        bottomBar = {
            if (state.currentUri != null) {
                MiniPlayer(state, vm, onClick = onOpenPlayer)
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when {
                !state.ready -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (state.loading) CircularProgressIndicator()
                }
                state.settings.folder == null -> EmptyState(
                    text = "Выберите папку с музыкой на телефоне",
                    buttonText = "Выбрать папку",
                    onClick = onPickFolder
                )
                state.loading && state.tracks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                state.tracks.isEmpty() -> EmptyState(
                    text = "В выбранной папке нет аудиофайлов",
                    buttonText = "Выбрать другую папку",
                    onClick = onPickFolder
                )
                else -> LazyColumn(
                    state = listState,
                    userScrollEnabled = reorder.draggingKey == null,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { offset ->
                                    val y = offset.y.toInt()
                                    val item = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                                        y >= it.offset && y < it.offset + it.size
                                    }
                                    val key = item?.key as? String
                                    if (item != null && key != null) {
                                        reorder.draggingKey = key
                                        reorder.dragOffset = 0f
                                        reorder.startTop = item.offset
                                        reorder.pendingIndex = -1
                                        vm.startDrag()
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    if (reorder.draggingKey != null) {
                                        reorder.dragOffset += amount.y
                                        step()
                                    }
                                },
                                onDragEnd = { endDrag() },
                                onDragCancel = { endDrag() }
                            )
                        }
                ) {
                    itemsIndexed(state.tracks, key = { _, t -> t.uri }) { index, track ->
                        val isDragging = track.uri == reorder.draggingKey
                        TrackRow(
                            modifier = if (isDragging) {
                                Modifier
                                    .zIndex(1f)
                                    .graphicsLayer {
                                        val info = listState.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key == track.uri }
                                        translationY = if (info != null) {
                                            reorder.startTop + reorder.dragOffset - info.offset
                                        } else 0f
                                    }
                            } else {
                                Modifier.animateItem()
                            },
                            track = track,
                            isCurrent = track.uri == state.currentUri,
                            isDragging = isDragging,
                            onClick = { vm.playTrack(index) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(text: String, buttonText: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(72.dp))
        Spacer(Modifier.height(16.dp))
        Text(text, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onClick) { Text(buttonText) }
    }
}

@Composable
private fun TrackRow(
    modifier: Modifier,
    track: Track,
    isCurrent: Boolean,
    isDragging: Boolean,
    onClick: () -> Unit
) {
    ListItem(
        modifier = modifier.clickable(onClick = onClick),
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        colors = ListItemDefaults.colors(
            containerColor = when {
                isDragging -> MaterialTheme.colorScheme.surfaceVariant
                isCurrent -> MaterialTheme.colorScheme.secondaryContainer
                else -> Color.Transparent
            }
        ),
        leadingContent = {
            CoverImage(track.uri, maxSizePx = 128, modifier = Modifier.size(48.dp), iconSize = 24.dp)
        },
        headlineContent = { Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Text(formatTime(track.durationMs), style = MaterialTheme.typography.bodySmall)
        }
    )
}

@Composable
private fun MiniPlayer(state: UiState, vm: PlayerViewModel, onClick: () -> Unit) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding()) {
            val progress = if (state.durationMs > 0) {
                (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
            } else 0f
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CoverImage(state.currentUri, maxSizePx = 128, modifier = Modifier.size(44.dp), iconSize = 22.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        state.currentTitle ?: "",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        state.currentArtist ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { vm.togglePlay() }) {
                    Icon(
                        if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Пуск/пауза"
                    )
                }
                IconButton(onClick = { vm.next() }) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Следующий")
                }
            }
        }
    }
}
