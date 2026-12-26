package com.stuartpal

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlin.math.max
import kotlin.math.min

/** Debug overlay: outlines everything he thinks he can stand on (red) and the camera hole (blue). */
private class DebugView(ctx: Context) : View(ctx) {
    var rects: List<RectF> = emptyList()
    var cam: RectF? = null
    private val p = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = Color.RED }
    private val pc = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = Color.CYAN }
    override fun onDraw(c: Canvas) {
        for (r in rects) c.drawRect(r, p)
        cam?.let { c.drawRect(it, pc) }
    }
}

/**
 * One accessibility service does everything:
 *  - draws the buddy above every app (accessibility overlay: no extra "draw over apps" permission)
 *  - knows which app is in front (home screen => physics, other apps => he stays put)
 *  - reads ONLY the launcher's icon positions so he can climb them
 *  - sees the keyboard so typing is never blocked
 */
class CompanionService : AccessibilityService(), CompanionView.Host {

    companion object {
        @Volatile var instance: CompanionService? = null
        /** For the settings screen: how many things he can currently see to stand on, and whether music is detected. */
        @Volatile var platCount = 0
        @Volatile var musicState = "off"
        /** Watch-the-screen mode (couch + popcorn): switched on from the settings screen, or automatically while a video plays. */
        @Volatile var watchManual = false
        @Volatile var watchSnoozeUntil = 0L
        /** The view calls this when he was pulled off the couch (dragged, knocked over...): stop watching for a while. */
        fun onWatchLeft() { watchManual = false; watchSnoozeUntil = SystemClock.uptimeMillis() + 90_000L }
    }

    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private var view: CompanionView? = null
    private var debugView: DebugView? = null
    private var homePkgs: Set<String> = emptySet()
    private var ignored: Set<String> = emptySet()
    private var currentPkg: String? = null
    private var boundsW = 0
    private var boundsH = 0
    private var rotation = -1
    private var lastPlats: List<RectF> = emptyList()
    private var lastCam: RectF? = null
    private val handler = Handler(Looper.getMainLooper())
    private var scanQueued = false
    private var ticks = 0
    private var lastGoodScan = 0L
    private var screenOn = true
    private val brain = DanceBrain()
    private var danceNow = false
    private var forceDanceUntil = 0L
    private var videoTicks = 0
    private var notVideoTicks = 0
    private var autoWatch = false
    private val music by lazy { MusicSense(this) { s -> handler.post { view?.onBeat(s) } } }
    private val prefs get() = getSharedPreferences("pal", MODE_PRIVATE)

    private val tick = object : Runnable {
        override fun run() {
            applyBounds(false)
            updateMode()
            updateMusic()
            ticks++
            if (view != null && (currentPkg == null || currentPkg in homePkgs) && ticks % 2 == 0) scheduleScan()
            handler.postDelayed(this, 700)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> { screenOn = false; closeWheel(); music.stop(); view?.pause() }
                Intent.ACTION_SCREEN_ON -> { screenOn = true; view?.start() }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WindowManager::class.java)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        homePkgs = packageManager.queryIntentActivities(home, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }.toSet() + setOf("com.sec.android.app.launcher", "com.android.launcher3")
        val ime = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
        ignored = setOfNotNull(packageName, "com.android.systemui", ime, "com.samsung.android.app.cocktailbarservice")
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON)
        })
        currentPkg = try { rootInActiveWindow?.packageName?.toString()?.takeIf { it !in ignored } } catch (_: Exception) { null }
        if (prefs.getBoolean("active", true)) createOverlay()
        setDebug(prefs.getBoolean("debug", false))
        handler.post(tick)
    }

    // ---- overlay -----------------------------------------------------------------------------------------------------
    private fun createOverlay() {
        if (view != null) return
        val v = CompanionView(this, prefs.getInt("size", 64).toFloat())
        v.host = this
        v.locked = prefs.getBoolean("locked", false)
        if (prefs.contains("spotX")) v.startAt = prefs.getFloat("spotX", 0f) to prefs.getFloat("spotY", 0f)
        v.transformed = prefs.getBoolean("transformed", false)
        v.wear(Cosmetics.worn(prefs.getString("cosmetics", null)))
        lp = WindowManager.LayoutParams(
            200, 200,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            x = 0; y = 0
        }
        view = v
        wm.addView(v, lp)
        applyBounds(true)
        updateMode()
        v.setPlatforms(lastPlats)
        v.start()
    }

    // ---- quick wheel ---------------------------------------------------------------------------------------------------
    private var wheel: WheelView? = null

    override fun showWheel(x: Float, y: Float) {
        closeWheel()
        val slots = listOf(if (prefs.getBoolean("locked", false)) "unlock" else "lock") +
            QuickActions.chosen(prefs.getString("wheelSlots", null))
        val w = WheelView(this, x, y, slots) { id -> closeWheel(); if (id != null) runWheel(id) }
        val wlp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        wheel = w
        wm.addView(w, wlp)
    }

    private fun closeWheel() {
        wheel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        wheel = null
    }

    fun setLocked(on: Boolean) {
        prefs.edit().putBoolean("locked", on).apply()
        view?.locked = on
        if (on) view?.spot()?.let { prefs.edit().putFloat("spotX", it.first).putFloat("spotY", it.second).apply() }
    }

    private fun runWheel(id: String) {
        // anything he has to act out needs him up from the desk first
        if (rig != null && id !in listOf("lock", "unlock", "gaming", "hide", "size", "red", "follow")) toggleGaming()
        when (id) {
            "lock" -> setLocked(true)
            "unlock" -> setLocked(false)
            "dance" -> testDance()
            "tongue" -> testTaunt()
            "couch" -> watchTogether(!watchManual)
            "drop" -> dropIn()
            "gaming" -> toggleGaming()
            "laugh" -> testAction("bit:5")
            "follow" -> prefs.edit().putBoolean("follow", !prefs.getBoolean("follow", true)).apply()
            "red" -> toggleRed()
            "size" -> showSizePanel()
            "hide" -> setActive(false)
            "banana" -> testAction("bit:0")
            else -> testAction(id)
        }
    }

    fun toggleRed() {
        val on = !prefs.getBoolean("transformed", false)
        prefs.edit().putBoolean("transformed", on).apply()
        view?.transformed = on
    }

    private var sizePanel: SizePanel? = null

    private fun showSizePanel() {
        closeSizePanel()
        val panel = SizePanel(this, prefs.getInt("size", 64), { size ->
            prefs.edit().putInt("size", size).apply()
            // let the slider finish its touch before he is rebuilt
            handler.post { rebuild(keepPanel = true) }
        }, { closeSizePanel() })
        val plp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        sizePanel = panel
        wm.addView(panel, plp)
    }

    private fun closeSizePanel() {
        sizePanel?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        sizePanel = null
    }

    private var rig: GamingView? = null
    private var grip: android.view.View? = null

    private var appPkg: String? = null
    private var snoozed = false             // desk put away by hand until another app opens
    private val gameOverlays = setOf("com.samsung.android.game.gametools", "com.samsung.android.game.gos")
    private val gameMakers = listOf("com.tencent.ig", "com.pubg.", "com.dts.freefire", "com.activision.", "com.supercell.",
        "com.mojang.", "com.roblox.", "com.mihoyo.", "com.hoyoverse.", "com.king.", "com.ea.game", "com.gameloft.",
        "com.mobile.legends", "com.kiloo.", "com.innersloth.", "com.epicgames.", "com.netease.", "com.rovio.",
        "com.outfit7.", "com.playrix.", "com.miniclip.", "com.nianticlabs.", "com.garena.", "com.halfbrick.")

    /** Picked by you, labelled as a game by Android, or from a well known game maker. */
    private fun isGame(pkg: String?): Boolean {
        if (pkg == null) return false
        if (pkg in prefs.getStringSet("gamePkgs", emptySet())!!) return true
        if (gameMakers.any { pkg.lowercase().startsWith(it) }) return true
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            @Suppress("DEPRECATION")
            (info.category == android.content.pm.ApplicationInfo.CATEGORY_GAME ||
                info.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME != 0)
        } catch (_: Exception) { false }
    }

    fun toggleGaming() {
        val on = rig == null
        snoozed = !on
        prefs.edit().putBoolean("gamingForce", on).apply()
        updateGaming()
    }

    /** Swaps the walking buddy for the desk while a game is open (or when switched on by hand). */
    fun updateGaming() {
        val v = view ?: return
        val want = prefs.getBoolean("gamingForce", false) || (!snoozed && prefs.getBoolean("gamingAuto", true) && isGame(appPkg))
        if (want && rig == null) {
            closeWheel()
            val screen = resources.displayMetrics
            val short = minOf(screen.widthPixels, screen.heightPixels)
            // 2.37 body heights wide makes him exactly as big at the desk as when he is walking around
            val w = minOf((prefs.getInt("size", 64) * screen.density * 1.65f).toInt(), short)
            val lp = WindowManager.LayoutParams(
                w, (w * GamingScene.ART_H / GamingScene.ART_W).toInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            val side = if (prefs.getString("gameSide", "left") == "left") android.view.Gravity.LEFT else android.view.Gravity.RIGHT
            lp.gravity = android.view.Gravity.BOTTOM or side
            val desk = GamingView(this, Cosmetics.worn(prefs.getString("cosmetics", null)).mapNotNull { Cosmetics.make(it) })
            wm.addView(desk, lp)
            rig = desk
            val gw = (w * 0.36f).toInt()
            val gp = WindowManager.LayoutParams(
                gw, (w * 0.75f).toInt(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            gp.gravity = lp.gravity
            gp.x = (w - gw) / 2
            var lastUp = 0L
            val hold = Runnable {
                val left = prefs.getString("gameSide", "left") == "left"
                val x = if (left) w / 2f else screen.widthPixels - w / 2f
                showWheel(x, screen.heightPixels - w * 0.4f)
            }
            val patch = android.view.View(this)
            patch.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN ->
                        if (prefs.getBoolean("wheel", false) && e.eventTime - lastUp < 320) handler.postDelayed(hold, 350)
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        handler.removeCallbacks(hold); lastUp = e.eventTime
                    }
                }
                true
            }
            wm.addView(patch, gp)
            grip = patch
            v.pause()
            v.visibility = android.view.View.GONE
        } else if (!want && rig != null) {
            closeRig()
            v.visibility = android.view.View.VISIBLE
            v.start()
        }
    }

    private fun closeRig() {
        rig?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        rig = null
        grip?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        grip = null
    }

    private fun removeOverlay(keepPanel: Boolean = false) {
        closeRig()
        closeWheel()
        if (!keepPanel) closeSizePanel()
        view?.spot()?.let { prefs.edit().putFloat("spotX", it.first).putFloat("spotY", it.second).apply() }
        view?.let {
            it.pause()
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        view = null
    }

    fun setActive(on: Boolean) {
        prefs.edit().putBoolean("active", on).apply()
        if (on) createOverlay() else removeOverlay()
    }

    fun setDebug(on: Boolean) {
        prefs.edit().putBoolean("debug", on).apply()
        if (on && debugView == null) {
            val dv = DebugView(this)
            val dlp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
            dv.rects = lastPlats; dv.cam = lastCam
            debugView = dv
            wm.addView(dv, dlp)
        } else if (!on) {
            debugView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            debugView = null
        }
    }

    fun rebuild(keepPanel: Boolean = false) { removeOverlay(keepPanel); if (prefs.getBoolean("active", true)) createOverlay(); updateGaming() }
    fun dress() { view?.wear(Cosmetics.worn(prefs.getString("cosmetics", null))) }
    fun blowHorn() { view?.blowHorn() }
    fun dropIn() { view?.dropIn() }
    fun testTaunt() { view?.taunt() }
    fun testDance(style: Int = -1) { view?.testStyle = style; forceDanceUntil = SystemClock.uptimeMillis() + 15_000L }
    fun testAction(name: String) { if (view?.perform(name) == true) watchTogether(true) }
    fun watchTogether(on: Boolean) {
        watchManual = on
        watchSnoozeUntil = if (on) 0L else SystemClock.uptimeMillis() + 90_000L
        view?.setWatch(on)
    }

    /** Music on => dance. Starts after ~1.5 s of music and stops ~3 s after it ends, so track gaps don't make him flicker. */
    private fun updateMusic() {
        val enabled = prefs.getBoolean("dance", true)
        val smart = prefs.getBoolean("beatSync", true)
        val forced = SystemClock.uptimeMillis() < forceDanceUntil
        val playing = enabled && screenOn && music.isPlaying()
        // the sound is analysed whenever something plays (that is how he tells music from talking), not only while he dances
        music.setListening(screenOn && smart && (playing || forced))
        val kind = if (playing) music.playbackKind() else MusicSense.Kind.NONE
        val feat = if (playing && smart) music.features() else null
        danceNow = brain.update(playing, kind, feat, currentPkg, forced)
        val sync = danceNow && smart && music.synced
        val pct = (brain.probability * 100f).toInt()
        musicState = when {
            forced -> "test dance"
            !playing -> "no music"
            danceNow && sync -> "dancing: $pct% sure it's music, beat-sync ${music.bpm.toInt()} bpm"
            danceNow -> "dancing: $pct% sure it's music" + if (music.hasPermission) "" else " (allow microphone for smarter detection)"
            else -> "playing but not dancing: ${brain.reason} ($pct%)"
        }
        val tempo = if (sync) music.bpm else if (brain.tempo > 0f) brain.tempo else music.bpm
        view?.setMusic(danceNow, sync, tempo, brain.energy)

        // watching a video together: the couch comes out (never while he is dancing to music)
        val videoLike = playing && !danceNow && (kind == MusicSense.Kind.VIDEO || brain.looksLikeVideo(kind, currentPkg))
        if (videoLike) { videoTicks++; notVideoTicks = 0 } else { notVideoTicks++; videoTicks = 0 }
        if (videoTicks >= 4) autoWatch = true else if (notVideoTicks >= 8) autoWatch = false
        val wantWatch = screenOn && (watchManual ||
            (autoWatch && prefs.getBoolean("watchAuto", false) && SystemClock.uptimeMillis() > watchSnoozeUntil))
        view?.setWatch(wantWatch)
        view?.setPersonality(prefs.getBoolean("moody", true), prefs.getBoolean("speech", true))
    }
    fun recalibrate() { applyBounds(true) }

    override fun layout(x: Int, y: Int, size: Int) {
        lp.x = x; lp.y = y; lp.width = size; lp.height = size
        try { view?.let { wm.updateViewLayout(it, lp) } } catch (_: Exception) {}
    }

    override fun setTouchable(on: Boolean) {
        lp.flags = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try { view?.let { wm.updateViewLayout(it, lp) } } catch (_: Exception) {}
    }

    // ---- screen geometry (rotation, nav bar, camera hole) ------------------------------------------------------------------
    private fun applyBounds(force: Boolean) {
        val v = view ?: return
        val disp = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return
        val m = DisplayMetrics()
        @Suppress("DEPRECATION") disp.getRealMetrics(m)
        val rot = disp.rotation
        if (!force && m.widthPixels == boundsW && m.heightPixels == boundsH && rot == rotation) return
        boundsW = m.widthPixels; boundsH = m.heightPixels; rotation = rot
        val landscape = boundsW > boundsH
        val gesture = Settings.Secure.getInt(contentResolver, "navigation_mode", 0) == 2
        val name = if (gesture) "navigation_bar_gesture_height" else "navigation_bar_height"
        val id = resources.getIdentifier(name, "dimen", "android")
        var nav = if (id > 0) resources.getDimensionPixelSize(id) else 0
        if (landscape && !gesture) nav = 0          // 3-button bar sits on the side in landscape
        v.setBounds(boundsW, boundsH, (boundsH - nav).toFloat())
        lastCam = findCamera(disp, rot, m)
        v.setCamera(lastCam)
        debugView?.cam = lastCam
        debugView?.invalidate()
    }

    private fun findCamera(disp: Display, rot: Int, m: DisplayMetrics): RectF? {
        val d = m.density
        val side = prefs.getString("camSide", "auto") ?: "auto"
        val landscape = m.widthPixels > m.heightPixels
        val hole = 15f * d
        val cy = m.heightPixels / 2f
        if (landscape && side == "left") return RectF(0f, cy - hole / 2, hole * 1.7f, cy + hole / 2)
        if (landscape && side == "right") return RectF(m.widthPixels - hole * 1.7f, cy - hole / 2, m.widthPixels.toFloat(), cy + hole / 2)
        val cut: Rect? = try { disp.cutout?.boundingRects?.firstOrNull() } catch (_: Exception) { null }
        if (cut != null && !cut.isEmpty) return RectF(cut)
        if (landscape) {                              // no cutout reported: guess from the rotation
            return if (rot == 3) RectF(m.widthPixels - hole * 1.7f, cy - hole / 2, m.widthPixels.toFloat(), cy + hole / 2)
            else RectF(0f, cy - hole / 2, hole * 1.7f, cy + hole / 2)
        }
        return null
    }

    private fun updateMode() {
        val v = view ?: return
        val onHome = currentPkg == null || currentPkg in homePkgs
        val physics = prefs.getBoolean("roamAll", false) || (prefs.getBoolean("homePhysics", true) && onHome)
        v.setPhysics(physics)
        if (!onHome) { lastPlats = emptyList(); v.setPlatforms(lastPlats); debugView?.rects = lastPlats; debugView?.invalidate() }
    }

    // ---- events ------------------------------------------------------------------------------------------------------------------------
    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> updateKeyboard()
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = e.packageName?.toString()
                if (pkg != null && pkg !in ignored) {
                    currentPkg = pkg
                    updateMode()
                    // toasts and pop-ups are not apps: only something that can be launched changes what is "open"
                    if (pkg !in gameOverlays && (pkg in homePkgs || packageManager.getLaunchIntentForPackage(pkg) != null)) {
                        if (pkg != appPkg) snoozed = false
                        appPkg = pkg
                        updateGaming()
                    }
                    if (pkg in homePkgs) scheduleScan()
                }
                updateKeyboard()
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val pkg = e.packageName?.toString()
                if (pkg != null && pkg in homePkgs && currentPkg in homePkgs) scheduleScan()
            }
        }
    }

    override fun onInterrupt() {}

    private fun updateKeyboard() {
        var r: RectF? = null
        try {
            for (w in windows) {
                if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                    val b = Rect(); w.getBoundsInScreen(b); r = RectF(b)
                }
            }
        } catch (_: Exception) {}
        view?.setKeyboard(r)
    }

    private fun scheduleScan() {
        if (scanQueued) return
        scanQueued = true
        handler.postDelayed({ scanQueued = false; scanLauncher() }, 250)
    }

    /** A thing he can stand on: an icon, a folder or a whole widget (a widget is one solid block). */
    private class Cand(val r: Rect, val widget: Boolean, val named: Boolean)

    /** Reads icon / widget rectangles from the launcher window only. Nothing is stored. */
    private fun scanLauncher() {
        val v = view ?: return
        val roots = ArrayList<AccessibilityNodeInfo>()
        try {
            for (w in windows) {
                val r = w.root ?: continue
                if (r.packageName?.toString() in homePkgs) roots.add(r)
            }
        } catch (_: Exception) {}
        if (roots.isEmpty()) {
            try { rootInActiveWindow?.takeIf { it.packageName?.toString() in homePkgs }?.let { roots.add(it) } } catch (_: Exception) {}
        }
        if (roots.isEmpty()) return
        val d = resources.displayMetrics.density
        var found = ArrayList<Cand>()
        for (r in roots) collect(r, found, 0, d, intArrayOf(0), true)
        if (found.isEmpty()) {            // some launchers report their icons as "not visible": look again without that check
            for (r in roots) collect(r, found, 0, d, intArrayOf(0), false)
        }

        // 1) whatever sits inside a widget is part of that widget
        val widgets = found.filter { it.widget }
        var list = found.filter { c -> c.widget || widgets.none { w -> w !== c && w.r.contains(c.r) } }
        // 2) a plain box that wraps several smaller ones (a row, a page, the dock) is a container, not a floor:
        //    drop it and keep the icons inside it.
        val items = list
        list = items.filter { a ->
            if (a.widget) return@filter true
            var n = 0
            var maxW = 0
            var maxH = 0
            for (b in items) {
                if (b === a || !a.r.contains(b.r)) continue
                n++
                maxW = max(maxW, b.r.width())
                maxH = max(maxH, b.r.height())
            }
            !(n >= 2 && (a.r.width() > 1.6f * maxW || a.r.height() > 1.6f * maxH))
        }
        // 3) boxes that only wrap one other box: keep the outer one
        val sorted = list.sortedByDescending { it.r.width().toLong() * it.r.height() }
        val kept = ArrayList<Cand>()
        for (c in sorted) if (kept.none { it.r.contains(c.r) }) kept.add(c)

        val now = SystemClock.uptimeMillis()
        // a scan that comes back empty while the launcher is mid-animation must not drop him through the floor
        if (kept.isEmpty() && lastPlats.isNotEmpty() && now - lastGoodScan < 4000) return
        if (kept.isNotEmpty()) lastGoodScan = now

        lastPlats = kept.take(150).map { c -> platformFor(c, d) }
        platCount = lastPlats.size
        v.setPlatforms(lastPlats)
        debugView?.rects = lastPlats
        debugView?.invalidate()
    }

    /**
     * The launcher reports a whole grid cell for an icon (icon + app name + padding) and the whole host view for a widget.
     * He should stand on and climb what you SEE: the icon itself, the widget itself.
     */
    private fun platformFor(c: Cand, d: Float): RectF {
        val r = c.r
        val w = r.width().toFloat()
        val h = r.height().toFloat()
        if (c.widget) {
            val inset = 7f * d                                  // widgets are drawn a little inside their host view
            val box = RectF(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset)
            return if (box.width() > 24f * d && box.height() > 24f * d) box else RectF(r)
        }
        val minS = 28f * d
        val cx = (r.left + r.right) / 2f
        if (c.named && h > w * 1.08f) {
            // icon on top, its name underneath: the icon is the square at the top of the cell
            val s = min(max(minS, min(w * 0.62f, h * 0.56f)), max(w, h))
            val top = r.top + min(h * 0.08f, 10f * d)
            return RectF(cx - s / 2f, top, cx + s / 2f, top + s)
        }
        // no name under it (dock, folders...): the box is about the icon itself
        val s = min(max(minS, min(w, h) * 0.84f), max(w, h))
        val cy = (r.top + r.bottom) / 2f
        return RectF(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f)
    }

    private fun collect(n: AccessibilityNodeInfo, out: MutableList<Cand>, depth: Int, d: Float, count: IntArray, strict: Boolean) {
        if (depth > 32 || count[0] > 1800) return
        if (strict && !n.isVisibleToUser) return
        count[0]++
        val r = Rect()
        n.getBoundsInScreen(r)
        val onScreen = r.right > 0 && r.left < boundsW && r.bottom > 0 && r.top < boundsH
        if (!r.isEmpty && !onScreen) return                     // other home-screen pages sit off to the side
        val cls = n.className?.toString() ?: ""
        val labelled = !n.text.isNullOrEmpty() || !n.contentDescription.isNullOrEmpty()
        val widget = cls.contains("WidgetHostView", ignoreCase = true)
        var interesting = widget || n.isClickable || n.isLongClickable || labelled || cls.contains("BubbleTextView")
        if (!strict) interesting = interesting || n.isFocusable || cls.contains("Icon", ignoreCase = true) || cls.contains("ImageView")
        val minS = 22 * d
        val maxH = if (widget) boundsH * 0.62f else boundsH * 0.34f
        val maxW = if (widget) boundsW * 0.99f else boundsW * 0.96f
        if (interesting && onScreen && r.width() >= minS && r.height() >= minS &&
            r.width() <= maxW && r.height() <= maxH
        ) out.add(Cand(r, widget, !n.text.isNullOrEmpty()))
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            collect(c, out, depth + 1, d, count, strict)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        handler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        music.stop()
        removeOverlay()
        debugView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        debugView = null
        return super.onUnbind(intent)
    }
}
