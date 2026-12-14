package com.stuartpal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager

class CompanionService : Service(), CompanionView.Host {

    companion object {
        const val ACTION_STOP = "com.stuartpal.STOP"
        @Volatile var running = false
    }

    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private var view: CompanionView? = null
    private var watcher: ForegroundWatcher? = null
    private var homePkgs: Set<String> = emptySet()
    private val handler = Handler(Looper.getMainLooper())

    private val poll = object : Runnable {
        override fun run() {
            checkForeground()
            handler.postDelayed(this, 1000)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> view?.pause()
                Intent.ACTION_SCREEN_ON -> { applyBounds(); view?.start() }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        wm = getSystemService(WindowManager::class.java)

        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }

        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        homePkgs = packageManager.queryIntentActivities(home, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }.toSet() +
            setOf("com.sec.android.app.launcher", "com.android.launcher3")

        createOverlay()
        if (ForegroundWatcher.hasAccess(this)) watcher = ForegroundWatcher(this)

        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON)
        })
        handler.post(poll)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_STICKY
    }

    private fun createOverlay() {
        val prefs = getSharedPreferences("pal", MODE_PRIVATE)
        val v = CompanionView(this, prefs.getInt("size", 44).toFloat())
        v.host = this
        lp = WindowManager.LayoutParams(
            v.winSize, v.winSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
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
        applyBounds()
        v.start()
    }

    private fun applyBounds() {
        val b = wm.maximumWindowMetrics.bounds
        val gesture = Settings.Secure.getInt(contentResolver, "navigation_mode", 0) == 2
        val name = if (gesture) "navigation_bar_gesture_height" else "navigation_bar_height"
        val id = resources.getIdentifier(name, "dimen", "android")
        val nav = if (id > 0) resources.getDimensionPixelSize(id) else 0
        view?.setBounds(b.width(), b.height(), (b.height() - nav).toFloat())
    }

    private fun checkForeground() {
        val prefs = getSharedPreferences("pal", MODE_PRIVATE)
        val roamAll = prefs.getBoolean("roamAll", false)
        val pkg = watcher?.current()
        // no usage access (pkg == null) -> just roam everywhere
        view?.setRoaming(roamAll || pkg == null || pkg in homePkgs)
    }

    // CompanionView.Host
    override fun moveTo(x: Int, y: Int) {
        lp.x = x; lp.y = y
        try { view?.let { wm.updateViewLayout(it, lp) } } catch (_: Exception) {}
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyBounds()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel("pal", "Companion", NotificationManager.IMPORTANCE_MIN)
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, CompanionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val action = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            "Put to bed", stop
        ).build()
        return Notification.Builder(this, "pal")
            .setSmallIcon(android.R.drawable.star_on)
            .setContentTitle("Your buddy is out playing")
            .setContentText("Tap for settings")
            .setContentIntent(open)
            .addAction(action)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        view?.let {
            it.pause()
            try { wm.removeView(it) } catch (_: Exception) {}
        }
        view = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
