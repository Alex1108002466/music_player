package com.alex.musicplayer

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object MusicScanner {

    private val audioExtensions = setOf("mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "wma")

    suspend fun scan(context: Context, treeUri: Uri, recursive: Boolean): List<Track> =
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
            val result = mutableListOf<Track>()

            fun walk(dir: DocumentFile) {
                for (file in dir.listFiles()) {
                    if (file.isDirectory) {
                        if (recursive) walk(file)
                    } else if (isAudio(file)) {
                        result.add(readTrack(context, file))
                    }
                }
            }
            walk(root)
            result
        }

    fun folderName(context: Context, treeUri: Uri): String? =
        DocumentFile.fromTreeUri(context, treeUri)?.name

    private fun isAudio(file: DocumentFile): Boolean {
        val type = file.type ?: ""
        if (type.startsWith("audio/")) return true
        val ext = (file.name ?: "").substringAfterLast('.', "").lowercase()
        return audioExtensions.contains(ext)
    }

    private fun readTrack(context: Context, file: DocumentFile): Track {
        val fileName = file.name ?: "Без названия"
        var title: String? = null
        var artist: String? = null
        var duration = 0L
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, file.uri)
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            // файл без тегов или нечитаемый — используем имя файла
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
        return Track(
            uri = file.uri.toString(),
            title = if (title.isNullOrBlank()) fileName.substringBeforeLast('.') else title,
            artist = if (artist.isNullOrBlank()) "Неизвестный исполнитель" else artist,
            durationMs = duration,
            fileName = fileName,
            modified = file.lastModified()
        )
    }
}
