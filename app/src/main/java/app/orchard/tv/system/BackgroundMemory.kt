package app.orchard.tv.system

import android.os.Debug
import android.os.Handler
import android.os.Looper

/** Last PSS sample taken with Home off screen. Both full and Lite run in a single process. */
internal object BackgroundMemory {
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0
    @Volatile var lastBytes: Long? = null
        private set

    fun foreground() {
        generation++
        handler.removeCallbacksAndMessages(null)
    }

    fun clear() {
        foreground()
        lastBytes = null
    }

    fun background(enabled: () -> Boolean) {
        foreground()
        if (!enabled()) return
        val current = generation
        val sample = Runnable {
            if (enabled()) kotlin.concurrent.thread(name = "Halo-PSS", isDaemon = true) {
                val bytes = runCatching { Debug.getPss() * 1024L }.getOrNull()
                handler.post {
                    if (current == generation && enabled() && bytes != null && bytes > 0) lastBytes = bytes
                }
            }
        }
        // One early sample and one after the launcher's longer-lived caches have been released.
        handler.postDelayed(sample, 3_000)
        handler.postDelayed(sample, 60_000)
    }
}
