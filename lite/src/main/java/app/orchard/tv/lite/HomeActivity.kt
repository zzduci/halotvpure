package app.orchard.tv.lite

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.IntentFilter
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.widget.FrameLayout
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Aerial Lite's only Activity: Home. Holds Home, the panels and the screensaver, and routes every
 * key itself; loading runs on one background thread so the main thread only places views. Home is
 * arranged as the full app's HomeViewModel arranges it: the shared LayoutStore (order, folders,
 * hidden apps, the first run's order) over the apps with the names typed on the phone page.
 */
class HomeActivity : Activity(), HomeView.Host {
    @Suppress("DEPRECATION")
    override fun onLowMemory() {
        super.onLowMemory()
        Shapes.trimMemory()
    }

    private lateinit var root: FrameLayout
    private lateinit var home: HomeView
    private lateinit var layout: LayoutStore
    /** The panels open, the top one taking keys: a folder under an app's menu, say. */
    private val panels = ArrayList<Sheet>()
    private var saver: SaverView? = null
    private var backdrop: Drawable? = null
    /** The wallpaper as Home shows it, for the clock screensaver's light. */
    private var wallpaperPicture: Bitmap? = null
    private var publishedFrost: Bitmap? = null
    private var ambientTile: Bitmap? = null
    private var shownWindowBackdrop: Drawable? = null
    private var appBackdrop: Drawable? = null
    private var appBackdropColor: Int? = null
    /** The grid's background: the frosted wallpaper as the plate's milky glass, not darkened, stretched (the full app's, issue #727). */
    private var inGrid = false
    private var all: List<AppEntry> = emptyList()
    private var folderApps: Map<String, List<AppEntry>> = emptyMap()
    private var hiddenApps: List<AppEntry> = emptyList()
    private val folderTiles = HashMap<String, Pair<String, Bitmap>>()
    private val work = Executors.newSingleThreadExecutor()
    // A slow online library must not queue ahead of local wallpaper and tile redraws.
    private val network = Executors.newSingleThreadExecutor()
    @Volatile private var destroyed = false
    @Volatile private var backdropGeneration = 0
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var resumed = false
    private var pendingBootApp: Runnable? = null
    /** The key whose press woke the screensaver: its repeats and release are not for Home. */
    private var swallow = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Ui.init(this)
        TileFactory.useScreen()
        LiteSettings.init(this)
        Kids.init(this)
        Kids.onChange = ::kidsChanged
        Kids.onNotice = { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        kidsWas = Kids.kind.takeIf { Kids.active }
        familyDesktopWas = Kids.desktop.takeIf { Kids.active }
        Wallpapers.init(this)
        AppNames.init(this)
        Net.init(this)
        LiteOnlineUpdates.init(this)
        Weather.init(this)
        Sounds.init(this)
        layout = LayoutStore(this)
        migrateOldLayout()
        root = FrameLayout(this)
        home = HomeView(this, this)
        root.addView(home)
        setContentView(root)
        hideBars()
        work.execute {
            DesktopAvatar.ensureLoaded(applicationContext)
            handler.post { if (!destroyed && DesktopAvatar.bitmap != null) home.applySettings() }
        }
        loadBackdrop()
        loadApps()
        refreshDaily()
        PhoneServer.listen(this, phoneOps)
        registerReceiver(packages, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        })
        @Suppress("DEPRECATION")
        registerReceiver(connectivity, IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION))
        registerReceiver(clockSet, IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        if (savedInstanceState == null && SystemClock.elapsedRealtime() < 3 * 60 * 1000L) openBootApp()
    }

    /** The first builds kept Home's order as a JSON array in "lite"; LayoutStore keeps it its own way. */
    private fun migrateOldLayout() {
        val old = getSharedPreferences("lite", MODE_PRIVATE)
        if (!old.contains("order") && !old.contains("hidden")) return
        old.edit().clear().apply()
    }

    override fun onDestroy() {
        if (!::home.isInitialized) { destroyed = true; work.shutdownNow(); network.shutdownNow(); handler.removeCallbacksAndMessages(null); super.onDestroy(); return }
        destroyed = true
        backdropGeneration++
        Kids.onChange = {}
        Kids.onNotice = {}
        unregisterReceiver(packages)
        unregisterReceiver(connectivity)
        unregisterReceiver(clockSet)
        hideSaver()
        if (Glass.frost === publishedFrost) Glass.frost = null
        publishedFrost = null
        PhoneServer.stop()
        work.shutdownNow()
        network.shutdownNow()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) directionalKeys.clear()
        if (hasFocus) hideBars()
        // A window of the TV's over the screensaver: one of its own keys was pressed, whose lift
        // then went to that window (Coocaa C10's hotkey popup, issue #915; as in the full app).
        if (!hasFocus && resumed && saver != null) hideSaver()
    }

    /**
     * TVs have no navigation bar; Android-x86 and a few boxes do. HIDE_NAVIGATION alone, without
     * 4.4's immersive flags: those show a "swipe down to exit full screen" dialog the first time,
     * and a remote has no way to swipe.
     */
    @Suppress("DEPRECATION")
    private fun hideBars() {
        val id = Resources.getSystem().getIdentifier("config_showNavigationBar", "bool", "android")
        val navBar = id != 0 && Resources.getSystem().getBoolean(id)
        root.systemUiVisibility = if (navBar) android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION else android.view.View.SYSTEM_UI_FLAG_LOW_PROFILE
    }

    override fun onStart() {
        super.onStart()
        BackgroundMemory.foreground()
    }

    override fun onStop() {
        super.onStop()
        if (::home.isInitialized && !isChangingConfigurations && !isFinishing)
            BackgroundMemory.background { LiteSettings.showDeviceCapacity && !Kids.elderHome }
    }

    override fun onResume() {
        super.onResume()
        if (!::home.isInitialized) return
        LiteHomeGuard.noteHomeVisible(this)
        LiteOnlineUpdates.homeResumed()
        resumed = true
        home.setIconActive(true)
        LiteOnlineUpdates.check(this)
        Kids.homeInFront = true
        home.refreshClock()
        showNetwork()
        showWeather()
        refreshDaily()
        handler.removeCallbacks(weatherTick)
        weatherTick.run()
        resetIdle()
        work.execute { if (resumed && !destroyed) TclMs901Sources.backToStorage(applicationContext) }
        if (SystemIntents.settingsBounced(this)) handler.postDelayed({
            if (resumed && hasWindowFocus()) SystemIntents.showXiaomiSettingsPopup(this)
        }, 400)
    }

    override fun onPause() {
        if (!::home.isInitialized) { super.onPause(); return }
        pendingBootApp?.let(handler::removeCallbacks)
        pendingBootApp = null
        cleanupEpoch++
        handler.removeCallbacks(idleCleanup)
        handler.removeCallbacks(weatherTick)
        handler.removeCallbacks(dailyRetry)
        resumed = false
        home.pauseClock()
        home.setIconActive(false)
        Kids.clearQuizOrigin()
        returnAfterQuiz = null
        Kids.homeInFront = false
        handler.removeCallbacks(idle)
        (panels.lastOrNull() as? AnnouncementSheet)?.let { closePanel() }
        hideSaver()
        // Back on Home the PIN is asked again (the full app relocks when an app opens).
        LiteSettings.relock()
        LiteOnlineUpdates.homePaused()
        super.onPause()
    }

    private val weatherTick = object : Runnable {
        override fun run() {
            if (!resumed || destroyed) return
            if (LiteSettings.showWeather || Kids.elderHome) {
                Weather.refreshIfStale({ network.execute(it) }) { handler.post { if (!destroyed && resumed) showWeather() } }
            }
            refreshDaily()
            handler.postDelayed(this, 60_000L)
        }
    }

    private val clockSet = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!resumed || destroyed) return
            home.refreshClock()
            saver?.refreshTime()
            panels.forEach { (it as? ControlCenter)?.refreshTime() }
            refreshDaily(soon = true, newDay = intent.action == Intent.ACTION_DATE_CHANGED)
        }
    }

    private fun showWeather() {
        home.clock.weather = if (LiteSettings.showWeather || Kids.elderHome) Weather.line(this) else null
    }

    /** The Home key while Home is in front: back to the first tile, as the full app does. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!::home.isInitialized) return
        // Some Skyworth/Coocaa firmwares answer Home by starting the home component themselves,
        // with no action and no category (7S77_M2, Android 8.0, issue #1508, the full app; not
        // tried on a Lite TV). Lite's own starts of this activity carry ACTION_MAIN.
        val homeByComponent = intent.action == null && intent.component?.packageName == packageName
        if (intent.hasCategory(Intent.CATEGORY_HOME) || homeByComponent) {
            TclMs901Sources.homeRequested()
            work.execute { if (resumed && !destroyed) TclMs901Sources.backToStorage(applicationContext) }
            hideSaver()
            closeAll()
            home.reset()
            kidsChanged()
        }
    }

    /** Keys whose press came here and which have not been lifted yet. */
    private val keysDown = HashSet<Int>()

    private val directionalKeys = DirectionalKeyFilter()

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        resetIdle()
        // A lift whose press never reached us still wakes the screensaver: some remotes' keys are
        // pressed for a vendor hotkey service and only lifted for the app (Coocaa C10, issue #915).
        val loneLift = e.action == KeyEvent.ACTION_UP && !e.isCanceled && !keysDown.contains(e.keyCode)
        if (e.action == KeyEvent.ACTION_DOWN) keysDown.add(e.keyCode) else keysDown.remove(e.keyCode)
        if (saver != null) {
            if (e.action == KeyEvent.ACTION_DOWN) {
                swallow = e.keyCode
                hideSaver()
            } else if (loneLift) {
                hideSaver()
            }
            return true
        }
        if (e.keyCode == swallow) {
            if (e.action == KeyEvent.ACTION_UP) swallow = -1
            return true
        }
        if (directionalKeys.consumes(e)) return true
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) Sounds.key(e.keyCode)
        panels.lastOrNull()?.let { if (it.onKey(e)) return true; return super.dispatchKeyEvent(e) }
        if (home.onKey(e)) return true
        return super.dispatchKeyEvent(e)
    }

    // ---- loading ----

    /** "My Photos, in turn" on to its next photo when due: on coming back to Home and each minute while up. */
    private var capacityPending = false
    override fun minute() {
        if (!resumed || destroyed) return
        panels.forEach { (it as? ControlCenter)?.refreshTime() }
        if (Wallpapers.rotationDue()) loadBackdrop()
        if (capacityPending) return
        capacityPending = true
        work.execute {
            val value = HaloClockView.readCapacity(applicationContext)
            handler.post {
                capacityPending = false
                if (!destroyed && resumed) home.clock.updateCapacity(value)
            }
        }
    }

    private var displayedBackdropKey: String? = null

    private fun loadBackdrop() {
        if (destroyed) return
        val request = ++backdropGeneration
        val displayed = displayedBackdropKey
        work.execute {
            if (destroyed || request != backdropGeneration) return@execute
            val b = runCatching { Wallpapers.loadIfChanged(displayed) }
                .onFailure { Log.w(TAG, "wallpaper ${Wallpapers.selectedId}", it) }.getOrNull() ?: return@execute
            handler.post {
                if (destroyed || isFinishing || request != backdropGeneration) {
                    b.home.recycle(); b.frost.recycle()
                    return@post
                }
                displayedBackdropKey = b.key
                backdrop = BitmapDrawable(resources, b.home)
                wallpaperPicture = b.home
                publishedFrost = b.frost
                Glass.frost = b.frost
                home.setGlass(b.frost.takeUnless { Kids.elderHome && Kids.desktop.followApp })
                home.setWallpaperSamples(b.home)
                applyHomeBackdrop()
            }
        }
    }

    override fun ambientTileChanged(tile: Bitmap?) {
        ambientTile = tile
        if (Kids.elderHome && Kids.desktop.followApp) applyHomeBackdrop()
    }

    private fun applyHomeBackdrop() {
        if (saver != null || !::home.isInitialized) return
        val follow = Kids.elderHome && Kids.desktop.followApp
        val picture = if (follow) {
            val color = DesktopText.appColor(ambientTile) ?: 0xFF27466E.toInt()
            val bright = DesktopText.tint(color, 0.58f, 12)
            if (appBackdropColor != bright) {
                appBackdropColor = bright
                appBackdrop = android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    intArrayOf(bright, DesktopText.tint(color, 0.16f, 6)),
                )
            }
            home.setFollowAppSample(bright)
            appBackdrop
        } else {
            home.setFollowAppSample(null)
            backdrop
        }
        if (picture != null && shownWindowBackdrop !== picture) {
            shownWindowBackdrop = picture
            window.setBackgroundDrawable(picture)
        }
    }

    private var dailyCheckedAt = 0L

    /**
     * Bing's photo of the day: looked at again when Home is back, at most every three hours, and
     * after a failed fetch as soon as a network comes up ([networkUp]) or half an hour on. Home
     * started at boot before Wi-Fi joined failed once and stayed in front, so it never looked
     * again (Lite in /system, ZTE W152D, Android 11, issue #1443). A clock change or a retry for an
     * unpublished picture bypasses the resume throttle (Aerial #1750).
     */
    private fun refreshDaily(networkUp: Boolean = false, soon: Boolean = false, newDay: Boolean = false) {
        val retry = soon || Wallpapers.dailyFailed && (networkUp || SystemClock.elapsedRealtime() - dailyCheckedAt >= DAILY_RETRY_MS)
        if (!retry && SystemClock.elapsedRealtime() - dailyCheckedAt < 3 * 60 * 60 * 1000L && dailyCheckedAt != 0L) return
        dailyCheckedAt = SystemClock.elapsedRealtime()
        handler.removeCallbacks(dailyRetry)
        network.execute {
            if (destroyed) return@execute
            val added = Wallpapers.refreshDaily(newDay)
            if (Wallpapers.dailyFailed || !Wallpapers.hasTodaysDaily()) handler.post {
                if (resumed && !destroyed && !isFinishing) {
                    handler.removeCallbacks(dailyRetry)
                    handler.postDelayed(dailyRetry, DAILY_RETRY_MS)
                }
            }
            if (!added) return@execute
            handler.post {
                if (destroyed) return@post
                Wallpapers.rebuildList()
                if (Wallpapers.selectedId.startsWith("daily:") || Wallpapers.resolve()?.kind == WallpaperKind.Daily) loadBackdrop()
                (panels.lastOrNull() as? Personalize)?.wallpapersChanged()
            }
        }
    }

    /** The face size the tiles were last loaded at (AppCatalog.faceW). */
    private var loadedFaceW = 0
    private var loadedCorner = HomeView.CORNER

    /** Another number of apps a row: the faces again at the new size, as the full app's artwork. */
    private fun refaceIfResized() {
        if (loadedFaceW == 0 || (loadedFaceW == AppCatalog.faceW && loadedCorner == HomeView.CORNER)) return
        folderTiles.clear()
        loadApps()
    }

    private fun loadApps() {
        if (destroyed) return
        loadedFaceW = AppCatalog.faceW
        loadedCorner = HomeView.CORNER
        work.execute {
            if (destroyed) return@execute
            val started = System.currentTimeMillis()
            // Home first, with stand-ins for tiles not made yet; then the real ones as they come.
            val first = AppCatalog.load(this, quick = true)
            Log.i(TAG, "${first.size} apps in ${System.currentTimeMillis() - started} ms")
            handler.post { if (!destroyed && !isFinishing) { all = first; arrange() } }
            if (first.any { it.placeholder }) {
                val list = AppCatalog.load(this) { batch -> handler.post { if (!destroyed && !isFinishing) replace(batch) } }
                Log.i(TAG, "${list.size} tiles made in ${System.currentTimeMillis() - started} ms")
            }
            AppCatalog.prune(this, first.mapTo(HashSet()) { it.key })
            // The icon library's pictures, once Home is up; new ones redraw those tiles.
            try {
                network.execute {
                    if (!destroyed && runCatching { IconLibrary.refresh(AppCatalog.installed) }.getOrDefault(false))
                        handler.post { if (!destroyed) reload.run() }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                // Activity was destroyed while its last tile batch was finishing.
            }
        }
    }

    /** Tiles that are ready take the place of their stand-ins. */
    private fun replace(batch: List<AppEntry>) {
        val byKey = HashMap<String, AppEntry>()
        for (e in batch) byKey[e.key] = e
        all = all.map { byKey[it.key] ?: it }
        arrange()
    }

    private val reload = Runnable { loadApps() }

    /**
     * A network or VPN coming or going (a VPN's tunnel sends CONNECTIVITY_ACTION too). The pill
     * showed Wi-Fi whatever the network until it took the VPN badge (issue #809).
     */
    private val connectivity = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            showNetwork()
            val connected = runCatching {
                (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetworkInfo?.isConnected == true
            }.getOrDefault(false)
            if (!connected) return
            // What failed before the network was there (issue #1443).
            if (Wallpapers.dailyFailed) refreshDaily(networkUp = true)
            Weather.refreshIfStale({ network.execute(it) }, networkUp = true) { handler.post { if (!destroyed) showWeather() } }
        }
    }

    private val dailyRetry = Runnable { refreshDaily(soon = true) }

    private fun showNetwork() {
        work.execute {
            val net = ControlCenter.network(this)
            handler.post {
                if (!destroyed) home.setBarNetwork(net)
            }
        }
    }

    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handler.removeCallbacks(reload)
            handler.postDelayed(reload, 500)
        }
    }

    /** Home's tiles, as the full app's HomeViewModel.arrange: names from the phone page first. */
    private fun arrange() {
        val named = all.map { e -> AppNames.of(e.key)?.let(e::named) ?: e }
        val arranged = layout.arrange(named) { folder, inside -> folderEntry(folder, folderTile(folder, inside)) }
        folderApps = arranged.folders
        hiddenApps = arranged.hidden
        // Every app Kids and Elders mode can show: Home's with each folder's in its place, then the hidden ones.
        kidsCandidates = arranged.home.flatMap { e -> e.folder?.let { arranged.folders[it.id].orEmpty() } ?: listOf(e) } + arranged.hidden
        if (Kids.enabled) Kids.notePackages(kidsCandidates.filter { it.key in Kids.allowed }.mapTo(HashSet()) { it.component.packageName })
        home.setApps(if (Kids.active) Kids.allowed.mapNotNull { k -> kidsCandidates.firstOrNull { it.key == k } } else arranged.home)
        (panels.lastOrNull() as? FolderView)?.let { open ->
            val inside = folderApps[open.folderId]
            if (inside.isNullOrEmpty()) closePanel() else open.setApps(inside)
        }
    }

    /** A folder's picture, made again only when what it shows changes. */
    private fun folderTile(folder: Folder, inside: List<AppEntry>): Bitmap {
        val shown = inside.take(9)
        val key = shown.joinToString(",") { it.key + if (it.placeholder) "~" else "" }
        folderTiles[folder.id]?.takeIf { it.first == key }?.let { return it.second }
        val art = TileFactory.forFolder(shown.map { it.tile })
        val face = Shapes.face(art, AppCatalog.faceW, AppCatalog.faceH, Ui.px(12f * HomeView.FOCUS_SCALE), Ui.px(0.5f * HomeView.FOCUS_SCALE))
        art.recycle()
        folderTiles[folder.id] = key to face
        return face
    }

    /** Any app by its key, on Home, in a folder or hidden. */
    private fun entry(key: String): AppEntry? =
        home.apps.firstOrNull { it.key == key } ?: folderApps.values.flatten().firstOrNull { it.key == key } ?: hiddenApps.firstOrNull { it.key == key }

    // ---- HomeView.Host ----

    override fun launch(app: AppEntry) = launch(app, parentVerified = false)

    private fun launch(app: AppEntry, parentVerified: Boolean) {
        // Kids and Elders mode opens only its own tiles, and none while locked.
        if (Kids.active && (app.key !in Kids.allowed || Kids.lock != null)) return
        try {
            // Keep vendor route discovery inside the launch recovery boundary as well.
            // The TV's settings sit behind the parental PIN, as in the full app.
            if (!parentVerified && LiteSettings.pinSet &&
                (AppCatalog.isSettingsTile(app.key) || isSettingsApp(app.component.packageName))) {
                verifyParentIfConfigured { launch(app, parentVerified = true) }
                return
            }
            if (app.folder == null && AppCatalog.isSettingsTile(app.key)) {
                if (!SystemIntents.openSettings(this)) Toast.makeText(this, R.string.unavailable, Toast.LENGTH_SHORT).show()
                return
            }
            startActivity(app.launchIntent())
        } catch (t: Throwable) {
            Log.w(TAG, "could not open ${app.key}", t)
            if (t is SecurityException && openStandIn(app)) return
            Toast.makeText(this, getString(R.string.launch_failed, app.label), Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * An entry of the same page that Aerial may start, for one that needs a permission it cannot
     * hold: Xiaomi's PatchWall lists `.MainActivityUserMode`, which requires its signature
     * permission HOME_STATE, beside `.MainActivity`, which shows the same home and needs none
     * (MiTV-ANSP0, Android 9, issue #971; the full app's StandIn).
     */
    private fun openStandIn(app: AppEntry): Boolean {
        val pkg = app.component.packageName
        val blocked = app.component.className
        val open = runCatching {
            packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).setPackage(pkg), 0)
        }.getOrNull().orEmpty().mapNotNull { r ->
            val a = r.activityInfo ?: return@mapNotNull null
            val allowed = a.exported && (a.permission == null ||
                checkPermission(a.permission, android.os.Process.myPid(), android.os.Process.myUid()) == PackageManager.PERMISSION_GRANTED)
            if (allowed) a.name else null
        }
        val name = open.filter { it != blocked && blocked.startsWith(it) }.maxByOrNull { it.length } ?: return false
        return runCatching {
            startActivity(Intent(Intent.ACTION_MAIN).setComponent(ComponentName(pkg, name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
    }

    private fun isSettingsApp(pkg: String) = pkg in SETTINGS_APPS ||
        runCatching { packageManager.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName == pkg }.getOrDefault(false)

    override fun openFolder(folder: AppEntry) {
        val f = folder.folder ?: return
        val inside = folderApps[f.id] ?: return
        showPanel(FolderView(this, ::closePanel, f.id, f.name, inside, launch = ::launch, menu = { app, tile -> openMenu(app, tile) },
            moveTo = { key, target -> layout.moveInFolder(key, target); arrange() }), keepBelow = false)
    }

    override fun openMenu(app: AppEntry, tile: android.view.View) {
        // Nothing to rearrange in Kids and Elders mode (#1013), nor on a locked Home: say where it unlocks.
        if (Kids.active) return
        if (LiteSettings.notifyLockedDesktop(this)) return
        showMenu(app, tileRect(tile), MenuPage.Main)
    }

    private enum class MenuPage { Main, Folders, Rename }

    /**
     * A tile's menu, as the full app's AppMenu: an app's (move or take out of its folder, into a
     * folder, hide, the phone page's picture, info, what the TV starts on, uninstall), or a
     * folder's (move, rename, ungroup). Sub-pages come back to the main page with Back.
     */
    private fun showMenu(app: AppEntry, anchor: android.graphics.RectF, page: MenuPage) {
        val folder = app.folder
        val holder = layout.folderHolding(app.key)
        val rows = ArrayList<MenuRow>()
        fun add(glyph: Glyph, text: Int, trailing: String? = null, destructive: Boolean = false, action: () -> Unit) {
            rows += MenuRow(this, glyph, getString(text), trailing, destructive).apply { this.action = action }
        }
        fun addText(glyph: Glyph, text: String, action: () -> Unit) {
            rows += MenuRow(this, glyph, text).apply { this.action = action }
        }
        var title = app.label
        when (page) {
            MenuPage.Main -> if (folder != null) {
                add(Glyph.Move, R.string.menu_move) { closeMenu(); home.startMove(app) }
                add(Glyph.Pencil, R.string.menu_rename_folder, "›") { showMenu(app, anchor, MenuPage.Rename) }
                add(Glyph.Folder, R.string.menu_ungroup) { closeMenu(); layout.ungroup(folder.id); folderTiles.remove(folder.id); arrange() }
            } else {
                // In a folder too: its apps keep an order of their own (issue #1344).
                add(Glyph.Move, R.string.menu_move) {
                    closeMenu()
                    val open = panels.lastOrNull() as? FolderView
                    if (holder != null && open != null) open.startMove(app.key) else home.startMove(app)
                }
                if (holder != null) add(Glyph.Folder, R.string.menu_out_of_folder) { closeMenu(); layout.takeOutOfFolder(app.key); arrange() }
                add(Glyph.Folder, R.string.menu_to_folder, "›") { showMenu(app, anchor, MenuPage.Folders) }
                add(Glyph.EyeSlash, R.string.menu_hide) { closeMenu(); layout.hide(app.key); arrange() }
                // A picture chosen on the phone page; changing it is done there.
                if (CustomIcons.has(app.key)) add(Glyph.Photo, R.string.menu_reset_icon) {
                    closeMenu()
                    CustomIcons.clear(app.key)
                    reload.run()
                }
                add(Glyph.Info, R.string.menu_info) {
                    closeAll()
                    showPanel(AppInfoSheet(this, ::closePanel, app.label, app.component.packageName, ::verifyParentIfConfigured))
                }
                // What the TV starts on, for homes that switch it on to watch something.
                val boots = LiteSettings.bootApp == app.key
                add(if (boots) Glyph.Check else Glyph.Power, if (boots) R.string.menu_boot_off else R.string.menu_boot_on) {
                    closeMenu()
                    LiteSettings.chooseBootApp(if (boots) null else app.key)
                }
                if (app.removable) add(Glyph.Trash, R.string.menu_uninstall, destructive = true) {
                    closeAll()
                    val pkg = app.component.packageName
                    val uninstall = {
                        if (!SystemIntents.requestUninstall(this, pkg)) {
                            showPanel(AppInfoSheet(this, ::closePanel, app.label, pkg, ::verifyParentIfConfigured))
                            Toast.makeText(this, R.string.lite_system_uninstall_unavailable, Toast.LENGTH_LONG).show()
                        }
                    }
                    if (pkg == packageName) verifyParentIfConfigured(uninstall) else uninstall()
                }
            }
            MenuPage.Folders -> {
                title = getString(R.string.menu_to_folder)
                add(Glyph.Folder, R.string.menu_new_folder) { closeMenu(); putInFolder(app, null) }
                // The folder the app is already in is not offered.
                for (f in layout.folders().filter { it.id != holder?.id }) addText(Glyph.Folder, f.name) { closeMenu(); putInFolder(app, f.id) }
            }
            MenuPage.Rename -> {
                title = getString(R.string.menu_rename_folder)
                val current = folder?.name
                // The folder's own name first, ticked, so OK on it changes nothing.
                val names = resources.getStringArray(R.array.folder_names).toList()
                for (name in listOfNotNull(current) + names.filter { it != current }) {
                    addText(if (name == current) Glyph.Check else Glyph.Pencil, name) {
                        closeMenu()
                        folder?.let { layout.renameFolder(it.id, name); arrange() }
                    }
                }
            }
        }
        // A sub-page replaces the main one; Back goes to it again.
        if (panels.lastOrNull() is TileMenu) panels.removeAt(panels.size - 1).also { root.removeView(it) }
        val back: () -> Unit = if (page == MenuPage.Main) ::closeMenu else { { showMenu(app, anchor, MenuPage.Main) } }
        showPanel(TileMenu(this, back, title, anchor, rows), keepBelow = true)
    }

    private fun closeMenu() {
        if (panels.lastOrNull() is TileMenu) closePanel()
    }

    /** As the full app's putInFolder: a new folder is named after what the app is, numbered when taken. */
    private fun putInFolder(app: AppEntry, id: String?) {
        val names = resources.getStringArray(R.array.folder_names)
        // Firmware apps are what most folders on a TV are for.
        val base = if (!app.removable) names[0] else getString(R.string.folder_default)
        val taken = layout.folders().map { it.name }.toSet()
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base $it" }.first { it !in taken }
        layout.putInFolder(app.key, id, name)
        arrange()
    }

    /** Where [tile]'s picture is on screen, at its focused size. */
    private fun tileRect(tile: android.view.View): android.graphics.RectF {
        val loc = IntArray(2)
        tile.getLocationInWindow(loc)
        val ext = Ui.px(HomeView.TILE_EXT) * tile.scaleX
        // getLocationInWindow gives the scaled view's top left.
        return android.graphics.RectF(loc[0] + ext, loc[1] + ext, loc[0] + tile.width * tile.scaleX - ext, loc[1] + tile.height * tile.scaleY - ext)
    }

    override fun openControlCenter() = showControlCenter(CcPage.Main)

    override fun openWallpaperSettings() = openPersonalize(0)

    override fun openNetworkSettings() {
        if (Kids.active) return
        verifyParentIfConfigured {
            if (Kids.active) return@verifyParentIfConfigured
            if (SystemIntents.openNetworkPage(this, home.ethernet) || SystemIntents.openSettings(this)) closeAll()
            else Toast.makeText(this, R.string.lite_system_network_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    override fun activateShortcut(shortcut: DesktopShortcut) {
        if (Kids.active) return
        val fromDesktop = panels.isEmpty()
        when (shortcut) {
            DesktopShortcut.Input -> {
                if (SystemIntents.xiaomiInputs(this).isNotEmpty() || SystemIntents.hasMstarInputFirmware(this))
                    showControlCenter(CcPage.Inputs, fromDesktop)
                else if (SystemIntents.openInputsPanel(this) || SystemIntents.openInputPicker(this)) closeAll()
                else showControlCenter(CcPage.Inputs, fromDesktop)
            }
            DesktopShortcut.Network -> openNetworkSettings()
            DesktopShortcut.Clean -> cleanBackground()
            DesktopShortcut.Power -> showControlCenter(CcPage.Power, fromDesktop)
            DesktopShortcut.Wallpaper -> {
                if (!LiteSettings.notifyLockedDesktop(this) && Wallpapers.shuffle()) loadBackdrop()
                else Toast.makeText(this, R.string.lite_shuffle_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private var cleaning = false
    private fun cleanBackground() {
        if (cleaning) return
        cleaning = true
        val app = applicationContext
        work.execute {
            val result = LiteBackgroundCleaner.clean(app)
            handler.postDelayed({
                cleaning = false
                if (destroyed || !resumed) return@postDelayed
                val message = when (result.outcome) {
                    LiteBackgroundCleaner.Outcome.Unsupported -> getString(R.string.home_clean_unsupported)
                    LiteBackgroundCleaner.Outcome.Protected -> getString(R.string.lite_clean_protected)
                    LiteBackgroundCleaner.Outcome.Failed -> getString(R.string.lite_clean_failed)
                    LiteBackgroundCleaner.Outcome.Done -> if (result.requested == 0) getString(R.string.home_clean_none) else {
                        val delta = (LiteBackgroundCleaner.available(app) - result.before) / (1024 * 1024)
                        getString(R.string.home_clean_result, result.requested, if (delta >= 0) "+$delta" else "$delta")
                    }
                }
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            }, if (result.requested > 0) 1200 else 0)
        }
    }

    private fun openAnnouncement() {
        if (Kids.active) return
        val n = Announcements.available() ?: return
        showPanel(AnnouncementSheet(this, n, { closePanel(); resetIdle() }), keepBelow = true)
        handler.removeCallbacks(idle)
    }

    private fun showControlCenter(page: CcPage, fromDesktop: Boolean = false) {
        closeAll()
        fun leaveMode() {
            Kids.leave()
            closeAll()
        }
        showPanel(ControlCenter(
            this, ::closePanel, page,
            open = {
                if (page != CcPage.Setup) closeAll()
                open(it)
            },
            locked = ::verifyParentIfConfigured,
            personalize = { openPersonalize() },
            wallpaper = { openPersonalize(0) },
            screensaver = { openPersonalize(3) },
            showNotice = { showPanel(HaloInfoSheet(this, ::closePanel, ::openAnnouncement), keepBelow = true) },
            colorChanged = { home.applySettings(); showWeather() },
            goTo = { target ->
                if (fromDesktop && target == CcPage.Main) closePanel() else showControlCenter(target)
            },
            bootLabel = LiteSettings.bootApp?.let { pkg -> entry(pkg)?.label ?: pkg },
            clearBoot = { LiteSettings.chooseBootApp(null); showControlCenter(CcPage.Main) },
            noInputs = { Toast.makeText(this, R.string.lite_inputs_unavailable, Toast.LENGTH_LONG).show() },
            kidsLeave = { if (Kids.kidsActive) whenVerified(::leaveMode) else leaveMode() },
            kidsToggle = ::toggleKidsShortcut,
            shortcut = ::activateShortcut,
        ))
    }

    private fun openPersonalize(initialTab: Int = 7) {
        if ((initialTab == 0 || initialTab == 3) && LiteSettings.notifyLockedDesktop(this)) return
        closeAll()
        showPanel(Personalize(
            this, { closeAll(); showControlCenter(CcPage.Main) },
            hiddenCount = hiddenApps.size,
            onWallpaper = {
                // Baking takes a moment on these CPUs: only the one the owner stops on.
                handler.removeCallbacks(bake)
                handler.postDelayed(bake, 500)
            },
            onLayout = { home.applySettings(); showWeather(); refaceIfResized() },
            onHidden = { whenUnlocked(::openHidden) },
            // Locking needs nothing; unlocking, the PIN where one is set.
            onHomeLock = { on ->
                if (on) { LiteSettings.chooseHomeLocked(true); refreshPersonalize() }
                else verifyParentIfConfigured { LiteSettings.chooseHomeLocked(false); refreshPersonalize() }
            },
            onAbout = { showPanel(HaloInfoSheet(this, ::closePanel, ::openAnnouncement), keepBelow = true) },
            onBing = { showPanel(BingSheet(this, ::closePanel) { id ->
                Wallpapers.rebuildList()
                Wallpapers.select(id)
                closePanel()
                loadBackdrop()
                (panels.lastOrNull() as? Personalize)?.wallpapersChanged()
            }, keepBelow = true) },
            onSaverNow = { closeAll(); showSaver() },
            initialTab = initialTab,
            onPin = { on ->
                if (on) showPanel(PinPad(this, ::closePanel, PinPad.Mode.Create) { closePanel(); refreshPersonalize() }, keepBelow = true)
                // Kids mode cannot be left without a PIN: it goes with it.
                else verifyParentIfConfigured {
                    LiteSettings.choosePin(null)
                    if (Kids.kind == KidsKind.Kids) Kids.chooseEnabled(false)
                    refreshPersonalize()
                }
            },
            onKids = ::setUpKids,
            onPhone = { destination -> showPanel(LitePhoneSettings(this, ::closePanel, destination) { home.applySettings() }, keepBelow = true) },
        ))
    }

    private fun refreshPersonalize() { (panels.lastOrNull() as? Personalize)?.refreshChips() }

    private val bake = Runnable { loadBackdrop() }

    private fun openHidden() {
        showPanel(HiddenApps(this, ::closePanel, hiddenApps) { app ->
            layout.unhide(app.key)
            arrange()
            closePanel()
            if (hiddenApps.isNotEmpty()) openHidden()
        }, keepBelow = true)
    }

    // ---- Kids and Elders mode ----

    private var kidsCandidates: List<AppEntry> = emptyList()
    private var kidsWas: KidsKind? = null
    private var familyDesktopWas: FamilyDesktop? = null
    private var returnAfterQuiz: LiteQuizOrigin? = null

    private fun setUpKids(kind: KidsKind) {
        if (kind == KidsKind.Kids && !LiteSettings.pinSet) {
            showPanel(PinPad(this, ::closePanel, PinPad.Mode.Create) { closePanel(); openKidsSetup(kind) }, keepBelow = true)
        } else whenUnlocked { openKidsSetup(kind) }
    }

    private fun openKidsSetup(kind: KidsKind) {
        showPanel(KidsSetup(this, ::closePanel, kidsCandidates, kind) {
            fun enter() {
                Kids.chooseKind(kind)
                if (!Kids.enabled) Kids.chooseEnabled(true)
                closeAll()
                Kids.start()
                Kids.changedElsewhere()
            }
            if (Kids.kidsActive) verifyParentIfConfigured(::enter)
            else if (kind == KidsKind.Kids && !LiteSettings.pinSet) showPanel(PinPad(this, ::closePanel, PinPad.Mode.Create) {
                closePanel()
                enter()
            }, keepBelow = true)
            else enter()
        }, keepBelow = true)
    }

    private fun toggleKidsShortcut(kind: KidsKind) {
        if (!Kids.canEnter(kind)) {
            val message = if (kind == KidsKind.Kids) R.string.halo_kids_configure_first else R.string.kids_pick_first
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            return
        }
        val action = {
            if (Kids.active && Kids.kind == kind) Kids.leave()
            else {
                Kids.chooseKind(kind)
                if (!Kids.enabled) Kids.chooseEnabled(true)
                Kids.start()
                Kids.changedElsewhere()
            }
            closeAll()
        }
        if (Kids.kidsActive) verifyParentIfConfigured(action) else action()
    }

    /** Asks for the PIN without unlocking the rest (PinPad.Mode.Verify), then runs [action]. */
    private fun whenVerified(action: () -> Unit) {
        showPanel(PinPad(this, ::closePanel, PinPad.Mode.Verify) { closePanel(); action() }, keepBelow = true)
    }

    private fun verifyParentIfConfigured(action: () -> Unit) {
        if (LiteSettings.pinSet) whenVerified(action) else action()
    }

    /** Into or out of the mode, or its lock coming or going: Home and the lock follow. */
    private fun kidsChanged() {
        val mode = Kids.kind.takeIf { Kids.active }
        val profile = Kids.desktop.takeIf { Kids.active }
        if (mode != kidsWas || profile != familyDesktopWas) {
            kidsWas = mode
            familyDesktopWas = profile
            home.applySettings()
            showWeather()
            home.setGlass(Glass.frost.takeUnless { Kids.elderHome && Kids.desktop.followApp })
            applyHomeBackdrop()
            refaceIfResized()
            arrange()
            home.reset()
        } else if (Kids.active) arrange()
        val lock = if (Kids.active) Kids.lock else null
        val shown = panels.firstOrNull { it is KidsLockSheet || it is LiteQuizSheet }
        if (shown is LiteQuizSheet && lock == KidsLock.Quiz) return
        if (shown is KidsLockSheet && shown.lock.logName == lock?.logName) return
        if (shown != null) while (panels.contains(shown)) closePanel()
        if (lock == null) {
            redrawAllInSoftware()
            val origin = returnAfterQuiz
            returnAfterQuiz = null
            if (origin != null && resumed && Kids.active && origin.activity.packageName in Kids.allowedPackages && origin.canReveal(this)) {
                // Uncover the existing task. A fresh launcher intent can restart or autoplay a video.
                runCatching { moveTaskToBack(true) }
            }
            return
        }
        hideSaver()
        closeAll()
        if (lock == KidsLock.Quiz) {
            showPanel(LiteQuizSheet(this, parent = {
                whenVerified {
                    closePanel()
                    showPanel(KidsLockSheet(this, lock, onParent = { it() }, onLeave = { Kids.leave() }))
                }
            }, finish = { minutes ->
                returnAfterQuiz = if (Kids.completeQuiz(minutes)) Kids.takeQuizOrigin() else null
            }))
        } else showPanel(KidsLockSheet(this, lock, onParent = { right -> whenVerified(right) }, onLeave = { Kids.leave() }))
    }

    /** Runs [action] at once, or after unlocking an active Kids profile. */
    private fun whenUnlocked(action: () -> Unit) {
        if (!Kids.kidsActive || !LiteSettings.locked) { action(); return }
        showPanel(PinPad(this, ::closePanel, PinPad.Mode.Unlock) { closePanel(); action() }, keepBelow = true)
    }

    override fun startSaver() = showSaver()

    override fun inGrid(grid: Boolean) {
        // Keep one stable window background while scrolling. Several older GPUs flash when a
        // TransitionDrawable replaces the full-screen surface during directional navigation.
        if (inGrid == grid) return
        inGrid = grid
    }

    override fun moved(key: String, target: String) {
        layout.move(key, target)
        arrange()
    }

    // ---- panels and the screensaver ----

    /** Opens [p] over Home; [keepBelow] leaves the panel under it (a folder under its app's menu). */
    private fun showPanel(p: Sheet, keepBelow: Boolean = false) {
        if (!keepBelow) closeAll()
        (panels.lastOrNull() as? LiteQuizSheet)?.setInteractionEnabled(false)
        panels += p
        root.addView(p)
        home.coveredBelow = 0
        // Once Personalize has slid in (320 ms), Home draws only above it.
        if (p is Personalize) handler.postDelayed({ if (panels.lastOrNull() === p) home.coveredBelow = p.covers }, 400)
        // Panels at the top right take the status pill's place, as in the full app.
        home.setIconCovered(panels.isNotEmpty())
        redrawAllInSoftware()
    }

    private fun closePanel() {
        panels.removeLastOrNull()?.let { root.removeView(it) }
        (panels.lastOrNull() as? LiteQuizSheet)?.setInteractionEnabled(true)
        home.coveredBelow = 0
        home.setIconCovered(panels.isNotEmpty())
        redrawAllInSoftware()
    }

    /** Every panel but Kids mode's lock, which only the mode itself takes away (kidsChanged). */
    private fun closeAll() {
        while (panels.isNotEmpty() && panels.last() !is KidsLockSheet && panels.last() !is LiteQuizSheet) closePanel()
    }

    /**
     * Drawn by the CPU, a frame only repaints its dirty region and keeps the rest from the buffer
     * before. Right after the first start (Android-x86 4.4, every fresh install) that buffer can
     * still be black, and opening a panel left Home black around it but for a strip at the top.
     * A panel opens or closes rarely, so there the whole window is drawn again.
     */
    private fun redrawAllInSoftware() {
        if (!root.isHardwareAccelerated) root.invalidate()
    }

    private fun showSaver() {
        if (panels.any { it is AnnouncementSheet }) { resetIdle(); return }
        if (saver != null) return
        LiteSettings.relock()
        if (Kids.active && Kids.lock != null) return
        closeAll()
        val s = SaverView(this, Wallpapers.screensaver, wallpaperPicture)
        saver = s
        root.addView(s)
        // Home underneath would be drawn for nothing: hide it and the wallpaper.
        home.setIconActive(false)
        home.visibility = android.view.View.INVISIBLE
        window.setBackgroundDrawable(ColorDrawable(0xFF000000.toInt()))
        // Holding the screen on keeps the firmware's screensaver from starting over ours; after a
        // long stretch it lets go so the TV's own power policy can still turn the panel off.
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.postDelayed(releaseScreen, SCREENSAVER_HOLD_MS)
    }

    private val releaseScreen = Runnable { window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }

    private fun hideSaver() {
        val s = saver ?: return
        saver = null
        s.release()
        root.removeView(s)
        handler.removeCallbacks(releaseScreen)
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        home.visibility = android.view.View.VISIBLE
        home.setIconActive(resumed)
        shownWindowBackdrop = null
        applyHomeBackdrop()
        home.refreshClock()
        resetIdle()
    }

    @Volatile private var cleanupEpoch = 0L
    private val idleCleanup = Runnable {
        val expected = cleanupEpoch
        if (resumed && saver == null && panels.isEmpty() && !Kids.active && LiteSettings.autoCleanIdle) {
            work.execute {
                if (cleanupEpoch == expected) LiteBackgroundCleaner.clean(applicationContext)
            }
        }
    }

    private val idle = Runnable { if (resumed && panels.none { it is PinPad }) showSaver() }

    private fun resetIdle() {
        cleanupEpoch++
        handler.removeCallbacks(idleCleanup)
        if (resumed && saver == null && LiteSettings.autoCleanIdle) handler.postDelayed(idleCleanup, 120_000L)
        handler.removeCallbacks(idle)
        if (resumed && saver == null && LiteSettings.screensaverMinutes > 0) {
            handler.postDelayed(idle, idleBeforeSaver())
        }
    }

    /**
     * The full app's rule: Aerial's screensaver has to start before the firmware's (ad-carrying)
     * one. Xiaomi keeps that delay in system/screen_saver_timeout; start 15 s ahead of it when it
     * is shorter than the chosen delay, and never sooner than 30 s.
     */
    private fun idleBeforeSaver(): Long {
        val chosen = LiteSettings.screensaverMinutes * 60_000L
        val firmware = runCatching { Settings.System.getLong(contentResolver, "screen_saver_timeout") }.getOrNull()?.takeIf { it > 0 }
        return if (firmware != null) minOf(chosen, maxOf(30_000L, firmware - 15_000L)) else chosen
    }

    /**
     * What the TV starts on, as the full app: once, within a few minutes of power-on, the app the
     * owner chose from its tile's menu, after the network for up to 20 s (a live TV app opened
     * before it shows an error and stays on it, the full app's issue #553).
     */
    private fun openBootApp() {
        if (LiteUpdateReturn.keepHome(this)) return
        val pkg = LiteSettings.bootApp ?: return
        if (!bootAppAllowed(pkg)) return
        // Once per power-on, kept on disk: a firmware that stops Lite in the background made each
        // cold start back in it open the app again (the full app's issue #766, Coocaa).
        val prefs = getSharedPreferences("boot_open", MODE_PRIVATE)
        val bootStamp = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val openedAt = prefs.getLong("elapsed", -1L)
        if (openedAt in 0..SystemClock.elapsedRealtime() && Math.abs(prefs.getLong("boot", 0L) - bootStamp) < 2 * 60 * 1000L) {
            Log.i(TAG, "already opened $pkg since power-on")
            return
        }
        val launch = runCatching {
            (if (android.os.Build.VERSION.SDK_INT >= 21) packageManager.getLeanbackLaunchIntentForPackage(pkg) else null)
                ?: packageManager.getLaunchIntentForPackage(pkg)
        }.getOrNull() ?: return
        val since = SystemClock.elapsedRealtime()
        val tryOpen = object : Runnable {
            override fun run() {
                if (!resumed || isFinishing || !bootAppAllowed(pkg) || LiteUpdateReturn.keepHome(this@HomeActivity)) return
                val online = ControlCenter.network(this@HomeActivity).glyph != Glyph.Offline
                if (!online && SystemClock.elapsedRealtime() - since < 20_000) { handler.postDelayed(this, 500); return }
                pendingBootApp = null
                Log.i(TAG, "opening $pkg, what the TV starts on")
                prefs.edit().putLong("elapsed", SystemClock.elapsedRealtime()).putLong("boot", bootStamp).apply()
                open(launch.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
            }
        }
        pendingBootApp = tryOpen
        handler.postDelayed(tryOpen, 1500)
    }

    internal fun bootAppAllowed(pkg: String): Boolean =
        pkg == LiteSettings.bootApp && !(LiteSettings.pinSet && (AppCatalog.isSettingsTile(pkg) || isSettingsApp(pkg))) &&
            (!Kids.active || pkg in Kids.allowed && Kids.lockNow() == null)

    private fun open(intent: Intent) {
        if (TclMs901Sources.isPortIntent(intent)) {
            if (TclMs901Sources.switch(this, intent)) closeAll()
            else if (SystemIntents.openInputPicker(this)) closeAll()
            else Toast.makeText(this, R.string.lite_inputs_help, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (t: Throwable) {
            Log.w(TAG, "could not open $intent", t)
        }
    }

    // ---- the phone page ----

    /** What the phone page changes, called on the main thread; Home and Personalize follow. */
    private val phoneOps = object : PhoneServer.Ops {
        override fun preview(): Bitmap? {
            if (home.width == 0 || home.height == 0 || Kids.active) return null
            val height = (480 * home.height / home.width).coerceAtLeast(1)
            val image = Bitmap.createBitmap(480, height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(image)
            wallpaperPicture?.let { canvas.drawBitmap(it, null, android.graphics.Rect(0, 0, 480, height), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }
            canvas.scale(480f / home.width, height.toFloat() / home.height)
            home.draw(canvas)
            return image
        }
        override fun home(): List<AppEntry> = home.apps
        override fun folderApps(): Map<String, List<AppEntry>> = folderApps
        override fun hidden(): List<AppEntry> = hiddenApps
        override fun ownArt(app: AppEntry): Bitmap? = AppCatalog.ownArt(this@HomeActivity, app)
        override fun move(key: String, target: String) { layout.move(key, target); arrange() }
        override fun moveInFolder(key: String, target: String) { layout.moveInFolder(key, target); arrange() }
        override fun hide(key: String) { layout.hide(key); arrange() }
        override fun unhide(key: String) { layout.unhide(key); arrange() }
        override fun toFolder(key: String, id: String?) { entry(key)?.let { putInFolder(it, id) } }
        override fun outOfFolder(key: String) { layout.takeOutOfFolder(key); arrange() }
        override fun ungroup(id: String) { layout.ungroup(id); folderTiles.remove(id); arrange() }
        override fun renameFolder(id: String, name: String) { layout.renameFolder(id, name); arrange() }
        override fun rename(key: String, name: String?) { AppNames.rename(key, name); arrange() }
        override fun iconsChanged() = reload.run()
        override fun wallpaperChanged(rebake: Boolean) {
            Wallpapers.rebuildList()
            if (rebake) loadBackdrop()
            (panels.lastOrNull() as? Personalize)?.wallpapersChanged()
        }
        override fun settingsChanged() {
            home.applySettings()
            showWeather()
            refaceIfResized()
            (panels.lastOrNull() as? Personalize)?.refreshChips()
            (panels.lastOrNull() as? LitePhoneSettings)?.refreshAvatar()
        }
        override fun kidsCandidates(): List<AppEntry> = kidsCandidates
        override fun weatherChanged() {
            showWeather()
            Weather.refreshIfStale({ network.execute(it) }, force = true) { handler.post { if (!destroyed) { showWeather(); (panels.lastOrNull() as? Personalize)?.refreshChips() } } }
        }
    }

    companion object {
        private const val TAG = "AerialLite"
        private const val SCREENSAVER_HOLD_MS = 4 * 60 * 60 * 1000L
        private const val DAILY_RETRY_MS = 30 * 60 * 1000L
        /** The TVs' settings apps, kept behind the PIN (the full app's SystemProbe.isSettingsApp). */
        val SETTINGS_APPS = setOf(
            "com.android.settings", "com.android.tv.settings", "com.xiaomi.mitv.settings", "com.tcl.settings",
            "com.tcl.mstar.settings", "com.haier.tv.menusetting", "com.pptv.setting", "com.baofengtv.settings",
            "com.stv.globalsetting", "com.stv.t2.globalsetting", "com.konka.tvsettings", "com.konka.settingcenter",
            "com.konka.systemsetting", "com.skyworthdigital.settings", "cn.formovie.fengos.settings",
        )
    }
}
