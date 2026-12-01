package app.orchard.tv.ui.components

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.InputFilter
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import app.orchard.tv.R
import app.orchard.tv.wallpaper.HOME_GREETING_LIMIT

internal fun editHomeGreeting(context: Context, greeting: String, save: (String) -> Unit) {
    val field = EditText(context).apply {
        setSingleLine(true)
        setTextColor(Color.WHITE)
        setHintTextColor(0xFFAFBCD0.toInt())
        setHint(R.string.profile_greeting_hint)
        imeOptions = EditorInfo.IME_ACTION_DONE
        filters = arrayOf(InputFilter.LengthFilter(HOME_GREETING_LIMIT))
        setText(greeting)
        setSelection(length())
    }
    val inset = (24 * context.resources.displayMetrics.density).toInt()
    val content = FrameLayout(context).apply {
        setPadding(inset, inset / 2, inset, 0)
        addView(field, FrameLayout.LayoutParams(-1, -2))
    }
    val dialog = AlertDialog.Builder(context)
        .setTitle(R.string.profile_greeting)
        .setView(content)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.profile_save) { _, _ -> save(field.text.toString()) }
        .create()
    field.setOnEditorActionListener { _, action, _ ->
        if (action != EditorInfo.IME_ACTION_DONE) false else {
            save(field.text.toString())
            dialog.dismiss()
            true
        }
    }
    dialog.setOnShowListener {
        dialog.window?.setBackgroundDrawable(HaloSettingsMaterial.panel(inset * 0.75f))
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        field.requestFocus()
    }
    dialog.show()
}
