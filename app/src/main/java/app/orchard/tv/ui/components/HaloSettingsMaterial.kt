package app.orchard.tv.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity

/** Settings surfaces use a small static texture and flat row materials on every edition. */
internal object HaloSettingsMaterial {
    val surface = 0x602F4B70
    val divider = 0x4D87A5C5
    val chip = 0x283F6083
    val selected = 0x705E7695
    val navSelected = 0x99264569.toInt()
    val focus = 0xFF18527D.toInt()
    val accent = 0xFF38DEFF.toInt()
    val light = Color.rgb(244, 248, 255)

    val backdrop: Bitmap by lazy {
        Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).also { bitmap ->
            Canvas(bitmap).apply {
                drawColor(0xFF101F37.toInt())
                val paint = Paint()
                fun lightAt(x: Float, y: Float, radius: Float, color: Int) {
                    paint.shader = RadialGradient(x, y, radius, color, color and 0x00FFFFFF, Shader.TileMode.CLAMP)
                    drawPaint(paint)
                }
                lightAt(58f, -4f, 66f, 0xFF204675.toInt())
                lightAt(151f, 76f, 96f, 0xBF1B3967.toInt())
            }
        }
    }

    fun background(context: Context) = BitmapDrawable(context.resources, backdrop).apply {
        gravity = Gravity.FILL
        setFilterBitmap(true)
    }

    fun panel(radius: Float) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1D3555.toInt(), 0xFF10223A.toInt()),
    ).apply { cornerRadius = radius }
}
