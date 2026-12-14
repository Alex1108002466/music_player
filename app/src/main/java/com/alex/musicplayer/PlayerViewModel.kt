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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private var controller: MediaController? = null
    private var rawTracks: List<Track> = emptyList()
    private var scannedFolder: String? = null
    private var scannedRecursive: Boolean? = null
    private var folderName: String? = null
    private var firstEmission = true
    private var dragging = false
    private var movedDuringDrag = false

    // последнее воспроизведение (для продолжения с того же места)
    private var savedUri: String? = null
    private var savedPos = 0L
    private var settingsLoaded = false
    private var restored = false

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromController()
        }
    }

    init {
        connectController()
        startTicker()

        // страховка: даже если что-то зависнет, через 3 секунды интерфейс всё равно появится
        viewModelScope.launch {
            delay(3000)
            _ui.update { st -> st.copy(ready = true) }
        }

        viewModelScope.launch {
            store.settings.collect { s -> handleSettings(s) }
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
            tryRestore()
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
        // пока очередь не восстановлена, не затираем показанный сохранённый трек
        if (c.mediaItemCount == 0 && !restored) return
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

    // ---------- настройки, загрузка списка ----------

    private suspend fun handleSettings(s: AppSettings) {
        val app = getApplication<Application>()
        val first = firstEmission
        if (first) {
            firstEmission = false
            val last = store.lastPlayed()
            savedUri = last.first
            savedPos = last.second
            settingsLoaded = true
        }

        var cacheUsed = false
        val changed = first || s.folder != scannedFolder || s.recursive != scannedRecursive
        if (changed) {
            scannedFolder = s.folder
            scannedRecursive = s.recursive
            val folder = s.folder

            if (first && folder != null) {
                val cached = TrackCache.load(app, folder, s.recursive)
                if (cached != null) {
                    rawTracks = cached.tracks
                    folderName = cached.folderName
                    cacheUsed = true
                }
            }

            if (cacheUsed) {
                // мгновенно показываем сохранённый список и последний трек, обновляем в фоне
                publish(s)
                showSavedTrack()
                tryRestore()
                rescan(s, silent = true)
            } else {
                if (!first) {
                    rawTracks = emptyList()
                    _ui.update { st -> st.copy(tracks = emptyList()) }
                }
                rescan(s, silent = false)
            }
        }

        publish(s)
        if (first && !cacheUsed) showSavedTrack()
        applyModes(s)
        tryRestore()
        syncQueue()
    }

    private suspend fun rescan(s: AppSettings, silent: Boolean) {
        val folder = s.folder
        if (folder == null) {
            rawTracks = emptyList()
            folderName = null
            return
        }
        if (!silent) _ui.update { st -> st.copy(loading = true) }
        val uri = Uri.parse(folder)
        val app = getApplication<Application>()
        val name = withContext(Dispatchers.IO) { MusicScanner.folderName(app, uri) }
        val scanned = try {
            MusicScanner.scan(app, uri, s.recursive)
        } catch (_: Exception) {
            null
        }
        if (scanned != null) {
            rawTracks = scanned
            folderName = name
            TrackCache.save(app, folder, s.recursive, name, scanned)
        }
        _ui.update { st -> st.copy(loading = false) }
    }

    private fun arrange(tracks: List<Track>, s: AppSettings): List<Track> = when (s.sort) {
        "title" -> tracks.sortedBy { it.title.lowercase() }
        "date" -> tracks.sortedWith(compareByDescending<Track> { it.modified }.thenBy { it.fileName.lowercase() })
        "file" -> tracks.sortedBy { it.fileName.lowercase() }
        "number" -> sortByNumberBottomUp(tracks)
        else -> {
            val byUri = tracks.associateBy { it.uri }
            val saved = s.order.mapNotNull { byUri[it] }
            val savedSet = saved.map { it.uri }.toSet()
            // новые файлы (которых ещё нет в сохранённом порядке) — сверху, самые свежие первыми
            val fresh = tracks.filter { it.uri !in savedSet }.sortedByDescending { it.modified }
            fresh + saved
        }
    }

    private fun publish(s: AppSettings) {
        if (dragging) {
            // во время перетаскивания список не трогаем, чтобы он не дёргался
            _ui.update { st -> st.copy(settings = s, folderName = folderName, ready = true) }
            return
        }
        val arranged = arrange(rawTracks, s)
        _ui.update { st ->
            st.copy(tracks = arranged, settings = s, folderName = folderName, ready = true)
        }
    }

    // ---------- продолжение с места остановки ----------

    /** Показывает в мини-плеере последний трек сразу при запуске, ещё до подключения к плееру. */
    private fun showSavedTrack() {
        val uri = savedUri ?: return
        if (_ui.value.currentUri != null) return
        val c = controller
        if (c != null && c.mediaItemCount > 0) return
        val track = rawTracks.firstOrNull { it.uri == uri } ?: return
        _ui.update { st ->
            st.copy(
                currentUri = track.uri,
                currentTitle = track.title,
                currentArtist = track.artist,
                positionMs = savedPos,
                durationMs = track.durationMs,
                isPlaying = false
            )
        }
    }

    /** Загружает в плеер последний трек на сохранённой позиции (без автозапуска). */
    private fun tryRestore() {
        if (restored) return
        val c = controller ?: return
        if (!settingsLoaded) return
        if (c.mediaItemCount > 0) {
            // сервис уже играет — ничего не трогаем
            restored = true
            return
        }
        val uri = savedUri
        if (uri == null) {
            restored = true
            return
        }
        val tracks = queueTracks()
        if (tracks.isEmpty()) return
        restored = true
        val idx = tracks.indexOfFirst { it.uri == uri }
        if (idx < 0) return
        c.setMediaItems(tracks.map { toItem(it) }, idx, savedPos)
        c.prepare()
    }

    // ---------- очередь ----------

    /** Порядок воспроизведения: в режиме "снизу вверх" он обратный тому, что на экране. */
    private fun queueTracks(): List<Track> {
        val st = _ui.value
        return if (st.settings.bottomUp) st.tracks.asReversed() else st.tracks
    }

    /** Переводит номер строки на экране в номер в очереди плеера (и обратно). */
    private fun queueIndex(screenIndex: Int): Int =
        if (_ui.value.settings.bottomUp) _ui.value.tracks.lastIndex - screenIndex else screenIndex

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
        val tracks = queueTracks()
        if (queueMatches(c, tracks)) return
        val currentId = c.currentMediaItem?.mediaId
        val idx = tracks.indexOfFirst { it.uri == currentId }
        if (idx < 0) return
        c.setMediaItems(tracks.map { toItem(it) }, idx, c.currentPosition)
    }

    // ---------- управление воспроизведением ----------

    fun playTrack(index: Int) {
        val c = controller ?: return
        val tracks = queueTracks()
        if (index !in tracks.indices) return
        val start = queueIndex(index)
        restored = true
        if (queueMatches(c, tracks)) {
            c.seekTo(start, 0L)
        } else {
            c.setMediaItems(tracks.map { toItem(it) }, start, 0L)
        }
        c.prepare()
        c.play()
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            tryRestore()
            if (c.mediaItemCount > 0) {
                c.play()
            } else if (_ui.value.tracks.isNotEmpty()) {
                playTrack(queueIndex(0))
            }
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
            if (c.mediaItemCount == list.size) c.moveMediaItem(queueIndex(from), queueIndex(to))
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
            rescan(s, silent = false)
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

    fun setSort(v: String) = edit {
        it[Keys.SORT] = v
        // после ручной перестановки направление сохраняется, меняется только при выборе сортировки
        if (v != "custom") it[Keys.BOTTOM_UP] = v == "number"
    }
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
