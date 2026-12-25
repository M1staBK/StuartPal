package com.stuartpal

import android.graphics.*
import kotlin.math.*

/** A peephole camera: whatever [scene] draws around (focusX, focusY) is bulged through a mesh into a round lens. */
internal class FishEye {
    private val n = 32
    private val verts = FloatArray((n + 1) * (n + 1) * 2)
    private var bmp: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    /** open: 0..1, the lens grows from nothing as he leans in. */
    fun draw(c: Canvas, x: Float, y: Float, radius: Float, open: Float, focusX: Float, focusY: Float, scene: (Canvas) -> Unit) {
        val size = (radius * 2f).toInt()
        if (size < 2 || open < 0.02f) return
        val b = bmp?.takeIf { it.width == size } ?: Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bmp = it }
        b.eraseColor(0xFFBFD3E6.toInt())
        val bc = Canvas(b)
        bc.translate(size / 2f - focusX, size / 2f - focusY)
        scene(bc)

        val r = radius * open
        val bulge = 1f + 0.9f * open          // how much bigger the middle looks
        var i = 0
        for (row in 0..n) for (col in 0..n) {
            val u = col * 2f / n - 1f
            val v = row * 2f / n - 1f
            val m = bulge / (1f + (bulge - 1f) * hypot(u, v))
            verts[i++] = x + u * m * r
            verts[i++] = y + v * m * r
        }

        path.reset()
        path.addCircle(x, y, r, Path.Direction.CW)
        c.save()
        c.clipPath(path)
        c.drawBitmapMesh(b, n, n, verts, 0, null, 0, paint)
        // darker toward the edge, like a real wide lens
        shade.shader = RadialGradient(x, y, r, intArrayOf(0, 0, 0xB0000814.toInt()), floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, shade)
        c.restore()

        rim.color = 0xFF2B2E36.toInt(); rim.strokeWidth = r * 0.07f
        c.drawCircle(x, y, r, rim)
        rim.color = 0x66FFFFFF; rim.strokeWidth = r * 0.035f
        c.drawArc(x - r * 0.83f, y - r * 0.83f, x + r * 0.83f, y + r * 0.83f, 200f, 55f, false, rim)
    }
}
