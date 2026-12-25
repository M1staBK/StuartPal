package com.stuartpal

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** The size slider opened from the quick wheel. Tap outside the card to close it. */
class SizePanel(context: Context, current: Int, apply: (Int) -> Unit, private val close: () -> Unit) : FrameLayout(context) {
    private val d = resources.displayMetrics.density
    private fun px(v: Int) = (v * d).toInt()

    init {
        setBackgroundColor(Color.argb(40, 23, 38, 77))
        val blue = ColorStateList.valueOf(Color.parseColor("#2557EB"))
        val label = TextView(context).apply {
            text = "Size: $current dp"; textSize = 16f; gravity = Gravity.CENTER
            typeface = resources.getFont(R.font.fredoka); setTextColor(Color.parseColor("#17264D"))
        }
        val bar = SeekBar(context).apply {
            max = 80; progress = (current - 40).coerceIn(0, 80)
            thumbTintList = blue; progressTintList = blue
            setPadding(px(16), px(16), px(16), px(8))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, u: Boolean) { label.text = "Size: ${p + 40} dp" }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) { apply(s.progress + 40) }
            })
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true                          // touches on the card must not close it
            setPadding(px(16), px(16), px(16), px(16))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = 20f * d }
            addView(label)
            addView(bar)
        }
        addView(card, LayoutParams(px(300), LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) close()
        return true
    }
}
