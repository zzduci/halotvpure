package app.orchard.tv.settings

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class FamilyClocksTest {
    private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("clock-test", 0)

    @Test fun finiteRestSurvivesAWallJumpAndDoesNotResurrectAfterExpiry() {
        val clock = RestClock(prefs, "boot")
        val edit = prefs.edit()
        clock.record(edit, 1_060_000, 1_000_000, 30_000)
        edit.commit()
        assertEquals(2_040_000L, clock.corrected(1_060_000, 2_000_000, 50_000))
        assertEquals(540_000L, clock.corrected(1_060_000, 500_000, 50_000))
        assertEquals(500_000L, clock.corrected(1_060_000, 500_000, 100_000))
        assertEquals(1_060_000L, RestClock(prefs, "new-boot").corrected(1_060_000, 500_000, 2_000))
        assertEquals(Long.MAX_VALUE, clock.corrected(Long.MAX_VALUE, 500_000, 2000))
    }

    @Test fun aShortProcessRestartKeepsElderViewingButALongRestResetsIt() {
        val clock = ElderReminderClock(prefs)
        assertFalse(clock.advance(1, 35_000, 1_000_000))
        val restored = ElderReminderClock(prefs)
        assertTrue(restored.advance(1, 25_000, 1_025_000))
        assertFalse(restored.advance(1, 30_000, 1_055_000))
        assertFalse(restored.advance(1, 10_000, 1_500_000))
        assertFalse(restored.advance(2, 55_000, 1_555_000))
    }
}
