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
    private val mouse: Bitmap

    init {
        val kind = if (colour == "Yellow") "yellow" else "red"
        desk = tinted("desk_$kind.png", "desk_accent.png", colour)
        chair = tinted("desk_chair_$kind.png", "desk_chair_accent.png", colour)
        mouse = tinted("desk_mouse_$kind.png", "desk_mouse_accent.png", colour).also { it.setHasMipMap(true) }
    }

    /** One layer of the art with its accent parts re-hued, unless it is one of the two drawn colours. */
    private fun tinted(layer: String, accentName: String, colour: String): Bitmap {
        val out = load(layer).copy(Bitmap.Config.ARGB_8888, true)
        if (colour == "Red" || colour == "Yellow") return out
        val accent = load(accentName)
        val px = IntArray(accent.width * accent.height)
        accent.getPixels(px, 0, accent.width, 0, 0, accent.width, accent.height)
        val hsv = FloatArray(3)
        for (i in px.indices) if (Color.alpha(px[i]) > 0) {
            Color.colorToHSV(px[i], hsv)
            val hue = DeskColors.HUE[colour]
            if (hue != null) hsv[0] = hue else { hsv[1] = 0.04f; hsv[2] = min(1f, hsv[2] * 1.05f) }
            px[i] = Color.HSVToColor(Color.alpha(px[i]), hsv)
        }
        Canvas(out).drawBitmap(Bitmap.createBitmap(px, accent.width, accent.height, Bitmap.Config.ARGB_8888), 0f, 0f, null)
        return out
    }

    private var fitDesk: Bitmap? = null
    private var fitChair: Bitmap? = null

    private fun fit(src: Bitmap, scale: Float): Bitmap {
        val w = max(1, (src.width * scale).roundToInt())
        val h = max(1, (src.height * scale).roundToInt())
        var b = src
        while (b.width >= w * 2) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        return Bitmap.createScaledBitmap(b, w, h, true)
    }

    private val art = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val box = RectF()
    private val whole = RectF()

    private var press = 0f
    private var queued = 0
    private var taps = 0
    private var clock = 0f
    private val wasd = arrayOf(floatArrayOf(234f, 195f), floatArrayOf(220f, 203f), floatArrayOf(235f, 203f), floatArrayOf(251f, 203f))
    private var key = 2
    private var hx = 235f
    private var hy = 203f
    private var mx = 759f           // middle of the mouse
    private var my = 197f
    private var tx = 759f
    private var ty = 197f

    val busy get() = press > 0.01f || queued > 0 || abs(wasd[key][0] - hx) > 0.5f || abs(tx - mx) > 0.5f

    fun tap() {
        taps++; queued = 4
        tx = 722f + (taps * 53 % 97); ty = 190f + (taps * 29 % 19)      // a new sweep of the mouse each touch
    }

    fun update(dt: Float) {
        clock += dt
        press = max(0f, press - dt * 9f)
        if (queued > 0 && press < 0.2f) {
            queued--
            key = (key + 1 + (taps + queued) % 3) % 4
            press = 1f
        }
        val ease = min(1f, dt * 22f)
        hx += (wasd[key][0] - hx) * ease
        hy += (wasd[key][1] - hy) * ease
        mx += (tx - mx) * min(1f, dt * 11f)
        my += (ty - my) * min(1f, dt * 11f)
    }

    private fun stroke(c: Canvas, colour: Int, width: Float) {
        line.color = colour; line.strokeWidth = width
        c.drawPath(path, line)
    }

    private val armArt = load("arm.png")
    private val k = armArt.width / 648f
    private val skin = Bitmap.createScaledBitmap(
        Bitmap.createBitmap(armArt, (287 * k).toInt(), (640 * k).toInt(), (83 * k).toInt(), 1), (83 * k).toInt(), 64, true)
    private val glove = Bitmap.createBitmap(armArt, (281 * k).toInt(), (813 * k).toInt(), (90 * k).toInt(), (76 * k).toInt())
    private val tubeV = FloatArray(21 * 4)
    private val tubeT = FloatArray(21 * 4)
    private val tubePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(skin, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    private fun arm(c: Canvas, sx: Float, sy: Float, ex: Float, ey: Float, x: Float, y: Float) {
        for (i in 0..20) {
            val u = i / 20f
            val v = 1f - u
            val px = v * v * sx + 2f * v * u * ex + u * u * x
            val py = v * v * sy + 2f * v * u * ey + u * u * y
            val dx = v * (ex - sx) + u * (x - ex)
            val dy = v * (ey - sy) + u * (y - ey)
            val half = (44f - 22f * u) * 0.55f / max(1e-3f, hypot(dx, dy))
            tubeV[i * 4] = px - dy * half; tubeV[i * 4 + 1] = py + dx * half
            tubeV[i * 4 + 2] = px + dy * half; tubeV[i * 4 + 3] = py - dx * half
            tubeT[i * 4] = 0f; tubeT[i * 4 + 1] = u * 63f
            tubeT[i * 4 + 2] = skin.width - 1f; tubeT[i * 4 + 3] = u * 63f
        }
        c.drawVertices(Canvas.VertexMode.TRIANGLE_STRIP, tubeV.size, tubeV, 0, tubeT, 0, null, 0, null, 0, 0, tubePaint)
        c.save()
        c.translate(x, y)
        c.rotate(atan2(y - ey, x - ex) * 57.2958f - 90f)
        c.scale(0.95f, 0.95f)
        box.set(-22f, -15f, 22f, 23f)
        c.drawBitmap(glove, null, box, art)
        fill.color = 0xFF33343C.toInt()
        c.drawRoundRect(-17f, -18f, 17f, -8f, 5f, 5f, fill)
        c.restore()
    }

    private val meshPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }

    /** A strip along a centre line. Across it: clear, dark, lit, dark, clear; the clear rims smooth the edges. */
    private fun ribbon(c: Canvas, colour: Int, n: Int, half: (Float) -> Float, at: (Float) -> Pair<Float, Float>) {
        val across = floatArrayOf(-1.12f, -0.9f, -0.35f, 0.3f, 0.9f, 1.12f)
        val light = floatArrayOf(0.6f, 0.65f, 1.5f, 1.05f, 0.6f, 0.6f)
        val v = FloatArray((n + 1) * 12)
        val col = IntArray(v.size)
        for (i in 0..n) {
            val u = i / n.toFloat()
            val p = at(u)
            val a = at(max(0f, u - 0.01f))
            val b = at(min(1f, u + 0.01f))
            val dx = b.first - a.first
            val dy = b.second - a.second
            val len = max(1e-4f, hypot(dx, dy))
            for (k in 0..5) {
                val m = i * 6 + k
                v[m * 2] = p.first - dy / len * half(u) * across[k]
                v[m * 2 + 1] = p.second + dx / len * half(u) * across[k]
                col[m] = Color.argb(if (k == 0 || k == 5) 0 else 255, min(255, (Color.red(colour) * light[k]).toInt()),
                    min(255, (Color.green(colour) * light[k]).toInt()), min(255, (Color.blue(colour) * light[k]).toInt()))
            }
        }
        val idx = ShortArray(n * 30)
        var t = 0
        for (i in 0 until n) for (k in 0 until 5) {
            val a = i * 6 + k
            for (q in intArrayOf(a, a + 6, a + 1, a + 1, a + 6, a + 7)) idx[t++] = q.toShort()
        }
        c.drawVertices(Canvas.VertexMode.TRIANGLES, v.size, v, 0, null, 0, col, 0, idx, 0, idx.size, meshPaint)
    }

    /** Over-ear headset around the dome of his head (centre x, y, radius 133), cups seen edge on. */
    private fun headset(c: Canvas, x: Float, y: Float) {
        fun arc(r: Float, from: Float, to: Float): (Float) -> Pair<Float, Float> = { u ->
            val a = from + (to - from) * u
            (x + cos(a) * r) to (y + sin(a) * r)
        }
        ribbon(c, 0xFF23252D.toInt(), 48, { 10f }, arc(140f, 3.14f, 6.283f))
        ribbon(c, 0xFF454956.toInt(), 32, { u -> 3f + 6f * sin(u * 3.1416f) }, arc(130f, 3.9f, 5.52f))   // head pad
        for (s in floatArrayOf(-1f, 1f)) {
            // metal yoke, then cushion against his head, shell outside it
            ribbon(c, 0xFF8D93A3.toInt(), 8, { 5f }) { u -> (x + s * (140f + 8f * u)) to (y - 4f + 36f * u) }
            fun pill(half: Float): (Float) -> Float = { u -> half * sqrt(max(0.04f, 1f - (2f * u - 1f).pow(6))) }
            ribbon(c, 0xFF3A3C46.toInt(), 24, pill(13f)) { u -> (x + s * 137f) to (y - 20f + 92f * u) }
            ribbon(c, 0xFF1D1F27.toInt(), 24, pill(16f)) { u -> (x + s * 159f) to (y - 14f + 80f * u) }
            ribbon(c, 0xFF6C7282.toInt(), 16, pill(4f)) { u -> (x + s * 160f) to (y + 6f + 40f * u) }
        }
    }

    /** w: window width. The art is 964 x 736 with 90 spare rows on top for his hat. */
    fun draw(c: Canvas, w: Float, hat: (Canvas) -> Unit) {
        val scale = w / ART_W
        val breath = sin(clock * 2f) * 2f
        val hit = sin(press * 3.14159f)
        c.save()
        c.scale(scale, scale)
        c.translate(0f, 90f)
        val table = fitDesk ?: fit(desk, scale).also { fitDesk = it }
        val seat = fitChair ?: fit(chair, scale).also { fitChair = it; body.setHasMipMap(true) }
        whole.set(0f, 0f, desk.width.toFloat(), desk.height.toFloat())
        c.drawBitmap(table, null, whole, art)

        // hands rest on the keyboard and mouse, and only move when you touch the screen
        box.set(mx - 37f, my - 31f, mx + 37f, my + 31f)
        c.drawBitmap(mouse, null, box, art)
        arm(c, 400f, 300f + breath, 255f, 312f, hx, hy + 6f - 8f * hit)
        arm(c, 565f, 300f + breath, 700f, 325f, mx + 2f, my + 17f - 3f * hit)

        val unit = 490f / 857f                                    // art pixels per sprite-file pixel
        val left = 481f - 324f * unit
        val top = 30f - 48f * unit + breath
        box.set(left, top, left + 648f * unit, top + 1020f * unit)
        c.drawBitmap(body, null, box, art)

        headset(c, 481f, 163f + breath)

        c.save()
        c.translate(left, top)
        c.scale(unit * 2f, unit * 2f)
        hat(c)
        c.restore()

        c.drawBitmap(seat, null, whole, art)
        c.restore()
    }

    companion object {
        const val ART_W = 964f
        const val ART_H = 826f
    }
}
