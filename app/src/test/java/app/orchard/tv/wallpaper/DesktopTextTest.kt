package app.orchard.tv.wallpaper

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [])
class DesktopTextTest {
    @Test fun samplesTheAreaBehindTheSelectedClockAnchor() {
        val sample = Bitmap.createBitmap(20, 12, Bitmap.Config.ARGB_8888)
        val left = Color.rgb(18, 42, 78)
        val right = Color.rgb(248, 214, 132)
        for (x in 0 until sample.width) for (y in 0 until sample.height) {
            sample.setPixel(x, y, if (x < 10) left else right)
        }
        assertEquals(left, DesktopText.sample(sample, 0))
        assertEquals(right, DesktopText.sample(sample, 1))
        assertTrue(DesktopText.light(DesktopText.ink(DesktopText.AUTO, left)))
        assertTrue(!DesktopText.light(DesktopText.ink(DesktopText.AUTO, right)))
    }

    @Test fun autoInkCanKeepHueWhileManualColorsIgnoreTheWallpaper() {
        val blue = Color.rgb(14, 32, 76)
        val green = Color.rgb(30, 58, 18)
        assertNotEquals(DesktopText.ink(DesktopText.AUTO, blue), DesktopText.ink(DesktopText.AUTO, green))
        assertEquals(Color.WHITE, DesktopText.ink(0, green))
        assertEquals(Color.BLACK, DesktopText.ink(2, blue))
        assertEquals(Color.WHITE, DesktopText.ink(DesktopText.AUTO))
    }
}
