package app.orchard.tv.lite

import android.content.ContextWrapper
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23])
class LiteInstallerTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun oldInstallerReceivesAnAppOwnedReadOnlyCopyWhilePendingStaysPrivate() {
        val privateCache = temporary.newFolder("private")
        val onlyThisAppCanWrite = temporary.newFolder("handoff")
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getCacheDir() = privateCache
            override fun getExternalCacheDir(): File? = error("must not use shared storage")
            override fun getDir(name: String, mode: Int) = onlyThisAppCanWrite
        }
        val original = LiteUpdate.file(context).apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val uri = LiteUpdate.installerUri(context)
        assertEquals("file", uri.scheme)
        val copy = File(uri.path!!)
        assertTrue(copy.canonicalPath.startsWith(onlyThisAppCanWrite.canonicalPath + File.separator))
        assertArrayEquals(original.readBytes(), copy.readBytes())
        assertTrue(original.isFile)
        assertFalse(java.nio.file.Files.isWritable(copy.toPath()))
        original.writeBytes(byteArrayOf(5, 6))
        LiteUpdate.installerUri(context)
        assertArrayEquals(original.readBytes(), copy.readBytes())
        assertEquals(1, copy.parentFile!!.listFiles()!!.size)
    }

    @Test fun missingStagedApkCannotLaunchAnInstaller() {
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getCacheDir() = temporary.root
        }
        assertTrue(runCatching { LiteUpdate.installerUri(context) }.isFailure)
    }

    @Test
    @Config(sdk = [28])
    fun modernInstallerUsesOnlyTheGrantedContentUri() {
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getExternalCacheDir(): File? = error("No external storage needed")
        }
        val uri = LiteUpdate.installerUri(context)
        assertEquals("content", uri.scheme)
        assertEquals(context.packageName + ".updates", uri.authority)
        assertEquals("/pending.apk", uri.path)
    }
}
