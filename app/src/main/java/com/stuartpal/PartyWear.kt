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
            fun fold(at: Float, wide: Float) = exp(-wrap(f - at) * wrap(f - at) / (wide * wide))
            val tuck = 1f - 0.11f * fold(PI.toFloat(), 0.05f) - 0.08f * fold(1.57f, 0.12f) - 0.08f * fold(-1.57f, 0.12f) -
                0.07f * fold(0f, 0.04f) - 0.05f * max(0f, sin(f * 7f + y * 0.05f)) * max(0f, (y - 370f) / 82f)
            colors[i] = shade(Color.rgb((246 * tuck).toInt(), (244 * tuck).toInt(), (238 * tuck).toInt()), sin(th), y)
        }
        c.drawVertices(Canvas.VertexMode.TRIANGLES, verts.size, verts, 0, null, 0, colors, 0, indices, 0, indices.size, mesh)

        // the black shirt in the open V
        shape(c, psi, 0xFF2A2B36.toInt(), -0.48f, 266f, 0f, 272f, 0.48f, 266f, 0f, 366f)
        for (s in floatArrayOf(-1f, 1f)) {
            shape(c, psi, 0x30000000, s * 0.58f, 268f, s * 0.86f, 294f, s * 0.64f, 306f, s * 0.72f, 318f, s * 0.05f, 372f)
            shape(c, psi, 0xFFFFFFFF.toInt(), s * 0.52f, 265f, s * 0.8f, 290f, s * 0.6f, 301f, s * 0.68f, 312f, s * 0.02f, 366f, s * 0.22f, 312f)
            shape(c, psi, 0xFFD9D7D0.toInt(), s * 0.6f, 377f, s * 1.05f, 375f, s * 1.04f, 383f, s * 0.62f, 385f)          // pocket flap
            shape(c, psi, 0x38000000, 0f, 275f, s * 0.36f, 257f, s * 0.38f, 293f, 0f, 283f)
            shape(c, psi, 0xFFFFFFFF.toInt(), 0f, 270f, s * 0.34f, 252f, s * 0.36f, 288f, 0f, 278f)
            shape(c, psi, 0xFFDEDCD6.toInt(), s * 0.04f, 271f, s * 0.2f, 267f, s * 0.2f, 273f, s * 0.04f, 275f)           // bow crease
        }
        shape(c, psi, 0xFFDEDCD6.toInt(), 2.55f, 370f, 3.73f, 370f, 3.7f, 382f, 2.58f, 382f)                              // back half-belt
        dot(c, psi, 0f, 274f, 8f, 0xFFF0EEE8.toInt())
        for (y in floatArrayOf(312f, 338f)) dot(c, psi, 0f, y, 4f, 0xFFFFC82E.toInt())
        for (y in floatArrayOf(380f, 406f)) dot(c, psi, 0.09f, y, 6.5f, 0xFFFFC82E.toInt())
        shape(c, psi, 0xFFFFC82E.toInt(), 0.52f, 340f, 0.6f, 324f, 0.67f, 338f, 0.76f, 326f, 0.8f, 340f)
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
        val n = p.size / 2
        val v = FloatArray(n * 2)
        val col = IntArray(n * 2)
        for (i in 0 until n) {
            val at = p[i * 2] + psi
            val f = if (cos(at) >= 0f) at else if (sin(at) > 0f) 1.5708f else -1.5708f
            v[i * 2] = Spec.AXIS + half(p[i * 2 + 1]) * sin(f)
            v[i * 2 + 1] = p[i * 2 + 1]
            col[i] = if (Color.alpha(colour) < 255) colour else shade(colour, sin(f), p[i * 2 + 1])
        }
        fill.style = Paint.Style.STROKE; fill.strokeWidth = 1f; fill.color = col[0]
        c.drawPath(path, fill)                                   // a hairline to smooth the mesh edge
        fill.style = Paint.Style.FILL
        val idx = Triangles.clip(v)
        c.drawVertices(Canvas.VertexMode.TRIANGLES, v.size, v, 0, null, 0, col, 0, idx, 0, idx.size, mesh)
    }

    private fun dot(c: Canvas, psi: Float, f: Float, y: Float, r: Float, colour: Int) {
        val facing = cos(f + psi)
        if (facing < 0.15f) return
        fill.color = colour
        box.set(sx(f, psi, y) - r * facing, y - r, sx(f, psi, y) + r * facing, y + r)
        c.drawOval(box, fill)
    }
    private val box = RectF()
}

/** Cuts a simple outline into triangles. */
internal object Triangles {
    fun clip(v: FloatArray): ShortArray {
        val left = (0 until v.size / 2).toMutableList()
        fun x(i: Int) = v[i * 2]
        fun y(i: Int) = v[i * 2 + 1]
        fun cross(a: Int, b: Int, c: Int) = (x(b) - x(a)) * (y(c) - y(a)) - (y(b) - y(a)) * (x(c) - x(a))
        var area = 0f
        for (i in left) { val j = (i + 1) % left.size; area += x(i) * y(j) - x(j) * y(i) }
        val turn = if (area >= 0f) 1f else -1f
        val out = ArrayList<Short>()
        var guard = 0
        while (left.size > 3 && guard++ < 100) {
            for (k in left.indices) {
                val a = left[(k + left.size - 1) % left.size]; val b = left[k]; val c = left[(k + 1) % left.size]
                if (cross(a, b, c) * turn <= 0f) continue
                if (left.any { it != a && it != b && it != c && cross(a, b, it) * turn >= 0f &&
                        cross(b, c, it) * turn >= 0f && cross(c, a, it) * turn >= 0f }) continue
                out.add(a.toShort()); out.add(b.toShort()); out.add(c.toShort()); left.removeAt(k)
                break
            }
        }
        for (i in left.take(3)) out.add(i.toShort())
        return out.toShortArray()
    }
}

/** Triangle strips and fans shared by the party things. */
internal class PartyMesh {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    fun tone(c: Int, l: Float, alpha: Int = 255) = Color.argb(alpha, (Color.red(c) * l).toInt().coerceIn(0, 255),
        (Color.green(c) * l).toInt().coerceIn(0, 255), (Color.blue(c) * l).toInt().coerceIn(0, 255))

    /** A grid from (u, v) in 0..1. */
    fun grid(c: Canvas, nu: Int, nv: Int, at: (Float, Float, FloatArray) -> Unit, colour: (Float, Float) -> Int) {
        val v = FloatArray((nu + 1) * (nv + 1) * 2)
        val col = IntArray(v.size)
        val p = FloatArray(2)
        for (j in 0..nv) for (i in 0..nu) {
            val n = j * (nu + 1) + i
            at(i / nu.toFloat(), j / nv.toFloat(), p)
            v[n * 2] = p[0]; v[n * 2 + 1] = p[1]
            col[n] = colour(i / nu.toFloat(), j / nv.toFloat())
        }
        val idx = ShortArray(nu * nv * 6)
        var t = 0
        for (j in 0 until nv) for (i in 0 until nu) {
            val a = j * (nu + 1) + i
            val b = a + nu + 1
            for (q in intArrayOf(a, b, a + 1, a + 1, b, b + 1)) idx[t++] = q.toShort()
        }
        c.drawVertices(Canvas.VertexMode.TRIANGLES, v.size, v, 0, null, 0, col, 0, idx, 0, idx.size, paint)
    }

    fun raw(c: Canvas, v: FloatArray, col: IntArray, idx: ShortArray) =
        c.drawVertices(Canvas.VertexMode.TRIANGLES, v.size, v, 0, null, 0, col, 0, idx, 0, idx.size, paint)

    /** A thin pointed sliver, for tinsel and streamers. */
    fun strand(c: Canvas, x: Float, y: Float, a: Float, len: Float, wide: Float, colour: Int) {
        val dx = cos(a); val dy = sin(a)
        val v = floatArrayOf(x - dy * wide, y + dx * wide, x + dy * wide, y - dx * wide, x + dx * len, y + dy * len)
        val col = intArrayOf(tone(colour, 0.8f), tone(colour, 0.95f), tone(colour, 1.2f), 0, 0, 0)
        c.drawVertices(Canvas.VertexMode.TRIANGLES, 6, v, 0, null, 0, col, 0, null, 0, 0, paint)
    }
}

/**
 * A real blow-out in 3D. It leaves his mouth toward whoever he is facing, a little down and to the side so its length
 * shows, and swells with perspective as it nears you. x right, y down, z out of the screen, in sprite units.
 */
internal class PartyHorn {
    private val mesh = PartyMesh()
    private val n = 56
    private val sides = 14
    private val px = FloatArray(n + 1)
    private val py = FloatArray(n + 1)
    private val pz = FloatArray(n + 1)
    private val rad = FloatArray(n + 1)
    private val eye = 360f

    fun draw(c: Canvas, x: Float, y: Float, psi: Float, open: Float) {
        val yaw = psi + if (sin(psi) < -0.1f) -0.5f else 0.5f
        val pitch = 0.2f
        val straight = 0.2f + 0.8f * open                // how much of the paper is blown out
        val step = 190f / n
        var cx = 0f; var cy = 0f; var cz = 0f
        var curl = 0f
        for (i in 0..n) {
            val s = i / n.toFloat()
            px[i] = cx; py[i] = cy; pz[i] = cz
            rad[i] = when {
                s < 0.13f -> 5f + 22f * s                                     // blue mouthpiece
                s < 0.17f -> 10.5f                                            // its collar
                else -> 9.5f - 2.5f * s
            }
            if (s > straight) curl += 0.12f + 0.26f * (s - straight) / max(0.05f, 1f - straight)
            val down = pitch + curl
            cx += sin(yaw) * cos(down) * step
            cy += sin(down) * step
            cz += cos(yaw) * cos(down) * step
        }

        fun sx(vx: Float, vz: Float) = x + vx * eye / (eye - vz)
        fun sy(vy: Float, vz: Float) = y + vy * eye / (eye - vz)

        // far segments first, so the coil overlaps itself correctly
        for (i in (0 until n).sortedBy { pz[it] }) {
            val v = FloatArray((sides + 1) * 4)
            val col = IntArray(v.size)
            for (e in 0..1) {
                val k = i + e
                var tx = px[min(n, k + 1)] - px[max(0, k - 1)]
                var ty = py[min(n, k + 1)] - py[max(0, k - 1)]
                var tz = pz[min(n, k + 1)] - pz[max(0, k - 1)]
                val tl = max(1e-3f, sqrt(tx * tx + ty * ty + tz * tz)); tx /= tl; ty /= tl; tz /= tl
                // two directions across the tube
                var ax = tz; var az = -tx
                val al = max(1e-3f, hypot(ax, az)); ax /= al; az /= al
                val bx = ty * az; val by = tz * ax - tx * az; val bz = -ty * ax
                for (j in 0..sides) {
                    val a = j * 6.2832f / sides
                    val nx = ax * cos(a) + bx * sin(a)
                    val ny = by * sin(a)
                    val nz = az * cos(a) + bz * sin(a)
                    val m = (j * 2 + e)
                    val z = pz[k] + nz * rad[k]
                    v[m * 2] = sx(px[k] + nx * rad[k], z)
                    v[m * 2 + 1] = sy(py[k] + ny * rad[k], z)
                    val s = i / n.toFloat()
                    val base = when {
                        s < 0.13f -> 0xFF2E7BE0.toInt()
                        s < 0.17f -> 0xFFD9DCE4.toInt()
                        (s * 10f + j / sides.toFloat()) % 1f < 0.45f -> 0xFFFFC82E.toInt()
                        else -> 0xFFF6F4EE.toInt()
                    }
                    val lit = max(0f, -0.45f * nx - 0.6f * ny + 0.66f * nz)
                    col[m] = mesh.tone(base, 0.58f + 0.55f * lit + 0.35f * lit * lit * lit * lit)
                }
            }
            val idx = ShortArray(sides * 6)
            var t = 0
            for (j in 0 until sides) {
                val a = j * 2
                for (q in intArrayOf(a, a + 1, a + 2, a + 2, a + 1, a + 3)) idx[t++] = q.toShort()
            }
            mesh.raw(c, v, col, idx)
        }

        // tuft on the far end, bigger the closer it is to you
        val s = eye / (eye - pz[n])
        for (i in 0 until 26) mesh.strand(c, sx(px[n], pz[n]), sy(py[n], pz[n]), i * 2.39996f,
            (7f + 14f * open) * s * (0.6f + 0.4f * ((i * 7) % 5) / 4f), 2.4f * s,
            if (i % 2 == 0) 0xFFFFC82E.toInt() else 0xFFF6F4EE.toInt())
    }
}

/** White and gold cone hat, all triangles. It sits still; its stripes turn with him. */
internal class PartyHat : Wearable {
    private val mesh = PartyMesh()

    override fun draw(c: Canvas, psi: Float, headX: Float, headY: Float) {
        val cx = Spec.AXIS + 8f * sin(psi)
        val tipX = cx + 16f * sin(psi)
        fun cone(u: Float, v: Float, grow: Float, p: FloatArray) {
            val a = (u - 0.5f) * 3.14159f
            p[0] = cx + (tipX - cx) * v + (62f * (1f - v) + grow) * sin(a)
            p[1] = 42f - 100f * v + 13f * (1f - v) * cos(a)
        }
        // a soft rim first so the cone's edge is smooth, then the cone
        mesh.grid(c, 1, 24, { u, v, p -> cone(u, v, if (v < 0.99f) 1.4f else 0f, p) }, { _, _ -> 0x99B08A20.toInt() })
        mesh.grid(c, 48, 36, { u, v, p -> cone(u, v, 0f, p) }, { u, v ->
            val a = (u - 0.5f) * 3.14159f
            var turn = ((a - psi) / 6.2832f + v * 1.1f) % 1f
            if (turn < 0f) turn += 1f
            val gold = (turn * 4f) % 1f < 0.38f
            val glint = 0.3f * exp(-(a + 0.55f) * (a + 0.55f) * 14f)
            mesh.tone(if (gold) 0xFFFFC52A.toInt() else 0xFFF4F2EA.toInt(),
                0.68f + 0.36f * sqrt(max(0f, 1f - (sin(a) + 0.3f) * (sin(a) + 0.3f) * 0.6f)) + glint)
        })
        // tinsel round the brim
        for (i in 0 until 150) {
            val a = -1.62f + 3.24f * i / 149f
            val h = sin(i * 91.7f) * 43758.5f
            val r = h - floor(h)
            mesh.strand(c, cx + 62f * sin(a), 42f + 13f * cos(a), r * 6.2832f, 8f + 7f * r, 2.4f,
                mesh.tone(0xFFFFCC3A.toInt(), 0.8f + 0.35f * r))
        }
        // pompom of fine streamers
        for (i in 0 until 90) {
            val a = i * 2.39996f
            val len = 11f + 9f * ((i * 37) % 10) / 10f
            mesh.strand(c, tipX, -60f, a, len, 2.2f, if (i % 3 == 0) 0xFFFFC82E.toInt() else 0xFFF6F4EE.toInt())
        }
        mesh.grid(c, 20, 3, { u, v, p ->
            val a = u * 6.2832f
            p[0] = tipX + cos(a) * 8f * v; p[1] = -60f + sin(a) * 8f * v
        }, { _, v -> mesh.tone(0xFFFFFFFF.toInt(), 1f - 0.18f * v) })
    }
}
