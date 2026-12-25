package com.stuartpal

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.*

/**
 * A soft tongue built from triangles. A bending spine carries a grid of vertices; every vertex is shaded
 * with the two flat colours of the original drawing. Springs give it the flop and overshoot.
 */
internal class TongueMesh {
    private val rows = 40
    private val cols = 24
    private val count = (rows + 1) * (cols + 1)
    private val verts = FloatArray(count * 2)
    private val colors = IntArray(count * 2)        // some Android versions want this as long as verts
    private val indices = ShortArray(rows * cols * 6)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.4f; color = 0xFF24080B.toInt()
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val groove = Paint(edge).apply { strokeWidth = 1.8f; color = 0x5524080B }
    private val path = Path()

    private var ext = 0f
    private var extV = 0f
    private var sway = 0f
    private var swayV = 0f
    private var clock = 0f

    init {
        var n = 0
        for (r in 0 until rows) for (c in 0 until cols) {
            val a = r * (cols + 1) + c
            val b = a + cols + 1
            for (v in intArrayOf(a, b, a + 1, a + 1, b, b + 1)) indices[n++] = v.toShort()
        }
    }

    /** target: 0 = in the mouth, 1 = stuck right out. */
    fun update(dt: Float, target: Float) {
        // small fixed steps keep the springs stable on a slow frame
        var left = dt
        while (left > 0f) {
            val h = min(left, 1f / 120f)
            clock += h
            extV += ((target - ext) * 260f - extV * 17f) * h
            ext += extV * h
            val drive = 0.30f * sin(clock * 11f) * target
            swayV += ((drive - sway) * 150f - swayV * 8f) * h
            sway += swayV * h
            left -= h
        }
    }

    /** w: mouth width, lip: y of the lower lip, in mouth coordinates. */
    fun draw(canvas: Canvas, lip: Float) {
        val e = ext.coerceIn(0f, 1.1f)
        if (e < 0.04f) return
        val length = SIZE * e
        val thin = 1f - (e - 1f).coerceIn(-0.25f, 0.25f) * 0.5f      // stretches thinner, squashes wider
        val grow = 0.6f + 0.4f * min(1f, e)

        var x = 0f
        var y = lip - 9f
        for (r in 0..rows) {
            val s = r / rows.toFloat()
            // angle from straight down: leans to one side, lags and ripples more toward the tip
            val a = 0.22f + 0.30f * s + sway * (0.3f + 1.4f * s) + 0.28f * s * s * sin(clock * 15f - s * 5f) * e
            val dx = sin(a)
            val dy = cos(a)
            if (r > 0) { x += dx * length / rows; y += dy * length / rows }

            val body = 0.19f + 0.065f * sin(min(1f, s / 0.72f) * 1.5708f)
            val q = ((s - 0.72f) / 0.28f).coerceIn(0f, 1f)
            val half = SIZE * 2.3f * body * sqrt(max(0f, 1f - q * q)) * thin * grow

            for (c in 0..cols) {
                val u = c / cols.toFloat() * 2f - 1f          // -1 left edge .. +1 right edge
                val i = r * (cols + 1) + c
                val cup = (1f - u * u) * SIZE * 0.06f * sin(s * 3.14159f)
                verts[i * 2] = x + dy * u * half + dx * cup
                verts[i * 2 + 1] = y - dx * u * half + dy * cup
                colors[i] = shade(u, s)
            }
        }

        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, verts.size, verts, 0, null, 0, colors, 0,
            indices, 0, indices.size, fill)

        // outline down both sides and round the tip; the root stays open so it sits inside the mouth
        path.reset()
        val first = rows / 6
        for (r in first..rows) point(r * (cols + 1), r == first)
        for (r in rows downTo first) point(r * (cols + 1) + cols, false)
        canvas.drawPath(path, edge)

        path.reset()
        for (r in 3..(rows * 7 / 10)) point(r * (cols + 1) + cols / 2, r == 3)
        canvas.drawPath(path, groove)

    }

    private fun point(i: Int, start: Boolean) {
        if (start) path.moveTo(verts[i * 2], verts[i * 2 + 1]) else path.lineTo(verts[i * 2], verts[i * 2 + 1])
    }

    /** The two flat colours from the original drawing: red on top, pink over the lower tip. */
    private fun shade(u: Float, s: Float): Int = if (s + 0.16f * u > 0.58f) PINK else RED

    private companion object {
        const val SIZE = 34f                    // length in mouth units, the same however wide the mouth is
        const val RED = 0xFFFF5252.toInt()
        const val PINK = 0xFFFF8A80.toInt()
    }
}
