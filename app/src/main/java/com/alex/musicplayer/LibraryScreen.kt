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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Состояние перетаскивания трека в списке. */
private class ReorderState {
    var draggingKey by mutableStateOf<String?>(null)
    var fingerY by mutableFloatStateOf(0f)
    var startY = 0f
    var grabOffset = 0f   // где внутри строки её взяли пальцем
    var itemHeight = 0
    var pendingIndex = -1 // ждём, пока список перерисуется после перестановки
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

    // Один шаг перетаскивания: ставим трек на место строки, над которой он сейчас находится.
    val step: () -> Unit = step@{
        val key = reorder.draggingKey ?: return@step
        val info = listState.layoutInfo
        val items = info.visibleItemsInfo
        if (items.isEmpty()) return@step

        if (reorder.pendingIndex != -1) {
            val moved = items.firstOrNull { it.index == reorder.pendingIndex }
            if (moved != null && moved.key != key) return@step
            reorder.pendingIndex = -1
        }

        // палец может уйти за пределы списка - тогда берём крайнюю строку
        val center = (reorder.fingerY - reorder.grabOffset + reorder.itemHeight / 2f)
            .coerceIn(0f, (info.viewportSize.height - 1).coerceAtLeast(0).toFloat())
        val target = items.firstOrNull { center >= it.offset && center < it.offset + it.size }
            ?: if (center < items.first().offset) items.first() else items.last()
        if (target.key == key) return@step

        val tracks = vm.ui.value.tracks
        val from = tracks.indexOfFirst { it.uri == key }
        val to = tracks.indexOfFirst { it.uri == target.key }
        if (from < 0 || to < 0) return@step

        reorder.pendingIndex = to
        // не даём списку "прыгнуть" вслед за переставленной верхней строкой
        listState.requestScrollToItem(
            listState.firstVisibleItemIndex,
            listState.firstVisibleItemScrollOffset
        )
        vm.move(from, to)
    }

    val endDrag: () -> Unit = {
        if (reorder.draggingKey != null) {
            step()
            reorder.draggingKey = null
            reorder.pendingIndex = -1
            vm.finishDrag()
        }
    }

    // Автопрокрутка, пока палец у верхнего/нижнего края (или за ним). Чем ближе к краю, тем быстрее.
    val density = LocalDensity.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    LaunchedEffect(reorder.draggingKey) {
        if (reorder.draggingKey == null) return@LaunchedEffect
        val edge = with(density) { 96.dp.toPx() }
        val maxSpeed = with(density) { 1500.dp.toPx() } // пикселей в секунду
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val seconds = ((now - last) / 1_000_000_000f).coerceAtMost(0.05f)
            last = now

            val height = listState.layoutInfo.viewportSize.height
            val y = reorder.fingerY
            // прокручиваем, только если палец действительно тянут в эту сторону
            val strength = when {
                y < edge && y < reorder.startY - touchSlop ->
                    -((edge - y) / edge).coerceIn(0.1f, 1f)
                y > height - edge && y > reorder.startY + touchSlop ->
                    ((y - (height - edge)) / edge).coerceIn(0.1f, 1f)
                else -> 0f
            }
            if (strength != 0f) listState.dispatchRawDelta(strength * maxSpeed * seconds)
            step()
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
                else -> {
                    LazyColumn(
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
                                            reorder.fingerY = offset.y
                                            reorder.startY = offset.y
                                            reorder.grabOffset = offset.y - item.offset
                                            reorder.itemHeight = item.size
                                            reorder.pendingIndex = -1
                                            reorder.draggingKey = key
                                            vm.startDrag()
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        if (reorder.draggingKey != null) reorder.fingerY += amount.y
                                    },
                                    onDragEnd = { endDrag() },
                                    onDragCancel = { endDrag() }
                                )
                            }
                    ) {
                        itemsIndexed(state.tracks, key = { _, t -> t.uri }) { index, track ->
                            TrackRow(
                                // на месте перетаскиваемого трека оставляем пустой промежуток
                                modifier = if (track.uri == reorder.draggingKey) {
                                    Modifier.alpha(0f)
                                } else {
                                    Modifier.animateItem()
                                },
                                track = track,
                                isCurrent = track.uri == state.currentUri,
                                isDragging = false,
                                onClick = { vm.playTrack(index) }
                            )
                        }
                    }

                    // Копия строки, которая следует за пальцем и не зависит от прокрутки списка.
                    val dragged = state.tracks.firstOrNull { it.uri == reorder.draggingKey }
                    if (dragged != null) {
                        TrackRow(
                            modifier = Modifier.offset {
                                val maxTop = (listState.layoutInfo.viewportSize.height - reorder.itemHeight)
                                    .coerceAtLeast(0)
                                val top = (reorder.fingerY - reorder.grabOffset).roundToInt()
                                IntOffset(0, top.coerceIn(0, maxTop))
                            },
                            track = dragged,
                            isCurrent = dragged.uri == state.currentUri,
                            isDragging = true,
                            onClick = {}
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
