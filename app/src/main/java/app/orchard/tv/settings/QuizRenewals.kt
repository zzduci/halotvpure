package app.orchard.tv.settings

import android.content.SharedPreferences

/** Shared award policy for the Compose and native family-mode implementations. */
internal object QuizRenewals {
    const val UNSET = -1
    const val UNLIMITED = 0
    const val SUGGESTED = 3
    const val MAX = 10
    const val LIMIT_KEY = "quiz_daily_limit"
    const val USED_KEY = "quiz_renewals_used"

    fun spent(limit: Int, used: Int): Boolean = limit > UNLIMITED && used >= limit

    fun awardMs(limit: Int, used: Int, requested: Int, rewardMax: Int, sessionMinutes: Int,
                dailyMinutes: Int, watchedMs: Long): Long {
        if (spent(limit, used) || requested <= 0 || sessionMinutes <= 0) return 0
        val rewardMs = minOf(requested, rewardMax, sessionMinutes) * 60_000L
        val dailyLeft = if (dailyMinutes > 0) dailyMinutes * 60_000L - watchedMs else Long.MAX_VALUE
        return minOf(rewardMs, dailyLeft).coerceAtLeast(0)
    }

    fun afterAward(used: Int): Int = if (used == Int.MAX_VALUE) used else used + 1

    // The caller's editor already contains the usage, day and lock state. A grant is durable.
    fun persist(editor: SharedPreferences.Editor, used: Int, durable: Boolean): Boolean {
        editor.putInt(USED_KEY, used)
        if (durable) return editor.commit()
        editor.apply()
        return true
    }
}
