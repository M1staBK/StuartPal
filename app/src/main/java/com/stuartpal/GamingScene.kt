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

    private var press = 0f          // 1 right as a key goes down, then falls to 0
    private var key = 33
    private var taps = 0
    private var queued = 0          // keys still to hit from the last touch
    private var clock = 0f
    private var hx = keyX(33)       // left hand, easing from key to key
    private var hz = keyZ(33)
    private var mouse = 62f

    // 4 rows of 10; the hand only visits the middle keys so the arm keeps nearly the same length
    private fun keyX(k: Int) = -91f + (k % 14) * 4.7f
    private fun keyZ(k: Int) = 74f - (k / 14) * 5.6f

    val busy get() = press > 0.01f || queued > 0 || abs(keyX(key) - hx) > 0.2f

    fun tap() { taps++; queued = 4 }

    fun update(dt: Float) {
        clock += dt
        press = max(0f, press - dt * 9f)
        if (queued > 0 && press < 0.2f) {
            queued--
            val n = taps * 7 + queued * 13
            key = (1 + n % 2) * 14 + 3 + (n / 2) % 5
            press = 1f
        }
        val ease = min(1f, dt * 22f)
        hx += (keyX(key) - hx) * ease
        hz += (keyZ(key) - hz) * ease
        mouse += (62f + (if (taps % 2 == 0) 3f else -3f) - mouse) * min(1f, dt * 10f)
    }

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
    private fun mesh(c: Canvas, nu: Int, nv: Int, col: Int, grain: ((Float, Float) -> Float)? = null, at: (Float, Float) -> P) {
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
            colors[k] = tone(col, light * (grain?.invoke(u, w) ?: 1f))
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

    /** An ear cup seen edge on: a padded drum lying sideways, only the half the camera can see. */
    private fun cup(c: Canvas, col: Int, side: Float, y: Float, from: Float, to: Float) {
        mesh(c, 18, 8, col) { u, v ->
            val a = 0.45f + u * 3.1f
            val soft = 0.74f + 0.26f * sqrt(max(0f, sin(3.14159f * (0.06f + 0.88f * v))))
            P(side * (from + (to - from) * v), y + sin(a) * 11.5f * soft, cos(a) * 7.5f * soft)
        }
    }

    /** w, h: the window. hat: draws his cosmetics in sprite units over the head. */
    fun draw(c: Canvas, w: Float, h: Float, hat: (Canvas) -> Unit) {
        f = w * 1.45f; ox = w / 2f; oy = h - w * 0.16f
        val wood = 0x6B4A3A; val black = 0x2A2C36; val red = 0xD92E46; val skin = 0xF4B52E; val glove = 0x26262E
        val breath = sin(clock * 2f) * 0.7f
        val hit = sin(press * 3.14159f)

        // desk (farthest), with keyboard, mat and mouse on it
        // metal frame: a T-shaped leg each side and a brace across the back
        tube(c, 0x2B2D36, 2.4f, P(-86f, 40f, 104f), P(0f, 40f, 104f), P(86f, 40f, 104f))
        for (x in floatArrayOf(-86f, 86f)) {
            tube(c, 0x3A3D49, 4.2f, P(x, 73f, 88f), P(x, 36f, 88f), P(x, 3f, 88f))
            tube(c, 0x3A3D49, 3.2f, P(x, 3f, 50f), P(x, 3f, 82f), P(x, 3f, 116f))
            tube(c, 0x9BA1B0, 0.8f, P(x - 1.6f, 70f, 84f), P(x - 1.6f, 8f, 84f))      // light catching the leg
            for (z in floatArrayOf(50f, 116f)) ball(c, 0x17181E, P(x, 2f, z), 4f, 2.6f)
        }

        // top: wood grain, rounded corners, a soft rolled front edge
        fun halfWidth(v: Float): Float {                          // v: 0 front, 1 back
            val edge = min(v, 1f - v) * 72f                       // distance to the front or back in world units
            val r = 10f
            return if (edge >= r) 100f else 100f - r + sqrt(max(0f, r * r - (r - edge) * (r - edge)))
        }
        val grain: (Float, Float) -> Float = { u, v ->
            val wave = sin(v * 74f + sin(u * 11f + v * 5f) * 2.2f)
            val plank = if ((v * 4f).toInt() % 2 == 0) 1.04f else 0.95f
            val sheen = 0.16f * exp(-((u - 0.3f) * (u - 0.3f) * 14f + (v - 0.6f) * (v - 0.6f) * 9f))
            plank + 0.07f * wave + 0.035f * sin(u * 137f + v * 61f) + sheen
        }
        mesh(c, 48, 32, wood, grain) { u, v -> P((u * 2f - 1f) * halfWidth(v), 78f, 45f + v * 72f) }
        mesh(c, 48, 5, wood, { u, v -> 1.12f - 0.5f * v + 0.06f * sin(u * 90f) }) { u, v ->
            val a = v * 1.5708f
            P((u * 2f - 1f) * (halfWidth(0f) - 1f), 72f + 6f * cos(a), 45f - 2.6f * sin(a))
        }
        box(c, 0x1B1C23, -90f, 90f, 68f, 72f, 45f, 50f)
        tube(c, red, 0.8f, P(-90f, 70f, 44f), P(0f, 70f, 44f), P(90f, 70f, 44f))

        // one long cloth desk mat, stitched round, under the keyboard and mouse
        flat(c, 0x20222A, P(-96f, 78.4f, 96f), P(95f, 78.4f, 96f), P(-96f, 78.4f, 50f), P(95f, 78.4f, 50f))
        tube(c, red, 0.55f, P(-95f, 78.6f, 51f), P(-95f, 78.6f, 95f), P(0f, 78.6f, 95f), P(94f, 78.6f, 95f), P(94f, 78.6f, 51f), P(0f, 78.6f, 51f), P(-95f, 78.6f, 51f))
        box(c, black, -94f, -27f, 78f, 80f, 54f, 80f)
        for (n in 0 until 56) {
            val down = n == key && press > 0.3f
            val x = keyX(n) - 1.9f
            val z = keyZ(n) - 2.2f
            val y = if (down) 80.4f else 82f
            flat(c, if (down) 0x55DCFF else 0x6A6F84, P(x, y, z + 4.4f), P(x + 3.8f, y, z + 4.4f), P(x, y, z), P(x + 3.8f, y, z))
        }
        // his mouse mat has a banana printed on it, of course: a crescent lying flat, fat in the middle
        fun banana(col: Int, fat: Float, from: Float, to: Float) = mesh(c, 20, 4, col, { _, v -> 1.1f - 0.3f * v }) { u, v ->
            val t = from + (to - from) * u
            val a = -1.25f + 2.5f * t
            val w = fat * (0.28f + 0.72f * sin(3.14159f * t)) * (v - 0.5f)
            P(70f + (17f + w) * cos(a), 78.7f, 72f + (21f + w) * sin(a))
        }
        banana(0x8A5A10, 13f, 0f, 1f)           // outline
        banana(0xFFD426, 10.5f, 0.02f, 0.98f)   // peel
        banana(0xFFF08A, 2.5f, 0.12f, 0.88f)    // shine along the ridge
        banana(0x4A2E12, 6f, 0f, 0.07f)         // tip
        banana(0x6E8B1E, 5f, 0.93f, 1.02f)      // stalk

        val mx = mouse
        mesh(c, 12, 8, 0x4A4F60) { u, v ->
            val a = u * 6.2832f
            val t = v * 1.5708f
            P(mx + 9f * cos(t) * cos(a), 79f + 7f * sin(t), 72f + 14f * cos(t) * sin(a))
        }
        tube(c, if (press > 0.3f) 0x55DCFF else red, 1f, P(mx, 86.2f, 76f), P(mx, 85f, 83f))

        // arms reach forward to the desk; they only move when you touch the screen
        val left = P(hx, 88f - 3f * hit, hz)
        val right = P(mx, 87f - 3f * hit, 56f)
        for ((side, hand) in listOf(-1f to left, 1f to right)) {
            val a = P(side * 24f, 88f + breath, 2f)
            val bend = P(side * 52f, 73f, 24f)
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

        // chair base, gas lift and seat
        for (i in 0 until 5) {
            val a = i * 1.2566f + 0.3f
            val tip = P(cos(a) * 33f, 8f, sin(a) * 33f)
            tube(c, 0x3B3E4A, 3.6f, P(0f, 15f, 0f), P(tip.x * 0.55f, 12f, tip.z * 0.55f), tip)
            for (o in floatArrayOf(-2.6f, 2.6f)) {
                val wheel = P(tip.x - sin(a) * o, 4f, tip.z + cos(a) * o)
                ball(c, 0x15161C, wheel, 3.8f)
                ball(c, 0x6E7382, wheel, 1.3f)
            }
        }
        tube(c, 0x23252E, 6f, P(0f, 13f, 0f), P(0f, 26f, 0f))
        tube(c, 0xB9BFCC, 3.2f, P(0f, 26f, 0f), P(0f, 40f, 0f))
        box(c, black, -30f, 30f, 38f, 45f, -22f, 24f)
        for (x in floatArrayOf(-29f, 29f)) tube(c, 0x353844, 5f, P(x, 46f, 22f), P(x, 46f, 0f), P(x, 46f, -21f))
        tube(c, red, 1.2f, P(-30f, 39f, -23f), P(0f, 39f, -23f), P(30f, 39f, -23f))

        // him, sitting on the seat, back to us
        val at = P(0f, 96f + breath, 4f)
        val unit = ppu(at) * 108f / 857f                          // screen pixels per sprite-file pixel
        val left0 = sx(at) - 324f * unit
        val top0 = sy(at) - 476f * unit
        dst.set(left0, top0, left0 + 648f * unit, top0 + 1020f * unit)
        c.drawBitmap(body, null, dst, paint)

        // headset
        fun arc(r: Float, z: Float) = Array(17) { i ->
            val a = 3.14159f * i / 16f
            P(-cos(a) * r, 126f + breath + sin(a) * r * 0.95f, z)
        }
        tube(c, 0x1B1C23, 3.6f, *arc(31f, 2f))
        tube(c, 0x4A4E5C, 2f, *arc(28.5f, 0f).copyOfRange(4, 13))
        for (side in floatArrayOf(-1f, 1f)) {
            val y = 119f + breath
            tube(c, 0xA9AFBD, 1.6f, P(side * 31f, y + 9f, 0f), P(side * 32.5f, y + 2f, -1f))
            cup(c, 0x555966, side, y, 27f, 32f)                 // cushion against his head
            cup(c, 0x23252E, side, y, 32f, 39f)                 // outer shell
            tube(c, 0xA9AFBD, 0.7f, *Array(9) { n ->             // metal trim where they meet
                val a = 0.45f + n / 8f * 3.1f
                P(side * 32f, y + sin(a) * 11.6f, cos(a) * 7.6f)
            })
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
        mesh(c, 10, 16, 0x32343F) { u, v -> back(u, v * 0.94f, 0.6f, -0.55f, 0.55f) }
        for (side in floatArrayOf(-1f, 1f)) {
            val edge = Array(12) { i -> back(0.5f, i / 11f, 1.5f, side * 0.86f, side * 0.86f) }
            tube(c, 0x23252E, 4.5f, *edge)
            tube(c, red, 1.1f, *Array(12) { i -> back(0.5f, i / 11f, 3f, side * 0.72f, side * 0.72f) })
        }
        tube(c, red, 1.1f, *Array(9) { i -> back(i / 8f, 1f, 2f, -0.72f, 0.72f) })
        for (v in floatArrayOf(0.52f, 0.68f)) tube(c, 0x555A69, 0.45f, *Array(7) { i -> back(i / 6f, v, 2f, -0.5f, 0.5f) })
        mesh(c, 12, 6, red) { u, v ->                              // lumbar cushion
            val puff = sin(u * 3.14159f) * sin(v * 3.14159f)
            back(u, 0.13f + v * 0.2f, 1.5f + 5f * puff, -0.52f, 0.52f)
        }
    }
}
