package app.orchard.tv.wallpaper

import app.orchard.tv.R
import app.orchard.tv.ui.theme.Glyph

internal enum class PhoneDestination(val title: Int, val hint: Int, private val page: String? = null) {
    Settings(R.string.settings_phone, R.string.halo_phone_scan),
    Avatar(R.string.profile_avatar, R.string.profile_phone_hint, "avatar"),
    Media(R.string.phone_upload_media, R.string.phone_upload_hint, "upload");

    fun address(base: String): String = page?.let { "${base.trimEnd('/')}/$it" } ?: base
}

/** Capabilities shown on the TV's phone settings and media upload screens. */
internal enum class PhoneGuideFeature(val glyph: Glyph, val title: Int, val detail: Int) {
    Media(Glyph.Photo, R.string.phone_guide_media_title, R.string.phone_guide_media_detail),
    AppIcons(Glyph.Dock, R.string.phone_guide_icons_title, R.string.phone_guide_icons_detail),
    Sources(Glyph.Input, R.string.phone_guide_sources_title, R.string.phone_guide_sources_detail),
    Arrange(Glyph.Move, R.string.phone_guide_arrange_title, R.string.phone_guide_arrange_detail),
    Family(Glyph.Kids, R.string.phone_guide_family_title, R.string.phone_guide_family_detail),
    Feedback(Glyph.Info, R.string.phone_guide_feedback_title, R.string.phone_guide_feedback_detail),
}
