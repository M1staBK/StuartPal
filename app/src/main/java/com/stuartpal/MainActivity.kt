package com.stuartpal

import android.app.Activity
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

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
        fun sw(txt: String, key: String, def: Boolean) = Switch(this).apply {
            text = txt; setTextColor(Color.WHITE); isChecked = prefs.getBoolean(key, def)
            setPadding(0, pad / 2, 0, pad / 2)
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean(key, on).apply()
            }
        }

        root.addView(label("Stuart Pal", 28f, Color.parseColor("#FFD83B")))
        status = label("", 14f, Color.parseColor("#B8BCC8"))
        root.addView(status)

        root.addView(button("1. Turn him on in Accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(label(
            "Find \"Stuart Pal\" (maybe under Installed apps) and switch it on. If the switch is greyed out: " +
                "Settings > Apps > Stuart Pal > ⋮ > Allow restricted settings.", 12f, Color.parseColor("#8A8FA0")))

        root.addView(sw("Home screen: gravity, walking, climbing icons", "homePhysics", true))
        root.addView(sw("Gravity in every app too (otherwise he stays where you put him)", "roamAll", false))
        if (prefs.getBoolean("beatSync", true) && !prefs.getBoolean("askedMic", false) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            prefs.edit().putBoolean("askedMic", true).apply()
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7)
        }
        root.addView(sw("Dance when music is playing (he works out what is music: not podcasts, calls or talking videos)", "dance", true))
        root.addView(sw("Smart dance AI + dance to the beat (needs microphone permission, nothing is recorded)", "beatSync", true).apply {
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("beatSync", on).apply()
                if (on && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7)
                }
            }
        })
        root.addView(button("Test: make him dance for 15 s") { CompanionService.instance?.testDance() })
        root.addView(button("Test: make him stick his tongue out") { CompanionService.instance?.testTaunt() })
        root.addView(button("Test: make him cry") { CompanionService.instance?.testAction("cry") })
        root.addView(button("Test: make him throw a tantrum") { CompanionService.instance?.testAction("tantrum") })
        root.addView(button("Test: silly antics (banana, peekaboo, bum wiggle, sneeze...)") { CompanionService.instance?.testAction("silly") })
        for ((title, action) in listOf(
            "Walk" to "walk",
            "Run" to "run",
            "Hop" to "hop",
            "Visit an icon or widget" to "visit",
            "Wave" to "wave",
            "Look around" to "look",
            "Sit down" to "sit",
            "Stretch and yawn" to "yawn",
            "Bonk him" to "bonk",
            "Big fall (dizzy)" to "fall",
            "Purple transformation" to "purple",
            "Banana" to "bit:0",
            "Peekaboo" to "bit:1",
            "Bum wiggle" to "bit:2",
            "Tap the glass" to "bit:3",
            "Sneeze" to "bit:4",
            "Hiccups" to "bit:5",
            "Couch: popcorn" to "watch:0",
            "Couch: laugh" to "watch:1",
            "Couch: gasp" to "watch:2",
            "Couch: cheer" to "watch:3",
            "Couch: look back" to "watch:4",
            "Couch: throw popcorn" to "watch:5",
            "Couch: doze off" to "watch:6",
        )) root.addView(button("Test: $title") { CompanionService.instance?.testAction(action) })
        listOf("pump", "disco point", "twist", "hands-up jump", "sway", "cha-cha", "Y.M.C.A.", "chicken dance", "robot", "booty shake", "rock out", "noodle flail")
            .forEachIndexed { i, move -> root.addView(button("Test dance: $move") { CompanionService.instance?.testDance(i) }) }
        root.addView(button("Watch the screen together (couch + popcorn)") { CompanionService.instance?.watchTogether(true) })
        root.addView(button("Stop watching") { CompanionService.instance?.watchTogether(false) })
        root.addView(sw("Watch videos with me automatically (he sits on a couch with popcorn while a video plays)", "watchAuto", false))
        root.addView(sw("Mood swings and mischief (cries when lonely, tantrums when bonked too much, silly antics)", "moody", true))
        root.addView(sw("Minion gibberish speech bubbles (Bello! Banana! Poopaye!)", "speech", true))

        val sizeLabel = label("", 14f, Color.WHITE)
        val cur = prefs.getInt("size", 64)
        sizeLabel.text = "Size: $cur dp"
        root.addView(sizeLabel)
        root.addView(SeekBar(this).apply {
            max = 80; progress = cur - 40
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { sizeLabel.text = "Size: ${p + 40} dp" }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {
                    prefs.edit().putInt("size", s.progress + 40).apply()
                    CompanionService.instance?.rebuild()
                }
            })
        })

        root.addView(sw("Show what he can stand on (red boxes) and the camera (blue) - for testing", "debug", false).apply {
            setOnCheckedChangeListener { _, on -> CompanionService.instance?.setDebug(on) }
        })
        val camBtn = button("") {}
        fun camText() { camBtn.text = "Camera side in landscape: " + (prefs.getString("camSide", "auto") ?: "auto") + "  (tap to change)" }
        camBtn.setOnClickListener {
            val next = when (prefs.getString("camSide", "auto")) { "auto" -> "left"; "left" -> "right"; else -> "auto" }
            prefs.edit().putString("camSide", next).apply(); camText(); CompanionService.instance?.recalibrate()
        }
        camText()
        root.addView(camBtn)

        root.addView(button("Show him") { CompanionService.instance?.setActive(true); refresh() })
        root.addView(button("Hide him") { CompanionService.instance?.setActive(false); refresh() })
        root.addView(button("Drop him in from the top") { CompanionService.instance?.dropIn() })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#14161C")); addView(root)
        })
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("$packageName/") == true
        val on = if (enabled) "✓ on" else "✗ off"
        val shown = getSharedPreferences("pal", MODE_PRIVATE).getBoolean("active", true)
        val svc = CompanionService.instance
        val things = if (svc != null) "\nHe can see ${CompanionService.platCount} icons/widgets to stand on (go to the home screen to update)" +
            "\nMusic: ${CompanionService.musicState}" else ""
        status.text = "Accessibility service: $on     Buddy: " + (if (shown) "visible" else "hidden") + things
    }
}
