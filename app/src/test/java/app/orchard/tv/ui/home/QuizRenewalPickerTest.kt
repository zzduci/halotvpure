package app.orchard.tv.ui.home

import android.app.Activity
import android.content.DialogInterface
import app.orchard.tv.settings.QuizRenewals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class QuizRenewalPickerTest {
    @Test fun cancelDoesNotSaveAndConfirmSavesTheSuggestedLimit() {
        Robolectric.buildActivity(Activity::class.java).setup().use { host ->
            var saved: Int? = null
            val cancelled = quizRenewalPicker(host.get(), QuizRenewals.UNSET) { saved = it }
            assertEquals(11, cancelled.listView.count)
            assertEquals(2, cancelled.listView.checkedItemPosition)
            cancelled.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertNull(saved)

            val confirmed = quizRenewalPicker(host.get(), QuizRenewals.UNSET) { saved = it }
            confirmed.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(3, saved)
        }
    }
}
