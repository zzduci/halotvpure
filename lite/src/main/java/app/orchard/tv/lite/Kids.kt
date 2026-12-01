package app.orchard.tv.lite

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import java.util.Calendar
import java.util.TimeZone

/** The full app's RestrictedKind. */
enum class KidsKind(val key: String) {
    Kids("kids"), Elders("elders");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: Kids
    }
}

/** The full app's KidsLock. */
sealed class KidsLock {
    class Break(val untilMs: Long) : KidsLock()
    object Quiz : KidsLock()
    object DayUsed : KidsLock()
    object QuizLimit : KidsLock()
    object Late : KidsLock()

    val logName: String get() = when (this) {
        is Break -> "break"; Quiz -> "quiz"; QuizLimit -> "quiz limit"; DayUsed -> "day used"; Late -> "late"
    }
}

/** The full app's RestrictedRules: any minutes, a window in minutes of the day ([endMinute] 0 for all day). */
data class KidsRules(
    val weekdayMinutes: Int = 0,
    val weekendMinutes: Int = 0,
    val startMinute: Int = KidsTime.DEFAULT_START,
    val endMinute: Int = 0,
    val breakEvery: Int = 0,
    val breakMinutes: Int = KidsTime.BREAK_MINUTES,
    val breakRequiresQuiz: Boolean = true,
    val quizDailyLimit: Int = QuizRenewals.UNSET,
) {
    fun quizLimitSpent(used: Int): Boolean = breakRequiresQuiz && breakEvery > 0 && QuizRenewals.spent(quizDailyLimit, used)

    val sessionMinutes: Int get() = if (breakRequiresQuiz || breakMinutes > 0) breakEvery else 0
    val any: Boolean get() = weekdayMinutes > 0 || weekendMinutes > 0 || endMinute > 0 || sessionMinutes > 0
    val valid: Boolean get() = weekdayMinutes in 0..KidsTime.DAY && weekendMinutes in 0..KidsTime.DAY &&
        startMinute in 0 until KidsTime.DAY && (endMinute == 0 || endMinute in startMinute + 1 until KidsTime.DAY) &&
        breakEvery in 0..KidsTime.DAY && breakMinutes in 0..120 && quizDailyLimit in QuizRenewals.UNSET..QuizRenewals.MAX
}

/** The full app's KidsUsage. */
data class KidsUsage(
    val usedMs: Long = 0,
    val continuousMs: Long = 0,
    val breakUntil: Long = 0,
    val allowUntil: Long = 0,
    val quizBudget: Long = 0,
    val quizRenewalsUsed: Int = 0,
)

/**
 * The full app's KidsTime, with Calendar in place of java.time (which would need desugaring on 4.x).
 * The same rules and numbers; see settings/Restricted.kt there.
 */
object KidsTime {
    const val DAY = 24 * 60
    const val DEFAULT_START = 6 * 60
    const val BREAK_MINUTES = 5

    fun clock(minute: Int) = "%d:%02d".format(minute / 60, minute % 60)

    private fun calendar(ms: Long, zone: TimeZone) = Calendar.getInstance(zone).apply { timeInMillis = ms }

    fun limitMinutes(rules: KidsRules, now: Long, zone: TimeZone = TimeZone.getDefault()): Int {
        val day = calendar(now, zone).get(Calendar.DAY_OF_WEEK)
        return if (day == Calendar.SATURDAY || day == Calendar.SUNDAY) rules.weekendMinutes else rules.weekdayMinutes
    }

    private fun late(rules: KidsRules, now: Long, zone: TimeZone): Boolean {
        if (rules.endMinute <= 0) return false
        val c = calendar(now, zone)
        val m = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        return m < rules.startMinute || m >= rules.endMinute
    }

    private fun ruleLock(rules: KidsRules, usage: KidsUsage, now: Long, zone: TimeZone): KidsLock? {
        if (late(rules, now, zone)) return KidsLock.Late
        val limit = limitMinutes(rules, now, zone)
        if (limit > 0 && usage.usedMs >= limit * 60_000L) return KidsLock.DayUsed
        if (usage.breakUntil == Long.MAX_VALUE) {
            return if (rules.quizLimitSpent(usage.quizRenewalsUsed)) KidsLock.QuizLimit else KidsLock.Quiz
        }
        if (usage.breakUntil > now) return KidsLock.Break(usage.breakUntil)
        return null
    }

    fun lock(rules: KidsRules, usage: KidsUsage, now: Long, zone: TimeZone = TimeZone.getDefault()): KidsLock? =
        if (usage.allowUntil > now) null else ruleLock(rules, usage, now, zone)

    fun untilLockMs(rules: KidsRules, usage: KidsUsage, now: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
        if (lock(rules, usage, now, zone) != null) return 0
        if (usage.allowUntil > now) {
            val expiry = usage.allowUntil
            val dayStart = calendar(expiry, zone).apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            // Project through the allowance using the same viewing and quiz counters as a real tick.
            val start = if (now < dayStart) KidsUsage() else usage.copy(allowUntil = 0)
            val end = advance(rules, start, expiry - maxOf(now, dayStart), 0L, expiry)
            return untilLockMs(rules, end, expiry, zone)?.let { expiry - now + it }
        }
        if (!rules.any) return null
        val midnight = startOfNextDay(now, zone)
        val today = lockBeforeReset(rules, usage, now, midnight, zone)
        if (today != null) return today
        val resetUsage = KidsUsage()
        val untilMidnight = midnight - now
        if (ruleLock(rules, resetUsage, midnight, zone) != null) return untilMidnight
        val nextMidnight = startOfNextDay(midnight, zone)
        return lockBeforeReset(rules, resetUsage, midnight, nextMidnight, zone)?.let { untilMidnight + it }
    }

    private fun lockBeforeReset(rules: KidsRules, usage: KidsUsage, now: Long, midnight: Long, zone: TimeZone): Long? {
        val untilReset = midnight - now
        var left = untilReset
        val limit = limitMinutes(rules, now, zone)
        if (limit > 0) left = minOf(left, limit * 60_000L - usage.usedMs)
        if (rules.endMinute > 0) {
            val cutoff = calendar(now, zone).apply {
                set(Calendar.HOUR_OF_DAY, rules.endMinute / 60); set(Calendar.MINUTE, rules.endMinute % 60); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            left = minOf(left, cutoff - now)
        }
        if (rules.sessionMinutes > 0) {
            val limitMs = usage.quizBudget.takeIf { rules.breakRequiresQuiz && it > 0 } ?: rules.sessionMinutes * 60_000L
            left = minOf(left, limitMs - usage.continuousMs)
        }
        return left.coerceAtLeast(0L).takeIf { it < untilReset }
    }

    fun advance(rules: KidsRules, usage: KidsUsage, watchedMs: Long, idleMs: Long, now: Long): KidsUsage {
        var u = usage
        if (u.breakUntil in 1..now) u = u.copy(breakUntil = 0, continuousMs = 0)
        val restMs = rules.breakMinutes.takeIf { it > 0 }?.times(60_000L) ?: KidsTime.BREAK_MINUTES * 60_000L
        if (u.quizBudget == 0L && idleMs >= restMs) u = u.copy(continuousMs = 0)
        if (watchedMs > 0) u = u.copy(usedMs = u.usedMs + watchedMs, continuousMs = u.continuousMs + watchedMs)
        val limitMs = u.quizBudget.takeIf { rules.breakRequiresQuiz && it > 0 } ?: rules.sessionMinutes * 60_000L
        if (limitMs > 0 && u.continuousMs >= limitMs && u.allowUntil <= now && u.breakUntil == 0L) {
            val until = if (rules.breakRequiresQuiz) Long.MAX_VALUE else now + restMs
            u = u.copy(continuousMs = 0, breakUntil = until, quizBudget = 0)
        }
        return u
    }

    /** "2026-11-02": the day the usage counts for. */
    fun dayOf(now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val c = calendar(now, zone)
        return "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    fun startOfNextDay(now: Long, zone: TimeZone = TimeZone.getDefault()): Long = calendar(now, zone).apply {
        add(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/**
 * Kids and Elders mode in Lite, as the full app's Restricted and KidsWatch together: the settings,
 * the day's time, and the watch that counts it while Lite's process lives. Lite has no Home Guard:
 * up to Android 4.4 the app in front is read from the running tasks (GET_TASKS), which Android 5
 * stopped answering for other apps; there only Home itself is limited.
 *
 * Main thread only.
 */
object Kids {
    private const val PREFS = "restricted"
    private const val TICK_MS = 10_000L
    private const val FRONT_TICK_MS = 2_000L
    private const val TAG = "AerialLite"

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private var started = false
    private val handler = Handler(Looper.getMainLooper())

    var enabled = false; private set
    var kind = KidsKind.Kids; private set
    var allowed: List<String> = emptyList(); private set
    var allowedPackages: Set<String> = emptySet(); private set
    var blockOthers = true; private set
    var rules = KidsRules(); private set
    var suspended = false; private set
    val active: Boolean get() = enabled && !suspended && allowed.isNotEmpty()
    val kidsActive: Boolean get() = active && kind == KidsKind.Kids
    val elderHome: Boolean get() = active && kind == KidsKind.Elders
    internal var desktop = FamilyDesktop(); private set

    internal fun chooseDesktop(options: FamilyDesktop) {
        if (options == desktop) return
        desktop = options
        options.write(prefs)
        changed()
    }
    var usage = KidsUsage(); private set
    private lateinit var restClock: RestClock
    private var usageDay = ""
    var lock: KidsLock? = null; private set

    /** Home redraws for the mode coming or going, or the lock; set by HomeActivity. */
    var onChange: () -> Unit = {}
    /** A warning, or an app kept away, for Home to say while it is in front. */
    var onNotice: (String) -> Unit = {}

    /** HomeActivity is resumed: time there is not counted. */
    var homeInFront = false
        set(v) {
            if (field == v) return
            field = v
            poke()
        }

    fun init(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        restClock = RestClock(app, prefs)
        desktop = FamilyDesktop.read(prefs)
        elderClock = ElderReminderClock(app.getSharedPreferences("elder_reminder_clock", Context.MODE_PRIVATE))
        enabled = prefs.getBoolean("enabled", false)
        kind = KidsKind.of(prefs.getString("kind", null))
        if (!prefs.contains("allowed_${kind.key}")) {
            put { putString("allowed_${kind.key}", prefs.getString("allowed", "").orEmpty()) }
        }
        allowed = allowedFor(kind)
        suspended = prefs.getBoolean("suspended", false)
        quizRewardMax = prefs.getInt("quiz_reward_max", 10).coerceIn(1, 120)
        quizStage = QuizOptions.stage(prefs.getInt("quiz_stage", 0))
        quizSubject = QuizOptions.subject(prefs.getInt("quiz_subject", 0))
        elderReminderMinutes = prefs.getInt("elder_reminder_minutes", 0).coerceIn(0, KidsTime.DAY)
        allowedPackages = prefs.getStringSet("allowed_packages", null)?.toSet() ?: emptySet()
        val blockKey = "block_others_${kind.key}"
        blockOthers = prefs.getBoolean(blockKey, prefs.getBoolean("block_others", kind == KidsKind.Kids))
        if (!prefs.contains(blockKey) && prefs.contains("block_others")) {
            put { putBoolean(blockKey, blockOthers) }
        }
        rules = KidsRules(
            prefs.getInt("weekday_minutes", 0).coerceIn(0, 1440), prefs.getInt("weekend_minutes", 0).coerceIn(0, 1440),
            prefs.getInt("start_minute", KidsTime.DEFAULT_START).coerceIn(0, 1439), prefs.getInt("end_minute", 0).coerceIn(0, 1439),
            prefs.getInt("break_every", 0).coerceIn(0, 1440), prefs.getInt("break_minutes", KidsTime.BREAK_MINUTES).coerceIn(0, 120),
            prefs.getBoolean("break_requires_quiz", true),
            prefs.getInt(QuizRenewals.LIMIT_KEY, QuizRenewals.UNSET).coerceIn(QuizRenewals.UNSET, QuizRenewals.MAX),
        ).let { stored -> if (stored.endMinute > 0 && stored.startMinute >= stored.endMinute)
            stored.copy(startMinute = 0) else stored }
        usageDay = prefs.getString("usage_day", "") ?: ""
        usage = KidsUsage(
            prefs.getLong("used_ms", 0), prefs.getLong("continuous_ms", 0), prefs.getLong("break_until", 0),
            prefs.getLong("allow_until", 0), prefs.getLong("quiz_budget", 0),
            prefs.getInt(QuizRenewals.USED_KEY, 0).coerceAtLeast(0),
        )
        rollDay(System.currentTimeMillis())
        poke()
    }

    private fun put(block: SharedPreferences.Editor.() -> Unit) = prefs.edit().apply(block).apply()

    var quizStage = 0; private set
    var quizSubject = 0; private set
    fun chooseQuizStage(value: Int) { quizStage = QuizOptions.stage(value); put { putInt("quiz_stage", quizStage) } }
    fun chooseQuizSubject(value: Int) { quizSubject = QuizOptions.subject(value); put { putInt("quiz_subject", quizSubject) } }

    var quizRewardMax = 10; private set
    var elderReminderMinutes = 0; private set
    private lateinit var elderClock: ElderReminderClock

    fun chooseQuizRewardMax(minutes: Int) {
        quizRewardMax = minutes.coerceIn(1, 120)
        put { putInt("quiz_reward_max", quizRewardMax) }
    }

    fun chooseElderReminder(minutes: Int) {
        elderReminderMinutes = minutes.coerceIn(0, KidsTime.DAY)
        elderClock.reset()
        put { putInt("elder_reminder_minutes", elderReminderMinutes) }
    }

    fun allowedFor(k: KidsKind): List<String> =
        prefs.getString("allowed_${k.key}", null)?.lineSequence()?.filter { it.isNotBlank() }?.toList().orEmpty()

    fun canEnter(target: KidsKind): Boolean =
        allowedFor(target).isNotEmpty() && (target == KidsKind.Elders || LiteSettings.pinSet)

    fun chooseEnabled(on: Boolean) {
        enabled = on
        suspended = on
        put { putBoolean("enabled", on); putBoolean("suspended", suspended) }
        changed()
    }

    fun chooseKind(k: KidsKind) {
        if (kind == k) return
        kind = k
        allowed = allowedFor(k)
        allowedPackages = emptySet()
        blockOthers = prefs.getBoolean("block_others_${k.key}", k == KidsKind.Kids)
        put { putString("kind", k.key); putBoolean("block_others", blockOthers); remove("allowed_packages") }
    }
    fun blockOthersFor(target: KidsKind): Boolean =
        if (target == kind) blockOthers else prefs.getBoolean("block_others_" + target.key, target == KidsKind.Kids)

    fun chooseBlockOthers(on: Boolean, target: KidsKind = kind) {
        if (target == kind) blockOthers = on
        put {
            putBoolean("block_others_${target.key}", on)
            if (target == kind) putBoolean("block_others", on)
        }
    }
    /** As the full app: new rules hold at once, ending time a parent allowed under the old ones. */
    fun chooseRules(r: KidsRules) {
        if (r != rules) {
            val sessionChanged = r.breakEvery != rules.breakEvery || r.breakMinutes != rules.breakMinutes ||
                r.breakRequiresQuiz != rules.breakRequiresQuiz
            val next = if (sessionChanged) usage.copy(allowUntil = 0, breakUntil = 0, continuousMs = 0, quizBudget = 0)
                else usage.copy(allowUntil = 0)
            if (next != usage) saveUsage(next)
        }
        rules = r
        put {
            putInt("weekday_minutes", r.weekdayMinutes); putInt("weekend_minutes", r.weekendMinutes)
            putInt("start_minute", r.startMinute); putInt("end_minute", r.endMinute)
            putInt("break_every", r.breakEvery); putInt("break_minutes", r.breakMinutes)
            putBoolean("break_requires_quiz", r.breakRequiresQuiz)
            putInt(QuizRenewals.LIMIT_KEY, r.quizDailyLimit)
        }
        poke()
    }
    fun chooseAllowed(keys: List<String>, forKind: KidsKind = kind) {
        if (kind == forKind) allowed = keys
        put { putString("allowed_${forKind.key}", keys.joinToString("\n")) }
    }
    /** Home again after a change from the phone page. */
    fun changedElsewhere() = changed()
    fun toggleAllowed(key: String) {
        chooseAllowed(if (key in allowed) allowed - key else allowed + key)
    }
    fun notePackages(pkgs: Set<String>) {
        if (pkgs == allowedPackages) return
        allowedPackages = pkgs
        put { putStringSet("allowed_packages", pkgs) }
    }

    fun start() {
        if (!enabled || !suspended) return
        LiteSettings.relock()
        lastTickAt = 0
        suspended = false
        put { putBoolean("suspended", false) }
        changed()
    }

    fun leave() {
        if (usage.breakUntil > System.currentTimeMillis()) {
            saveUsage(usage.copy(breakUntil = 0, continuousMs = 0, quizBudget = 0))
        }
        chooseEnabled(false)
    }

    /** Earned time respects both the current session interval and the hard daily/bedtime limits. */
    fun completeQuiz(reward: Int): Boolean {
        val now = System.currentTimeMillis()
        if (lockNow(now) != KidsLock.Quiz) {
            poke()
            return false
        }
        val awardMs = QuizRenewals.awardMs(rules.quizDailyLimit, usage.quizRenewalsUsed,
            reward, quizRewardMax, rules.breakEvery, limitToday(now), usage.usedMs)
        if (awardMs == 0L) return false
        val next = usage.copy(continuousMs = 0, breakUntil = 0, allowUntil = 0, quizBudget = awardMs,
            quizRenewalsUsed = QuizRenewals.afterAward(usage.quizRenewalsUsed))
        if (KidsTime.lock(rules, next, now) != null || !saveUsage(next, durable = true)) return false
        poke()
        return true
    }

    internal fun questions(): List<QuizQuestion> {
        val old = prefs.getString("quiz_seen", "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
        val next = QuizBank.round(old.toHashSet(), stage = quizStage, subject = quizSubject,
            parentQuestions = ParentQuizStore.active(app))
        put { putString("quiz_seen", (old + next.map { it.prompt }).distinct().takeLast(180).joinToString("\n")) }
        return next
    }

    private fun changed() { poke(); onChange() }

    private fun rollDay(now: Long) {
        val corrected = restClock.corrected(usage.breakUntil)
        if (corrected != usage.breakUntil) saveUsage(usage.copy(breakUntil = corrected))
        val day = KidsTime.dayOf(now)
        if (day == usageDay) return
        usageDay = day
        val restingUntil = usage.breakUntil.takeIf { !rules.breakRequiresQuiz && it > now && it != Long.MAX_VALUE } ?: 0L
        saveUsage(KidsUsage(breakUntil = restingUntil, allowUntil = usage.allowUntil.takeIf { it > now } ?: 0))
    }

    internal fun saveUsage(u: KidsUsage) { saveUsage(u, durable = false) }

    private fun saveUsage(u: KidsUsage, durable: Boolean): Boolean {
        val editor = prefs.edit().apply {
            putString("usage_day", usageDay)
            if (usage.breakUntil != u.breakUntil) restClock.record(this, u.breakUntil)
            putLong("used_ms", u.usedMs); putLong("continuous_ms", u.continuousMs)
            putLong("break_until", u.breakUntil); putLong("allow_until", u.allowUntil); putLong("quiz_budget", u.quizBudget)
        }
        if (!QuizRenewals.persist(editor, u.quizRenewalsUsed, durable)) return false
        usage = u
        return true
    }

    fun allow(minutes: Int?) {
        val now = System.currentTimeMillis()
        rollDay(now)
        val until = if (minutes == null) KidsTime.startOfNextDay(now) else maxOf(now, usage.allowUntil) + minutes * 60_000L
        saveUsage(usage.copy(allowUntil = until, breakUntil = 0, continuousMs = 0, quizBudget = 0))
        changed()
    }

    fun limitToday(now: Long = System.currentTimeMillis()) = KidsTime.limitMinutes(rules, now)

    fun lockNow(now: Long = System.currentTimeMillis()): KidsLock? {
        if (!active || kind == KidsKind.Elders) return null
        rollDay(now)
        return KidsTime.lock(rules, usage, now)
    }

    // ---- the watch ----

    private var lastTickAt = 0L
    private var previouslyWatching = false
    private var idleMs = 0L
    private var warningRetryAt = 0L
    private var warnedStep = 0
    private var broughtBackAt = Long.MIN_VALUE / 2
    private var quizOrigin: LiteQuizOrigin? = null

    internal fun onQuizWindowChanged(window: ComponentName?) {
        val origin = quizOrigin ?: return
        if (window?.packageName != app.packageName && window != origin.activity) quizOrigin = null
    }

    internal fun clearQuizOrigin() { quizOrigin = null }

    internal fun takeQuizOrigin() = quizOrigin.also { quizOrigin = null }
    private val loop = Runnable { tickNow(); plan() }

    fun poke() {
        if (!started) return
        handler.removeCallbacks(loop)
        handler.post(loop)
    }

    private fun plan() {
        handler.removeCallbacks(loop)
        if (!active) {
            lastTickAt = 0L
            previouslyWatching = false
            if (lock != null) { lock = null; onChange() }
            return
        }
        val cadence = if (readsFront()) FRONT_TICK_MS else TICK_MS
        val deadline = if (previouslyWatching && lock == null && kind == KidsKind.Kids) {
            KidsTime.untilLockMs(rules, usage, System.currentTimeMillis())
        } else null
        handler.postDelayed(loop, minOf(cadence, deadline?.coerceAtLeast(250L) ?: cadence))
    }

    @Suppress("DEPRECATION")
    private fun tickNow() {
        if (!started) return
        val now = System.currentTimeMillis()
        val at = SystemClock.elapsedRealtime()
        val since = if (lastTickAt == 0L) 0L else (at - lastTickAt).coerceAtLeast(0L)
        lastTickAt = at
        val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val interactive = if (Build.VERSION.SDK_INT >= 20) pm.isInteractive else pm.isScreenOn
        val watching = active && interactive && !homeInFront
        // A transition ends the preceding interval. Never charge time on Home to the newly
        // opened player, or discard the last part of the video when the viewer returns.
        val watchedMs = if (active && previouslyWatching && since in 1L..2 * TICK_MS) since else 0L
        if (kind == KidsKind.Elders) {
            previouslyWatching = watching
            if (elderClock.advance(elderReminderMinutes, watchedMs, now)) {
                runCatching { Toast.makeText(app, R.string.quiz_rest_title, Toast.LENGTH_LONG).show() }
            }
            if (lock != null) { lock = null; onChange() }
            return
        }
        rollDay(now)
        if (active) {
            if (watchedMs > 0 || watching && KidsTime.lock(rules, usage, now) == null) idleMs = 0 else idleMs += since
            val next = KidsTime.advance(rules, usage, watchedMs, idleMs, now)
            if (next != usage) saveUsage(next)
        }

        val newLock = if (active) KidsTime.lock(rules, usage, now) else null
        if (newLock !== KidsLock.Quiz) clearQuizOrigin()
        if (newLock === KidsLock.Quiz && lock == null && watching && watchedMs > 0) {
            val origin = LiteQuizOrigin.current(app, allowedPackages)
            quizOrigin = origin
            if (origin == null) QuizMediaPause.note("quiz: no verified foreground player")
            else {
                val pkg = origin.activity.packageName
                QuizMediaPause.request(app, pkg, null) {
                    quizOrigin === origin && active && kind == KidsKind.Kids && pkg in allowedPackages &&
                        (if (homeInFront) origin.canReveal(app) else LiteQuizOrigin.current(app, allowedPackages) == origin)
                }
            }
        }
        previouslyWatching = watching && newLock == null
        if (newLock?.logName != lock?.logName) {
            val why = when {
                newLock != null -> ""
                !active -> " (mode left)"
                usage.allowUntil > now -> " (allowed for ${(usage.allowUntil - now + 59_999) / 60_000} min)"
                else -> ""
            }
            Log.i(TAG, "kids: ${newLock?.logName ?: "unlocked"}$why")
            lock = newLock
            onChange()
        } else lock = newLock
        if (newLock != null && interactive && !homeInFront) bringBack("locked (${newLock.logName})")

        if (watching && newLock == null) warnIfDue(now) else if (newLock != null) warnedStep = 0
        if (watching && readsFront()) keepAway()
    }

    private fun warnIfDue(now: Long) {
        val until = if (active) KidsTime.untilLockMs(rules, usage, now) else null
        val step = when {
            until == null || until > 5 * 60_000L -> 0
            until > 60_000L -> 5
            else -> 1
        }
        if (step != 0 && (warnedStep == 0 || step < warnedStep)) {
            val minutes = ((until!! + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
            val limitMs = usage.quizBudget.takeIf { rules.breakRequiresQuiz && it > 0 } ?: rules.sessionMinutes * 60_000L
            val toBreak = limitMs > 0 && usage.allowUntil <= now && limitMs - usage.continuousMs == until
            val text = app.getString(if (toBreak) R.string.kids_warn_break else R.string.kids_warn, minutes)
            Log.i(TAG, "kids: warning \"$text\"")
            val elapsed = SystemClock.elapsedRealtime()
            if (elapsed < warningRetryAt) return
            val shown = runCatching {
                if (homeInFront) onNotice(text) else Toast.makeText(app, text, Toast.LENGTH_LONG).show()
            }.isSuccess
            if (!shown) { warningRetryAt = elapsed + 30_000L; return }
            warningRetryAt = 0
        }
        warnedStep = step
    }

    private fun bringBack(why: String) {
        val now = SystemClock.uptimeMillis()
        if (now - broughtBackAt < 3_000) return
        broughtBackAt = now
        Log.i(TAG, "kids: bringing Lite back, $why")
        runCatching {
            app.startActivity(Intent(app, HomeActivity::class.java).setAction(Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        }
    }

    /** Up to Android 4.4 the running tasks name the app in front; from 5.0 only Lite's own. */
    private fun readsFront(): Boolean = Build.VERSION.SDK_INT < 21 && active && (blockOthers || lock != null) && !homeInFront

    @Suppress("DEPRECATION")
    private fun keepAway() {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pkg = runCatching { am.getRunningTasks(1).firstOrNull()?.topActivity?.packageName }.getOrNull() ?: return
        if (!keepsAway(pkg)) return
        Log.i(TAG, "kids: kept $pkg away")
        if (lock == null) {
            val label = runCatching { app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            onNotice(app.getString(R.string.kids_blocked, label))
        }
        bringBack("$pkg in front")
    }

    private val appCache = HashMap<String, Boolean>()

    /** As the full app's KidsWatch.keepsAway: apps with a launcher entry and the settings; not keyboards or dialogs. */
    private fun keepsAway(pkg: String): Boolean {
        if (pkg == app.packageName) return false
        if (lock == null && (!blockOthers || pkg in allowedPackages)) return false
        val keyboard = runCatching { Settings.Secure.getString(app.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) }.getOrNull()?.substringBefore('/')
        if (pkg == keyboard) return false
        return appCache.getOrPut(pkg) { runCatching { app.packageManager.getLaunchIntentForPackage(pkg) != null }.getOrDefault(false) } ||
            pkg in HomeActivity.SETTINGS_APPS
    }
}
