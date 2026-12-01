package app.orchard.tv.lite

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
import java.util.Calendar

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

    @After fun reset() { ReflectionHelpers.setStaticField(Kids::class.java, "started", false) }

    private fun reload() {
        reset()
        Kids.init(context)
    }

    private fun due(watchedMs: Long = 0) {
        prefs.edit().putLong("break_until", Long.MAX_VALUE).putLong("used_ms", watchedMs)
            .putLong("continuous_ms", 0).commit()
        reload()
    }

    @Test fun legacyIsUnlimitedAndSuccessfulAwardSurvivesRecreation() {
        assertEquals(QuizRenewals.UNSET, Kids.rules.quizDailyLimit)
        Kids.chooseRules(Kids.rules.copy(quizDailyLimit = 1))
        due()
        assertFalse(Kids.completeQuiz(0))
        assertTrue(Kids.completeQuiz(5))
        assertFalse(Kids.completeQuiz(5))
        reload()
        assertEquals(1, Kids.usage.quizRenewalsUsed)
        assertEquals(5 * 60_000L, Kids.usage.quizBudget)
        due()
        assertEquals(KidsLock.QuizLimit, Kids.lockNow())
        assertFalse(Kids.completeQuiz(5))
        Kids.chooseRules(Kids.rules.copy(quizDailyLimit = 2))
        assertTrue(Kids.completeQuiz(5))
        assertEquals(2, Kids.usage.quizRenewalsUsed)
    }

    @Test fun unrelatedRuleEditsAndParentExitPreserveEarnedTimeAcrossRestart() {
        due()
        assertTrue(Kids.completeQuiz(5))
        Kids.chooseRules(Kids.rules.copy(weekendMinutes = 30))
        Kids.leave()
        reload()
        assertEquals(5 * 60_000L, Kids.usage.quizBudget)
        assertEquals(1, Kids.usage.quizRenewalsUsed)
        Kids.chooseRules(Kids.rules.copy(breakEvery = 20))
        assertEquals(0L, Kids.usage.quizBudget)
    }

    @Test fun editingDailyRulesKeepsAnActiveTimedRest() {
        Kids.chooseRules(Kids.rules.copy(breakRequiresQuiz = false))
        val until = System.currentTimeMillis() + 300_000L
        prefs.edit().putLong("break_until", until).commit()
        reload()
        Kids.chooseRules(Kids.rules.copy(weekendMinutes = 30))
        assertEquals(until, Kids.usage.breakUntil)
        assertTrue(Kids.lockNow() is KidsLock.Break)
    }

    @Test fun hardLimitBoundsTheAwardAndCountsResetAtLocalMidnight() {
        Kids.chooseRules(Kids.rules.copy(weekdayMinutes = 20, weekendMinutes = 20, quizDailyLimit = 1))
        due(watchedMs = 19 * 60_000L + 45_000L)
        assertTrue(Kids.completeQuiz(5))
        assertEquals(15_000L, Kids.usage.quizBudget)
        val now = System.currentTimeMillis()
        val result = KidsTime.advance(Kids.rules, Kids.usage, 15_000L, 0, now)
        assertEquals(KidsLock.DayUsed, KidsTime.lock(Kids.rules, result, now))
        Kids.chooseRules(Kids.rules.copy(breakRequiresQuiz = false))
        val rest = KidsTime.advance(Kids.rules, Kids.usage, 10 * 60_000L, 0, now)
        assertNotEquals(Long.MAX_VALUE, rest.breakUntil)
        assertEquals(1, Kids.usage.quizRenewalsUsed)
        val midnight = Calendar.getInstance().apply {
            add(Calendar.DATE, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        Kids.lockNow(midnight)
        assertEquals(0, Kids.usage.quizRenewalsUsed)
        assertEquals(0, prefs.getInt(QuizRenewals.USED_KEY, -1))
    }
}

