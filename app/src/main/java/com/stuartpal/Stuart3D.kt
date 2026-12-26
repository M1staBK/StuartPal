package com.stuartpal

import android.graphics.*
import kotlin.math.*

/**
 * Stuart as a real 3D triangle model for the laugh. Units are sprite-file pixels: x right, y up from the floor,
 * z toward you. The skin and denim are sampled from his 38 turntable sprites, and all bending happens below the
 * head, so the head turns and dips as one solid piece and never stretches.
 */
internal class Stuart3D(frame: (Int) -> IntArray, private val suited: Boolean) {
    private class V(val x: Float, val y: Float, val z: Float)

    private val cols = 56
    private val rows = 64
    private val skinColors = IntArray((cols + 1) * (rows + 1))
    private var skin = 0xFFF5B52C.toInt()

    init {
        val back = frame(31)
        skin = back[420 * 648 + 324]
        val cache = HashMap<Int, IntArray>()
        for (i in 0..cols) {
            val phi = (i / cols.toFloat()) * 6.2832f - 3.1416f
            val fr = Math.floorMod(12 - (phi / 6.2832f * 38f).roundToInt(), 38)
            val px = cache.getOrPut(fr) { frame(fr) }
            for (j in 0..rows) {
                val y = fileY(j / rows.toFloat()).roundToInt().coerceIn(58, 896)
                // behind the 3D goggle use the plain back of his head, which has the same strap
                val src = if (abs(phi) < 1.25f && y < 390) back else px
                var c = src[y * 648 + 324]
                if (Color.alpha(c) < 200) c = skin
                // overalls are woven here rather than sampled, so they stay crisp as he turns
                val top = if (abs(phi) < 0.95f) 560 else if (abs(phi) > 2.2f) 590 else 660
                if (y > top) {
                    val weave = 0.95f + 0.05f * sin(i * 12.9f + j * 7.7f) + if (y - top < 14) 0.18f else 0f
                    c = if (suited) 0xFFF6F4EE.toInt() else Color.rgb((47 * weave).toInt(), (100 * weave).toInt(), (135 * weave).toInt())
                } else if (y > 440) c = skin
                skinColors[j * (cols + 1) + i] = c
            }
        }
    }

    private fun fileY(v: Float) = 48f + 857f * v
    private fun radius(y: Float): Float = when {
        y < 280f -> 233f * sqrt(max(0f, 1f - ((280f - y) / 232f).pow(2)))
        y < 760f -> 233f
        else -> 233f * sqrt(max(0f, 1f - ((y - 760f) / 145f).pow(2) * 0.85f))
    }

    // ---- spine on springs ----
    private val roll = FloatArray(3)
    private val rollV = FloatArray(3)
    private val dip = FloatArray(3)
    private val dipV = FloatArray(3)
    private var last = 99f
    private val spine = Array(61) { V(0f, 0f, 0f) }

    private fun smooth(v: Float): Float { val t = v.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
    private fun sum(a: FloatArray, y: Float): Float {
        var s = 0f
        for (j in 0..2) s += a[j] * smooth((y - 110f - j * 150f) / 210f)      // joints end below the goggle
        return s
    }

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
        var p = V(0f, 95f, 0f)
        for (i in 0..60) {
            spine[i] = p
            val y = i * 15f + 7f
            val a = sum(roll, y)
            val b = sum(dip, y)
            p = V(p.x + 15f * sin(a), p.y + 15f * cos(a) * cos(b), p.z + 15f * cos(a) * sin(b))
        }
    }

    /** A point on him: [y] above the bottom of the body, offset (x, z) from the spine. Cross sections stay rigid. */
    private fun body(x: Float, y: Float, z: Float): V {
        val at = (y / 15f).coerceIn(0f, 59.99f)
        val i = at.toInt()
        val u = at - i
        val s = spine[i]
        val e = spine[i + 1]
        val a = sum(roll, y)
        val b = sum(dip, y)
        val lx = x * cos(a)
        val ly = -x * sin(a)
        val extra = y - at * 15f
        return V(s.x + (e.x - s.x) * u + lx + sin(a) * extra,
            s.y + (e.y - s.y) * u + ly * cos(b) - z * sin(b) + cos(a) * extra,
            s.z + (e.z - s.z) * u + ly * sin(b) + z * cos(b))
    }

    // ---- triangles, sorted far to near and sent in one call ----
    private val max = 24000
    private val tv = FloatArray(max * 6)
    private val tc = IntArray(max * 3)
    private val depth = FloatArray(max)
    private var count = 0
    private val outV = FloatArray(max * 6)
    private val outC = IntArray(max * 6)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var ox = 0f
    private var oy = 0f
    private var sc = 1f

    private fun shade(c: Int, l: Float) = Color.rgb((Color.red(c) * l).toInt().coerceIn(0, 255),
        (Color.green(c) * l).toInt().coerceIn(0, 255), (Color.blue(c) * l).toInt().coerceIn(0, 255))

    private fun surface(nu: Int, nv: Int, bias: Float, colour: (Int, Int) -> Int, at: (Float, Float) -> V) {
        val pts = Array((nu + 1) * (nv + 1)) { at((it % (nu + 1)) / nu.toFloat(), (it / (nu + 1)) / nv.toFloat()) }
        for (j in 0 until nv) for (i in 0 until nu) {
            val a = j * (nu + 1) + i
            val b = a + nu + 1
            for (t in 0..1) {
                if (count >= max) return
                val q = if (t == 0) intArrayOf(a, b, a + 1) else intArrayOf(a + 1, b, b + 1)
                var z = 0f
                for (k in 0..2) {
                    val p = pts[q[k]]
                    val s = sc * 2600f / (2600f - p.z)
                    tv[count * 6 + k * 2] = ox + p.x * s
                    tv[count * 6 + k * 2 + 1] = oy - p.y * s
                    tc[count * 3 + k] = colour(q[k] % (nu + 1), q[k] / (nu + 1))
                    z += p.z
                }
                depth[count] = z / 3f + bias
                count++
            }
        }
    }

    private fun ball(c: Int, at: V, rx: Float, ry: Float, rz: Float, bias: Float = 0f) {
        surface(12, 8, bias, { i, j -> shade(c, 0.8f + 0.5f * max(0f, sin(j / 8f * 3.1416f)) * max(0f, cos(i / 12f * 6.2832f + 2.3f)) + 0.15f * (1f - j / 8f)) }) { u, v ->
            val a = u * 6.2832f
            val b = v * 3.1416f
            V(at.x + rx * sin(b) * cos(a), at.y + ry * cos(b), at.z + rz * sin(b) * sin(a))
        }
    }

    private fun tube(c: Int, r0: Float, r1: Float, a: V, m: V, b: V, bias: Float = 0f) {
        fun q(u: Float, p: Float, q: Float, r: Float) = (1 - u) * (1 - u) * p + 2 * (1 - u) * u * q + u * u * r
        fun at(u: Float) = V(q(u, a.x, m.x, b.x), q(u, a.y, m.y, b.y), q(u, a.z, m.z, b.z))
        surface(10, 16, bias, { i, _ -> shade(c, 0.94f + 0.22f * max(0f, cos(i / 10f * 6.2832f - 2.4f))) }) { u, v ->
            val p = at(v)
            val n = at(min(1f, v + 0.03f))
            val o = at(max(0f, v - 0.03f))
            var dx = n.x - o.x; var dy = n.y - o.y; var dz = n.z - o.z
            val l = max(1e-3f, sqrt(dx * dx + dy * dy + dz * dz)); dx /= l; dy /= l; dz /= l
            var sx = dy; var sy = -dx; val sl = max(1e-3f, hypot(sx, sy)); sx /= sl; sy /= sl
            val tx = -dz * sy; val ty = dz * sx; val tz = dx * sy - dy * sx
            val ang = u * 6.2832f
            val rr = r0 + (r1 - r0) * v
            V(p.x + (sx * cos(ang) + tx * sin(ang)) * rr, p.y + (sy * cos(ang) + ty * sin(ang)) * rr, p.z + tz * sin(ang) * rr)
        }
    }

    /** A patch lying on his front, centred at height [y]: used for the mouth. */
    private fun patch(c: Int, x: Float, y: Float, rx: Float, ry: Float, lift: Float, lower: Boolean) {
        surface(18, 4, lift, { _, _ -> c }) { u, v ->
            val a = if (lower) 3.1416f * (1f + u) else 6.2832f * u
            val px = x + rx * cos(a) * v
            val py = y + ry * sin(a) * v
            val r = 233f + lift * 0.2f
            body(px, py, sqrt(max(0f, r * r - px * px)))
        }
    }

    /** Hand on one side: two bones with the elbow pushed out, so the arm bends like an arm. */
    private fun arm(side: Float, hand: V) {
        val s = body(side * 222f, 385f, 0f)
        var dx = hand.x - s.x; var dy = hand.y - s.y; var dz = hand.z - s.z
        val d = max(1f, sqrt(dx * dx + dy * dy + dz * dz))
        val reach = min(d, 355f)
        dx /= d; dy /= d; dz /= d
        val h = V(s.x + dx * reach, s.y + dy * reach, s.z + dz * reach)
        val out = sqrt(max(0f, 180f * 180f - (reach / 2f) * (reach / 2f)))
        val e = V((s.x + h.x) / 2f + side * (out + 40f), (s.y + h.y) / 2f - out * 0.5f, (s.z + h.z) / 2f)
        // the curve's control point sits past the elbow so the bend passes through it
        tube(skin, 44f, 27f, s, V(2 * e.x - (s.x + h.x) / 2f, 2 * e.y - (s.y + h.y) / 2f, 2 * e.z - (s.z + h.z) / 2f), h)
        val glove = 0xFF26262E.toInt()
        ball(glove, h, 42f, 40f, 34f, 4f)
        for (i in -1..1) ball(glove, V(h.x + i * 25f, h.y + 36f - abs(i) * 8f, h.z + 8f), 15f, 24f, 15f, 5f)
        ball(glove, V(h.x - side * 40f, h.y + 4f, h.z + 14f), 20f, 14f, 14f, 6f)
    }

    private val slams = arrayOf(
        floatArrayOf(0.6f, 290f, 210f, 40f), floatArrayOf(1.2f, 350f, 720f, 60f), floatArrayOf(1.4f, 320f, 170f, 330f),
        floatArrayOf(1.55f, 330f, 260f, 310f), floatArrayOf(1.82f, 340f, 730f, 80f), floatArrayOf(2.0f, 310f, 160f, 340f),
        floatArrayOf(2.14f, 320f, 260f, 320f), floatArrayOf(2.45f, 300f, 800f, 40f), floatArrayOf(2.65f, 420f, 740f, 90f),
        floatArrayOf(2.85f, 260f, 800f, 40f), floatArrayOf(3.08f, 350f, 780f, 60f), floatArrayOf(3.3f, 310f, 150f, 340f),
        floatArrayOf(3.45f, 320f, 250f, 320f), floatArrayOf(3.66f, 350f, 700f, 90f), floatArrayOf(3.85f, 320f, 170f, 330f),
        floatArrayOf(4.3f, 285f, 190f, 30f))

    private fun slam(tt: Float): V {
        var i = 0
        while (i < slams.size - 2 && tt > slams[i + 1][0]) i++
        val a = slams[i]
        val b = slams[i + 1]
        var u = ((tt - a[0]) / (b[0] - a[0])).coerceIn(0f, 1f)
        u = if (a[2] - b[2] > 300f) u * u * u else smooth(u)
        return V(a[1] + (b[1] - a[1]) * u, a[2] + (b[2] - a[2]) * u, a[3] + (b[3] - a[3]) * u)
    }

    /** (cx, feet) on screen, height = his height there. Returns top of head x, y and tilt for his hat. */
    fun draw(c: Canvas, tt: Float, cx: Float, feet: Float, height: Float): FloatArray {
        springs(tt)
        ox = cx; sc = height / 950f; oy = feet; count = 0
        val laughing = smooth((tt - 0.6f) / 0.3f) * (1f - smooth((tt - 4.0f) / 0.35f))
        val denim = 0xFF2F6286.toInt()
        for (s in floatArrayOf(-1f, 1f)) {
            tube(if (suited) 0xFFF0EEE8.toInt() else denim, 46f, 40f, V(s * 85f, 130f, 0f), V(s * 90f, 85f, 0f), V(s * 92f, 45f, 8f))
            ball(0xFF22222A.toInt(), V(s * 102f, 30f, 28f), 70f, 36f, 85f)
        }
        // body and head
        surface(cols, rows, 0f, { i, j ->
            val phi = i / cols.toFloat() * 6.2832f - 3.1416f
            shade(skinColors[j * (cols + 1) + i], 0.9f + 0.14f * max(0f, cos(phi + 0.7f)))
        }) { u, v ->
            val phi = u * 6.2832f - 3.1416f
            val fy = fileY(v)
            val r = radius(fy)
            body(r * sin(phi), 905f - fy, r * cos(phi))
        }
        // goggle: a thick metal ring standing off his face
        val gy = 905f - 250f
        fun ring(c0: Int, r0: Float, r1: Float, z0: Float, z1: Float, bias: Float) =
            surface(32, 2, bias, { i, _ -> shade(c0, 0.8f + 0.45f * max(0f, cos(i / 32f * 6.2832f - 2.2f))) }) { u, v ->
                val a = u * 6.2832f
                val r = r0 + (r1 - r0) * v
                body(r * cos(a), gy + r * sin(a), z0 + (z1 - z0) * v)
            }
        ring(0xFF5A5E68.toInt(), 140f, 138f, 190f, 285f, 20f)
        ring(0xFFC4CAD6.toInt(), 138f, 100f, 285f, 290f, 30f)
        val shut = smooth((tt - 0.8f) / 0.2f) * (1f - smooth((tt - 4.0f) / 0.2f))
        if (shut > 0.5f) {
            surface(32, 1, 34f, { _, v -> if (v == 0) shade(skin, 0.9f) else skin }) { u, v ->      // flat eyelid
                val a = u * 6.2832f
                body(101f * (1f - v) * cos(a), gy + 101f * (1f - v) * sin(a), 284f)
            }
            tube(0xFF5A3410.toInt(), 9f, 9f, body(-76f, gy - 8f, 292f), body(0f, gy + 56f, 292f), body(76f, gy - 8f, 292f), 45f)
        } else ring(0xFFF6F4EE.toInt(), 101f, 0f, 272f, 286f, 34f)
        if (shut <= 0.5f) {
            ball(0xFF7A4A20.toInt(), body(0f, gy, 278f), 42f, 42f, 14f, 40f)
            ball(0xFF120C08.toInt(), body(0f, gy, 290f), 20f, 20f, 8f, 44f)
        }
        // bib pocket, straps and buttons sit on the surface
        fun on(x: Float, y: Float) = body(x, y, sqrt(max(0f, 237f * 237f - x * x)))
        val stitch = if (suited) 0xFF9A9DAA.toInt() else 0xFF1E4560.toInt()
        tube(stitch, 5f, 5f, on(-75f, 300f), on(0f, 305f), on(75f, 300f))
        for (x in floatArrayOf(-75f, 75f)) tube(stitch, 5f, 5f, on(x, 300f), on(x * 1.08f, 200f), on(0f, 185f))
        for (x in floatArrayOf(-1f, 1f)) {
            if (!suited) tube(0xFF2F6286.toInt(), 13f, 13f, on(x * 140f, 345f), on(x * 195f, 410f), on(x * 225f, 420f))
            ball(0xFFE6A93A.toInt(), on(x * 138f, 338f), 20f, 20f, 9f, 8f)
        }

        // mouth opens and shudders with each "ha"
        val gape = 22f + laughing * (70f + 30f * sin(tt * 19f))
        patch(0xFF3A0E14.toInt(), 0f, 905f - 450f, 80f + 35f * laughing, gape, 12f, true)
        patch(0xFFE0606A.toInt(), 0f, 905f - 450f - gape * 0.62f, 45f * laughing, gape * 0.28f, 16f, false)
        patch(0xFFF4F1E8.toInt(), 0f, 905f - 462f, 52f, 14f, 18f, false)
        for (i in -1..1) tube(0xFF1A1208.toInt(), 6f, 3f, body(i * 26f, 850f, 0f), body(i * 40f, 905f, 0f), body(i * 65f, 915f, 0f))

        // hands: relaxed, then left pats the belly while the right slams the air
        val pat = max(0f, sin(tt * 19f))
        val rest = V(-285f, 190f, 30f)
        val belly = body(-95f, 215f, 265f + 30f * pat)
        arm(-1f, V(rest.x + (belly.x - rest.x) * laughing, rest.y + (belly.y - rest.y) * laughing, rest.z + (belly.z - rest.z) * laughing))
        arm(1f, if (tt < 0.6f) V(285f, 190f, 30f) else slam(tt))

        val order = (0 until count).sortedBy { depth[it] }
        var n = 0
        for (t in order) {
            System.arraycopy(tv, t * 6, outV, n * 6, 6)
            System.arraycopy(tc, t * 3, outC, n * 3, 3)
            n++
        }
        c.drawVertices(Canvas.VertexMode.TRIANGLES, n * 6, outV, 0, null, 0, outC, 0, null, 0, 0, paint)
        val top = body(0f, 852f, 0f)
        val s = sc * 2600f / (2600f - top.z)
        return floatArrayOf(ox + top.x * s, oy - top.y * s, sum(roll, 800f) * 57.3f, sc)
    }
}
