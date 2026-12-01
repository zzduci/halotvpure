package app.orchard.tv.update

import android.content.Context
import app.orchard.tv.BuildConfig
import java.io.File
import java.io.FileOutputStream

internal object LegacyInstallerFile {
    // The preparing version is part of the filename so a late replacement broadcast can never
    // delete an APK that this version has already handed to an asynchronous vendor installer.
    fun afterReplacement(context: Context) {
        val directory = File(context.applicationInfo.dataDir, "app_installer_handoff")
        directory.listFiles()?.forEach { file ->
            val from = file.name.removePrefix("HaloTV-from-").removeSuffix(".apk").toIntOrNull()
            if (file.name == "HaloTV.apk" ||
                (from != null && file.name == "HaloTV-from-$from.apk" && from < BuildConfig.VERSION_CODE)) file.delete()
        }
    }

    /** Used only by old firmware. Never hand the installer a mutable file on shared external storage. */
    fun prepare(context: Context, staged: File): File {
        val directory = context.getDir("installer_handoff", Context.MODE_PRIVATE)
        check(directory.setExecutable(true, false))
        val target = File(directory, "HaloTV-from-${BuildConfig.VERSION_CODE}.apk")
        val temporary = File.createTempFile("apk-", ".part", directory)
        try {
            staged.inputStream().use { input ->
                FileOutputStream(temporary).use { out -> input.copyTo(out, 64 * 1024); out.fd.sync() }
            }
            check(temporary.setReadable(true, false))
            check(temporary.setWritable(false, false))
            check(temporary.renameTo(target))
            return target
        } finally {
            temporary.delete()
        }
    }
}
