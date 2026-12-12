package com.alex.musicplayer

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Фоновый сервис: музыка играет при свернутом приложении, есть уведомление с кнопками и обложкой. */
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    // отдельный scope: короткие записи позиции должны завершиться даже при остановке сервиса
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var store: SettingsStore

    override fun onCreate() {
        super.onCreate()
        store = SettingsStore(applicationContext)

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                attachArtwork(player, mediaItem)
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    saveProgress(player)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                saveProgress(player)
            }
        })

        // пока играет — раз в 5 секунд запоминаем позицию
        scope.launch {
            while (true) {
                delay(5000)
                if (player.isPlaying) saveProgress(player)
            }
        }

        session = MediaSession.Builder(this, player).build()
    }

    /** Запоминаем текущий трек и позицию, чтобы продолжить с того же места после закрытия. */
    private fun saveProgress(player: Player) {
        val id = player.currentMediaItem?.mediaId
        if (id.isNullOrEmpty()) return
        val position = player.currentPosition.coerceAtLeast(0L)
        saveScope.launch {
            try {
                store.saveLastPlayed(id, position)
            } catch (_: Exception) {
            }
        }
    }

    /** Подгружаем обложку текущего трека для уведомления (воспроизведение при этом не прерывается). */
    private fun attachArtwork(player: Player, item: MediaItem?) {
        if (item == null || item.mediaMetadata.artworkData != null) return
        val id = item.mediaId
        if (id.isEmpty()) return
        scope.launch {
            val bytes = ArtLoader.jpeg(applicationContext, id, 512) ?: return@launch
            val current = player.currentMediaItem
            if (current == null || current.mediaId != id) return@launch
            val meta = current.mediaMetadata.buildUpon()
                .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
            player.replaceMediaItem(
                player.currentMediaItemIndex,
                current.buildUpon().setMediaMetadata(meta).build()
            )
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player != null) saveProgress(player)
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        session?.player?.let { saveProgress(it) }
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
