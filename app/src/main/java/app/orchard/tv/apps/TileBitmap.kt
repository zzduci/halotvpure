package app.orchard.tv.apps

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Keep the focused tile sharp without decoding a source picture at poster resolution. */
internal fun tileSample(width: Int, height: Int, target: Int): Int {
    val edge = maxOf(width, height)
    var sample = 1
    while (edge / 2 / sample >= target.coerceAtLeast(1)) sample *= 2
    return sample
}

internal fun decodeTileFile(file: File): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    options.inSampleSize = tileSample(options.outWidth, options.outHeight, TileArtFactory.W)
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeFile(file.path, options)
}
