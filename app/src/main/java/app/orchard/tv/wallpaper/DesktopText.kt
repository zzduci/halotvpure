package app.orchard.tv.wallpaper

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.pow

/** Read a few pixels of the already decoded poster. Never attach a sampler to a video frame loop. */
internal object DesktopText {
    const val AUTO = 3

    fun ink(mode: Int, wallpaper: Int? = null): Int = when (mode) {
        1 -> 0xFF252A30.toInt()
        2 -> Color.BLACK
        AUTO -> wallpaper?.let(::tintedContrast) ?: Color.WHITE
        else -> Color.WHITE
    }

    fun sample(picture: Bitmap?, anchor: Int): Int? {
        if (picture == null || picture.isRecycled) return null
        val center = when (anchor) {
            1 -> 0.77f
            2 -> 0.50f
            else -> 0.19f
        }
        val centerY = when (anchor) {
            1 -> 0.37f
            3 -> 0.08f
            else -> 0.27f
        }
        return runCatching { average(picture, center, centerY, 0.08f, 0.07f) }.getOrNull()
    }

    /** Use the painted edge of a tile so a white logo does not wash out Follow App. */
    fun appColor(tile: Bitmap?): Int? {
        if (tile == null || tile.isRecycled) return null
        return runCatching { average(tile, 0.50f, 0.20f, 0.34f, 0.04f) }.getOrNull()
    }

    private fun average(bitmap: Bitmap, x: Float, y: Float, dx: Float, dy: Float): Int {
        var red = 0
        var green = 0
        var blue = 0
        for (col in -1..1) for (row in -1..1) {
            val pixel = bitmap.getPixel(
                ((x + col * dx).coerceIn(0f, 1f) * (bitmap.width - 1)).toInt(),
                ((y + row * dy).coerceIn(0f, 1f) * (bitmap.height - 1)).toInt(),
            )
            val alpha = Color.alpha(pixel)
            red += Color.red(pixel) * alpha
            green += Color.green(pixel) * alpha
            blue += Color.blue(pixel) * alpha
        }
        val weight = 9 * 255
        return Color.rgb(red / weight, green / weight, blue / weight)
    }

    fun tint(color: Int, remaining: Float, base: Int): Int {
        fun channel(value: Int) = (base + (value - base) * remaining).toInt().coerceIn(0, 255)
        return Color.rgb(channel(Color.red(color)), channel(Color.green(color)), channel(Color.blue(color)))
    }

    private fun tintedContrast(background: Int): Int {
        val light = tint(background, 0.20f, 255)
        val dark = tint(background, 0.23f, 0)
        val surface = luminance(background)
        val lightRatio = (luminance(light) + 0.05) / (surface + 0.05)
        val darkRatio = (surface + 0.05) / (luminance(dark) + 0.05)
        return when {
            lightRatio >= 4.5 && lightRatio >= darkRatio -> light
            darkRatio >= 4.5 -> dark
            surface < 0.179 -> Color.WHITE
            else -> Color.BLACK
        }
    }

    fun light(color: Int) = luminance(color) > 0.5

    private fun luminance(color: Int): Double {
        fun linear(channel: Int): Double {
            val s = channel / 255.0
            return if (s <= 0.04045) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linear(Color.red(color)) + 0.7152 * linear(Color.green(color)) +
            0.0722 * linear(Color.blue(color))
    }
}
