package app.orchard.tv.settings

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class FamilyDesktopTest {
    @Test fun existingInstallationsKeepFourColumnsAndEldersFollowAppByDefault() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("family-desktop-test", Context.MODE_PRIVATE)
        assertTrue(prefs.edit().clear().commit())
        val previous = FamilyDesktop.read(prefs)
        assertEquals(4, previous.kidsColumns)
        assertEquals(4, previous.eldersColumns)
        assertTrue(previous.followApp)
        assertFalse(previous.locked)

        val changed = previous.withColumns(false, 5).withColumns(true, 6).copy(locked = true)
        changed.write(prefs)
        assertEquals(changed, FamilyDesktop.read(prefs))
    }

    @Test fun aLockedElderProfileRequiresUnlockBeforeAnAppearanceEdit() {
        val locked = FamilyDesktop(eldersColumns = 5, locked = true)
        assertNull(locked.edit(mapOf("dockColumns" to "6"), elders = true))
        assertNull(locked.edit(mapOf("followApp" to "0", "desktopLock" to "0"), elders = true))
        val unlocked = requireNotNull(locked.edit(mapOf("desktopLock" to "0"), elders = true))
        assertFalse(unlocked.locked)
        assertEquals(6, unlocked.edit(mapOf("dockColumns" to "6"), elders = true)?.eldersColumns)
        assertEquals(6, locked.edit(mapOf("dockColumns" to "6"), elders = false)?.kidsColumns)
        assertNull(locked.edit(mapOf("dockColumns" to "7"), elders = false))
    }
}
