package com.stuartpal

import android.graphics.*
import kotlin.math.*

/**
 * White suit with a white bow tie, wrapped round his body as a mesh, so it has a front, sides and a back.
 * psi is how far he is turned; a point at surface angle f shows at AXIS + half * sin(f + psi).
 */
internal class WhiteSuit : Wearable {
    private val cols = 72
    private val rows = 44
    private val verts = FloatArray((cols + 1) * (rows + 1) * 2)
    private val colors = IntArray(verts.size)
    private val indices = ShortArray(cols * rows * 6)
    private val mesh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF777B8C.toInt(); strokeWidth = 2.2f; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        var n = 0
        for (r in 0 until rows) for (c in 0 until cols) {
            val a = r * (cols + 1) + c
            val b = a + cols + 1
            for (v in intArrayOf(a, b, a + 1, a + 1, b, b + 1)) indices[n++] = v.toShort()
        }
    }

    private fun half(y: Float): Float {
        if (y <= 385f) return 117f
        val q = ((y - 385f) / 67f).coerceIn(0f, 1f)
        return 117f * sqrt(1f - q * q * 0.82f)
    }

    private fun wrap(a: Float) = atan2(sin(a), cos(a))
    private fun collar(f: Float): Float = 232f + 38f * max(0f, cos(f)) * max(0f, cos(f))

    private fun shade(base: Int, x: Float, y: Float): Int {
        val u = (x + 0.28f)
        val l = (0.66f + 0.38f * sqrt(max(0f, 1f - u * u * 0.62f))) * (1f - 0.12f * max(0f, (y - 390f) / 62f))
        return Color.rgb((Color.red(base) * l).toInt().coerceAtMost(255), (Color.green(base) * l).toInt().coerceAtMost(255),
            (Color.blue(base) * l).toInt().coerceAtMost(255))
    }

    override fun draw(c: Canvas, psi: Float, headX: Float, headY: Float) {
        for (r in 0..rows) for (col in 0..cols) {
            val th = (col / cols.toFloat() - 0.5f) * PI.toFloat()       // angle as seen on screen
            val f = wrap(th - psi)
            val top = collar(f)
            val y = top + (452f - top) * r / rows
            val i = r * (cols + 1) + col
            verts[i * 2] = Spec.AXIS + half(y) * sin(th)
            verts[i * 2 + 1] = y
            val shirt = abs(f) < 0.5f * (1f - (y - 262f) / 100f)          // the open V over a black shirt
            colors[i] = shade(if (shirt) 0xFF2A2B36.toInt() else 0xFFF6F4EE.toInt(), sin(th), y)
        }
        c.drawVertices(Canvas.VertexMode.TRIANGLES, verts.size, verts, 0, null, 0, colors, 0, indices, 0, indices.size, mesh)

        for (s in floatArrayOf(-1f, 1f)) {
            // lapels
            shape(c, psi, 0xFFFFFEFA.toInt(), s * 0.55f, 266f, s * 0.82f, 290f, s * 0.6f, 302f, s * 0.68f, 312f, s * 0.04f, 364f, s * 0.2f, 318f)
            // pockets and side seams
            curve(c, psi, s * 0.62f, 378f, s * 1.05f, 376f)
            curve(c, psi, s * 1.57f, 262f, s * 1.57f, 440f)
            // white bow tie wings
            shape(c, psi, Color.WHITE, 0f, 270f, s * 0.34f, 253f, s * 0.36f, 288f, 0f, 278f)
        }
        curve(c, psi, PI.toFloat(), 246f, PI.toFloat(), 410f)             // back seam
        curve(c, psi, PI.toFloat(), 410f, 3.0f, 448f)                     // vent
        curve(c, psi, 2.5f, 372f, 3.8f, 372f)                             // back half-belt
        dot(c, psi, 0f, 274f, 8f, 0xFFF0EEE8.toInt())                     // knot
        for (y in floatArrayOf(312f, 340f)) dot(c, psi, 0f, y, 4f, 0xFFFFC82E.toInt())
        for (y in floatArrayOf(380f, 406f)) dot(c, psi, 0.09f, y, 6.5f, 0xFFFFC82E.toInt())
        shape(c, psi, 0xFFFFC82E.toInt(), 0.52f, 334f, 0.6f, 318f, 0.67f, 332f, 0.76f, 320f, 0.8f, 334f)
    }

    private fun sx(f: Float, psi: Float, y: Float) = Spec.AXIS + half(y) * sin(f + psi)

    /** A flat piece sewn on, given as (angle, height) pairs; hidden once it turns out of sight. */
    private fun shape(c: Canvas, psi: Float, colour: Int, vararg p: Float) {
        var facing = 0f
        for (i in p.indices step 2) facing += cos(p[i] + psi)
        if (facing / (p.size / 2) < 0.15f) return
        path.reset()
        for (i in p.indices step 2) {
            val f = p[i] + psi
            val x = sx(if (cos(f) >= 0f) p[i] else (if (sin(f) > 0f) 1.5708f else -1.5708f) - psi, psi, p[i + 1])
            if (i == 0) path.moveTo(x, p[i + 1]) else path.lineTo(x, p[i + 1])
        }
        path.close()
        fill.color = shade(colour, sin(p[0] + psi), p[1])
        c.drawPath(path, fill)
        c.drawPath(path, ink)
    }

    private fun curve(c: Canvas, psi: Float, f0: Float, y0: Float, f1: Float, y1: Float) {
        for (i in 0 until 10) {
            val a = i / 10f
            val b = (i + 1) / 10f
            val fa = f0 + (f1 - f0) * a
            val fb = f0 + (f1 - f0) * b
            val ya = y0 + (y1 - y0) * a
            val yb = y0 + (y1 - y0) * b
            if (cos(fa + psi) > 0.05f && cos(fb + psi) > 0.05f) c.drawLine(sx(fa, psi, ya), ya, sx(fb, psi, yb), yb, ink)
        }
    }

    private fun dot(c: Canvas, psi: Float, f: Float, y: Float, r: Float, colour: Int) {
        val facing = cos(f + psi)
        if (facing < 0.15f) return
        fill.color = colour
        box.set(sx(f, psi, y) - r * facing, y - r, sx(f, psi, y) + r * facing, y + r)
        c.drawOval(box, fill)
        c.drawOval(box, ink)
    }
    private val box = RectF()
}

/** White and gold cone hat. It sits still; its stripes and seam turn with him. */
internal class PartyHat : Wearable {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private fun tone(r: Int, g: Int, b: Int, l: Float) =
        Color.rgb((r * l).toInt().coerceAtMost(255), (g * l).toInt().coerceAtMost(255), (b * l).toInt().coerceAtMost(255))

    override fun draw(c: Canvas, psi: Float, headX: Float, headY: Float) {
        val cx = Spec.AXIS + 8f * sin(psi)
        val tipX = cx + 16f * sin(psi)
        val n = 26
        val rows = 9
        for (r in 0 until rows) for (i in 0 until n) {
            val a0 = -1.5708f + 3.1416f * i / n
            val a1 = -1.5708f + 3.1416f * (i + 1) / n
            val v0 = r / rows.toFloat()
            val v1 = (r + 1) / rows.toFloat()
            fun px(a: Float, v: Float) = cx + (tipX - cx) * v + 62f * (1f - v) * sin(a)
            fun py(a: Float, v: Float) = 42f - 100f * v + 13f * (1f - v) * cos(a)
            var turn = ((a0 - psi) / 6.2832f + v0 * 1.3f) % 1f
            if (turn < 0f) turn += 1f
            val light = 0.68f + 0.38f * sqrt(max(0f, 1f - (sin(a0) + 0.3f) * (sin(a0) + 0.3f) * 0.6f))
            paint.color = if ((turn * 4f) % 1f < 0.4f) tone(255, 200, 46, light) else tone(248, 246, 240, light)
            path.reset()
            path.moveTo(px(a0, v0), py(a0, v0)); path.lineTo(px(a1, v0) + 0.6f, py(a1, v0))
            path.lineTo(px(a1, v1) + 0.6f, py(a1, v1) - 0.6f); path.lineTo(px(a0, v1), py(a0, v1) - 0.6f)
            path.close()
            c.drawPath(path, paint)
        }
        // fluffy brim and pompom
        for (i in 0..18) {
            val a = -1.5708f + 3.1416f * i / 18f
            paint.color = tone(255, 214, 80, 0.8f + 0.2f * cos(a + 0.4f))
            c.drawCircle(cx + 62f * sin(a), 42f + 13f * cos(a), 8f, paint)
        }
        for (i in 0 until 12) {
            val a = i * 0.5236f
            paint.color = tone(248, 246, 240, 0.85f + 0.15f * sin(a + 2f))
            c.drawCircle(tipX + 9f * cos(a), -61f + 9f * sin(a), 7f, paint)
        }
        paint.color = Color.WHITE
        c.drawCircle(tipX, -61f, 11f, paint)
    }
}
