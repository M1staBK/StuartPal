package com.stuartpal

import android.app.Activity
import android.view.View
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.animation.StateListAnimator
import android.animation.PropertyValuesHolder
import android.animation.ObjectAnimator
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
        // pearl theme: soft blue-white background, frosted cards, smooth pill buttons
        val ink = Color.parseColor("#17264D")
        val muted = Color.parseColor("#5A6B8C")
        val cobalt = Color.parseColor("#2557EB")
        val cardFill = Color.parseColor("#F9FBFF")
        val frost = Color.parseColor("#E6EEFF")
        val border = Color.parseColor("#D6E2FA")
        val titleFont = resources.getFont(R.font.fredoka)
        val bodyFont = resources.getFont(R.font.nunito)
        fun dp(v: Int) = (v * d).toInt()
        fun style(v: TextView, title: Boolean, weight: Int) {
            v.typeface = if (title) titleFont else bodyFont
            v.fontVariationSettings = "'wght' $weight"
        }
        fun rounded(radius: Int, vararg colors: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = dp(radius).toFloat()
        }

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(40), dp(16), dp(24))
        }
        var root = page
        fun card() {                                            // everything added after this goes into a new card
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(10), dp(16), dp(12))
                background = rounded(24, cardFill, cardFill).apply { setStroke(dp(1), border) }
                elevation = dp(3).toFloat()
                outlineSpotShadowColor = cobalt
            }
            page.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
            root = box
        }
        fun label(txt: String, size: Float, col: Int) = TextView(this).apply {
            text = txt; textSize = size; setTextColor(col); setPadding(0, pad / 4, 0, pad / 4)
            setLineSpacing(0f, 1.1f)
            style(this, size >= 18f, if (size >= 18f) 600 else 600)
        }
        fun button(txt: String, primary: Boolean = false, onClick: () -> Unit) = Button(this).apply {
            text = txt; isAllCaps = false; textSize = 15f
            style(this, true, 500)
            setTextColor(if (primary) Color.WHITE else ink)
            val face = if (primary) rounded(22, Color.parseColor("#3B6CF6"), cobalt)
                       else rounded(22, Color.WHITE, frost).apply { setStroke(dp(1), border) }
            background = RippleDrawable(ColorStateList.valueOf(Color.parseColor("#332557EB")), face, null)
            minHeight = dp(46); minimumHeight = dp(46)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5); bottomMargin = dp(5) }
            // a soft squish while pressed
            stateListAnimator = StateListAnimator().apply {
                fun squish(to: Float) = ObjectAnimator.ofPropertyValuesHolder(null as Any?,
                    PropertyValuesHolder.ofFloat(View.SCALE_X, to), PropertyValuesHolder.ofFloat(View.SCALE_Y, to)).setDuration(120)
                addState(intArrayOf(android.R.attr.state_pressed), squish(0.97f))
                addState(intArrayOf(), squish(1f))
            }
            setOnClickListener { onClick() }
        }
        fun sw(txt: String, key: String, def: Boolean) = Switch(this).apply {
            text = txt; setTextColor(ink); textSize = 14f; isChecked = prefs.getBoolean(key, def)
            style(this, false, 600)
            setPadding(0, pad / 2, 0, pad / 2)
            val on = intArrayOf(android.R.attr.state_checked)
            thumbTintList = ColorStateList(arrayOf(on, intArrayOf()), intArrayOf(cobalt, Color.WHITE))
            trackTintList = ColorStateList(arrayOf(on, intArrayOf()), intArrayOf(cobalt, muted))
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean(key, on).apply()
            }
        }

        card()
        root.addView(label("Stuart Pal", 30f, ink))
        status = label("", 14f, muted)
        root.addView(status)

        root.addView(button("1. Turn him on in Accessibility settings", primary = true) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(label(
            "Find \"Stuart Pal\" (maybe under Installed apps) and switch it on. If the switch is greyed out: " +
                "Settings > Apps > Stuart Pal > ⋮ > Allow restricted settings.", 12f, muted))

        card()
        root.addView(label("How he behaves", 19f, ink))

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
        card()
        root.addView(label("Quick wheel", 19f, ink))
        root.addView(label("Double tap him and keep holding to open a wheel around him. Lock is always in it.", 13f, muted))
        root.addView(sw("Quick wheel", "wheel", false).apply {
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("wheel", on).apply()
                if (!on) {                                  // never leave him locked with no way to unlock
                    prefs.edit().putBoolean("locked", false).apply()
                    CompanionService.instance?.setLocked(false)
                }
            }
        })
        root.addView(label("Your slots (up to ${QuickActions.MAX_SLOTS})", 15f, ink))
        val slots = QuickActions.chosen(prefs.getString("wheelSlots", null)).toMutableList()
        for ((id, name) in QuickActions.ALL) root.addView(sw(name, "slot_$id", false).apply {
            setOnCheckedChangeListener(null)
            isChecked = id in slots
            setCompoundDrawablesRelativeWithIntrinsicBounds(IconDrawable(id, cobalt, dp(22)), null, null, null)
            compoundDrawablePadding = dp(12)
            setOnCheckedChangeListener { button, on ->
                if (!on) slots.remove(id)
                else if (id !in slots) {
                    if (slots.size < QuickActions.MAX_SLOTS) slots.add(id) else button.isChecked = false
                }
                prefs.edit().putString("wheelSlots", slots.joinToString(",")).apply()
            }
        })

        card()
        root.addView(label("Try things out", 19f, ink))
        root.addView(button("Test: make him dance for 15 s") { CompanionService.instance?.testDance() })
        root.addView(button("Test: make him stick his tongue out") { CompanionService.instance?.testTaunt() })
        root.addView(button("Test: make him cry") { CompanionService.instance?.testAction("cry") })
        root.addView(button("Test: make him throw a tantrum") { CompanionService.instance?.testAction("tantrum") })
        root.addView(button("Test: silly antics (banana, bum wiggle, sneeze...)") { CompanionService.instance?.testAction("silly") })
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
            "Red transformation" to "purple",
            "Banana" to "bit:0",
            "Bum wiggle" to "bit:1",
            "Tap the glass" to "bit:2",
            "Sneeze" to "bit:3",
            "Hiccups" to "bit:4",
            "Couch: popcorn" to "watch:0",
            "Couch: laugh" to "watch:1",
            "Couch: gasp" to "watch:2",
            "Couch: cheer" to "watch:3",
            "Couch: look back" to "watch:4",
            "Couch: throw popcorn" to "watch:5",
            "Couch: doze off" to "watch:6",
        )) root.addView(button("Test: $title") { CompanionService.instance?.testAction(action) })
        card()
        root.addView(label("Dance moves", 19f, ink))
        listOf("pump", "disco point", "twist", "hands-up jump", "sway", "cha-cha", "Y.M.C.A.", "chicken dance", "robot", "booty shake", "rock out", "noodle flail")
            .forEachIndexed { i, move -> root.addView(button("Test dance: $move") { CompanionService.instance?.testDance(i) }) }
        card()
        root.addView(label("Fun and settings", 19f, ink))
        root.addView(button("Watch the screen together (couch + popcorn)") { CompanionService.instance?.watchTogether(true) })
        root.addView(button("Stop watching") { CompanionService.instance?.watchTogether(false) })
        root.addView(sw("Watch videos with me automatically (he sits on a couch with popcorn while a video plays)", "watchAuto", false))
        root.addView(sw("Mood swings and mischief (cries when lonely, tantrums when bonked too much, silly antics)", "moody", true))
        root.addView(sw("Minion gibberish speech bubbles (Bello! Banana! Poopaye!)", "speech", true))

        val sizeLabel = label("", 14f, ink)
        val cur = prefs.getInt("size", 64)
        sizeLabel.text = "Size: $cur dp"
        root.addView(sizeLabel)
        root.addView(SeekBar(this).apply {
            max = 80; progress = cur - 40
            thumbTintList = ColorStateList.valueOf(cobalt)
            progressTintList = ColorStateList.valueOf(cobalt)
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

        root.addView(button("Show him", primary = true) { CompanionService.instance?.setActive(true); refresh() })
        root.addView(button("Hide him") { CompanionService.instance?.setActive(false); refresh() })
        root.addView(button("Drop him in from the top") { CompanionService.instance?.dropIn() })

        window.statusBarColor = Color.parseColor("#F4F7FF")
        window.navigationBarColor = Color.parseColor("#E3EBFC")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(ScrollView(this).apply {
            background = rounded(0, Color.parseColor("#F4F7FF"), Color.parseColor("#EDF2FE"), Color.parseColor("#E3EBFC"))
            addView(page)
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
