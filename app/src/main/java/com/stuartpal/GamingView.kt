package com.stuartpal

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View

/** The window holding the gaming desk. Touches pass straight through it; it only hears that one happened. */
internal class GamingView(context: Context, private val wearing: List<Wearable>) : View(context) {
    private val scene = GamingScene(context.assets,
        context.assets.open("body_34.png").use { BitmapFactory.decodeStream(it) },
        context.getSharedPreferences("pal", Context.MODE_PRIVATE).getString("deskColor", "Red") ?: "Red")
    private var last = 0L

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_OUTSIDE || e.actionMasked == MotionEvent.ACTION_DOWN) {
            scene.tap(); invalidate()
        }
        return false
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceAtMost(0.05f)
        last = now
        scene.update(dt)
        scene.draw(c, width.toFloat()) { canvas ->
            for (item in wearing) item.draw(canvas, 3.14159f, 162f, 0f)
        }
        // full speed while he is clicking, a slow tick for breathing otherwise
        if (scene.busy) postInvalidateOnAnimation() else postInvalidateDelayed(50L)
    }
}
