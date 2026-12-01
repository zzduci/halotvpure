package app.orchard.tv.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.InputStream

/** Local profile photo. Store only the small square crop, never the original photo or its metadata. */
internal object DesktopAvatar {
    const val MAX_BYTES = 8L * 1024 * 1024
    private const val SIDE = 192

    fun file(context: Context) = File(context.filesDir, "desktop-avatar.png")

    @Volatile
    var bitmap: Bitmap? = null
        private set

    private var loadedFile: File? = null

    @Synchronized
    fun ensureLoaded(context: Context) {
        if (loadedFile != file(context)) load(context)
    }

    @Synchronized
    fun load(context: Context) {
        val stored = file(context)
        loadedFile = stored
        if (!stored.isFile || stored.length() !in 1..MAX_BYTES) { bitmap = null; return }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(stored.path, bounds)
        bitmap = if (bounds.outWidth == SIDE && bounds.outHeight == SIDE) BitmapFactory.decodeFile(stored.path) else null
    }

    fun import(context: Context, input: InputStream, length: Long?): Boolean {
        if (length != null && length !in 1..MAX_BYTES) return false
        val temp = File.createTempFile("avatar-", ".part", context.cacheDir)
        try {
            var received = 0L
            temp.outputStream().use { output ->
                val buffer = ByteArray(8192)
                while (length == null || received < length) {
                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), (length ?: MAX_BYTES + 1) - received).toInt())
                    if (count < 0) break
                    received += count
                    if (received > MAX_BYTES) return false
                    output.write(buffer, 0, count)
                }
            }
            if (received == 0L || (length != null && received != length)) return false
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.path, bounds)
            if (bounds.outWidth !in 1..16000 || bounds.outHeight !in 1..16000 ||
                bounds.outWidth.toLong() * bounds.outHeight > 64_000_000L) return false
            val cropped = Images.decodeCover(temp, SIDE, SIDE) ?: return false
            synchronized(this) {
                try {
                    if (!file(context).replaceWithOutput { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) }) {
                        cropped.recycle()
                        return false
                    }
                    loadedFile = file(context)
                    bitmap = cropped
                } catch (failure: Exception) {
                    cropped.recycle()
                    throw failure
                }
            }
            return true
        } finally {
            temp.delete()
        }
    }

    @Synchronized
    fun remove(context: Context): Boolean {
        val stored = file(context)
        if (stored.exists() && !stored.delete()) return false
        loadedFile = stored
        bitmap = null
        return true
    }
}

internal const val HOME_GREETING_LIMIT = 120

internal fun homeGreetingText(value: String): String =
    value.replace('\n', ' ').replace('\r', ' ').trim().take(HOME_GREETING_LIMIT)
        .dropLastWhile { Character.isHighSurrogate(it) }
