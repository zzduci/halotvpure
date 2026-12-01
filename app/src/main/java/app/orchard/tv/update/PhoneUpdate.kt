package app.orchard.tv.update

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.orchard.tv.settings.Restricted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/** Receives an update through the phone settings page. Only the TV can confirm installation. */
internal object PhoneUpdate {
    private const val TRANSFER_LIMIT_MS = 5 * 60 * 1000L
    private const val CONFIRM_LIMIT_MS = 10 * 60 * 1000L
    private const val RESERVE_BYTES = 16L * 1024 * 1024
    private val handler = Handler(Looper.getMainLooper())
    private val receiving = AtomicBoolean()
    private val expiry by lazy { java.util.Timer("Halo-upload-deadline", true) }

    internal data class Ready(val apk: File, val label: String)

    var ready by mutableStateOf<Ready?>(null)
        private set

    fun discard(upload: Ready) {
        if (ready !== upload) return
        ready = null
        upload.apk.delete()
    }

    fun confirm(context: Context, upload: Ready) {
        if (ready !== upload || Restricted.active) return
        if (Updates.needsInstallPermission(context)) {
            // Send the owner to grant "install unknown apps"; keep the upload so it re-offers after.
            Updates.installAnyApk(context, upload.apk)
            return
        }
        Updates.installAnyApk(context, upload.apk)
        // The staged copy under cache/updates is what the installer reads; the upload slot is done.
        discard(upload)
    }

    fun receive(context: Context, length: Long, input: InputStream): String {
        if (length !in 1..Updates.MAX_APK_BYTES) return "invalid_size"
        if (Looper.myLooper() == Looper.getMainLooper() || !receiving.compareAndSet(false, true)) return "busy"
        var upload: File? = null
        var retained = false
        val timeout = object : java.util.TimerTask() {
            override fun run() { runCatching { input.close() } }
        }
        return try {
            val unavailable = runBlocking(Dispatchers.Main.immediate) {
                when {
                    Restricted.active -> "restricted"
                    ready != null -> "busy"
                    else -> null
                }
            }
            if (unavailable != null) return unavailable
            val directory = File(context.cacheDir, "phone-update")
            check(directory.isDirectory || directory.mkdirs())
            if (directory.usableSpace < length * 2 + RESERVE_BYTES) return "no_space"
            val file = File.createTempFile("update-", ".apk", directory)
            upload = file
            expiry.schedule(timeout, TRANSFER_LIMIT_MS)
            val deadline = SystemClock.elapsedRealtime() + TRANSFER_LIMIT_MS
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var remaining = length
                while (remaining > 0) {
                    if (SystemClock.elapsedRealtime() >= deadline) return "transfer_failed"
                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (count <= 0) return "transfer_failed"
                    output.write(buffer, 0, count)
                    remaining -= count
                }
            }
            timeout.cancel()
            // Accept any readable APK (third-party installs are allowed here, not only HaloTV updates).
            val label = Updates.apkLabel(context, file) ?: return "wrong_app"
            retained = runBlocking(Dispatchers.Main.immediate) {
                if (Restricted.active) false else {
                    val pending = Ready(file, label)
                    ready = pending
                    handler.postDelayed({ discard(pending) }, CONFIRM_LIMIT_MS)
                    true
                }
            }
            if (retained) "ready" else "restricted"
        } catch (_: Exception) {
            "transfer_failed"
        } finally {
            timeout.cancel()
            expiry.purge()
            if (!retained) upload?.delete()
            receiving.set(false)
        }
    }
}
