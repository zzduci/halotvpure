package app.orchard.tv.wallpaper

/** Phone mutations that would change the look or arrangement of the locked desktop. */
internal object DesktopEdits {
    private val paths = setOf(
        "/api/halo/bing/apply", "/api/halo/avatar", "/api/halo/avatar/remove", "/api/halo/video",
        "/api/wallpaper", "/api/setting", "/api/focus", "/api/delete", "/api/videos/delete", "/api/videos/poster",
        "/api/icon", "/api/icon/pick", "/api/icon/reset", "/api/source/name", "/api/source/device",
        "/api/source/pin", "/api/app/name", "/api/layout", "/api/folder/name", "/api/weather/city", "/api/weather/auto",
    )
    private val independentSettings = setOf(
        "uiSounds", "autoCleanIdle", "screensaverMinutes", "screensaverClock", "backStartsScreensaver",
        "flipClock24Hour", "flipClockSeconds", "flipClockSecondsStyle", "aerialQuality",
    )

    fun changesDesktop(path: String) = path in paths
    fun changesSetting(key: String?) = key !in independentSettings
}
