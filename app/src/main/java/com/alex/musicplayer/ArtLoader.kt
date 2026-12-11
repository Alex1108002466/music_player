package com.alex.musicplayer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Collections

/** Достаёт обложку, встроенную в аудиофайл, и кэширует её. */
object ArtLoader {

    private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val missing: MutableSet<String> = Collections.synchronizedSet(HashSet<String>())

    suspend fun load(context: Context, uri: String, maxSize: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            val key = "$uri#$maxSize"
            val cached = cache.get(key)
            if (cached != null) return@withContext cached
            if (missing.contains(key)) return@withContext null
            val data = readBytes(context, uri)
            val bitmap = if (data != null) decode(data, maxSize) else null
            if (bitmap != null) cache.put(key, bitmap) else missing.add(key)
            bitmap
        }

    /** Обложка в виде JPEG — для уведомления и экрана блокировки. */
    suspend fun jpeg(context: Context, uri: String, maxSize: Int): ByteArray? =
        withContext(Dispatchers.IO) {
            val bitmap = load(context, uri, maxSize) ?: return@withContext null
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }

    private fun readBytes(context: Context, uri: String): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(uri))
            retriever.embeddedPicture
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun decode(data: ByteArray, maxSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (largest / (sample * 2) >= maxSize) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(data, 0, data.size, options)
    }
}
