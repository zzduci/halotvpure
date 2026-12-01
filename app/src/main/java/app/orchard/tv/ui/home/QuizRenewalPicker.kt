package app.orchard.tv.ui.home

import android.app.AlertDialog
import android.content.Context
import app.orchard.tv.R
import app.orchard.tv.settings.QuizRenewals

/** Stage the choice in the dialog so Back and Cancel change neither the action nor the limit. */
internal fun quizRenewalPicker(context: Context, current: Int, save: (Int) -> Unit): AlertDialog {
    val choices = (1..QuizRenewals.MAX).toList() + QuizRenewals.UNLIMITED
    var selected = if (current == QuizRenewals.UNSET) QuizRenewals.SUGGESTED else current
    val labels = choices.map { quizRenewalLabel(context, it) }.toTypedArray()
    return AlertDialog.Builder(context)
        .setTitle(R.string.quiz_daily_limit)
        .setSingleChoiceItems(labels, choices.indexOf(selected)) { _, position -> selected = choices[position] }
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ -> save(selected) }
        .show()
}

internal fun quizRenewalLabel(context: Context, limit: Int): String =
    if (limit <= QuizRenewals.UNLIMITED) context.getString(R.string.kids_no_limit)
    else context.getString(R.string.quiz_daily_limit_count, limit)
