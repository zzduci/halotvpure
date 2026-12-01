package app.orchard.tv.wallpaper

import android.graphics.BitmapFactory
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile

internal object DailyImage {
    private const val MAX_PHOTO = 32 * 1024 * 1024

    // Some camera/CDN JPEGs carry alignment padding after EOI. Only accept a bounded run
    // of zeroes or ASCII whitespace, never an arbitrary earlier marker in the image data.
    private fun complete(file: RandomAccessFile): Boolean {
        if (file.readUnsignedShort() != 0xffd8) return false
        val length = file.length()
        file.seek(length - 2)
        if (file.readUnsignedShort() == 0xffd9) return true
        val tail = ByteArray(minOf(length, 4098L).toInt())
        file.seek(length - tail.size)
        file.readFully(tail)
        var i = tail.lastIndex
        while (i > 0) {
            when (tail[i].toInt()) {
                0, 9, 10, 13, 32 -> i--
                else -> break
            }
        }
        return i > 0 && tail[i] == 0xd9.toByte() && tail[i - 1] == 0xff.toByte()
    }

    fun valid(file: File): Boolean {
        if (!file.isFile || file.length() !in 4L..MAX_PHOTO.toLong()) return false
        return runCatching {
            val complete = RandomAccessFile(file, "r").use(::complete)
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (complete) BitmapFactory.decodeFile(file.path, size)
            complete && size.outWidth in 1..16384 && size.outHeight in 1..16384 && size.outMimeType == "image/jpeg"
        }.getOrDefault(false)
    }

    fun save(path: String, target: File) {
        val staged = File.createTempFile("bing-", ".part", target.parentFile)
        try {
            staged.outputStream().use { stream -> transfer(path, MAX_PHOTO, stream); stream.fd.sync() }
            if (!valid(staged)) throw IOException("Invalid Bing photo")
            if (!staged.renameTo(target)) throw IOException("Could not publish Bing photo")
        } finally { staged.delete() }
    }

    fun bytes(path: String, limit: Int): ByteArray =
        ByteArrayOutputStream().apply { transfer(path, limit, this) }.toByteArray()

    private fun transfer(path: String, limit: Int, output: OutputStream) {
        if (!path.startsWith("/") || path.startsWith("//")) throw IOException("Invalid Bing path")
        val address = "https://cn.bing.com$path"
        val c = app.orchard.tv.system.CompatibleHttp.open(address)
        try {
            c.instanceFollowRedirects = false
            if (c.responseCode != 200 || c.contentLength > limit) throw IOException("Invalid Bing response")
            val start = SystemClock.elapsedRealtime()
            var length = 0L
            c.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    length += n
                    if (length > limit || SystemClock.elapsedRealtime() - start > 120_000)
                        throw IOException("Bing download limit exceeded")
                    output.write(buffer, 0, n)
                }
            }
            if (c.contentLength >= 0 && c.contentEncoding.isNullOrEmpty() && length != c.contentLength.toLong())
                throw IOException("Incomplete Bing response")
        } finally { c.disconnect() }
    }
}
