package app.orchard.tv.ui.wallpaper

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import app.orchard.tv.R
import app.orchard.tv.ui.components.Pressable
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "zh-w960dp-h540dp-land-xhdpi")
class RemoteSettingsFocusTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var host: ActivityController<ComponentActivity>? = null
    @After fun close() { compose.runOnUiThread { host?.close() } }

    @Test fun downAtEndOfWallpaperSidebarStaysOnPhoneUpload() {
        compose.runOnUiThread {
            host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            host!!.get().setContent {
                val selected = remember { mutableIntStateOf(0) }
                Row {
                    WallpaperCategorySidebar(selected.intValue, true, remember { FocusRequester() },
                        remember { FocusRequester() }, uploadReady = false) { selected.intValue = it }
                    Pressable(onClick = {}, modifier = Modifier.align(Alignment.Bottom)) {
                        BasicText("Phone reset")
                    }
                }
            }
        }
        compose.waitForIdle()
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        val context = host!!.get()
        compose.onNodeWithText(context.getString(R.string.phone_upload_media)).assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithText(context.getString(R.string.category_saver)).assertIsFocused()
    }

    @Test fun rightFromRemoteCategoryEntersFirstFocusStyle() {
        compose.runOnUiThread {
            host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            host!!.get().setContent {
                val first = remember { FocusRequester() }
                val sidebar = remember { FocusRequester() }
                Row {
                    SettingsSidebar(4, first, sidebar, remember { FocusRequester() }, remember { FocusRequester() }, remember { FocusRequester() }, onSelect = {})
                    Column(Modifier.width(384.dp)) {
                        Choices(R.string.st_focus_style, null, {}, listOf(0 to R.string.st_focus_high, 1 to R.string.st_focus_standard, 2 to R.string.focus_liquid_slide, 3 to R.string.focus_classic_glass_slide), 0, {}, firstFocusRequester = first, firstBackFocusRequester = sidebar)
                        Choices(R.string.st_sounds, null, {}, listOf(0 to R.string.st_sounds_tv, 1 to R.string.st_sounds_aerial), 0, {})
                    }
                }
            }
        }
        compose.waitForIdle()
        val context = host!!.get()
        compose.onNodeWithText(context.getString(R.string.halo_cat_remote)).performTouchInput { click() }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(isFocused() and hasAnyDescendant(hasText(context.getString(R.string.st_focus_high))), useUnmergedTree = true).assertExists()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(isFocused() and hasAnyDescendant(hasText(context.getString(R.string.st_focus_standard))), useUnmergedTree = true).assertExists()
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNode(isFocused() and hasAnyDescendant(hasText(context.getString(R.string.st_focus_high))), useUnmergedTree = true).assertExists()
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNode(isFocused() and hasAnyDescendant(hasText(context.getString(R.string.st_sounds_tv))), useUnmergedTree = true).assertExists()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(isFocused() and hasAnyDescendant(hasText(context.getString(R.string.st_focus_high))), useUnmergedTree = true).assertExists()
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNode(isFocused() and hasAnyDescendant(hasText(context.getString(R.string.halo_cat_remote))), useUnmergedTree = true).assertExists()
    }

    @Test fun leftFromAppearanceChoiceReturnsToSidebar() {
        compose.runOnUiThread {
            host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            host!!.get().setContent {
                val remoteFirst = remember { FocusRequester() }
                val sidebar = remember { FocusRequester() }
                Row {
                    SettingsSidebar(0, remoteFirst, sidebar, remember { FocusRequester() }, remember { FocusRequester() }, remember { FocusRequester() }, onSelect = {})
                    Column(Modifier.width(384.dp)) {
                        CompositionLocalProvider(LocalSettingsSidebarFocus provides sidebar) {
                            Choices(R.string.clock_text_color, null, {}, listOf(0 to "White", 1 to "Black"), 0, {}, firstFocusRequester = remoteFirst)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val appearance = host!!.get().getString(R.string.halo_cat_appearance)
        compose.onNodeWithText(appearance).performTouchInput { click() }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(isFocused() and hasAnyDescendant(hasText("White")), useUnmergedTree = true).assertExists()
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        compose.onNode(isFocused() and hasAnyDescendant(hasText(appearance)), useUnmergedTree = true).assertExists()
    }

    @Test fun leftSkipsADisabledChoiceAndPreservesSegmentMovement() {
        val options = listOf(0 to "X", 1 to "First", 2 to "Second")
        compose.runOnUiThread {
            host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            host!!.get().setContent {
                val remoteFirst = remember { FocusRequester() }
                val sidebar = remember { FocusRequester() }
                Row {
                    SettingsSidebar(2, remoteFirst, sidebar, remember { FocusRequester() }, remember { FocusRequester() }, remember { FocusRequester() }, onSelect = {})
                    Column(Modifier.width(330.dp)) {
                        CompositionLocalProvider(LocalSettingsSidebarFocus provides sidebar) {
                            Choices(R.string.st_sounds, null, {}, options, 1, {}, available = { it != 0 })
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val category = host!!.get().getString(R.string.settings_category_clock)
        fun assertFocus(text: String) {
            compose.onNode(isFocused() and hasAnyDescendant(hasText(text)), useUnmergedTree = true).assertExists()
        }
        compose.onNodeWithText("First").performTouchInput { click() }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertFocus("Second")
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFocus("First")
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertFocus(category)
    }

    @Test fun leftFromFirstChoiceOnWrappedLineReturnsToSameCategory() {
        compose.runOnUiThread {
            host = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            host!!.get().setContent {
                val sidebar = remember { FocusRequester() }
                val first = remember { FocusRequester() }
                Row {
                    SettingsSidebar(2, first, sidebar, remember { FocusRequester() }, remember { FocusRequester() }, remember { FocusRequester() }, onSelect = {})
                    Column(Modifier.width(210.dp)) {
                        CompositionLocalProvider(LocalSettingsSidebarFocus provides sidebar) {
                            Choices(R.string.st_sounds, null, {}, (0..7).map { it to "Choice $it" }, 0, {})
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val choices = (0..7).map { compose.onNodeWithText("Choice $it", useUnmergedTree = true) }
        val tops = choices.map { it.fetchSemanticsNode().boundsInRoot.top }
        val rowStart = tops.indexOfFirst { it > tops.first() + 1f }
        org.junit.Assert.assertTrue("Expected a wrapped row, top coordinates were $tops", rowStart > 0)
        choices[rowStart].performTouchInput { click() }
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        val label = host!!.get().getString(R.string.settings_category_clock)
        compose.onNode(isFocused() and hasAnyDescendant(hasText(label)), useUnmergedTree = true).assertExists()
    }

    private fun key(code: Int) = compose.runOnUiThread {
        host!!.get().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        host!!.get().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
