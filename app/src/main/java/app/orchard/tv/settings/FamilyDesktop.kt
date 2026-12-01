package app.orchard.tv.settings

import android.content.SharedPreferences

/** The two restricted desktops share the same preferences on Compose and native Lite. */
internal data class FamilyDesktop(
    val kidsColumns: Int = 4,
    val eldersColumns: Int = 4,
    val followApp: Boolean = true,
    val locked: Boolean = false,
) {
    fun columns(elders: Boolean) = if (elders) eldersColumns else kidsColumns

    fun withColumns(elders: Boolean, columns: Int) =
        if (elders) copy(eldersColumns = columns) else copy(kidsColumns = columns)

    /** A locked profile may be unlocked here. A following request edits its appearance. */
    fun edit(fields: Map<String, String>, elders: Boolean): FamilyDesktop? {
        val raw = fields["dockColumns"]
        val count = if (raw == null) columns(elders) else raw.toIntOrNull()?.takeIf { it in COLUMNS } ?: return null
        if (!elders) return withColumns(false, count)
        val follow = when (fields["followApp"]) { null -> followApp; "0" -> false; "1" -> true; else -> return null }
        val lock = when (fields["desktopLock"]) { null -> locked; "0" -> false; "1" -> true; else -> return null }
        if (locked && (count != eldersColumns || follow != followApp)) return null
        return copy(eldersColumns = count, followApp = follow, locked = lock)
    }

    fun write(prefs: SharedPreferences) {
        prefs.edit().putInt("kids_dock_columns", kidsColumns).putInt("elders_dock_columns", eldersColumns)
            .putBoolean("elders_follow_app", followApp).putBoolean("elders_desktop_locked", locked).apply()
    }

    companion object {
        val COLUMNS = 4..6

        fun read(prefs: SharedPreferences) = FamilyDesktop(
            kidsColumns = prefs.getInt("kids_dock_columns", 4).takeIf { it in COLUMNS } ?: 4,
            eldersColumns = prefs.getInt("elders_dock_columns", 4).takeIf { it in COLUMNS } ?: 4,
            followApp = prefs.getBoolean("elders_follow_app", true),
            locked = prefs.getBoolean("elders_desktop_locked", false),
        )
    }
}
