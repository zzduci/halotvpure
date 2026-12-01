package app.orchard.tv.wallpaper

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PhoneAccessTest {
    @Test fun legacyPairingIsReplacedOnceAndCanBeRevokedFromTheTv() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("phone_page", 0).edit().putString("token", "oldtoken").commit()
        val current = PhoneAccess.token(ctx)
        assertEquals(28, current.length)
        assertEquals(current, PhoneAccess.token(ctx))
        val next = PhoneAccess.token(ctx, rotate = true)
        assertNotEquals(current, next)
        assertEquals(next, PhoneAccess.token(ctx))
    }

    @Test fun badLinkCooldownIsBoundedAndIndependentForEachClient() {
        val misses = PhoneLinkMisses()
        repeat(12) { misses.record("peer-a", 10) }
        assertTrue(misses.limited("peer-a", 60_009))
        assertFalse(misses.limited("peer-b", 45))
        assertFalse(misses.limited("peer-a", 60_010))
    }
}
