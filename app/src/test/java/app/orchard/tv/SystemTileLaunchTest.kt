package app.orchard.tv

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import androidx.compose.ui.geometry.Rect
import androidx.lifecycle.viewModelScope
import app.orchard.tv.apps.AppEntry
import app.orchard.tv.apps.SystemTile
import app.orchard.tv.apps.TileArtFactory
import app.orchard.tv.settings.AerialSettings
import app.orchard.tv.settings.Restricted
import app.orchard.tv.ui.home.PinMode
import android.provider.Settings
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SystemTileLaunchTest {
    @Test fun settingsTileVerifiesOncePerRequestWithARetainedPin() {
        val context = RuntimeEnvironment.getApplication()
        AerialSettings.init(context)
        Restricted.init(context)
        Restricted.chooseEnabled(false)
        AerialSettings.choosePin("1111")
        assertTrue(AerialSettings.locked)
        assertFalse(Restricted.active)
        val component = ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings")
        val info = ActivityInfo().apply {
            packageName = component.packageName; name = component.className; exported = true
            applicationInfo = ApplicationInfo().apply { packageName = component.packageName; flags = ApplicationInfo.FLAG_SYSTEM }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(
            Intent(Settings.ACTION_SETTINGS), ResolveInfo().apply { activityInfo = info },
        )
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        val tile = AppEntry(component.packageName, "Settings", component, false, false, TileArtFactory.forSystem(SystemTile.Settings))
        val vm = MainActivity::class.java.getDeclaredMethod("getVm").apply { isAccessible = true }.invoke(activity) as HomeViewModel
        try {
            val launch = MainActivity::class.java.getDeclaredMethod("launch", AppEntry::class.java, Rect::class.java).apply {
                isAccessible = true
            }
            launch.invoke(activity, tile, null)
            val verification = vm.overlay as Overlay.Pin
            assertEquals(PinMode.Verify, verification.mode)
            assertNull(shadowOf(activity).nextStartedActivityForResult)
            assertTrue(AerialSettings.pinMatches("1111"))
            verification.onDone()
            assertEquals(Overlay.None, vm.overlay)
            assertEquals(Settings.ACTION_SETTINGS, shadowOf(activity).nextStartedActivityForResult?.intent?.action)
            launch.invoke(activity, tile, null)
            assertEquals(PinMode.Verify, (vm.overlay as Overlay.Pin).mode)
            assertNull(shadowOf(activity).nextStartedActivityForResult)
        } finally {
            vm.viewModelScope.cancel()
            AerialSettings.choosePin(null)
        }
    }
    @Test fun stockHomeTileLaunchesWithoutScaleAnimationOptions() {
        val context = RuntimeEnvironment.getApplication()
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        val component = ComponentName("vendor.home", "vendor.home.Home")
        val info = ActivityInfo().apply {
            packageName = component.packageName; name = component.className; exported = true
            applicationInfo = ApplicationInfo().apply { packageName = component.packageName }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            ResolveInfo().apply { activityInfo = info },
        )
        val tile = AppEntry(component.packageName, "Home", component, false, false, TileArtFactory.forSystem(SystemTile.Home))
        MainActivity::class.java.getDeclaredMethod("launch", AppEntry::class.java, Rect::class.java).apply {
            isAccessible = true
        }.invoke(activity, tile, Rect(0f, 0f, 100f, 60f))
        val started = shadowOf(activity).nextStartedActivityForResult
        assertEquals(component, started?.intent?.component)
        assertNull(started?.options)
    }
}
