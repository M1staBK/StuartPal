package com.stuartpal

import android.graphics.*
import kotlin.math.*

/**
 * The belly laugh. He is drawn once, then bent along a spine with three joints (hips, chest, head) on springs,
 * so he can roll side to side, throw his head back and dive forward, with the top always trailing the bottom.
 */
internal class LaughBend {
    private val cols = 10
    private val rows = 30
    private val verts = FloatArray((cols + 1) * (rows + 1) * 2)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var bmp: Bitmap? = null
    private val roll = FloatArray(3)        // radians, per joint
    private val rollV = FloatArray(3)
    private val dip = FloatArray(3)         // forward bend: + is toward you, - is leaning back
    private val dipV = FloatArray(3)
    private var last = 99f
    private val sx = FloatArray(41)
    private val sy = FloatArray(41)

    private fun smooth(v: Float): Float { val t = v.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
    private fun joint(t: Float, j: Int) = smooth((t - 0.05f - j * 0.28f) / 0.34f)

    private fun springs(tt: Float) {
        if (tt < last) { roll.fill(0f); rollV.fill(0f); dip.fill(0f); dipV.fill(0f); last = 0f }
        var left = (tt - last).coerceIn(0f, 0.1f)
        last = tt
        var now = tt - left
        while (left > 0f) {
            val h = min(left, 1f / 120f)
            now += h; left -= h
            // the beats of the reference: chuckle, rear back, dive and swing, sit back with arm up, dive again
            val r: Float
            val d: Float
            when {
                now < 0.8f -> { r = -0.14f + 0.05f * sin(now * 19f); d = 0.25f + 0.08f * sin(now * 19f) }
                now < 1.2f -> { r = 0f; d = -0.45f }
                now < 2.3f -> { r = 0.55f * sin((now - 1.2f) * 6.5f); d = 0.95f + 0.1f * sin(now * 17f) }
                now < 3.2f -> { r = 0.22f; d = -0.55f + 0.07f * sin(now * 18f) }
                now < 4.0f -> { r = -0.35f; d = 0.9f + 0.1f * sin(now * 17f) }
                else -> { r = 0f; d = 0f }
            }
            for (j in 0..2) {
                val stiff = 150f - j * 35f
                rollV[j] += ((r * (0.22f + 0.17f * j) - roll[j]) * stiff - rollV[j] * 11f) * h
                roll[j] += rollV[j] * h
                dipV[j] += ((d - dip[j]) * stiff - dipV[j] * 12f) * h
                dip[j] += dipV[j] * h
            }
        }
    }

    fun draw(c: Canvas, tt: Float, cx: Float, feet: Float, body: Float, scene: (Canvas) -> Unit) {
        val w = c.width
        val h = c.height
        if (w < 2 || h < 2) return
        val b = bmp?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp = it }
        b.eraseColor(Color.TRANSPARENT)
        scene(Canvas(b))
        springs(tt)

        fun angle(t: Float) = roll[0] * joint(t, 0) + roll[1] * joint(t, 1) + roll[2] * joint(t, 2)
        fun bend(t: Float) = dip[0] * joint(t, 0) * 0.25f + dip[1] * joint(t, 1) * 0.35f + dip[2] * joint(t, 2) * 0.4f
        // walk up the spine: bending forward shortens it on screen, turning leans it
        val step = 1.3f / 40f
        sx[0] = cx; sy[0] = feet
        for (i in 1..40) {
            val t = (i - 0.5f) * step
            val len = step * body * (1f - 0.5f * max(0f, bend(t)) + 0.04f * max(0f, -bend(t)))
            sx[i] = sx[i - 1] + sin(angle(t)) * len
            sy[i] = sy[i - 1] - cos(angle(t)) * len
        }
        var n = 0
        for (r in 0..rows) for (col in 0..cols) {
            val x = w * col / cols.toFloat()
            val y = h * r / rows.toFloat()
            val t = (feet - y) / body
            if (t <= 0f) { verts[n++] = x; verts[n++] = y; continue }
            val at = (min(t, 1.3f) / step).coerceAtMost(39.999f)
            val i = at.toInt()
            val f = at - i
            val a = angle(min(t, 1.3f))
            val over = max(0f, t - 1.3f) * body
            // coming toward you makes the head bigger all round, never just wider
            val grow = 1f + 0.24f * max(0f, bend(min(t, 1f)))
            val off = (x - cx) * grow
            verts[n++] = sx[i] + (sx[i + 1] - sx[i]) * f + cos(a) * off + sin(a) * over
            verts[n++] = sy[i] + (sy[i + 1] - sy[i]) * f + sin(a) * off - cos(a) * over
        }
        c.drawBitmapMesh(b, cols, rows, verts, 0, null, 0, paint)
    }
}
