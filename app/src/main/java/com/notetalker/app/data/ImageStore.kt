package com.notetalker.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.notetalker.app.logging.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Copies picked images into app-private storage (downscaled) so notes keep working offline. */
@Singleton
class ImageStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val dir: File get() = File(context.filesDir, "images").apply { mkdirs() }

    suspend fun import(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxSide / sample > MAX_SIDE * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return@runCatching null
            val scale = MAX_SIDE.toFloat() / maxOf(bitmap.width, bitmap.height)
            val out = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt().coerceAtLeast(1),
                    (bitmap.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            } else bitmap
            val file = File(dir, "${UUID.randomUUID()}.jpg")
            file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            file.absolutePath
        }.onFailure { e ->
            AppLogger.e("ImageStore", "Image import failed", e)
        }.getOrNull()
    }

    /** Intrinsic size of a stored image, or null when unreadable. */
    fun sizeOf(path: String): Pair<Int, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    }

    /** Absolute path of a stored image by file name, or null when this device does not have it. */
    fun pathFor(name: String): String? {
        if (!SAFE_NAME.matches(name)) return null // never let synced data escape the images directory
        val file = File(dir, name)
        return if (file.isFile) file.absolutePath else null
    }

    /** Deletes stored images that no block references any more. */
    suspend fun cleanup(referenced: Set<String>) = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { if (it.absolutePath !in referenced) it.delete() }
    }

    private companion object {
        const val MAX_SIDE = 1600
        val SAFE_NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
    }
}
