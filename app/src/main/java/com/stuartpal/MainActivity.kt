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
import android.widget.FrameLayout
import android.widget.GridLayout
import android.view.Gravity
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

        fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var root = column()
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

        fun service() = CompanionService.instance
        val model = CompanionView(this, 112f).apply { preview = true }
        this.model = model

        // ---- always on screen: the model, show/hide, tabs ----
        status = label("", 13f, muted)
        val shown = sw("Show him on my phone", "active", true).apply {
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("active", on).apply(); service()?.setActive(on); refresh()
            }
        }
        val stage = FrameLayout(this).apply {
            background = rounded(24, Color.WHITE, frost)
            clipToOutline = true
            addView(model, FrameLayout.LayoutParams(-1, -1))
        }

        /** A grid of icon buttons, four across. */
        fun grid() = GridLayout(this).apply { columnCount = 4 }
        fun tile(g: GridLayout, icon: String, name: String, onClick: (TextView) -> Unit) = TextView(this).apply {
            text = name; textSize = 12f; setTextColor(ink); gravity = Gravity.CENTER; maxLines = 2
            style(this, true, 500)
            setCompoundDrawablesWithIntrinsicBounds(null, IconDrawable(icon, cobalt, dp(28)), null, null)
            background = RippleDrawable(ColorStateList.valueOf(Color.parseColor("#332557EB")),
                rounded(18, Color.WHITE, frost).apply { setStroke(dp(1), border) }, null)
            setPadding(dp(2), dp(10), dp(2), dp(6))
            setOnClickListener { onClick(this) }
            g.addView(this, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply {
                width = 0; height = dp(78); setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }

        // ---- Play ----
        val play = column()
        val tests = grid()
        play.addView(tests)
        val dances = listOf("Pump", "Disco", "Twist", "Jump", "Sway", "Cha-cha", "YMCA", "Chicken", "Robot", "Booty", "Rock", "Noodle")
        var dance = 0
        tile(tests, "dance", "Dance") { b ->
            val i = dance++ % dances.size
            b.text = dances[i]
            model.demo("dance:$i"); service()?.testDance(i)
        }
        tile(tests, "tongue", "Tongue") { model.demo("tongue"); service()?.testTaunt() }
        tile(tests, "red", "Red mode") {
            service()?.toggleRed() ?: prefs.edit().putBoolean("transformed", !prefs.getBoolean("transformed", false)).apply()
            model.transformed = prefs.getBoolean("transformed", false)
        }
        var antic = 0
        tile(tests, "banana", "Antics") {
            val a = "bit:${antic++ % 5}"
            model.demo(a); service()?.testAction(a)
        }
        var couch = 0
        tile(tests, "couch", "Couch") { b ->
            val i = couch++ % 8                     // seven couch moves, then put it away
            if (i < 7) { b.text = "Couch ${i + 1}/7"; model.demo("watch:$i"); service()?.testAction("watch:$i") }
            else { b.text = "Couch"; model.demo("stop"); service()?.watchTogether(false) }
        }
        for ((id, name, action) in listOf(
            Triple("wave", "Wave", "wave"), Triple("hop", "Hop", "hop"), Triple("yawn", "Stretch", "yawn"),
            Triple("sit", "Sit", "sit"), Triple("look", "Look", "look"), Triple("walk", "Walk", "walk"),
            Triple("run", "Run", "run"), Triple("bonk", "Bonk", "bonk"), Triple("fall", "Fall", "fall"),
            Triple("cry", "Cry", "cry"), Triple("tantrum", "Tantrum", "tantrum")
        )) tile(tests, id, name) { model.demo(action); service()?.testAction(action) }
        tile(tests, "visit", "Visit icon") { service()?.testAction("visit") }
        tile(tests, "drop", "Drop in") { service()?.dropIn() }

        tile(tests, if (prefs.getBoolean("locked", false)) "unlock" else "lock",
            if (prefs.getBoolean("locked", false)) "Unlock" else "Lock") { b ->
            val on = !prefs.getBoolean("locked", false)
            prefs.edit().putBoolean("locked", on).apply()
            service()?.setLocked(on)
            b.text = if (on) "Unlock" else "Lock"
            b.setCompoundDrawablesWithIntrinsicBounds(null, IconDrawable(if (on) "unlock" else "lock", cobalt, dp(28)), null, null)
        }

        tile(tests, "gaming", "Gaming desk") { service()?.toggleGaming() }

        tile(tests, "laugh", "Laugh") { model.demo("bit:5"); service()?.testAction("bit:5") }
        fun followName() = if (prefs.getBoolean("follow", true)) "Follow: on" else "Follow: off"
        tile(tests, "follow", followName()) { b ->
            prefs.edit().putBoolean("follow", !prefs.getBoolean("follow", true)).apply()
            b.text = followName()
        }

        tile(tests, "party", "Party horn") { model.blowHorn(); service()?.blowHorn() }

        // ---- Wheel ----
        val wheel = column()
        root = wheel
        root.addView(sw("Quick wheel (double tap him and hold)", "wheel", false).apply {
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("wheel", on).apply()
                if (!on) {                                  // never leave him locked with no way to unlock
                    prefs.edit().putBoolean("locked", false).apply()
                    service()?.setLocked(false)
                }
            }
        })
        root.addView(label("Tap to pick up to ${QuickActions.MAX_SLOTS}. Lock is always in it.", 13f, muted))
        val picks = grid()
        root.addView(picks)
        val slots = QuickActions.chosen(prefs.getString("wheelSlots", null)).toMutableList()
        for ((id, name) in QuickActions.ALL) tile(picks, id, name) { b ->
            if (!slots.remove(id) && slots.size < QuickActions.MAX_SLOTS) slots.add(id)
            b.alpha = if (id in slots) 1f else 0.35f
            prefs.edit().putString("wheelSlots", slots.joinToString(",")).apply()
        }.alpha = if (id in slots) 1f else 0.35f

        // ---- Style: cosmetics ----
        val style = column()
        val wardrobe = grid()
        style.addView(wardrobe)
        val worn = Cosmetics.worn(prefs.getString("cosmetics", null)).toMutableSet()
        model.wear(worn)
        for ((id, name) in Cosmetics.ALL) tile(wardrobe, id, name) { _ ->
            val current = worn.firstOrNull { Cosmetics.base(it) == id }
            val next = if (current == null) 1 else (current.removePrefix(id).toIntOrNull() ?: 1) + 1
            val kits = Cosmetics.KITS[id]
            current?.let { worn.remove(it) }
            if (current == null || (kits != null && next <= kits.size)) {    // after the last colour, it comes off
                if (id in Cosmetics.HEAD) worn.removeAll { Cosmetics.base(it) in Cosmetics.HEAD }
                if (id in Cosmetics.BODY) worn.removeAll { Cosmetics.base(it) in Cosmetics.BODY }
                worn.add(if (next == 1) id else "$id$next")
                if (kits != null) android.widget.Toast.makeText(this@MainActivity, "$name: ${kits[next - 1]}", android.widget.Toast.LENGTH_SHORT).show()
            }
            for (i in 0 until wardrobe.childCount) wardrobe.getChildAt(i).alpha =
                if (worn.any { Cosmetics.base(it) == Cosmetics.ALL[i].first }) 1f else 0.35f
            prefs.edit().putString("cosmetics", worn.joinToString(",")).apply()
            model.wear(worn); service()?.dress()
        }.alpha = if (worn.any { Cosmetics.base(it) == id }) 1f else 0.35f

        fun deskName() = "Gaming desk colour: " + prefs.getString("deskColor", "Red")
        style.addView(button(deskName()) {}.apply {
            setOnClickListener {
                val names = DeskColors.ALL.toTypedArray()
                val label = this
                android.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Desk and chair colour")
                    .setItems(names) { _, i ->
                        prefs.edit().putString("deskColor", names[i]).apply()
                        label.text = deskName(); service()?.rebuild()
                    }
                    .show()
            }
        })

        // ---- Behaviour ----
        val behave = column()
        root = behave
        root.addView(sw("Gravity and climbing on home screen", "homePhysics", true))
        root.addView(sw("Gravity in every app", "roamAll", false))
        root.addView(sw("Dance to music", "dance", true))
        fun askMic() {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 7)
        }
        root.addView(sw("Dance to the beat (uses mic, records nothing)", "beatSync", true).apply {
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("beatSync", on).apply(); if (on) askMic() }
        })
        if (prefs.getBoolean("beatSync", true) && !prefs.getBoolean("askedMic", false)) {
            prefs.edit().putBoolean("askedMic", true).apply(); askMic()
        }
        root.addView(sw("Couch and popcorn during videos", "watchAuto", false))
        root.addView(sw("Moods and mischief", "moody", true))
        root.addView(sw("Speech bubbles", "speech", true))
        root.addView(sw("Vibration", "vibrate", true))
        root.addView(sw("Gaming desk when a game is open", "gamingAuto", true))
        root.addView(button("Pick my games") {
            val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
                .distinctBy { it.first }.sortedBy { it.second.lowercase() }
            val picked = prefs.getStringSet("gamePkgs", emptySet())!!.toMutableSet()
            android.app.AlertDialog.Builder(this)
                .setTitle("Which apps are games?")
                .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), BooleanArray(apps.size) { apps[it].first in picked }) { _, i, on ->
                    if (on) picked.add(apps[i].first) else picked.remove(apps[i].first)
                }
                .setPositiveButton("Save") { _, _ -> prefs.edit().putStringSet("gamePkgs", picked).apply() }
                .setNegativeButton("Cancel", null)
                .show()
        })
        fun sideName() = "Gaming desk corner: " + prefs.getString("gameSide", "left")
        root.addView(button(sideName()) {}.apply {
            setOnClickListener {
                prefs.edit().putString("gameSide", if (prefs.getString("gameSide", "left") == "left") "right" else "left").apply()
                text = sideName(); service()?.rebuild()
            }
        })

        // ---- Setup ----
        val setup = column()
        root = setup
        root.addView(button("Turn him on in Accessibility settings", primary = true) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(label("Switch greyed out? Settings > Apps > Stuart Pal > ⋮ > Allow restricted settings.", 12f, muted))
        root.addView(status)
        val cur = prefs.getInt("size", 64)
        val sizeLabel = label("Size: $cur dp", 14f, ink)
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
                    service()?.rebuild()
                }
            })
        })
        fun camName() = "Camera side in landscape: " + prefs.getString("camSide", "auto")
        root.addView(button(camName()) {}.apply {
            setOnClickListener {
                val next = when (prefs.getString("camSide", "auto")) { "auto" -> "left"; "left" -> "right"; else -> "auto" }
                prefs.edit().putString("camSide", next).apply(); text = camName(); service()?.recalibrate()
            }
        })
        root.addView(sw("Show standing boxes (testing)", "debug", false).apply {
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("debug", on).apply(); service()?.setDebug(on) }
        })

        // ---- tabs ----
        val pages = listOf(play, style, wheel, behave, setup)
        val scroll = ScrollView(this)
        val tabs = LinearLayout(this)
        val buttons = ArrayList<Button>()
        fun open(n: Int) {
            scroll.removeAllViews(); scroll.addView(pages[n]); scroll.scrollTo(0, 0)
            buttons.forEachIndexed { i, b -> b.alpha = if (i == n) 1f else 0.45f }
        }
        listOf("Play", "Style", "Wheel", "Behavior", "Setup").forEachIndexed { i, name ->
            val b = button(name) { open(i) }.apply { textSize = 12f; setPadding(0, 0, 0, 0) }
            buttons.add(b)
            tabs.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(2), dp(4), dp(2), dp(4)) })
        }
        val screen = column().apply {
            background = rounded(0, Color.parseColor("#F4F7FF"), Color.parseColor("#E3EBFC"))
            setPadding(dp(12), dp(36), dp(12), dp(8))
            addView(stage, LinearLayout.LayoutParams(-1, dp(230)))
            addView(shown)
            addView(tabs)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("$packageName/") == true
        open(if (enabled) 0 else 4)

        window.statusBarColor = Color.parseColor("#F4F7FF")
        window.navigationBarColor = Color.parseColor("#E3EBFC")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        setContentView(screen)
    }

    private var model: CompanionView? = null

    override fun onPause() {
        model?.pause()
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        model?.transformed = getSharedPreferences("pal", MODE_PRIVATE).getBoolean("transformed", false)
        model?.start()
        refresh()
    }

    private fun refresh() {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.contains("$packageName/") == true
        val on = if (enabled) "✓ on" else "✗ off"
        val svc = CompanionService.instance
        val things = if (svc != null) "\nHe can see ${CompanionService.platCount} icons/widgets to stand on (go to the home screen to update)" +
            "\nMusic: ${CompanionService.musicState}" else ""
        status.text = "Accessibility service: $on" + things
    }
}
