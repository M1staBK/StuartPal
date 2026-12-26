package com.stuartpal

import android.graphics.*
import kotlin.math.*

/** Stuart at his desk, seen from behind. One perspective camera for everything, drawn as shaded triangle meshes. */
internal class GamingScene(private val body: Bitmap) {
    private class P(val x: Float, val y: Float, val z: Float)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = Color.WHITE }
    private val dst = RectF()
    private var f = 1f
    private var ox = 0f
    private var oy = 0f

    private var press = 0f          // 1 right after a touch, then falls to 0
    private var key = 14
    private var taps = 0
    private var clock = 0f

    val busy get() = press > 0.01f

    fun tap() { press = 1f; taps++; key = (taps * 17 + 3) % 40 }
    fun update(dt: Float) { clock += dt; press = max(0f, press - dt * 4f) }

    // camera: behind and above him, tipped down 24 degrees
    private fun depth(p: P) = (p.z + 420f) * 0.914f - (p.y - 230f) * 0.407f
    private fun sx(p: P) = ox + f * p.x / depth(p)
    private fun sy(p: P) = oy - f * ((p.y - 230f) * 0.914f + (p.z + 420f) * 0.407f) / depth(p)
    private fun ppu(p: P) = f / depth(p)

    private fun tone(col: Int, l: Float): Int = Color.rgb(
        (((col shr 16) and 255) * l).toInt().coerceIn(0, 255),
        (((col shr 8) and 255) * l).toInt().coerceIn(0, 255),
        ((col and 255) * l).toInt().coerceIn(0, 255))

    private fun tris(c: Canvas, v: FloatArray, col: IntArray, idx: ShortArray) {
        val colors = col.copyOf(v.size)
        c.drawVertices(Canvas.VertexMode.TRIANGLES, v.size, v, 0, null, 0, colors, 0, idx, 0, idx.size, paint)
    }

    /** A surface from (u, v) in 0..1, lit from above and the left by its slope. */
    private fun mesh(c: Canvas, nu: Int, nv: Int, col: Int, at: (Float, Float) -> P) {
        val v = FloatArray((nu + 1) * (nv + 1) * 2)
        val colors = IntArray((nu + 1) * (nv + 1))
        for (j in 0..nv) for (i in 0..nu) {
            val u = i.toFloat() / nu
            val w = j.toFloat() / nv
            val p = at(u, w)
            val a = at(u + 0.01f, w)
            val b = at(u, w + 0.01f)
            val ax = a.x - p.x; val ay = a.y - p.y; val az = a.z - p.z
            val bx = b.x - p.x; val by = b.y - p.y; val bz = b.z - p.z
            var nx = ay * bz - az * by; var ny = az * bx - ax * bz; var nz = ax * by - ay * bx
            val len = max(1e-6f, sqrt(nx * nx + ny * ny + nz * nz))
            nx /= len; ny /= len; nz /= len
            if (nx * -p.x + ny * (230f - p.y) + nz * (-420f - p.z) < 0f) { nx = -nx; ny = -ny; nz = -nz }
            val light = 0.55f + 0.6f * max(0f, -0.4f * nx + 0.8f * ny - 0.45f * nz)
            val k = j * (nu + 1) + i
            v[k * 2] = sx(p); v[k * 2 + 1] = sy(p)
            colors[k] = tone(col, light)
        }
        val idx = ShortArray(nu * nv * 6)
        var n = 0
        for (j in 0 until nv) for (i in 0 until nu) {
            val a = j * (nu + 1) + i
            val b = a + nu + 1
            for (q in intArrayOf(a, b, a + 1, a + 1, b, b + 1)) idx[n++] = q.toShort()
        }
        tris(c, v, colors, idx)
    }

    private fun flat(c: Canvas, col: Int, a: P, b: P, d: P, e: P) = mesh(c, 1, 1, col) { u, w ->
        fun mix(p: Float, q: Float, r: Float, s: Float) = (p + (q - p) * u) * (1f - w) + (r + (s - r) * u) * w
        P(mix(a.x, b.x, d.x, e.x), mix(a.y, b.y, d.y, e.y), mix(a.z, b.z, d.z, e.z))
    }

    /** A block: the top, the side facing us and both ends. */
    private fun box(c: Canvas, col: Int, x0: Float, x1: Float, y0: Float, y1: Float, z0: Float, z1: Float) {
        if (x0 > 0f) flat(c, col, P(x0, y1, z0), P(x0, y1, z1), P(x0, y0, z0), P(x0, y0, z1))
        if (x1 < 0f) flat(c, col, P(x1, y1, z1), P(x1, y1, z0), P(x1, y0, z1), P(x1, y0, z0))
        flat(c, col, P(x0, y1, z1), P(x1, y1, z1), P(x0, y1, z0), P(x1, y1, z0))
        flat(c, col, P(x0, y1, z0), P(x1, y1, z0), P(x0, y0, z0), P(x1, y0, z0))
    }

    /** A rounded limb or strap: a ribbon whose middle is lit and edges are dark. */
    private fun tube(c: Canvas, col: Int, r: Float, vararg pts: P) {
        val v = FloatArray(pts.size * 6)
        val colors = IntArray(pts.size * 3)
        for (i in pts.indices) {
            val a = pts[max(0, i - 1)]
            val b = pts[min(pts.size - 1, i + 1)]
            var dx = sx(b) - sx(a); var dy = sy(b) - sy(a)
            val len = max(1e-4f, hypot(dx, dy)); dx /= len; dy /= len
            val half = r * ppu(pts[i])
            for (s in 0..2) {
                val k = i * 3 + s
                v[k * 2] = sx(pts[i]) - dy * half * (s - 1)
                v[k * 2 + 1] = sy(pts[i]) + dx * half * (s - 1)
                colors[k] = tone(col, if (s == 1) 1.12f else 0.68f)
            }
        }
        val idx = ShortArray((pts.size - 1) * 12)
        var n = 0
        for (i in 0 until pts.size - 1) for (s in 0..1) {
            val a = i * 3 + s
            for (q in intArrayOf(a, a + 3, a + 1, a + 1, a + 3, a + 4)) idx[n++] = q.toShort()
        }
        tris(c, v, colors, idx)
    }

    private fun ball(c: Canvas, col: Int, p: P, rx: Float, ry: Float = rx) {
        val n = 24
        val v = FloatArray((n + 2) * 2)
        val colors = IntArray(n + 2)
        val s = ppu(p)
        v[0] = sx(p) - rx * s * 0.3f; v[1] = sy(p) - ry * s * 0.35f
        colors[0] = tone(col, 1.35f)
        for (i in 0..n) {
            val a = i * 6.2832f / n
            v[i * 2 + 2] = sx(p) + cos(a) * rx * s
            v[i * 2 + 3] = sy(p) + sin(a) * ry * s
            colors[i + 1] = tone(col, 0.75f - 0.2f * sin(a))
        }
        val idx = ShortArray(n * 3)
        for (i in 0 until n) { idx[i * 3] = 0; idx[i * 3 + 1] = (i + 1).toShort(); idx[i * 3 + 2] = (i + 2).toShort() }
        tris(c, v, colors, idx)
    }

    /** w, h: the window. hat: draws his cosmetics in sprite units over the head. */
    fun draw(c: Canvas, w: Float, h: Float, hat: (Canvas) -> Unit) {
        f = w * 1.45f; ox = w / 2f; oy = h - w * 0.16f
        val wood = 0x6B4A3A; val black = 0x2A2C36; val red = 0xD92E46; val skin = 0xF4B52E; val glove = 0x26262E
        val breath = sin(clock * 2f) * 0.7f
        val hit = sin(press * 3.14159f)

        // desk (farthest), with keyboard, mat and mouse on it
        for (x in floatArrayOf(-116f, 108f)) for (z in floatArrayOf(108f, 52f)) box(c, 0x1E1F26, x, x + 8f, 0f, 74f, z, z + 6f)
        box(c, wood, -125f, 125f, 72f, 78f, 45f, 118f)
        box(c, red, -125f, 125f, 72f, 73.5f, 44.5f, 46f)
        box(c, black, -112f, -38f, 78f, 80f, 54f, 86f)
        for (row in 0 until 4) for (i in 0 until 10) {
            val n = row * 10 + i
            val down = n == key && press > 0.3f
            val x = -110f + i * 7.1f
            val z = 77f - row * 7.4f
            val y = if (down) 80.6f else 82f
            flat(c, if (down) 0x55DCFF else 0x6A6F84, P(x, y, z + 5.6f), P(x + 5.8f, y, z + 5.6f), P(x, y, z), P(x + 5.8f, y, z))
        }
        box(c, 0x23252E, 40f, 108f, 78f, 78.6f, 50f, 92f)
        val mx = 72f + if (taps % 2 == 0) 3f * hit else -3f * hit
        mesh(c, 12, 8, 0x4A4F60) { u, v ->
            val a = u * 6.2832f
            val t = v * 1.5708f
            P(mx + 9f * cos(t) * cos(a), 79f + 7f * sin(t), 72f + 14f * cos(t) * sin(a))
        }
        tube(c, if (press > 0.3f) 0x55DCFF else red, 1f, P(mx, 86.2f, 76f), P(mx, 85f, 83f))

        // arms reach forward to the desk; they only move when you touch the screen
        val kx = -110f + (key % 10) * 7.1f + 3f
        val kz = 77f - (key / 10) * 7.4f
        val left = P(kx, 88f - 4f * hit, kz)
        val right = P(mx, 87f - 3f * hit, 56f)
        for ((side, hand) in listOf(-1f to left, 1f to right)) {
            val a = P(side * 24f, 88f + breath, 2f)
            val bend = P(side * 60f, 72f, 22f)
            val curve = Array(10) { i ->                        // a smooth bend at the elbow
                val t = i / 9f
                val q = 1f - t
                P(q * q * a.x + 2f * q * t * bend.x + t * t * hand.x, q * q * a.y + 2f * q * t * bend.y + t * t * hand.y,
                    q * q * a.z + 2f * q * t * bend.z + t * t * hand.z)
            }
            tube(c, skin, 6.5f, *curve)
        }
        ball(c, glove, left, 7.5f, 6.5f)
        ball(c, glove, right, 7.5f, 6.5f)

        // chair base, pole and seat
        ball(c, 0x10131A, P(0f, 2f, 0f), 44f, 9f)
        for (i in 0 until 5) {
            val a = i * 1.2566f + 0.3f
            val tip = P(cos(a) * 34f, 7f, sin(a) * 34f)
            tube(c, black, 3.2f, P(0f, 14f, 0f), tip)
            ball(c, 0x1A1B22, P(tip.x, 4f, tip.z), 5f)
        }
        tube(c, 0x7A7F8C, 3.5f, P(0f, 14f, 0f), P(0f, 42f, 0f))
        box(c, black, -32f, 32f, 38f, 47f, -22f, 24f)

        // him, sitting on the seat, back to us
        val at = P(0f, 96f + breath, 4f)
        val unit = ppu(at) * 108f / 857f                          // screen pixels per sprite-file pixel
        val left0 = sx(at) - 324f * unit
        val top0 = sy(at) - 476f * unit
        dst.set(left0, top0, left0 + 648f * unit, top0 + 1020f * unit)
        c.drawBitmap(body, null, dst, paint)

        // headset
        val band = Array(13) { i ->
            val a = 3.14159f * i / 12f
            P(-cos(a) * 31f, 124f + breath + sin(a) * 30f, 2f)
        }
        tube(c, black, 3f, *band)
        for (x in floatArrayOf(-31f, 31f)) {
            ball(c, black, P(x, 121f + breath, 0f), 8f, 12f)
            ball(c, if (press > 0.3f) 0x55DCFF else red, P(x * 1.08f, 121f + breath, -2f), 3.5f, 7f)
        }
        c.save()
        c.translate(left0, top0)
        c.scale(unit * 2f, unit * 2f)
        hat(c)
        c.restore()

        // armrests, then the curved backrest nearest to us
        for (s in floatArrayOf(-1f, 1f)) {
            tube(c, 0x3A3D48, 2.5f, P(s * 34f, 45f, -4f), P(s * 37f, 63f, -4f))
            box(c, black, s * 37f - 5f, s * 37f + 5f, 62f, 66f, -14f, 14f)
        }
        fun back(u: Float, v: Float, lift: Float, from: Float, to: Float): P {
            val s = from + (to - from) * u                      // -1..1 across the chair
            val wide = 23f + 6f * sin(v * 2.6f) - 9f * max(0f, v - 0.8f) * 4f
            return P(s * wide, 50f + v * 58f, -24f + 10f * s * s - v * 5f - lift)
        }
        mesh(c, 16, 16, black) { u, v -> back(u, v, 0f, -1f, 1f) }
        for (s in floatArrayOf(-0.62f, 0.44f)) mesh(c, 3, 16, red) { u, v -> back(u, v * 0.94f, 0.8f, s, s + 0.18f) }
        mesh(c, 8, 4, red) { u, v -> back(u, 0.72f + v * 0.14f, 1.6f, -0.36f, 0.36f) }
    }
}
