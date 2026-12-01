package app.orchard.tv.ui.wallpaper

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.orchard.tv.R
import app.orchard.tv.ui.components.HaloSettingsMaterial
import app.orchard.tv.ui.theme.Glyph
import app.orchard.tv.ui.theme.GlyphIcon
import app.orchard.tv.ui.theme.Type
import app.orchard.tv.wallpaper.PhoneDestination
import app.orchard.tv.wallpaper.PhoneGuideFeature

internal data class PhoneLink(val url: String, val qr: ImageBitmap)

private val guideInk = Color(0xFFBACBDF)
private val guideRows = PhoneGuideFeature.entries.chunked(2)

@Composable
private fun PhoneQr(link: PhoneLink?, size: Dp) {
    Box(Modifier.size(size).background(Color.White, RoundedCornerShape(10.dp)).padding(14.dp),
        contentAlignment = Alignment.Center) {
        if (link == null) GlyphIcon(Glyph.Wifi, Color(0xFF1C3F64), 38.dp)
        else Image(link.qr, stringResource(R.string.wp_phone_title), Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
    }
}

@Composable
internal fun PhoneConnectionGuide(link: PhoneLink?, destination: PhoneDestination, modifier: Modifier = Modifier) {
    val upload = destination == PhoneDestination.Media
    val accent = Color(HaloSettingsMaterial.accent)
    val divider = Color(HaloSettingsMaterial.divider)
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(Modifier.width(172.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(11.dp)) {
            BasicText(stringResource(R.string.phone_guide_scan), style = Type.Headline.copy(textAlign = TextAlign.Center))
            PhoneQr(link, 138.dp)
            BasicText(stringResource(if (link == null) R.string.wp_phone_offline else R.string.halo_phone_same_network),
                style = Type.Caption.copy(color = guideInk, textAlign = TextAlign.Center, fontSize = 12.sp))
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(divider))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            BasicText(stringResource(if (upload) R.string.phone_guide_upload_heading else R.string.phone_guide_settings_heading),
                style = Type.Title)
            guideRows.forEachIndexed { index, features ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(divider))
                Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    features.forEach { feature ->
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlyphIcon(feature.glyph, accent, 15.dp, modifier = Modifier.padding(top = 2.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                val emphasis = if (upload && feature == PhoneGuideFeature.Media) accent else Color.White
                                BasicText(stringResource(feature.title), style = Type.Headline.copy(color = emphasis))
                                BasicText(stringResource(feature.detail),
                                    style = Type.Caption.copy(color = guideInk, fontSize = 12.sp, lineHeight = 16.sp))
                            }
                        }
                    }
                }
            }
            BasicText(stringResource(if (upload) R.string.phone_guide_upload_return else R.string.phone_guide_available),
                modifier = Modifier.padding(top = 2.dp), style = Type.Caption.copy(color = guideInk, fontSize = 12.sp))
        }
    }
}

@Composable
internal fun PhoneAvatarGuide(link: PhoneLink?) {
    Row(Modifier.fillMaxWidth().background(Color(HaloSettingsMaterial.surface), RoundedCornerShape(13.dp)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        PhoneQr(link, 130.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(stringResource(R.string.profile_phone_hint), style = Type.Headline)
            BasicText(stringResource(R.string.phone_avatar_effect), style = Type.Callout.copy(color = guideInk))
            BasicText(stringResource(R.string.phone_avatar_position), style = Type.Callout.copy(color = guideInk))
            if (link == null) BasicText(stringResource(R.string.wp_phone_offline), style = Type.Caption.copy(color = guideInk))
        }
    }
}

@Composable
internal fun PhoneBrowserAddress(link: PhoneLink?, modifier: Modifier = Modifier) {
    if (link == null) return
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(stringResource(R.string.phone_guide_browser_address), style = Type.Caption.copy(color = guideInk))
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(link.url, style = Type.Caption.copy(color = Color.White, fontFamily = FontFamily.Monospace, lineHeight = 16.sp),
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            val copyLabel = stringResource(R.string.phone_copy_link)
            app.orchard.tv.ui.components.Pressable(
                onClick = {
                    val copied = runCatching {
                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            ?: return@runCatching false
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(copyLabel, link.url))
                        true
                    }.getOrDefault(false)
                    android.widget.Toast.makeText(context,
                        if (copied) R.string.phone_copy_done else R.string.phone_copy_failed,
                        android.widget.Toast.LENGTH_SHORT).show()
                },
                label = copyLabel,
                focusedScale = 1f,
            ) { state ->
                // A small copy icon, lifted to sit on the link's first line.
                GlyphIcon(Glyph.Copy, if (state.focused) Color.White else guideInk, 12.dp,
                    modifier = Modifier.offset(y = (-0.2).dp))
            }
        }
    }
}
