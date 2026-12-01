package app.orchard.tv.lite

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.Formatter
import android.view.View
import java.util.Calendar

/** Halo's home header, drawn once per minute in a single lightweight View. */
class HaloClockView(context: Context) : View(context) {
    var large = true
    var essentialsOnly = false
        set(value) { if (field != value) { field = value; requestLayout(); invalidate() } }
    var ink = DesktopText.ink(LiteSettings.desktopTextColor)
        set(value) { if (field != value) { field = value; lightInk = DesktopText.light(value); invalidate() } }
    private var lightInk = DesktopText.light(ink)
    var sizeMode = 0
        set(value) { field = value.coerceIn(0, 2); requestLayout(); invalidate() }
    var alignEnd = false
        set(value) { field = value; invalidate() }
    var alignCenter = false
        set(value) { field = value; invalidate() }
    var compactStatus = false
        set(value) { field = value; requestLayout(); invalidate() }
    var weather: WeatherLine? = null
        set(value) {
            val layoutChanged = compactStatus && ((field == null) != (value == null))
            field = value
            if (layoutChanged) requestLayout()
            invalidate()
        }

    private var time = ""
    private var date = ""
    private var greeting = ""
    private var lunar: String? = null
    private var capacity = ""
    private var backgroundReading = ""
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val outfit: Typeface? by lazy { runCatching { Typeface.createFromAsset(context.assets, "outfit.ttf") }.getOrNull() }
    private val headerFaces = HashMap<Int, Typeface>()
    private fun headerFont(weight: Int): Typeface = headerFaces.getOrPut(weight) {
        if (Build.VERSION.SDK_INT >= 26) runCatching {
            Typeface.Builder(context.assets, "outfit.ttf")
                .setFontVariationSettings("'wght' $weight").build()
        }.getOrNull() ?: Ui.font(weight)
        else if (weight <= 300) outfit ?: Ui.font(weight) else Ui.font(weight)
    }
    private val icon = Paint(Paint.FILTER_BITMAP_FLAG)
    private val avatarPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val avatarMatrix = Matrix()
    private var lastAvatar: Bitmap? = null
    private var avatarShader: BitmapShader? = null

    private val greetingExtra: Float
        get() = when {
            essentialsOnly -> 0f
            DesktopAvatar.bitmap != null -> if (compactStatus) 26f else 8f
            compactStatus && LiteSettings.useCustomGreeting && LiteSettings.showHomeGreeting -> 20f
            else -> 0f
        }
    private data class DigitsStyle(val time: String, val size: Float, val color: Int, val font: Typeface)
    private var digitsStyle: DigitsStyle? = null
    private var digitsBitmap: Bitmap? = null
    private val scale get() = when (sizeMode) { 1 -> 1.2f; 2 -> 1.4f; else -> 1f }
    fun refresh() {
        val now = Calendar.getInstance()
        time = timeText(context, now.timeInMillis)
        date = dateText(now.timeInMillis)
        lunar = Lunar.text(now)
        greeting = if (LiteSettings.useCustomGreeting) LiteSettings.customGreeting else context.getString(when (now.get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> R.string.home_good_morning
            in 12..16 -> R.string.home_good_afternoon
            in 17..21 -> R.string.home_good_evening
            else -> R.string.home_good_night
        })
        invalidate()
    }

    fun updateCapacity(value: String) {
        val reading = if (value.isEmpty()) "" else context.getString(R.string.home_background_memory,
            BackgroundMemory.lastBytes?.let { Formatter.formatShortFileSize(context, it) } ?: context.getString(R.string.home_memory_pending))
        if (capacity != value || reading != backgroundReading) {
            capacity = value
            backgroundReading = reading
            invalidate()
        }
    }

    companion object {
        fun readCapacity(context: Context): String = if (LiteSettings.showDeviceCapacity) runCatching {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            val fs = StatFs(Environment.getDataDirectory().path)
            val storage = if (Build.VERSION.SDK_INT >= 18) fs.availableBytes else fs.availableBlocks.toLong() * fs.blockSize
            context.getString(R.string.home_device_capacity,
                Formatter.formatShortFileSize(context, memory.availMem),
                Formatter.formatShortFileSize(context, storage))
        }.getOrDefault("") else ""
    }

    override fun hasOverlappingRendering() = false

    internal val preferredWidth get() = minOf((Ui.screenW - Ui.pxi(112f)).coerceAtLeast(1),
        Ui.pxi((if (compactStatus) 680f else 450f) * scale))
    internal val preferredHeight get() = Ui.pxi((if (compactStatus) (if (LiteSettings.showDeviceCapacity) 72f else 40f) + (if (LiteSettings.showWeather && weather != null) 21f else 0f) else 166f + greetingExtra) * scale)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(preferredWidth, preferredHeight)
    }

    private fun style(size: Float, weight: Int, alpha: Int = 255) {
        text.textSize = Ui.px(size * scale)
        text.typeface = headerFont(if (sizeMode == 2) 700 else weight)
        text.color = (ink and 0x00FFFFFF) or (alpha shl 24)
        if (lightInk) text.setShadowLayer(Ui.px(6f), 0f, Ui.px(1f), 0x69000000) else text.clearShadowLayer()
    }

    private fun start(width: Float): Float = when {
        alignEnd -> this.width - width - Ui.px(2f)
        alignCenter -> (this.width - width) / 2f
        else -> 0f
    }

    private fun label(canvas: Canvas, value: String, size: Float, weight: Int, y: Float,
                      alpha: Int = 255) {
        style(size, weight, alpha)
        canvas.drawText(value, start(text.measureText(value)), Ui.px(y * scale), text)
    }

    /** Cache just the large digits on GLES 2 devices with jagged hardware text (Aerial #1658). */
    private fun drawLargeTime(canvas: Canvas, y: Float) {
        style(54f, 300)
        val width = text.measureText(time)
        val baseline = Ui.px(y * scale)
        if (!Ui.needsSoftwareClockDigits || !canvas.isHardwareAccelerated) {
            canvas.drawText(time, start(width), baseline, text)
            return
        }
        val key = DigitsStyle(time, text.textSize, text.color, headerFont(if (sizeMode == 2) 700 else 300))
        val pad = Ui.pxi(8f).toFloat()
        val ascent = text.ascent()
        val bitmap = digitsBitmap?.takeIf { digitsStyle == key } ?: Bitmap.createBitmap(
            kotlin.math.ceil(width + pad * 2).toInt().coerceAtLeast(1),
            kotlin.math.ceil(text.descent() - ascent + pad * 2).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        ).also {
            Canvas(it).drawText(time, pad, pad - ascent, text)
            digitsStyle = key
            digitsBitmap = it
        }
        canvas.drawBitmap(bitmap, start(width) - pad, baseline + ascent - pad, icon)
    }

    override fun onDraw(canvas: Canvas) {
        if (time.isEmpty()) refresh()
        if (compactStatus) drawCompact(canvas) else drawHeader(canvas)
    }

    private fun drawHeader(c: Canvas) {
        var y = 0f
        if (!essentialsOnly && (LiteSettings.showHomeGreeting || DesktopAvatar.bitmap != null)) {
            y += drawGreeting(c)
        }
        if (essentialsOnly || LiteSettings.showHomeTime) {
            y += 46f
            drawLargeTime(c, y)
        }
        val civilDate = date.takeIf { essentialsOnly || LiteSettings.showHomeDate }
        val lunarDate = lunar?.takeIf { LiteSettings.showLunarDate }?.let { context.getString(R.string.lunar_date_value, it) }
        if (civilDate != null || lunarDate != null) {
            y += 22f
            style(14f, 400, 225)
            val dateLine = TextUtils.ellipsize(
                listOfNotNull(civilDate, lunarDate).joinToString(" · "), text, (width - if (alignEnd) Ui.px(2f) else 0f).coerceAtLeast(0f), TextUtils.TruncateAt.END,
            ).toString()
            c.drawText(dateLine, start(text.measureText(dateLine)), Ui.px(y * scale), text)
        }
        if (essentialsOnly || LiteSettings.showWeather && weather != null) {
            y += 27f
            if (weather != null) drawWeather(c, y)
            else label(c, context.getString(R.string.weather_unknown), 17f, 500, y)
        }
        drawCapacity(c, y + 21f)
    }

    private fun drawCapacity(c: Canvas, baseline: Float) {
        if (essentialsOnly || !LiteSettings.showDeviceCapacity || capacity.isEmpty()) return
        label(c, capacity, 12f, 500, baseline)
        label(c, backgroundReading, 12f, 500, baseline + 15f)
    }

    private fun drawGreeting(c: Canvas): Float {
        val picture = DesktopAvatar.bitmap
        val usesProfile = picture != null || LiteSettings.useCustomGreeting
        if (!usesProfile) {
            label(c, greeting, 13f, 500, 12f, 200)
            return 22f
        }
        val side = Ui.px((if (compactStatus) 19f else 24f) * scale)
        val space = if (compactStatus) minOf(width * 0.30f, Ui.px(120f * scale)) else width.toFloat()
        val iconWidth = if (picture != null) side + if (LiteSettings.showHomeGreeting) Ui.px(8f * scale) else 0f else 0f
        style(13f, 500, 200)
        val line = if (LiteSettings.showHomeGreeting)
            TextUtils.ellipsize(greeting, text, (space - iconWidth).coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
            else ""
        val groupWidth = iconWidth + text.measureText(line)
        val x = if (compactStatus) 0f else start(groupWidth).coerceAtLeast(0f)
        var textX = x
        if (picture !== lastAvatar) {
            lastAvatar = picture
            avatarShader = picture?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
            avatarPaint.shader = avatarShader
        }
        if (picture != null) {
            val ratio = side / picture.width
            avatarMatrix.setScale(ratio, ratio)
            avatarMatrix.postTranslate(x, 0f)
            avatarShader?.setLocalMatrix(avatarMatrix)
            c.drawCircle(x + side / 2f, side / 2f, side / 2f, avatarPaint)
            textX += side + Ui.px(8f * scale)
        }
        if (LiteSettings.showHomeGreeting) {
            val baseline = if (picture != null) (side - text.ascent() - text.descent()) / 2f else Ui.px(13f * scale)
            c.drawText(line, textX, baseline, text)
        }
        return if (compactStatus) groupWidth else 22f + greetingExtra
    }

    private fun drawWeather(c: Canvas, baseline: Float) {
        if (!LiteSettings.showWeather && !essentialsOnly) return
        val w = weather ?: return
        val range = Weather.now?.let { now ->
            if (now.high != null && now.low != null) context.getString(R.string.weather_high_low, now.high, now.low) else null
        }
        val current = context.getString(R.string.weather_current_temperature, w.celsius)
        val value = listOfNotNull(w.place?.takeIf(String::isNotBlank), current).joinToString("  ")
        val glyph = Ui.pxi(24f * scale)
        val gap = Ui.px(6f * scale)
        val split = if (range == null) 0f else Ui.px(9f * scale)
        style(13f, 400)
        val rangeLabel = range?.let { TextUtils.ellipsize("·  $it", text, width * 0.48f, TextUtils.TruncateAt.END).toString() }.orEmpty()
        val rangeWidth = text.measureText(rangeLabel)
        style(17f, 500)
        val currentLabel = TextUtils.ellipsize(value, text, (width - glyph - gap - split - rangeWidth).coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
        val currentWidth = text.measureText(currentLabel)
        val x = start(glyph + gap + currentWidth + split + rangeWidth)
        val y = Ui.px(baseline * scale)
        c.drawBitmap(Glyphs.image(w.glyph, glyph, ink), x, Ui.px((baseline - 18f) * scale), icon)
        c.drawText(currentLabel, x + glyph + gap, y, text)
        if (rangeLabel.isNotEmpty()) {
            style(13f, 400)
            c.drawText(rangeLabel, x + glyph + gap + currentWidth + split, y, text)
        }
    }

    private fun drawCompact(c: Canvas) {
        c.save()
        var x = 0f
        if (greetingExtra > 0f) {
            c.save()
            c.translate(0f, Ui.px(10f * scale))
            x = drawGreeting(c) + Ui.px(8f * scale)
            c.restore()
        }
        style(23f, 500)
        val y = Ui.px(29f * scale)
        if (LiteSettings.showHomeTime) {
            c.drawText(time, x, y, text)
            x += text.measureText(time) + Ui.px(10f * scale)
        }
        style(14f, 400, 210)
        if (LiteSettings.showHomeDate) {
            c.drawText(date, x, y, text)
            x += text.measureText(date) + Ui.px(14f * scale)
        }
        if (LiteSettings.showLunarDate) lunar?.let {
            val value = context.getString(R.string.lunar_date_value, it)
            c.drawText(value, x, y, text)
            x += text.measureText(value) + Ui.px(14f * scale)
        }
        var capacityBaseline = 48f
        if (LiteSettings.showWeather) weather?.let { w ->
            val glyph = Ui.pxi(18f * scale)
            val current = listOfNotNull(w.place, context.getString(R.string.weather_current_temperature, w.celsius)).joinToString(" ")
            style(14f, 400)
            val range = Weather.now?.let { now -> if (now.high != null && now.low != null)
                context.getString(R.string.weather_high_low, now.high, now.low) else null }
            val reading = listOfNotNull(current, range).joinToString("  ")
            var lineTop = 11f
            if (x + glyph + Ui.px(5f * scale) + text.measureText(reading) > width) {
                x = 0f
                lineTop += 21f
                capacityBaseline += 21f
            }
            c.drawBitmap(Glyphs.image(w.glyph, glyph, ink), x, Ui.px(lineTop * scale), icon)
            x += glyph + Ui.px(5f * scale)
            val visible = TextUtils.ellipsize(reading, text, (width - x).coerceAtLeast(0f), TextUtils.TruncateAt.END)
            c.drawText(visible.toString(), x, Ui.px((lineTop + 18f) * scale), text)
        }
        c.restore()
        drawCapacity(c, capacityBaseline)
    }
}
