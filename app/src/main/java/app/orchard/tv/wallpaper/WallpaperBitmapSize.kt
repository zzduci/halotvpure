package app.orchard.tv.wallpaper

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import kotlin.math.roundToInt

/** Backdrop textures can be scaled at draw time independently of text and the app grid. */
internal fun wallpaperBitmapSize(context: Context, w: Int, h: Int): Pair<Int, Int> {
    val edge = maxOf(w, h)
    if (edge <= 1920) return w to h
    val memory = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val lowRam = Build.VERSION.SDK_INT >= 19 && memory.isLowRamDevice
    if (!lowRam && memory.memoryClass > 192) return w to h
    val ratio = 1920.0 / edge
    return (w * ratio).roundToInt().coerceAtLeast(1) to (h * ratio).roundToInt().coerceAtLeast(1)
}
