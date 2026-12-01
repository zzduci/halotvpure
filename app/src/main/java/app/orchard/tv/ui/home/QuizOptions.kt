package app.orchard.tv.ui.home

import android.app.AlertDialog
import android.content.Context
import app.orchard.tv.R

internal object QuizOptions {
    const val INTRO = 5
    const val LIFE = 4
    const val LOGIC = 5
    const val SCIENCE = 6

    // The stored IDs of the original options remain valid. Stage 0 is only a legacy value.
    val stages = listOf(
        INTRO to R.string.quiz_stage_intro,
        1 to R.string.quiz_stage_preschool,
        2 to R.string.quiz_stage_12,
        3 to R.string.quiz_stage_34,
        4 to R.string.quiz_stage_56,
    )
    val subjects = listOf(
        0 to R.string.quiz_subject_all,
        1 to R.string.quiz_subject_math,
        2 to R.string.quiz_subject_english,
        3 to R.string.quiz_subject_poetry,
        LIFE to R.string.quiz_subject_life,
        LOGIC to R.string.quiz_subject_logic,
        SCIENCE to R.string.quiz_subject_science,
    )

    fun stage(value: Int) = value.takeIf { it in 0..INTRO } ?: 0
    fun subject(value: Int) = value.takeIf { it in 0..SCIENCE } ?: 0

    fun stageLabel(value: Int) = stages.firstOrNull { it.first == value }?.second ?: R.string.quiz_stage_choose
    fun subjectLabel(value: Int) = subjects.firstOrNull { it.first == value }?.second ?: R.string.quiz_subject_all
}

internal fun quizOptionPicker(
    context: Context, title: Int, options: List<Pair<Int, Int>>, current: Int, save: (Int) -> Unit,
): AlertDialog {
    val checked = options.indexOfFirst { it.first == current }
    val dialog = AlertDialog.Builder(context)
        .setTitle(title)
        .setSingleChoiceItems(options.map { context.getString(it.second) }.toTypedArray(), checked) { view, index ->
            save(options[index].first)
            view.dismiss()
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
    dialog.listView.requestFocus()
    dialog.listView.setSelection(checked.coerceAtLeast(0))
    return dialog
}
