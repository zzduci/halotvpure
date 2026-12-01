package app.orchard.tv.wallpaper

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesktopAvatarTest {
    @Test fun cropPersistsAndInvalidPhotoCannotReplaceIt() {
        val context = RuntimeEnvironment.getApplication()
        val bytes = ByteArrayOutputStream().use { output ->
            val photo = Bitmap.createBitmap(480, 240, Bitmap.Config.ARGB_8888)
            photo.eraseColor(Color.BLUE)
            for (y in 0 until photo.height) {
                for (x in 120 until 360) photo.setPixel(x, y, Color.YELLOW)
            }
            assertTrue(photo.compress(Bitmap.CompressFormat.PNG, 100, output))
            photo.recycle()
            output.toByteArray()
        }
        assertTrue(DesktopAvatar.import(context, bytes.inputStream(), bytes.size.toLong()))
        val stored = DesktopAvatar.file(context).readBytes()
        assertFalse(DesktopAvatar.import(context, byteArrayOf(1, 2, 3).inputStream(), 3L))
        assertFalse(DesktopAvatar.import(context, bytes.inputStream(), bytes.size + 1L))
        assertTrue(stored.contentEquals(DesktopAvatar.file(context).readBytes()))
        DesktopAvatar.load(context)
        val photo = requireNotNull(DesktopAvatar.bitmap)
        assertEquals(192, photo.height)
        assertEquals(photo.height, photo.width)
        assertEquals(Color.YELLOW, photo.getPixel(5, 90))
        assertTrue(DesktopAvatar.remove(context))
        assertNull(DesktopAvatar.bitmap)
    }

    @Test fun greetingAcceptsUnicodeAndDoesNotSplitItsLastCharacter() {
        assertEquals("晚上好 🙂 你好", homeGreetingText(" 晚上好 🙂\n你好 "))
        assertEquals("甲".repeat(HOME_GREETING_LIMIT - 1), homeGreetingText("甲".repeat(HOME_GREETING_LIMIT - 1) + "🙂"))
    }
}
