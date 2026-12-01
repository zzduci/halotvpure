package app.orchard.tv.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import java.util.UUID
import kotlin.math.abs

/** A finite rest is a duration. Bedtime, the day limit and the parent's calendar allowance stay on local time. */
internal class RestClock(private val prefs: SharedPreferences, private val boot: String) {
    constructor(context: Context, prefs: SharedPreferences) : this(prefs, bootId(context))

    fun record(editor: SharedPreferences.Editor, until: Long, wall: Long = System.currentTimeMillis(),
               elapsed: Long = SystemClock.elapsedRealtime()) {
        val left = until - wall
        if (until != Long.MAX_VALUE && left in 1..120 * 60_000L) {
            editor.putLong("rest_clock_wall", until).putLong("rest_clock_elapsed", elapsed + left)
                .putString("rest_clock_boot", boot)
        } else {
            editor.remove("rest_clock_wall").remove("rest_clock_elapsed").remove("rest_clock_boot")
        }
    }

    fun corrected(until: Long, wall: Long = System.currentTimeMillis(), elapsed: Long = SystemClock.elapsedRealtime()): Long {
        if (until <= 0 || until == Long.MAX_VALUE || until != prefs.getLong("rest_clock_wall", 0) ||
            prefs.getString("rest_clock_boot", null) != boot) return until
        val left = prefs.getLong("rest_clock_elapsed", elapsed) - elapsed
        // Compare the two clocks even after expiry. A large backwards wall adjustment must not resurrect the break.
        if (abs((until - wall) - left) <= 2_000L) return until
        return wall + left.coerceIn(0, 120 * 60_000L)
    }

    companion object {
        private val processId = UUID.randomUUID().toString()
        internal fun bootId(context: Context): String {
            if (Build.VERSION.SDK_INT >= 24) {
                val n = runCatching { Settings.Global.getInt(context.contentResolver, "boot_count") }.getOrNull()
                if (n != null) return "boot-$n"
            }
            return processId
        }
    }
}

/** Checkpoint limited viewing progress. A new interval or a five-minute idle period starts a new session. */
internal class ElderReminderClock(private val prefs: SharedPreferences) {
    private var interval = prefs.getInt("minutes", 0)
    private var last = prefs.getLong("last", 0)
    private var watched = prefs.getLong("watched", 0)
    private var savedAt = last

    fun reset() {
        if (interval == 0 && watched == 0L) return
        interval = 0
        last = 0
        watched = 0
        save()
    }

    fun advance(minutes: Int, delta: Long, now: Long): Boolean {
        if (minutes <= 0) { reset(); return false }
        if (delta <= 0) return false
        val gap = now - last
        val newSession = minutes != interval || gap !in 0 until 5 * 60_000L
        if (newSession) watched = 0
        last = now
        interval = minutes
        watched += delta
        val due = watched >= minutes * 60_000L
        if (due) watched = 0
        if (newSession || due || now - savedAt >= 30_000L) save()
        return due
    }

    private fun save() {
        savedAt = last
        prefs.edit().putInt("minutes", interval).putLong("last", last).putLong("watched", watched).apply()
    }
}
