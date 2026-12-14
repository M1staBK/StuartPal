package com.stuartpal

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("pal", MODE_PRIVATE)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        fun label(txt: String, size: Float, col: Int) = TextView(this).apply {
            text = txt; textSize = size; setTextColor(col); setPadding(0, pad / 2, 0, pad / 4)
        }
        fun button(txt: String, onClick: () -> Unit) = Button(this).apply {
            text = txt; isAllCaps = false; setOnClickListener { onClick() }
        }

        root.addView(label("Stuart Pal", 28f, Color.parseColor("#FFD83B")))
        status = label("", 14f, Color.parseColor("#B8BCC8"))
        root.addView(status)

        root.addView(button("1. Allow drawing over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        root.addView(button("2. Allow usage access (so he knows which app you're in)") {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        })

        root.addView(Switch(this).apply {
            text = "Roam in every app (otherwise he sits/sleeps outside the home screen)"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("roamAll", false)
            setPadding(0, pad, 0, pad)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("roamAll", on).apply() }
        })

        val sizeLabel = label("", 14f, Color.WHITE)
        val cur = prefs.getInt("size", 44)
        sizeLabel.text = "Size: $cur dp"
        root.addView(sizeLabel)
        root.addView(SeekBar(this).apply {
            max = 50; progress = cur - 30
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) {
                    sizeLabel.text = "Size: ${p + 30} dp"
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {
                    prefs.edit().putInt("size", s.progress + 30).apply()
                    if (CompanionService.running) { stopBuddy(); startBuddy() }
                }
            })
        })

        root.addView(button("Wake him up!") { startBuddy() })
        root.addView(button("Put him to bed") { stopBuddy() })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#14161C")); addView(root)
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val o = if (Settings.canDrawOverlays(this)) "✓" else "✗"
        val u = if (ForegroundWatcher.hasAccess(this)) "✓" else "✗"
        val r = if (CompanionService.running) "awake" else "asleep"
        status.text = "Overlay permission $o    Usage access $u    Buddy is $r"
    }

    private fun startBuddy() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow drawing over other apps first", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        startForegroundService(Intent(this, CompanionService::class.java))
        status.postDelayed({ refresh() }, 400)
    }

    private fun stopBuddy() {
        stopService(Intent(this, CompanionService::class.java))
        status.postDelayed({ refresh() }, 400)
    }
}
