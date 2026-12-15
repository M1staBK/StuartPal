package com.stuartpal

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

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
    }

    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private var view: CompanionView? = null
    private var homePkgs: Set<String> = emptySet()
    private var ignored: Set<String> = emptySet()
    private var currentPkg: String? = null
    private var boundsW = 0
    private var boundsH = 0
    private val handler = Handler(Looper.getMainLooper())
    private var scanQueued = false
    private val prefs get() = getSharedPreferences("pal", MODE_PRIVATE)

    private val tick = object : Runnable {
        override fun run() {
            applyBounds(false)
            updateMode()
            handler.postDelayed(this, 1000)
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
        if (prefs.getBoolean("active", true)) createOverlay()
        handler.post(tick)
    }

    // ---- overlay ---------------------------------------------------------------------------------------------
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

    fun rebuild() { removeOverlay(); if (prefs.getBoolean("active", true)) createOverlay() }
    fun dropIn() { view?.dropIn() }

    override fun layout(x: Int, y: Int, size: Int) {
        lp.x = x; lp.y = y; lp.width = size; lp.height = size
        try { view?.let { wm.updateViewLayout(it, lp) } } catch (_: Exception) {}
    }

    override fun setTouchable(on: Boolean) {
        lp.flags = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        try { view?.let { wm.updateViewLayout(it, lp) } } catch (_: Exception) {}
    }

    // ---- screen geometry (rotation, nav bar, camera hole) ---------------------------------------------------------------
    private fun applyBounds(force: Boolean) {
        val v = view ?: return
        val b = wm.maximumWindowMetrics.bounds
        if (!force && b.width() == boundsW && b.height() == boundsH) return
        boundsW = b.width(); boundsH = b.height()
        val gesture = Settings.Secure.getInt(contentResolver, "navigation_mode", 0) == 2
        val name = if (gesture) "navigation_bar_gesture_height" else "navigation_bar_height"
        val id = resources.getIdentifier(name, "dimen", "android")
        val nav = if (id > 0) resources.getDimensionPixelSize(id) else 0
        v.setBounds(boundsW, boundsH, (boundsH - nav).toFloat())
        val dm = getSystemService(DisplayManager::class.java)
        val cut = dm.getDisplay(Display.DEFAULT_DISPLAY)?.cutout?.boundingRects?.firstOrNull()
        v.setCamera(cut?.let { RectF(it) })
    }

    private fun updateMode() {
        val v = view ?: return
        val onHome = currentPkg == null || currentPkg in homePkgs
        val physics = prefs.getBoolean("roamAll", false) || (prefs.getBoolean("homePhysics", true) && onHome)
        v.setPhysics(physics)
        if (!onHome) v.setPlatforms(emptyList())
    }

    // ---- events -----------------------------------------------------------------------------------------------------------------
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
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() !in homePkgs) return
        val d = resources.displayMetrics.density
        val out = ArrayList<Rect>()
        collect(root, out, 0, d, intArrayOf(0))
        out.sortByDescending { it.width().toLong() * it.height() }
        val kept = ArrayList<Rect>()
        for (r in out) if (kept.none { it.contains(r) }) kept.add(r)
        v.setPlatforms(kept.take(100).map { RectF(it.left.toFloat(), it.top + it.height() * 0.08f, it.right.toFloat(), it.bottom.toFloat()) })
    }

    private fun collect(n: AccessibilityNodeInfo, out: MutableList<Rect>, depth: Int, d: Float, count: IntArray) {
        if (depth > 25 || count[0] > 700 || !n.isVisibleToUser) return
        count[0]++
        val r = Rect()
        n.getBoundsInScreen(r)
        val minS = 28 * d
        if ((n.isClickable || n.isLongClickable) && r.width() >= minS && r.height() >= minS &&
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
        return super.onUnbind(intent)
    }
}
