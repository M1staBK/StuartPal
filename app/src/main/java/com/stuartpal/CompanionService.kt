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
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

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
        /** Video / streaming apps: when one of these is in front he gets his couch and popcorn. */
        val VIDEO_PKGS = setOf(
            "com.google.android.youtube", "com.google.android.apps.youtube.kids", "com.netflix.mediaclient",
            "com.amazon.avod.thirdpartyclient", "in.startv.hotstar", "in.startv.hotstar.dplus", "com.jio.media.ondemand",
            "com.disney.disneyplus", "com.hulu.plus", "tv.twitch.android.app", "com.mxtech.videoplayer.ad",
            "com.mxtech.videoplayer.pro", "org.videolan.vlc", "com.zhiliaoapp.musically", "com.sonyliv",
            "com.graymatrix.did", "com.crunchyroll.crunchyroid", "com.plexapp.android", "com.wbd.stream",
            "com.hbo.hbonow", "tv.pluto.android", "com.google.android.videos", "com.bsplayer.bspandroid.free"
        )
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
    private val prefs get() = getSharedPreferences("pal", MODE_PRIVATE)

    private val tick = object : Runnable {
        override fun run() {
            applyBounds(false)
            updateMode()
            ticks++
            if (view != null && (currentPkg == null || currentPkg in homePkgs) && ticks % 2 == 0) scheduleScan()
            handler.postDelayed(this, 700)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> view?.pause()
                Intent.ACTION_SCREEN_ON -> view?.start()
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

    private fun removeOverlay() {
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

    fun rebuild() { removeOverlay(); if (prefs.getBoolean("active", true)) createOverlay() }
    fun dropIn() { view?.dropIn() }
    fun movieTime() { view?.forceWatch(60f) }
    fun cryNow() { view?.forceCry() }
    fun evilNow() { view?.forceEvil() }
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
        v.setWatching(prefs.getBoolean("watchMode", true) && currentPkg in VIDEO_PKGS)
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

    /** Reads icon / widget rectangles from the launcher window only. Nothing is stored. */
    private fun scanLauncher() {
        val v = view ?: return
        var root: AccessibilityNodeInfo? = null
        try {
            for (w in windows) {
                val r = w.root ?: continue
                if (r.packageName?.toString() in homePkgs) { root = r; break }
            }
        } catch (_: Exception) {}
        if (root == null) root = try { rootInActiveWindow?.takeIf { it.packageName?.toString() in homePkgs } } catch (_: Exception) { null }
        if (root == null) return
        val d = resources.displayMetrics.density
        val out = ArrayList<Rect>()
        collect(root, out, 0, d, intArrayOf(0))
        out.sortByDescending { it.width().toLong() * it.height() }
        val kept = ArrayList<Rect>()
        for (r in out) if (kept.none { it.contains(r) }) kept.add(r)
        lastPlats = kept.take(120).map {
            RectF(it.left.toFloat(), it.top + it.height() * 0.08f, it.right.toFloat(), it.bottom.toFloat())
        }
        v.setPlatforms(lastPlats)
        debugView?.rects = lastPlats
        debugView?.invalidate()
    }

    private fun collect(n: AccessibilityNodeInfo, out: MutableList<Rect>, depth: Int, d: Float, count: IntArray) {
        if (depth > 28 || count[0] > 900 || !n.isVisibleToUser) return
        count[0]++
        val r = Rect()
        n.getBoundsInScreen(r)
        val cls = n.className?.toString() ?: ""
        val labelled = !n.text.isNullOrEmpty() || !n.contentDescription.isNullOrEmpty()
        val interesting = n.isClickable || n.isLongClickable || labelled ||
            cls.endsWith("AppWidgetHostView") || cls.contains("BubbleTextView")
        val minS = 26 * d
        if (interesting && r.width() >= minS && r.height() >= minS &&
            r.width() <= boundsW * 0.96f && r.height() <= boundsH * 0.34f && r.bottom > 0 && r.top < boundsH
        ) out.add(r)
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            collect(c, out, depth + 1, d, count)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        handler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        removeOverlay()
        debugView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        debugView = null
        return super.onUnbind(intent)
    }
}
