package app.orchard.tv.lite

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Fixed, lightweight surfaces shared by all three settings columns. */
internal fun fixedSettingsPlate(radius: Float = 20f, color: Int = 0xFF1B3455.toInt()) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = Ui.px(radius)
    setStroke(Ui.pxi(0.6f).coerceAtLeast(1), 0x18FFFFFF)
}

internal object LiteSettingsGeometry {
    const val OUTER = 28f
    const val NAV = 180f
    const val GAP = 16f
    const val CONTENT_PAD = 12f
    fun contentWidth() = Ui.screenW - Ui.pxi(OUTER * 2 + NAV + GAP * 2 + CONTENT_PAD * 2)
}

/** One persistent local-network QR card. It has no animation and refreshes the address while visible. */
internal class LitePhoneCard(
    context: Context,
    private val compact: Boolean = false,
    private val destination: PhoneDestination = PhoneDestination.Settings,
    close: Chip? = null,
    removeAvatar: Chip? = null,
) : LinearLayout(context) {
    private val avatar = destination == PhoneDestination.Avatar
    private val qr = ImageView(context)
    private val address = context.label("", if (compact) 10f else 11f, 500).apply {
        setSingleLine(false)
        maxLines = 3
        if (!compact) typeface = Typeface.MONOSPACE
    }
    private val addressBlock = column().apply { visibility = View.GONE }
    private val hint = guideText(R.string.wp_phone_offline, if (compact) 10f else 12f, color = GUIDE_INK)
    val reset = Chip(context, context.getString(R.string.phone_rotate_link), { false }, Glyph.Globe, settingOption = true).apply {
        contentDescription = context.getString(R.string.phone_rotate_link)
        visibility = View.GONE
        action = {
            if (!rotating) {
                rotating = true
                Thread({
                    runCatching { PhoneServer.rotateLink(context) }
                    post {
                        rotating = false
                        if (attached) load()
                    }
                }, "HaloLite-QR-reset").start()
            }
        }
    }
    var onResetAvailabilityChange: () -> Unit = {}
    val copy = Chip(context, context.getString(R.string.phone_copy_link), { false }, Glyph.Copy, settingOption = true).apply {
        contentDescription = context.getString(R.string.phone_copy_link)
        visibility = View.GONE
        action = {
            val url = shownUrl
            val ok = if (url.isNullOrEmpty()) false else runCatching {
                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    ?: return@runCatching false
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText(context.getString(R.string.phone_copy_link), url))
                true
            }.getOrDefault(false)
            Toast.makeText(context, if (ok) R.string.phone_copy_done else R.string.phone_copy_failed, Toast.LENGTH_SHORT).show()
        }
    }
    private var rotating = false
    private var picture: Bitmap? = null
    private var shownUrl: String? = null
    private var attached = false
    private var generation = 0
    private val retry = Runnable { if (attached) load() }

    init {
        orientation = VERTICAL
        if (Build.VERSION.SDK_INT >= 29) isForceDarkAllowed = false
        when {
            compact -> {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(Ui.pxi(14f), Ui.pxi(16f), Ui.pxi(14f), Ui.pxi(16f))
                @Suppress("DEPRECATION")
                setBackgroundDrawable(fixedSettingsPlate(20f))
                addView(qrPlate(), LayoutParams(Ui.pxi(96f), Ui.pxi(96f)))
                hint.gravity = Gravity.CENTER
                address.gravity = Gravity.CENTER
                address.maxLines = 2
                address.setPadding(Ui.pxi(6f), Ui.pxi(8f), Ui.pxi(6f), Ui.pxi(8f))
                @Suppress("DEPRECATION")
                address.setBackgroundDrawable(fixedSettingsPlate(10f, 0xFF3A4C62.toInt()))
                addView(hint, spaced(8f))
                addressBlock.addView(address, LayoutParams(-1, -2))
                addressBlock.addView(copy, LayoutParams(-2, -2).apply { topMargin = Ui.pxi(6f); gravity = Gravity.CENTER_HORIZONTAL })
                addView(addressBlock, spaced(10f))
            }
            avatar -> {
                addView(avatarGuide(), LayoutParams(-1, -2))
                val actions = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                close?.let { actions.addView(it) }
                removeAvatar?.let { actions.addView(it, actionParams()) }
                addView(actions, spaced(14f))
            }
            else -> {
                addView(connectionGuide(), LayoutParams(-1, -2))
                addressBlock.addView(guideText(R.string.phone_guide_browser_address, 11f, color = GUIDE_INK), LayoutParams(-1, -2))
                addressBlock.addView(address, spaced(4f))
                val footer = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(addressBlock, LayoutParams(0, -2, 1f))
                    addView(copy, actionParams())
                    close?.let { addView(it, actionParams()) }
                    addView(reset, actionParams())
                }
                addView(footer, spaced(12f))
            }
        }
    }

    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }

    private fun spaced(top: Float) = LayoutParams(-1, -2).apply { topMargin = Ui.pxi(top) }

    private fun actionParams() = LayoutParams(-2, -2).apply { leftMargin = Ui.pxi(10f) }

    private fun guideText(id: Int, size: Float, weight: Int = 500, color: Int = Ui.WHITE): TextView =
        context.label(context.getString(id), size, weight, color).apply {
            setSingleLine(false)
            ellipsize = null
        }

    private fun qrPlate(): View = FrameLayout(context).apply {
        val pad = Ui.pxi(if (compact) 10f else 14f)
        setPadding(pad, pad, pad, pad)
        @Suppress("DEPRECATION")
        setBackgroundDrawable(GradientDrawable().apply { setColor(-1); cornerRadius = Ui.px(if (compact) 14f else 10f) })
        qr.scaleType = ImageView.ScaleType.FIT_CENTER
        qr.contentDescription = context.getString(R.string.wp_phone_title)
        addView(qr, FrameLayout.LayoutParams(-1, -1))
    }

    private fun avatarGuide() = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.pxi(16f), Ui.pxi(16f), Ui.pxi(16f), Ui.pxi(16f))
        @Suppress("DEPRECATION")
        setBackgroundDrawable(fixedSettingsPlate(13f))
        addView(qrPlate(), LayoutParams(Ui.pxi(130f), Ui.pxi(130f)))
        val copy = column().apply {
            addView(guideText(destination.hint, 15f, 600), LayoutParams(-1, -2))
            addView(guideText(R.string.phone_avatar_effect, 13f, color = GUIDE_INK), spaced(8f))
            addView(guideText(R.string.phone_avatar_position, 13f, color = GUIDE_INK), spaced(8f))
            addView(hint, spaced(8f))
        }
        addView(copy, LayoutParams(0, -2, 1f).apply { leftMargin = Ui.pxi(18f) })
    }

    private fun connectionGuide() = LinearLayout(context).apply {
        val upload = destination == PhoneDestination.Media
        if (upload) {
            setPadding(Ui.pxi(17f), Ui.pxi(16f), Ui.pxi(17f), Ui.pxi(16f))
            @Suppress("DEPRECATION")
            setBackgroundDrawable(fixedSettingsPlate(13f))
        }
        val scan = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(guideText(R.string.phone_guide_scan, 15f, 600).apply { gravity = Gravity.CENTER }, LayoutParams(-1, -2))
            addView(qrPlate(), LayoutParams(Ui.pxi(138f), Ui.pxi(138f)).apply { topMargin = Ui.pxi(11f) })
            hint.gravity = Gravity.CENTER
            addView(hint, spaced(11f))
        }
        addView(scan, LayoutParams(Ui.pxi(164f), -2))
        addView(divider(), LayoutParams(Ui.pxi(1f), -1).apply { leftMargin = Ui.pxi(16f); rightMargin = Ui.pxi(16f) })
        val info = column().apply {
            addView(guideText(if (upload) R.string.phone_guide_upload_heading else R.string.phone_guide_settings_heading,
                19f, 600), LayoutParams(-1, -2))
            PhoneGuideFeature.entries.filterNot { it == PhoneGuideFeature.Sources }.chunked(2).forEachIndexed { index, features ->
                if (index > 0) addView(divider(), LayoutParams(-1, Ui.pxi(1f)).apply { topMargin = Ui.pxi(4f) })
                addView(LinearLayout(context).apply {
                    features.forEachIndexed { i, feature ->
                        addView(featureView(feature, upload), LayoutParams(0, -2, 1f).apply {
                            if (i == 1) leftMargin = Ui.pxi(10f)
                        })
                    }
                    if (features.size == 1) addView(View(context), LayoutParams(0, 1, 1f))
                }, spaced(6f))
            }
            addView(guideText(if (upload) R.string.phone_guide_upload_return else R.string.phone_guide_available,
                12f, color = GUIDE_INK), spaced(9f))
        }
        addView(info, LayoutParams(0, -2, 1f))
    }

    private fun divider() = View(context).apply { setBackgroundColor(HaloSettingsMaterial.divider) }

    private fun featureView(feature: PhoneGuideFeature, upload: Boolean) = LinearLayout(context).apply {
        addView(GlyphView(context, feature.glyph, 15f, HaloSettingsMaterial.accent), LayoutParams(Ui.pxi(15f), Ui.pxi(15f)).apply {
            topMargin = Ui.pxi(2f)
        })
        val copy = column().apply {
            val tint = if (upload && feature == PhoneGuideFeature.Media) HaloSettingsMaterial.accent else Ui.WHITE
            addView(guideText(feature.title, 15f, 600, tint), LayoutParams(-1, -2))
            addView(guideText(if (feature == PhoneGuideFeature.Media) R.string.phone_guide_media_lite else feature.detail,
                12f, color = GUIDE_INK), spaced(3f))
        }
        addView(copy, LayoutParams(0, -2, 1f).apply { leftMargin = Ui.pxi(7f) })
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); attached = true
        if (isShown) load()
    }

    override fun onVisibilityChanged(changedView: android.view.View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (!attached) return
        if (isShown) load() else { generation++; removeCallbacks(retry) }
    }

    private fun load() {
        removeCallbacks(retry)
        val request = ++generation
        val previousUrl = shownUrl
        val hasPicture = picture != null
        Thread({
            val url = PhoneServer.address(context.applicationContext)?.let(destination::address)
            val bitmap = if (url != previousUrl || !hasPicture) url?.let { runCatching { PhoneServer.qr(it) }.getOrNull() } else null
            post {
                if (!attached || !isShown || request != generation) { bitmap?.recycle(); return@post }
                if (url != shownUrl || picture == null) {
                    val old = picture
                    picture = bitmap
                    shownUrl = url
                    qr.setImageDrawable(bitmap?.let { BitmapDrawable(resources, it).apply { setFilterBitmap(false) } })
                    old?.recycle()
                }
                val offline = url == null || picture == null
                hint.setText(if (offline) R.string.wp_phone_offline else R.string.halo_phone_same_network)
                hint.visibility = if (offline || !(compact || avatar)) VISIBLE else GONE
                address.text = if (compact) url?.removePrefix("http://").orEmpty() else url.orEmpty()
                addressBlock.visibility = if (url == null) (if (compact) GONE else INVISIBLE) else VISIBLE
                val resetVisibility = if (url == null || compact || avatar) GONE else VISIBLE
                if (reset.visibility != resetVisibility) {
                    reset.visibility = resetVisibility
                    onResetAvailabilityChange()
                }
                copy.visibility = if (url == null || avatar) GONE else VISIBLE
                postDelayed(retry, 5000)
            }
        }, "HaloLite-QR").start()
    }

    override fun onDetachedFromWindow() {
        attached = false; generation++; removeCallbacks(retry)
        qr.setImageDrawable(null); picture?.recycle(); picture = null; shownUrl = null
        super.onDetachedFromWindow()
    }

    private companion object { val GUIDE_INK = 0xFFBACBDF.toInt() }
}


internal class LitePhoneSettings(context: Context, close: () -> Unit, private val destination: PhoneDestination,
    private val onAvatarChanged: () -> Unit) : Sheet(context, close) {
    private val preview = if (destination == PhoneDestination.Avatar) ImageView(context) else null
    private val headerIcon = GlyphView(context, if (preview == null) Glyph.Phone else Glyph.Avatar, 24f, HaloSettingsMaterial.accent)
    private val done = Chip(context, context.getString(R.string.phone_guide_close), { false }, Glyph.ChevronLeft, settingOption = true)
        .apply { contentDescription = context.getString(R.string.phone_guide_close); action = close }
    private val removeButton = if (preview != null) Chip(context, context.getString(R.string.profile_avatar_remove), { false },
        Glyph.Trash, settingOption = true).apply {
        contentDescription = context.getString(R.string.profile_avatar_remove)
        action = {
            android.app.AlertDialog.Builder(context).setTitle(R.string.profile_avatar_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.profile_avatar_remove) { _, _ ->
                    if (!LiteSettings.homeAppearanceLocked) Thread {
                        if (DesktopAvatar.remove(context)) post { onAvatarChanged(); refreshAvatar() }
                    }.start()
                }.show()
        }
        visibility = GONE
    } else null
    private val card: LitePhoneCard

    private fun refreshActions() {
        val other = (removeButton ?: card.reset).takeIf { it.visibility == VISIBLE }
        val column = if (other != null && focused === other) 1 else 0
        clearRows()
        if (other == null) row(done) else row(done, other)
        focusFirst(0, column)
    }

    fun refreshAvatar() {
        val view = preview ?: return
        val picture = DesktopAvatar.bitmap
        view.visibility = if (picture == null) GONE else VISIBLE
        headerIcon.visibility = if (picture == null) VISIBLE else GONE
        removeButton?.visibility = if (picture != null && !LiteSettings.homeAppearanceLocked) VISIBLE else GONE
        refreshActions()
        if (picture == null) { view.setImageDrawable(null); return }
        val size = Ui.pxi(38f)
        val shader = android.graphics.BitmapShader(picture, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
        shader.setLocalMatrix(android.graphics.Matrix().apply { setScale(size.toFloat() / picture.width, size.toFloat() / picture.height) })
        view.setImageDrawable(android.graphics.drawable.ShapeDrawable(android.graphics.drawable.shapes.OvalShape()).apply {
            intrinsicWidth = size
            intrinsicHeight = size
            paint.shader = shader
            paint.isFilterBitmap = true
        })
    }

    init {
        addView(View(context).apply { setBackgroundColor(0x73000000) }, LayoutParams(-1, -1))
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.pxi(23f), Ui.pxi(21f), Ui.pxi(23f), Ui.pxi(21f))
            @Suppress("DEPRECATION")
            setBackgroundDrawable(HaloSettingsMaterial.panel(Ui.px(20f)))
        }
        addView(panel, LayoutParams(Ui.pxi(if (preview == null) 690f else 520f)
            .coerceAtMost(Ui.screenW - Ui.pxi(40f)), -2, Gravity.CENTER))
        val header = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(headerIcon, LinearLayout.LayoutParams(Ui.pxi(24f), Ui.pxi(24f)))
            preview?.let {
                it.contentDescription = context.getString(R.string.profile_avatar)
                addView(it, LinearLayout.LayoutParams(Ui.pxi(38f), Ui.pxi(38f)))
            }
            addView(context.label(context.getString(destination.title), 25f, 600, display = true), LinearLayout.LayoutParams(-2, -2).apply {
                leftMargin = Ui.pxi(12f)
            })
        }
        panel.addView(header, LinearLayout.LayoutParams(-1, -2))
        panel.addView(View(context).apply { setBackgroundColor(HaloSettingsMaterial.divider) },
            LinearLayout.LayoutParams(-1, Ui.pxi(1f)).apply { topMargin = Ui.pxi(14f); bottomMargin = Ui.pxi(15f) })
        card = LitePhoneCard(context, destination = destination, close = done, removeAvatar = removeButton)
        card.onResetAvailabilityChange = ::refreshActions
        panel.addView(card, LinearLayout.LayoutParams(-1, -2))
        if (preview != null) refreshAvatar() else refreshActions()
    }
}
