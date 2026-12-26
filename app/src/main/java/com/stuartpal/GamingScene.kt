package com.stuartpal

import android.graphics.*
import kotlin.math.*

/** Accent colours for the desk. Red and yellow are the drawn originals; the rest are re-hued from the red one. */
object DeskColors {
    val ALL = listOf("Red", "Yellow", "Blue", "Green", "Purple", "Pink", "Orange", "Cyan", "White")
    internal val HUE = mapOf("Blue" to 217f, "Green" to 130f, "Purple" to 272f, "Pink" to 325f, "Orange" to 24f, "Cyan" to 186f)
}

/** Stuart at your desk art, seen from behind: desk, then him, then the chair, so he shows through its holes. */
internal class GamingScene(private val files: android.content.res.AssetManager, private val body: Bitmap, colour: String) {
    private fun load(name: String): Bitmap = files.open(name).use { BitmapFactory.decodeStream(it)!! }
    private val desk: Bitmap
    private val chair: Bitmap

    init {
        val base = load(if (colour == "Yellow") "desk_yellow.png" else "desk_red.png")
        desk = base.copy(Bitmap.Config.ARGB_8888, true)
        if (colour != "Red" && colour != "Yellow") {
            val accent = load("desk_accent.png")
            val px = IntArray(accent.width * accent.height)
            accent.getPixels(px, 0, accent.width, 0, 0, accent.width, accent.height)
            val hsv = FloatArray(3)
            for (i in px.indices) if (Color.alpha(px[i]) > 0) {
                Color.colorToHSV(px[i], hsv)
                val hue = DeskColors.HUE[colour]
                if (hue != null) hsv[0] = hue else { hsv[1] = 0.04f; hsv[2] = min(1f, hsv[2] * 1.05f) }
                px[i] = Color.HSVToColor(Color.alpha(px[i]), hsv)
            }
            val tinted = Bitmap.createBitmap(px, accent.width, accent.height, Bitmap.Config.ARGB_8888)
            Canvas(desk).drawBitmap(tinted, 0f, 0f, null)
        }
        // the chair is the same picture, kept only where the chair mask is
        chair = load("desk_chair.png").copy(Bitmap.Config.ARGB_8888, true)
        Canvas(chair).drawBitmap(desk, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
    }

    private val art = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()

    private var press = 0f
    private var queued = 0
    private var taps = 0
    private var clock = 0f
    private var hx = 262f
    private var tx = 262f

    val busy get() = press > 0.01f || queued > 0 || abs(tx - hx) > 0.5f

    fun tap() { taps++; queued = 4 }

    fun update(dt: Float) {
        clock += dt
        press = max(0f, press - dt * 9f)
        if (queued > 0 && press < 0.2f) {
            queued--
            tx = 232f + ((taps * 7 + queued * 13) % 9) * 9f       // a short reach, so the arm keeps its length
            press = 1f
        }
        hx += (tx - hx) * min(1f, dt * 22f)
    }

    private fun stroke(c: Canvas, colour: Int, width: Float) {
        line.color = colour; line.strokeWidth = width
        c.drawPath(path, line)
    }

    private fun arm(c: Canvas, sx: Float, sy: Float, ex: Float, ey: Float, x: Float, y: Float) {
        path.reset(); path.moveTo(sx, sy); path.quadTo(ex, ey, x, y)
        stroke(c, 0xFF24150A.toInt(), 46f)
        stroke(c, 0xFFF2B126.toInt(), 39f)
        fill.color = 0xFF202127.toInt()
        c.drawCircle(x, y, 27f, fill)
        for (i in -1..1) c.drawCircle(x + i * 15f, y - 22f + abs(i) * 5f, 10f, fill)
    }

    /** w: window width. The art is 964 x 736 with 90 spare rows on top for his hat. */
    fun draw(c: Canvas, w: Float, hat: (Canvas) -> Unit) {
        val scale = w / ART_W
        val breath = sin(clock * 2f) * 2f
        val hit = sin(press * 3.14159f)
        c.save()
        c.scale(scale, scale)
        c.translate(0f, 90f)
        c.drawBitmap(desk, 0f, 0f, art)

        // hands rest on the keyboard and mouse, and only move when you touch the screen
        arm(c, 400f, 300f + breath, 270f, 310f, hx, 205f - 9f * hit)
        arm(c, 565f, 300f + breath, 700f, 320f, 762f + (if (taps % 2 == 0) 5f else -5f) * hit, 208f - 6f * hit)

        val unit = 490f / 857f                                    // art pixels per sprite-file pixel
        val left = 481f - 324f * unit
        val top = 30f - 48f * unit + breath
        box.set(left, top, left + 648f * unit, top + 1020f * unit)
        c.drawBitmap(body, null, box, art)

        // headset, side on
        box.set(352f, 55f + breath, 610f, 280f + breath)
        path.reset(); path.addArc(box, 180f, 180f)
        stroke(c, 0xFF15161B.toInt(), 22f)
        stroke(c, 0xFF4A4E5C.toInt(), 11f)
        for (x in floatArrayOf(352f, 610f)) {
            fill.color = 0xFF15161B.toInt(); c.drawRoundRect(x - 22f, 125f + breath, x + 22f, 222f + breath, 18f, 18f, fill)
            fill.color = 0xFF3A3D48.toInt(); c.drawRoundRect(x - 15f, 133f + breath, x + 15f, 214f + breath, 12f, 12f, fill)
        }

        c.save()
        c.translate(left, top)
        c.scale(unit * 2f, unit * 2f)
        hat(c)
        c.restore()

        c.drawBitmap(chair, 0f, 0f, art)
        c.restore()
    }

    companion object {
        const val ART_W = 964f
        const val ART_H = 826f
    }
}
