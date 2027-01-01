package com.stuartpal

import android.graphics.*
import kotlin.math.*

/** A cloth cape: a grid of points under gravity, air drag and his own movement (Verlet + fixed lengths). */
internal class ClothCape {
    private val cols = 9
    private val rows = 10
    private val n = cols * rows
    private val x = FloatArray(n); private val y = FloatArray(n); private val z = FloatArray(n)
    private val ox = FloatArray(n); private val oy = FloatArray(n); private val oz = FloatArray(n)
    private val verts = FloatArray(n * 2)
    private val colors = IntArray(n)
    private var last = 0L
    private var time = 0f
    private var hx = 0f; private var hy = 0f; private var vx = 0f; private var vy = 0f
    private val red = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFD42036.toInt()) }
    private val cloth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val gold = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEDB92E.toInt() }

    private fun radius(r: Int) = 122f + r * 7f
    private fun angle(c: Int, psi: Float) = PI.toFloat() + psi + (c / (cols - 1f) * 2f - 1f) * 1.35f

    private fun place(i: Int, r: Int, c: Int, psi: Float) {
        val a = angle(c, psi)
        x[i] = Spec.AXIS + radius(r) * sin(a); z[i] = radius(r) * cos(a); y[i] = 266f + r * 18f
    }

    private fun step(psi: Float, headX: Float, headY: Float) {
        val now = System.nanoTime()
        val gap = (now - last) / 1e9f
        if (last == 0L || gap > 0.25f) {                          // first frame, or he was off screen: hang at rest
            for (i in 0 until n) { place(i, i / cols, i % cols, psi); ox[i] = x[i]; oy[i] = y[i]; oz[i] = z[i] }
            last = now; hx = headX; hy = headY; vx = 0f; vy = 0f
            return
        }
        if (gap < 0.004f) return
        last = now
        val dt = min(gap, 0.034f)
        vx += (((headX - hx) / gap).coerceIn(-900f, 900f) - vx) * 0.25f
        vy += (((headY - hy) / gap).coerceIn(-1400f, 1400f) - vy) * 0.25f
        hx = headX; hy = headY
        val h = dt / 2f
        repeat(2) {
            time += h
            for (i in 0 until n) {
                if (i < cols) { place(i, 0, i, psi); continue }   // the top edge is pinned to his shoulders
                val billow = 160f + 110f * sin(time * 6f + (i % cols) * 0.8f + (i / cols) * 0.6f) + abs(vx) * 0.5f
                val ax = -vx * 5f - sin(psi) * billow + (x[i] - Spec.AXIS) * 3f
                val ay = 1500f - vy * 5f
                val az = -cos(psi) * billow
                val px = x[i]; val py = y[i]; val pz = z[i]
                x[i] += (px - ox[i]) * 0.95f + ax * h * h
                y[i] += (py - oy[i]) * 0.95f + ay * h * h
                z[i] += (pz - oz[i]) * 0.95f + az * h * h
                ox[i] = px; oy[i] = py; oz[i] = pz
            }
            repeat(5) {
                for (r in 1 until rows) for (c in 0 until cols) {
                    val i = r * cols + c
                    link(i - cols, i, 19f)
                    if (c > 0) link(i - 1, i, radius(r) * 2.7f / (cols - 1))
                }
                for (i in cols until n) {                          // cloth never goes inside him
                    val dx = x[i] - Spec.AXIS
                    val d = hypot(dx, z[i])
                    if (d < 124f && d > 0.01f && y[i] < 440f) { x[i] = Spec.AXIS + dx / d * 124f; z[i] = z[i] / d * 124f }
                    y[i] = min(y[i], 462f)
                }
            }
        }
    }

    private fun link(a: Int, b: Int, rest: Float) {
        val dx = x[b] - x[a]; val dy = y[b] - y[a]; val dz = z[b] - z[a]
        val d = sqrt(dx * dx + dy * dy + dz * dz)
        if (d < 0.001f) return
        val pinned = a < cols
        val k = (d - rest) / d * (if (pinned) 1f else 0.5f)
        if (!pinned) { x[a] += dx * k; y[a] += dy * k; z[a] += dz * k }
        x[b] -= dx * k; y[b] -= dy * k; z[b] -= dz * k
    }

    /** Draw once behind his body (front = false), then once over it for whatever has swung in front. */
    fun draw(c: Canvas, psi: Float, headX: Float, headY: Float, front: Boolean) {
        if (!front) step(psi, headX, headY)
        var any = false
        for (i in 0 until n) {
            val r = i / cols; val col = i % cols
            val l = if (col > 0) i - 1 else i; val rt = if (col < cols - 1) i + 1 else i
            val up = if (r > 0) i - cols else i; val dn = if (r < rows - 1) i + cols else i
            val ux = x[rt] - x[l]; val uy = y[rt] - y[l]; val uz = z[rt] - z[l]
            val wx = x[dn] - x[up]; val wy = y[dn] - y[up]; val wz = z[dn] - z[up]
            var nx = uy * wz - uz * wy; var ny = uz * wx - ux * wz; var nz = ux * wy - uy * wx
            val len = max(0.001f, sqrt(nx * nx + ny * ny + nz * nz))
            nx /= len; ny /= len; nz /= len
            if (nx * (x[i] - Spec.AXIS) + nz * z[i] < 0f) { nx = -nx; ny = -ny; nz = -nz }
            val lining = nz < 0f
            if (lining) { nx = -nx; ny = -ny; nz = -nz }
            var shade = 0.42f + 0.62f * max(0f, -0.45f * nx - 0.4f * ny + 0.8f * nz)
            if (lining) shade *= 0.66f
            val s = (shade * 255f).toInt().coerceIn(0, 255)
            val seen = if (front) z[i] > 30f else true
            if (seen) any = true
            colors[i] = Color.argb(if (seen) 255 else 0, s, s, s)
            verts[i * 2] = x[i]; verts[i * 2 + 1] = y[i] + z[i] * 0.07f
        }
        if (any) c.drawBitmapMesh(red, cols - 1, rows - 1, verts, 0, colors, 0, cloth)
        if (front) for (s in floatArrayOf(-1.2f, 1.2f)) {          // two clasps hold it on
            val a = s + psi
            if (cos(a) > 0.1f) c.drawCircle(Spec.AXIS + 117f * sin(a), 268f, 8f, gold)
        }
    }
}
