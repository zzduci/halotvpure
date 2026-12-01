package app.orchard.tv.apps

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class OfflineTileTest {
    @org.junit.Before fun startWithThisTestsFiles() {
        // The Robolectric sandbox can retain the singleton across application instances.
        org.robolectric.util.ReflectionHelpers.setStaticField(IconLibrary::class.java, "dir", null)
        org.robolectric.util.ReflectionHelpers.setStaticField(IconLibrary::class.java, "prefs", null)
        org.robolectric.util.ReflectionHelpers.setStaticField(IconLibrary::class.java, "index", emptyMap<String, List<IconLibrary.Choice>>())
    }

    @Test fun sharedOfflineArtYieldsToADownloadAndReturnsAfterRemoval() {
        val context = RuntimeEnvironment.getApplication()
        val dir = java.io.File(context.filesDir, "library").apply { mkdirs() }
        val pkg = "com.tcl.qiyiguo"
        java.io.File(dir, "index.json").writeText("""{"icons":{"com.tcl.qiyiguo":"p/selected.png"}}""")
        IconLibrary.init(context)
        val reference = requireNotNull(IconLibrary.pictureBytes("com.gitvdemo.video")).second
        assertArrayEquals(reference, requireNotNull(IconLibrary.pictureBytes(pkg)).second)
        val custom = android.graphics.Bitmap.createBitmap(80, 45, android.graphics.Bitmap.Config.ARGB_8888)
        val file = java.io.File(dir, "selected.png")
        file.outputStream().use { assertTrue(custom.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
        assertEquals(80, requireNotNull(IconLibrary.load(pkg)).width)
        assertEquals("image/png", IconLibrary.pictureBytes(pkg)?.first)
        assertTrue(file.delete())
        assertArrayEquals(reference, requireNotNull(IconLibrary.pictureBytes(pkg)).second)
    }

    @Test fun tileSampleUsesTheFocusedWidth() {
        assertEquals(4, tileSample(1920, 1080, 352))
        assertEquals(2, tileSample(1920, 1080, 704))
        assertEquals(1, tileSample(128, 72, 352))
    }

    @Test fun offlineArtworkHonorsOwnArtAndIsAvailableToThePhone() {
        IconLibrary.init(RuntimeEnvironment.getApplication())
        val pkg = "com.tcl.qiyiguo"
        assertTrue(IconLibrary.has(pkg))
        val tile = requireNotNull(IconLibrary.load(pkg))
        val size = when { TileArtFactory.W <= 320 -> 320; TileArtFactory.W <= 352 -> 352; else -> 640 }
        assertEquals(size, tile.width)
        assertEquals(size * 9 / 16, tile.height)
        val original = requireNotNull(IconLibrary.pictureBytes(pkg)).second
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(original, 0, original.size, bounds)
        assertEquals(640, bounds.outWidth)
        assertEquals(360, bounds.outHeight)
        assertEquals("image/webp", IconLibrary.pictureBytes(pkg)?.first)
        IconLibrary.choose(pkg, IconLibrary.Pick.Own)
        assertNull(IconLibrary.load(pkg))
        IconLibrary.choose(pkg, IconLibrary.Pick.Library)
        assertNotNull(IconLibrary.load(pkg))
        assertNull(IconLibrary.load("unrelated.app"))
    }
}
