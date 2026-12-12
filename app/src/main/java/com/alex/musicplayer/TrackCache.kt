package com.alex.musicplayer

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Кэш списка треков: при запуске список показывается мгновенно, а актуальные данные подгружаются в фоне. */
object TrackCache {

    private const val FILE = "tracks.cache"

    class Cached(val folderName: String?, val tracks: List<Track>)

    suspend fun save(
        context: Context,
        folder: String,
        recursive: Boolean,
        folderName: String?,
        tracks: List<Track>
    ) = withContext(Dispatchers.IO) {
        try {
            val sb = StringBuilder()
            sb.append(clean(folder)).append('\t')
                .append(recursive).append('\t')
                .append(clean(folderName ?: "")).append('\n')
            for (t in tracks) {
                sb.append(clean(t.uri)).append('\t')
                    .append(clean(t.title)).append('\t')
                    .append(clean(t.artist)).append('\t')
                    .append(t.durationMs).append('\t')
                    .append(clean(t.fileName)).append('\t')
                    .append(t.modified).append('\n')
            }
            File(context.filesDir, FILE).writeText(sb.toString())
        } catch (_: Exception) {
        }
    }

    suspend fun load(context: Context, folder: String, recursive: Boolean): Cached? =
        withContext(Dispatchers.IO) {
            try {
                val file = File(context.filesDir, FILE)
                if (!file.exists()) return@withContext null
                val lines = file.readLines()
                if (lines.isEmpty()) return@withContext null
                val head = lines[0].split('\t')
                if (head.size < 3 || head[0] != folder || head[1] != recursive.toString()) {
                    return@withContext null
                }
                val tracks = lines.drop(1).mapNotNull { line ->
                    val f = line.split('\t')
                    if (f.size < 6) {
                        null
                    } else {
                        Track(
                            uri = f[0],
                            title = f[1],
                            artist = f[2],
                            durationMs = f[3].toLongOrNull() ?: 0L,
                            fileName = f[4],
                            modified = f[5].toLongOrNull() ?: 0L
                        )
                    }
                }
                Cached(head[2].ifEmpty { null }, tracks)
            } catch (_: Exception) {
                null
            }
        }

    private fun clean(s: String): String = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')
}
