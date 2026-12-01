package app.orchard.tv.settings

import android.content.Context
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class QuizRenewalTest {
    private val context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences("restricted", Context.MODE_PRIVATE)

    @Before fun configure() {
        prefs.edit().clear().putBoolean("enabled", true).putString("allowed_kids", "player")
            .putInt("break_every", 10).putBoolean("break_requires_quiz", true).commit()
        reload()
    }

    @After fun reset() { ReflectionHelpers.setStaticField(Restricted::class.java, "started", false) }

    private fun reload() {
        reset()
        Restricted.init(context)
    }

    private fun due(watchedMs: Long = 0) {
        Restricted.saveUsage(Restricted.usage.copy(breakUntil = Long.MAX_VALUE, usedMs = watchedMs, continuousMs = 0))
    }

    @Test fun legacyHasNoLimitAndNewLimitAppliesOnlyOnSave() {
        assertEquals(QuizRenewals.UNSET, Restricted.rules.quizDailyLimit)
        repeat(11) { due(); assertTrue(Restricted.completeQuiz(5)) }
        Restricted.chooseRules(Restricted.rules.copy(quizDailyLimit = 3))
        due()
        assertEquals(KidsLock.QuizLimit, Restricted.lockNow())
        Restricted.chooseRules(Restricted.rules.copy(quizDailyLimit = QuizRenewals.UNLIMITED))
        assertTrue(Restricted.completeQuiz(5))
    }

    @Test fun oneAwardPersistsAcrossRestartAndCannotBeRepeated() {
        Restricted.chooseRules(Restricted.rules.copy(quizDailyLimit = 1))
        due()
        assertFalse(Restricted.completeQuiz(0))
        assertEquals(0, Restricted.usage.quizRenewalsUsed)
        assertTrue(Restricted.completeQuiz(5))
        assertFalse(Restricted.completeQuiz(5))
        assertEquals(1, Restricted.usage.quizRenewalsUsed)
        assertEquals(5 * 60_000L, Restricted.untilLockMs())
        reload()
        assertEquals(1, Restricted.usage.quizRenewalsUsed)
        assertFalse(Restricted.completeQuiz(5))
        due()
        assertEquals(KidsLock.QuizLimit, Restricted.lockNow())
        assertFalse(Restricted.completeQuiz(5))
        Restricted.chooseRules(Restricted.rules.copy(quizDailyLimit = 2))
        assertTrue(Restricted.completeQuiz(5))
        assertEquals(2, Restricted.usage.quizRenewalsUsed)
    }

    @Test fun onlyRemainingDailyTimeCanBeGrantedAndParentsCanOverrideTheLock() {
        Restricted.chooseRules(Restricted.rules.copy(weekdayMinutes = 20, weekendMinutes = 20, quizDailyLimit = 1))
        due(watchedMs = 19 * 60_000L + 30_000L)
        assertTrue(Restricted.completeQuiz(5))
        assertEquals(30_000L, Restricted.untilLockMs())
        val now = System.currentTimeMillis()
        Restricted.count(30_000L, 0L, now)
        assertEquals(KidsLock.DayUsed, Restricted.lockNow(now))
        assertFalse(Restricted.completeQuiz(5))
        Restricted.allow(15)
        assertNull(Restricted.lockNow())
        assertEquals(1, Restricted.usage.quizRenewalsUsed)
    }

    @Test fun timedRestIgnoresQuotaAndMidnightResetsIt() {
        Restricted.chooseRules(Restricted.rules.copy(quizDailyLimit = 1))
        due()
        assertTrue(Restricted.completeQuiz(5))
        Restricted.chooseRules(Restricted.rules.copy(breakRequiresQuiz = false))
        val now = System.currentTimeMillis()
        Restricted.count(10 * 60_000L, 0L, now)
        assertTrue(Restricted.lockNow(now) is KidsLock.Break)
        assertEquals(1, Restricted.usage.quizRenewalsUsed)
        assertFalse(Restricted.completeQuiz(5))

        val zone = ZoneId.systemDefault()
        val midnight = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        Restricted.count(0, 0, midnight)
        assertEquals(0, Restricted.usage.quizRenewalsUsed)
        assertEquals(0, prefs.getInt(QuizRenewals.USED_KEY, -1))
    }
}

