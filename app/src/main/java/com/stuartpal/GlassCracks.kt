package com.stuartpal

import android.graphics.*
import kotlin.math.*
import kotlin.random.Random

/** Splintered glass where his fist lands. The same seed always gives the same crack, so it does not flicker. */
internal class GlassCracks {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val path = Path()

    fun draw(c: Canvas, x: Float, y: Float, size: Float, seed: Int, alpha: Float) {
        val rnd = Random(seed)
        path.reset()
        for (i in 0 until 9) {
            var a = i * 0.698f + rnd.nextFloat() * 0.4f
            var px = x
            var py = y
            path.moveTo(px, py)
            val step = size * (0.18f + 0.2f * rnd.nextFloat())
            for (j in 0 until 4) {
                a += rnd.nextFloat() * 0.7f - 0.35f
                px += cos(a) * step; py += sin(a) * step
                path.lineTo(px, py)
                if (j == 1) {                                     // a side splinter
                    path.lineTo(px + cos(a + 0.9f) * step, py + sin(a + 0.9f) * step)
                    path.moveTo(px, py)
                }
            }
        }
        // dark under light, so it reads on any wallpaper
        paint.color = Color.BLACK; paint.alpha = (110 * alpha).toInt(); paint.strokeWidth = size * 0.045f
        c.drawPath(path, paint)
        paint.color = Color.WHITE; paint.alpha = (235 * alpha).toInt(); paint.strokeWidth = size * 0.02f
        c.drawPath(path, paint)
    }
}
