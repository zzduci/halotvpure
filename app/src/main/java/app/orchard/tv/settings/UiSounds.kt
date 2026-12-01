package app.orchard.tv.settings

import app.orchard.tv.R

/** The app sound sets provide move, confirm, back and boundary samples in that order. */
enum class UiSounds(val key: String, val label: Int, val samples: List<Int> = emptyList()) {
    Aerial("aerial", R.string.st_sounds_aerial, listOf(R.raw.ui_move, R.raw.ui_select, R.raw.ui_back, R.raw.ui_limit)),
    Soft("soft", R.string.sound_soft, listOf(R.raw.soft_move, R.raw.soft_select, R.raw.soft_back, R.raw.soft_limit)),
    Wood("wood", R.string.sound_wood, listOf(R.raw.wood_move, R.raw.wood_select, R.raw.wood_back, R.raw.wood_limit)),
    Pop("pop", R.string.sound_pop, listOf(R.raw.pop_move, R.raw.pop_select, R.raw.pop_back, R.raw.pop_limit)),
    Bell("bell", R.string.sound_bell, listOf(R.raw.bell_move, R.raw.bell_select, R.raw.bell_back, R.raw.bell_limit)),
    Off("off", R.string.st_off);

    companion object {
        fun of(key: String?) = when (key) {
            "tv" -> Soft
            "crystal" -> Aerial
            else -> entries.firstOrNull { it.key == key }
        }
    }
}
