package app.orchard.tv.wallpaper

import android.content.Context
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import fi.iki.elonen.NanoHTTPD

internal object PhoneAccess {
    private const val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
    private val random = SecureRandom()
    @Synchronized fun token(context: Context, rotate: Boolean = false): String {
        val prefs = context.getSharedPreferences("phone_page", Context.MODE_PRIVATE)
        if (!rotate) prefs.getString("token", null)?.takeIf { it.length == 28 }?.let { return it }
        val value = (1..28).map { alphabet[random.nextInt(alphabet.length)] }.joinToString("")
        check(prefs.edit().putString("token", value).commit())
        return value
    }
}

/** Bound active/queued sockets while leaving room for a browser fetching parallel assets. */
internal class PhoneConnections : NanoHTTPD.AsyncRunner {
    private val pool = ThreadPoolExecutor(6, 6, 30, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(12),
        java.util.concurrent.ThreadFactory { job -> Thread(job, "Halo-phone").apply { isDaemon = true } })
        .apply { allowCoreThreadTimeOut(true) }
    private val clients = mutableSetOf<NanoHTTPD.ClientHandler>()
    @Synchronized override fun exec(handler: NanoHTTPD.ClientHandler) {
        clients.add(handler)
        try { pool.execute(handler) }
        catch (_: java.util.concurrent.RejectedExecutionException) { clients.remove(handler); handler.close() }
    }
    @Synchronized override fun closed(handler: NanoHTTPD.ClientHandler) { clients.remove(handler) }
    @Synchronized override fun closeAll() {
        clients.toList().forEach { it.close() }
        clients.clear()
        pool.shutdownNow()
    }
}

/** Incorrect URLs receive a bounded per-peer retry window. Other clients keep independent windows. */
internal class PhoneLinkMisses {
    private val misses = LinkedHashMap<String, Pair<Long, Int>>(64, 0.75f, true)
    @Synchronized fun limited(peer: String, now: Long = android.os.SystemClock.elapsedRealtime()): Boolean {
        val entry = misses[peer] ?: return false
        return entry.second >= 12 && now - entry.first in 0 until 60_000L
    }
    @Synchronized fun record(peer: String, now: Long = android.os.SystemClock.elapsedRealtime()) {
        val old = misses[peer]
        val recent = old != null && now - old.first in 0 until 60_000L
        misses[peer] = (if (recent) old!!.first else now) to (if (recent) (old!!.second + 1).coerceAtMost(12) else 1)
        if (misses.size > 128) misses.remove(misses.keys.first())
    }
}
