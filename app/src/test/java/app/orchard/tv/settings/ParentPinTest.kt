package app.orchard.tv.settings

import android.content.Context
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ParentPinTest {
    private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("pin-policy", Context.MODE_PRIVATE)

    @Test fun legacyIsMigratedOnlyAfterCorrectEntryAndUsesFreshSalt() {
        val digest = MessageDigest.getInstance("SHA-256").digest("aerial:3274".toByteArray())
            .joinToString("") { "%02x".format(it) }
        prefs.edit().putString("pin_hash", digest).commit()
        assertFalse(ParentPin.matches(prefs, "3000", false))
        assertEquals(digest, prefs.getString("pin_hash", null))
        assertTrue(ParentPin.matches(prefs, "3274", false))
        val migrated = prefs.getString("pin_hash", null)!!
        assertTrue(migrated.startsWith("v1:"))
        ParentPin.set(prefs, "3274", false)
        assertNotEquals(migrated, prefs.getString("pin_hash", null))
        assertTrue(ParentPin.matches(prefs, "3274", true))
    }

    @Test fun changingWallTimeDoesNotEndCooldownAndSixthMissRestartsIt() {
        ParentPin.set(prefs, "1234", true)
        repeat(5) { ParentPin.matches(prefs, "4321", false, 1000, 1000) }
        assertFalse(ParentPin.matches(prefs, "1234", false, 900_000, 2000))
        assertFalse(ParentPin.matches(prefs, "4321", false, 0, 61_000))
        assertFalse(ParentPin.matches(prefs, "1234", false, 0, 62_000))
        assertTrue(ParentPin.matches(prefs, "1234", false, 0, 121_000))
    }

    @Test fun fifthTvMissSurvivesReopeningButDoesNotLockPhone() {
        ParentPin.set(prefs, "1234", true)
        repeat(5) { assertFalse(ParentPin.matches(prefs, "4321", false, 1000, 1000)) }
        val reopened = RuntimeEnvironment.getApplication().getSharedPreferences("pin-policy", Context.MODE_PRIVATE)
        assertTrue(ParentPin.matches(reopened, "1234", true, 1001, 1001))
        assertFalse(ParentPin.matches(reopened, "1234", false, 60_999, 60_999))
        assertTrue(ParentPin.matches(reopened, "1234", false, 61_000, 61_000))
        assertFalse(reopened.contains("pin_misses_tv"))
    }
}
