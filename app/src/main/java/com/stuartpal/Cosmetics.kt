package com.stuartpal

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.*

/** Something he can wear. headX / headY are where his head is, in sprite units, so it can lag and wiggle. */
internal interface Wearable {
    fun draw(c: Canvas, psi: Float, headX: Float, headY: Float)
}

/** Every cosmetic. To add one: write a Wearable, then add a line to ALL and one to make(). */
object Cosmetics {
    val ALL = listOf("suit" to "White suit", "santa" to "Santa hat", "party" to "Party hat",
        "tux" to "Tuxedo", "hoodie" to "Hoodie", "jersey" to "Jersey", "space" to "Space suit", "cowboy" to "Cowboy",
        "labcoat" to "Lab coat", "ninja" to "Ninja", "sailor" to "Sailor", "pyjama" to "Pyjamas", "varsity" to "Varsity",
        "wizard" to "Wizard hat", "chef" to "Chef", "chain" to "Gold chain", "cape" to "Cape", "shades" to "Shades")

    /** Only one of these fits on his head at a time. */
    val HEAD = setOf("santa", "party", "wizard", "chef", "cowboy")
    /** And one set of clothes. */
    val BODY = setOf("suit", "tux", "hoodie", "jersey", "space", "cowboy", "labcoat", "ninja", "sailor", "pyjama", "varsity", "chef")

    /** Tiles that change colour on every tap; kit 1 is the plain id, then id2, id3... */
    val KITS = mapOf("hoodie" to listOf("Red", "Blue", "Black", "Green", "Purple"),
        "jersey" to listOf("Red", "Blue stripes", "Green hoops", "Gold", "Black stripes", "Sky blue"))
    fun base(id: String) = id.trimEnd { it.isDigit() }

    fun worn(saved: String?): Set<String> = (saved ?: "").split(',').filter { id ->
        val b = base(id)
        ALL.any { it.first == b } && (id == b || (id.removePrefix(b).toIntOrNull() ?: 0) in 2..(KITS[b]?.size ?: 1))
    }.toSet()

    internal fun make(id: String): Wearable? = when (id) {
        "santa" -> SantaHat()
        "suit" -> WhiteSuit()
        "party" -> PartyHat()
        else -> null
    }
}

/** A grid of shaded triangles. [point] gives the position of (s, u), [colour] its colour. */
private class Sheet(private val rows: Int, private val cols: Int) {
    private val verts = FloatArray((rows + 1) * (cols + 1) * 2)
    private val colors = IntArray(verts.size)
    private val indices = ShortArray(rows * cols * 6)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    init {
        var n = 0
        for (r in 0 until rows) for (c in 0 until cols) {
            val a = r * (cols + 1) + c
            val b = a + cols + 1
            for (v in intArrayOf(a, b, a + 1, a + 1, b, b + 1)) indices[n++] = v.toShort()
        }
    }

    fun draw(canvas: Canvas, point: (Float, Float, FloatArray) -> Unit, colour: (Float, Float) -> Int) {
        val p = FloatArray(2)
        for (r in 0..rows) for (c in 0..cols) {
            val i = r * (cols + 1) + c
            val s = r / rows.toFloat()
            val u = c / cols.toFloat() * 2f - 1f
            point(s, u, p)
            verts[i * 2] = p[0]; verts[i * 2 + 1] = p[1]
            colors[i] = colour(s, u)
        }
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, verts.size, verts, 0, null, 0, colors, 0,
            indices, 0, indices.size, paint)
    }
}

private fun lit(r: Int, g: Int, b: Int, light: Float): Int =
    Color.rgb((r * light).toInt().coerceIn(0, 255), (g * light).toInt().coerceIn(0, 255), (b * light).toInt().coerceIn(0, 255))

/** Soft round shading with the light from the upper left, like the rest of him. */
private fun round(u: Float): Float = 0.55f + 0.5f * sqrt(max(0f, 1f - (u + 0.3f) * (u + 0.3f) * 0.6f))

/** Fine fuzz, fixed to the surface so it does not flicker. */
private fun fuzz(s: Float, u: Float): Float {
    val h = sin(s * 913.7f + u * 517.3f) * 43758.547f
    return h - floor(h) - 0.5f
}

internal class SantaHat : Wearable {
    private val cone = Sheet(30, 24)
    private val brim = Sheet(8, 64)
    private val pom = Sheet(8, 40)

    private var swing = 0f
    private var swingV = 0f
    private var side = 1f
    private var clock = 0f
    private var lastNs = 0L
    private var lastX = 0f
    private var lastY = 0f
    private val spineX = FloatArray(31)
    private val spineY = FloatArray(31)
    private val spineA = FloatArray(31)

    private fun move(psi: Float, headX: Float, headY: Float) {
        val now = System.nanoTime()
        val dt = if (lastNs == 0L) 0f else min(0.05f, (now - lastNs) / 1e9f)
        lastNs = now
        if (dt <= 0f) { lastX = headX; lastY = headY; return }
        clock += dt
        val vx = ((headX - lastX) / dt).coerceIn(-900f, 900f)
        val vy = ((headY - lastY) / dt).coerceIn(-900f, 900f)
        lastX = headX; lastY = headY
        // the tail hangs toward the back of his head
        side += ((0.8f * cos(psi) - sin(psi)).coerceIn(-1f, 1f) - side) * min(1f, dt * 8f)
        // it trails behind sideways movement and flaps when he bounces
        val target = -vx * 0.0016f - side * vy * 0.0012f
        var left = dt
        while (left > 0f) {
            val h = min(left, 1f / 120f)
            swingV += ((target - swing) * 55f - swingV * 3f) * h
            swing = (swing + swingV * h).coerceIn(-1.1f, 1.1f)
            left -= h
        }
    }

    override fun draw(c: Canvas, psi: Float, headX: Float, headY: Float) {
        move(psi, headX, headY)
        val cx = Spec.AXIS

        // spine of the cone: straight up out of the brim, then flopping over to one side
        var x = cx
        var y = 46f
        c.save()
        c.rotate(side * 7f, cx, 46f)                 // worn at a cheeky angle
        for (i in 0..30) {
            val s = i / 30f
            val a = side * 2.9f * s * s + swing * s + 0.2f * s * sin(clock * 4.5f - s * 4f)
            if (i > 0) { x += sin(a) * 7.4f; y -= cos(a) * 7.4f }
            spineX[i] = x; spineY[i] = y; spineA[i] = a
        }
        cone.draw(c, { s, u, p ->
            val i = (s * 30f).roundToInt()
            val half = 98f * (1f - s).pow(1.4f) + 11f
            p[0] = spineX[i] + cos(spineA[i]) * u * half
            p[1] = spineY[i] + sin(spineA[i]) * u * half
        }, { s, u ->
            val crease = 0.16f * exp(-(s - 0.55f) * (s - 0.55f) * 160f) * (1f - u * u)
            lit(222, 32, 40, round(u) - crease + 0.04f * fuzz(s, u))
        })

        // fluffy brim: curves round his head, bumpy along both edges
        brim.draw(c, { s, u, p ->
            val curve = sqrt(max(0f, 1f - u * u * 0.8f))
            val end = sqrt(max(0f, 1f - u * u * u * u * u * u * u * u))
            val bump = sin(u * 47f) * 1.6f + sin(u * 23f + 1f) * 1.3f
            p[0] = cx + u * 114f
            p[1] = 34f + 14f * curve + (s - 0.5f) * (40f * (0.45f + 0.55f * end)) + bump * (s * 2f - 1f)
        }, { s, u ->
            val tube = 0.8f + 0.22f * sin(PI.toFloat() * (s * 0.8f + 0.05f))
            lit(246, 244, 240, tube * (0.82f + 0.18f * round(u)) + 0.1f * fuzz(s, u))
        })

        // pompom: a fan of triangles from the middle to a shaggy edge
        val px = spineX[30] + sin(spineA[30]) * 18f
        val py = spineY[30] - cos(spineA[30]) * 18f
        pom.draw(c, { s, u, p ->
            val a = u * PI.toFloat()
            val r = s * (34f + 3.5f * sin(a * 13f) + 2.2f * sin(a * 7f + clock * 3f))
            p[0] = px + cos(a) * r
            p[1] = py + sin(a) * r
        }, { s, u ->
            val a = u * PI.toFloat()
            lit(248, 246, 242, 1f - 0.28f * s * s * (0.5f + 0.5f * (cos(a) * 0.4f + sin(a) * 0.9f)) + 0.1f * fuzz(s, u))
        })
        c.restore()
    }
}
