package com.stuartpal

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.*

/**
 * A soft tongue built from triangles. A bending spine carries a grid of vertices; every vertex is shaded
 * as a rounded, wet surface with a centre groove and taste buds. Springs give it the flop and overshoot.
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
        style = Paint.Style.STROKE; strokeWidth = 2.6f; color = 0xFF5A1622.toInt()
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val groove = Paint(edge).apply { strokeWidth = 1.8f; color = 0x77801C34 }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt() }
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
    fun draw(canvas: Canvas, w: Float, lip: Float) {
        val e = ext.coerceIn(0f, 1.25f)
        if (e < 0.04f) return
        val length = w * 0.68f * e
        val thin = 1f - (e - 1f).coerceIn(-0.25f, 0.25f) * 0.5f      // stretches thinner, squashes wider
        val grow = 0.6f + 0.4f * min(1f, e)

        var x = 0f
        var y = lip - w * 0.11f
        for (r in 0..rows) {
            val s = r / rows.toFloat()
            // angle from straight down: leans to one side, lags and ripples more toward the tip
            val a = 0.22f + 0.30f * s + sway * (0.3f + 1.4f * s) + 0.34f * s * s * sin(clock * 15f - s * 5f) * e
            val dx = sin(a)
            val dy = cos(a)
            if (r > 0) { x += dx * length / rows; y += dy * length / rows }

            val body = 0.19f + 0.065f * sin(min(1f, s / 0.72f) * 1.5708f)
            val q = ((s - 0.72f) / 0.28f).coerceIn(0f, 1f)
            val half = w * body * sqrt(max(0f, 1f - q * q)) * thin * grow

            for (c in 0..cols) {
                val u = c / cols.toFloat() * 2f - 1f          // -1 left edge .. +1 right edge
                val i = r * (cols + 1) + c
                val cup = (1f - u * u) * w * 0.035f * sin(s * 3.14159f)
                verts[i * 2] = x + dy * u * half + dx * cup
                verts[i * 2 + 1] = y - dx * u * half + dy * cup
                colors[i] = shade(u, s, r, c)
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

        // wet glints that ride on the surface
        dot(canvas, rows * 62 / 100, cols * 7 / 24, w * 0.030f * e)
        dot(canvas, rows * 71 / 100, cols * 8 / 24, w * 0.017f * e)
        dot(canvas, rows * 40 / 100, cols * 17 / 24, w * 0.013f * e)
    }

    private fun point(i: Int, start: Boolean) {
        if (start) path.moveTo(verts[i * 2], verts[i * 2 + 1]) else path.lineTo(verts[i * 2], verts[i * 2 + 1])
    }

    private fun dot(canvas: Canvas, r: Int, c: Int, radius: Float) {
        val i = r * (cols + 1) + c
        canvas.drawCircle(verts[i * 2], verts[i * 2 + 1], radius, shine)
    }

    private fun shade(u: Float, s: Float, r: Int, c: Int): Int {
        val dome = sqrt(max(0f, 1f - u * u * 0.92f))
        val dip = exp(-u * u * 40f) * (1f - s)                        // centre groove
        var light = 0.62f + 0.38f * dome - 0.17f * dip
        light *= 0.55f + 0.45f * min(1f, s * 2.6f)                    // dark where it leaves the mouth
        // taste buds: fixed per vertex, so they move with the surface instead of flickering
        val h = sin(r * 12.9898f + c * 78.233f) * 43758.547f
        val bud = h - floor(h)
        if (bud > 0.80f && s < 0.85f && abs(u) < 0.8f) light += 0.09f
        val gx = u + 0.38f
        val gy = (s - 0.66f) * 2.4f
        val gloss = exp(-(gx * gx + gy * gy) * 9f) * 0.45f
        fun mix(base: Int) = (base * light + (255 - base * light) * gloss).toInt().coerceIn(0, 255)
        return Color.rgb(mix(240), mix((82 + 36 * s).toInt()), mix((100 + 26 * s).toInt()))
    }
}
