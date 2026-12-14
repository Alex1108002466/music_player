package com.alex.musicplayer

import androidx.media3.common.Player

data class Track(
    val uri: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val fileName: String,
    val modified: Long = 0L
)

data class AppSettings(
    val folder: String? = null,
    val order: List<String> = emptyList(),
    val theme: String = "system",   // system | light | dark
    val recursive: Boolean = true,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val bottomUp: Boolean = false,  // играть список снизу вверх
    val sort: String = "custom"     // custom | title | date | file | number
)

data class UiState(
    val ready: Boolean = false,
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = false,
    val folderName: String? = null,
    val settings: AppSettings = AppSettings(),
    val currentUri: String? = null,
    val currentTitle: String? = null,
    val currentArtist: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
