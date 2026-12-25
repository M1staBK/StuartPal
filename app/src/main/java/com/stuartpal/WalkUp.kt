package com.stuartpal

import android.graphics.*
import kotlin.math.*

/**
 * Doorbell-camera view of him coming up to the screen. He is drawn sharp at high resolution, then a mesh
 * stretches him with perspective: head and shoulders swell the most, the legs stay far away and drop out of sight.
 */
internal class WalkUp {
    private val cols = 24
    private val rows = 40
    private val verts = FloatArray((cols + 1) * (rows + 1) * 2)
    private var bmp: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fade = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }

    /** near: 0 = where he stood, 1 = right at the screen. (faceX, faceY) are his eyes, body his height. */
    fun draw(c: Canvas, faceX: Float, faceY: Float, body: Float, near: Float, scene: (Canvas) -> Unit) {
        val span = body * 1.8f
        val res = min(2.5f, 1600f / span)
        val size = (span * res).toInt()
        val b = bmp?.takeIf { it.width == size } ?: Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bmp = it }
        b.eraseColor(Color.TRANSPARENT)
        val left = faceX - span / 2f
        val top = faceY - span * 0.34f
        val bc = Canvas(b)
        bc.scale(res, res)
        bc.translate(-left, -top)
        scene(bc)

        // fade out the feet once he is close, as if they are below the camera
        val solid = 1f - 0.34f * near
        fade.shader = LinearGradient(0f, size * solid * 0.93f, 0f, size * min(1.001f, solid * 0.93f + 0.14f),
            Color.BLACK, if (near > 0.05f) Color.TRANSPARENT else Color.BLACK, Shader.TileMode.CLAMP)
        bc.setMatrix(Matrix())
        bc.drawRect(0f, 0f, size.toFloat(), size.toFloat(), fade)

        val headTop = faceY - body * 0.23f
        var i = 0
        for (r in 0..rows) for (col in 0..cols) {
            val x = left + span * col / cols
            val y = top + span * r / rows
            val down = (((y - headTop) / body - 0.35f) / 0.65f).coerceIn(0f, 1f)
            val low = down * down * (3f - 2f * down)
            val dx = (x - faceX) / body
            val dy = (y - faceY) / body
            val belly = 0.18f * max(0f, 1f - (dx * dx + dy * dy) * 4f)     // the wide-lens swell round his face
            val grow = 1f + near * (1.5f - 1.15f * low + belly)
            verts[i++] = faceX + (x - faceX) * grow
            verts[i++] = faceY + (y - faceY) * grow + near * body * 0.2f
        }
        c.drawBitmapMesh(b, cols, rows, verts, 0, null, 0, paint)
    }
}
