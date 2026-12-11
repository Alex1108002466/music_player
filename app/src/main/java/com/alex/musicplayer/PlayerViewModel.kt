package com.alex.musicplayer

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.MutablePreferences
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private var controller: MediaController? = null
    private var rawTracks: List<Track> = emptyList()
    private var scannedFolder: String? = null
    private var scannedRecursive: Boolean? = null
    private var folderName: String? = null
    private var dragging = false
    private var movedDuringDrag = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromController()
        }
    }

    init {
        connectController()
        startTicker()

        viewModelScope.launch {
            store.settings.collect { s ->
                if (s.folder != scannedFolder || s.recursive != scannedRecursive) {
                    scannedFolder = s.folder
                    scannedRecursive = s.recursive
                    rescan(s)
                }
                publish(s)
                applyModes(s)
                syncQueue()
            }
        }
    }

    // ---------- подключение к сервису воспроизведения ----------

    private fun connectController() {
        val app = getApplication<Application>()
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            val c = future.get()
            controller = c
            c.addListener(listener)
            applyModes(_ui.value.settings)
            syncFromController()
            syncQueue()
        }, ContextCompat.getMainExecutor(app))
    }

    private fun startTicker() {
        viewModelScope.launch {
            while (true) {
                delay(500)
                val c = controller
                if (c != null && c.isPlaying) {
                    val pos = c.currentPosition.coerceAtLeast(0L)
                    _ui.update { st -> st.copy(positionMs = pos) }
                }
            }
        }
    }

    private fun syncFromController() {
        val c = controller ?: return
        val uri = c.currentMediaItem?.mediaId?.takeIf { id -> id.isNotEmpty() }
        val title = c.mediaMetadata.title?.toString()
        val artist = c.mediaMetadata.artist?.toString()
        val pos = c.currentPosition.coerceAtLeast(0L)
        val dur = if (c.duration == C.TIME_UNSET) 0L else c.duration
        val playing = c.isPlaying
        _ui.update { st ->
            st.copy(
                currentUri = uri,
                currentTitle = title,
                currentArtist = artist,
                isPlaying = playing,
                positionMs = pos,
                durationMs = dur
            )
        }
    }

    private fun applyModes(s: AppSettings) {
        val c = controller ?: return
        if (c.shuffleModeEnabled != s.shuffle) c.shuffleModeEnabled = s.shuffle
        if (c.repeatMode != s.repeat) c.repeatMode = s.repeat
    }

    // ---------- список композиций ----------

    private suspend fun rescan(s: AppSettings) {
        val folder = s.folder
        if (folder == null) {
            rawTracks = emptyList()
            folderName = null
            return
        }
        _ui.update { st -> st.copy(loading = true) }
        val uri = Uri.parse(folder)
        val app = getApplication<Application>()
        folderName = MusicScanner.folderName(app, uri)
        rawTracks = try {
            MusicScanner.scan(app, uri, s.recursive)
        } catch (_: Exception) {
            emptyList()
        }
        _ui.update { st -> st.copy(loading = false) }
    }

    private fun arrange(tracks: List<Track>, s: AppSettings): List<Track> = when (s.sort) {
        "title" -> tracks.sortedBy { it.title.lowercase() }
        "artist" -> tracks.sortedWith(compareBy<Track>({ it.artist.lowercase() }, { it.title.lowercase() }))
        "file" -> tracks.sortedBy { it.fileName.lowercase() }
        else -> {
            val byUri = tracks.associateBy { it.uri }
            val saved = s.order.mapNotNull { byUri[it] }
            val savedSet = saved.map { it.uri }.toSet()
            val rest = tracks.filter { it.uri !in savedSet }.sortedBy { it.fileName.lowercase() }
            saved + rest
        }
    }

    private fun publish(s: AppSettings) {
        if (dragging) {
            // во время перетаскивания список не трогаем, чтобы он не дёргался
            _ui.update { st -> st.copy(settings = s, folderName = folderName) }
            return
        }
        val arranged = arrange(rawTracks, s)
        _ui.update { st -> st.copy(tracks = arranged, settings = s, folderName = folderName) }
    }

    private fun toItem(t: Track): MediaItem =
        MediaItem.Builder()
            .setMediaId(t.uri)
            .setUri(t.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(t.artist)
                    .build()
            )
            .build()

    private fun queueMatches(c: MediaController, tracks: List<Track>): Boolean {
        val n = c.mediaItemCount
        if (n != tracks.size) return false
        for (i in 0 until n) {
            if (c.getMediaItemAt(i).mediaId != tracks[i].uri) return false
        }
        return true
    }

    /** Если порядок/состав списка изменился, а очередь плеера уже загружена — обновляем её, не теряя текущий трек. */
    private fun syncQueue() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val tracks = _ui.value.tracks
        if (queueMatches(c, tracks)) return
        val currentId = c.currentMediaItem?.mediaId
        val idx = tracks.indexOfFirst { it.uri == currentId }
        if (idx < 0) return
        c.setMediaItems(tracks.map { toItem(it) }, idx, c.currentPosition)
    }

    // ---------- управление воспроизведением ----------

    fun playTrack(index: Int) {
        val c = controller ?: return
        val tracks = _ui.value.tracks
        if (index !in tracks.indices) return
        if (queueMatches(c, tracks)) {
            c.seekTo(index, 0L)
        } else {
            c.setMediaItems(tracks.map { toItem(it) }, index, 0L)
        }
        c.prepare()
        c.play()
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            if (_ui.value.tracks.isNotEmpty()) playTrack(0)
            return
        }
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        val c = controller ?: return
        if (c.currentPosition > 3000) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        _ui.update { st -> st.copy(positionMs = ms) }
    }

    // ---------- порядок и настройки ----------

    fun startDrag() {
        dragging = true
        movedDuringDrag = false
    }

    /** Меняет местами в списке и в очереди плеера; сохраняется порядок только по окончании перетаскивания. */
    fun move(from: Int, to: Int) {
        val list = _ui.value.tracks.toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        val item = list.removeAt(from)
        list.add(to, item)
        controller?.let { c ->
            if (c.mediaItemCount == list.size) c.moveMediaItem(from, to)
        }
        movedDuringDrag = true
        _ui.update { st -> st.copy(tracks = list) }
    }

    fun finishDrag() {
        dragging = false
        if (!movedDuringDrag) return
        movedDuringDrag = false
        val order = _ui.value.tracks.joinToString("\n") { it.uri }
        edit {
            it[Keys.ORDER] = order
            it[Keys.SORT] = "custom"
        }
    }

    fun setFolder(uri: Uri) {
        val app = getApplication<Application>()
        try {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        edit {
            it[Keys.FOLDER] = uri.toString()
            it[Keys.ORDER] = ""
        }
    }

    fun rescanNow() {
        viewModelScope.launch {
            val s = _ui.value.settings
            rescan(s)
            publish(s)
            syncQueue()
        }
    }

    fun toggleShuffle() {
        val v = !_ui.value.settings.shuffle
        edit { it[Keys.SHUFFLE] = v }
    }

    fun cycleRepeat() {
        val next = when (_ui.value.settings.repeat) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        edit { it[Keys.REPEAT] = next }
    }

    fun setSort(v: String) = edit { it[Keys.SORT] = v }
    fun setTheme(v: String) = edit { it[Keys.THEME] = v }
    fun setRecursive(v: Boolean) = edit { it[Keys.RECURSIVE] = v }

    private fun edit(block: (MutablePreferences) -> Unit) {
        viewModelScope.launch { store.update(block) }
    }

    override fun onCleared() {
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        super.onCleared()
    }
}
