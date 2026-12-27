package com.stuartpal

import android.graphics.*
import kotlin.math.*

/**
 * The laugh, played on his real art. He is rendered exactly as he always looks (without arms), then that picture is
 * bent on a triangle mesh by a sprung spine. The joints all sit below the goggle, so the head only moves, tips and
 * grows evenly: it is never stretched. All numbers here are sprite units.
 */
internal class LaughRig {
    private val cols = 28
    private val rows = 56
    private val verts = FloatArray((cols + 1) * (rows + 1) * 2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var bmp: Bitmap? = null
    private val roll = FloatArray(3)
    private val rollV = FloatArray(3)
    private val dip = FloatArray(3)
    private val dipV = FloatArray(3)
    private var last = 99f
    private val spineX = FloatArray(61)
    private val spineY = FloatArray(61)
    private val hip = 430f          // sprite y that stays put
    private val neck = 180f         // height above the hip where the rigid head begins
    private val step = 6f
    val out = FloatArray(2)

    private fun smooth(v: Float): Float { val t = v.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
    private fun joint(h: Float, j: Int) = smooth((h - j * 50f) / 80f)
    private fun angle(h: Float) = roll[0] * joint(h, 0) + roll[1] * joint(h, 1) + roll[2] * joint(h, 2)
    private fun bend(h: Float) = dip[0] * joint(h, 0) + dip[1] * joint(h, 1) + dip[2] * joint(h, 2)

    private fun springs(tt: Float) {
        if (tt < last) { roll.fill(0f); rollV.fill(0f); dip.fill(0f); dipV.fill(0f); last = 0f }
        var left = (tt - last).coerceIn(0f, 0.1f)
        var now = tt - left
        last = tt
        while (left > 0f) {
            val h = min(left, 1f / 120f); now += h; left -= h
            val r: Float
            val d: Float
            when {
                now < 0.6f -> { r = 0f; d = 0f }
                now < 1.2f -> { r = -0.08f; d = -0.3f }
                now < 2.3f -> { r = 0.3f * sin((now - 1.2f) * 6.5f); d = 0.75f + 0.08f * sin(now * 17f) }
                now < 3.2f -> { r = 0.18f; d = -0.35f + 0.05f * sin(now * 18f) }
                now < 4.0f -> { r = -0.25f; d = 0.7f + 0.08f * sin(now * 17f) }
                else -> { r = 0f; d = 0f }
            }
            for (j in 0..2) {
                val k = 140f - j * 30f
                rollV[j] += ((r / 3f - roll[j]) * k - rollV[j] * 12f) * h; roll[j] += rollV[j] * h
                dipV[j] += ((d / 3f - dip[j]) * k - dipV[j] * 13f) * h; dip[j] += dipV[j] * h
            }
        }
        spineX[0] = Spec.AXIS; spineY[0] = hip
        for (i in 1..60) {
            val h = (i - 0.5f) * step
            // bending toward you shortens the body below the neck; the head keeps its own height
            val len = if (h < neck) step * (1f - 0.42f * max(0f, bend(h)) + 0.05f * max(0f, -bend(h))) else step
            spineX[i] = spineX[i - 1] + sin(angle(h)) * len
            spineY[i] = spineY[i - 1] - cos(angle(h)) * len
        }
    }

    /** Where a point of his resting picture is now. The answer is left in [out]. */
    fun move(x: Float, y: Float) {
        val h = hip - y
        if (h <= 0f) { out[0] = x; out[1] = y; return }
        // one anchor for the whole head, so every part of it gets the same turn and the same size
        val at = min(h, neck)
        val i = (at / step).toInt().coerceAtMost(59)
        val u = at / step - i
        val a = angle(at)
        val grow = 1f + 0.2f * max(0f, bend(at))
        val dx = (x - Spec.AXIS) * grow
        val up = (h - at) * grow
        out[0] = spineX[i] + (spineX[i + 1] - spineX[i]) * u + cos(a) * dx + sin(a) * up
        out[1] = spineY[i] + (spineY[i + 1] - spineY[i]) * u + sin(a) * dx - cos(a) * up
    }

    /** (ox, oy) is where sprite (0, 0) is on screen and k the screen pixels per sprite unit. */
    fun draw(c: Canvas, tt: Float, ox: Float, oy: Float, k: Float, scene: (Canvas) -> Unit) {
        springs(tt)
        val w = c.width
        val h = c.height
        if (w < 2 || h < 2) return
        val b = bmp?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp = it }
        b.eraseColor(Color.TRANSPARENT)
        scene(Canvas(b))
        var n = 0
        for (r in 0..rows) for (col in 0..cols) {
            move((w * col / cols.toFloat() - ox) / k, (h * r / rows.toFloat() - oy) / k)
            verts[n++] = ox + out[0] * k
            verts[n++] = oy + out[1] * k
        }
        c.drawBitmapMesh(b, cols, rows, verts, 0, null, 0, paint)
    }
}
