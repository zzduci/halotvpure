package app.orchard.tv.weather

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class WeatherCacheTest {
    private val prefs = RuntimeEnvironment.getApplication()
        .getSharedPreferences("weather", Context.MODE_PRIVATE)

    @Test fun relocationKeepsTheReadingOnlyAtItsOriginalCoordinates() {
        WeatherCache.storeLocatedCity(prefs, 23f, 114f, "A")
        prefs.edit().putLong("fetched_at", 100L).apply()
        WeatherCache.storeLocatedCity(prefs, 23f, 114f, "A")
        assertTrue(WeatherCache.fresh(prefs, 101L))
        WeatherCache.storeLocatedCity(prefs, 24f, 114f, "B")
        assertEquals("B", prefs.getString("place", null))
        assertFalse(WeatherCache.fresh(prefs, 101L))
    }

    @Test fun oldReadingsAndFutureTimestampsAfterClockCorrectionAreStale() {
        val midday = java.util.Calendar.getInstance().apply { set(2026, 0, 10, 12, 0, 0) }.timeInMillis
        prefs.edit().putLong("fetched_at", midday).apply()
        assertFalse(WeatherCache.fresh(prefs, midday - 1))
        assertTrue(WeatherCache.fresh(prefs, midday + 7_200_000L - 1))
        assertFalse(WeatherCache.fresh(prefs, midday + 7_200_000L))
    }

    @Test fun previousLocalDayExpiresEvenWhenLessThanTwoHoursOld() {
        val before = java.util.Calendar.getInstance().apply { set(2026, 0, 10, 23, 59, 0) }.timeInMillis
        prefs.edit().putLong("fetched_at", before).apply()
        assertFalse(WeatherCache.fresh(prefs, before + 120_000L))
    }

    @Test fun returningToAutomaticLocationCannotRestoreThePreviousCityAfterRestart() {
        WeatherCache.storeLocatedCity(prefs, 23f, 114f, "A")
        prefs.edit().putLong("fetched_at", 100L).putBoolean("chosen", true).apply()
        WeatherCache.resetToNetwork(prefs)
        assertFalse(prefs.getBoolean("chosen", true))
        assertNull(prefs.getString("place", null))
        assertFalse(prefs.contains("lat"))
        assertFalse(prefs.contains("lon"))
        assertFalse(prefs.contains("located_at"))
        assertFalse(WeatherCache.fresh(prefs, 101L))
    }
}
