package com.stuartpal

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private fun fill(col: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col; style = Paint.Style.FILL }
private fun line(col: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = col; style = Paint.Style.STROKE; strokeWidth = w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
}

/** Mouth with proper teeth and tongue: wide laugh, scream, yawn, sob... and jagged evil teeth. */
internal class MouthPainter {
    private val inner = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tooth = Paint(Paint.ANTI_ALIAS_FLAG)
    private val toothEdge = line(0x55402020, 1.0f)
    private val tongue = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tongueLine = line(0x66701830, 1.6f)
    private val throat = fill(0xAA2A0509.toInt())
    private val lipLine = line(0xFF3A160E.toInt(), 3.4f)
    private val lipEdge = line(0x883A160E.toInt(), 1.8f)
    private val path = Path()
    private val clip = Path()
    private val tp = Path()
    private val rf = RectF()
    // irregular evil teeth: height, width, lean
    private val eh = floatArrayOf(1.0f, 1.55f, 0.75f, 1.7f, 0.5f, 1.35f, 0.9f)
    private val ew = floatArrayOf(0.9f, 1.05f, 0.7f, 1.1f, 0.75f, 1.0f, 0.85f)
    private val el = floatArrayOf(-0.3f, 0.2f, -0.1f, 0.35f, 0.0f, -0.25f, 0.15f)

    /**
     * w: width, s: smile(+)/frown(-), o: open 0..1, evil: 0..1 (jagged teeth), shake: laugh jitter.
     */
    fun draw(c: Canvas, w: Float, s: Float, o: Float, evil: Float, tongueUp: Float) {
        val yc = -s * 9f                                      // corners rise when smiling
        val um = 4f * s - o * 3f                              // middle of the upper lip
        val lm = um + 2.5f + o * 42f + max(0f, s) * 7f * o    // middle of the lower lip
        path.reset()
        path.moveTo(-w / 2f, yc)
        path.quadTo(0f, 2f * um - yc, w / 2f, yc)
        val cyl = (lm - 0.25f * yc) / 0.75f
        path.cubicTo(w * 0.47f, cyl, -w * 0.47f, cyl, -w / 2f, yc)
        path.close()

        inner.shader = LinearGradient(0f, um, 0f, lm + 2f,
            intArrayOf(0xFF3A060C.toInt(), 0xFF6E1018.toInt(), 0xFF9A2230.toInt()), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(path, inner)

        if (o > 0.08f) {
            c.save()
            c.clipPath(path)
            if (o > 0.45f) {                                  // dark throat in the middle
                rf.set(-w * 0.26f, um + o * 10f, w * 0.26f, um + o * 26f)
                c.drawOval(rf, throat)
            }
            // tongue: big and pink at the bottom of an open mouth, like in the laughing clip
            if (o > 0.28f) {
                val tl = lm - o * 17f - tongueUp * 6f
                rf.set(-w * 0.34f, tl, w * 0.34f, lm + 10f)
                tongue.shader = LinearGradient(0f, tl, 0f, lm + 10f,
                    intArrayOf(0xFFF08A98.toInt(), 0xFFD25468.toInt(), 0xFFA23046.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                c.drawOval(rf, tongue)
                c.drawLine(0f, tl + 3f, 0f, tl + 3f + o * 9f, tongueLine)
            }
            // upper teeth follow the curve of the upper lip
            val n = 7
            val span = w * 0.86f
            val pitch = span / n
            val th = 3f + o * 12f
            for (i in 0 until n) {
                val x = (i - (n - 1) / 2f) * pitch
                val t = (x + w / 2f) / w
                val u = 1f - t
                val yTop = u * u * yc + 2f * u * t * (2f * um - yc) + t * t * yc
                val hh = th * (if (evil > 0.5f) eh[i] else 1f - 0.12f * abs(i - 3) / 3f)
                val ww = pitch * (if (evil > 0.5f) ew[i] else 0.92f)
                tooth.shader = LinearGradient(0f, yTop, 0f, yTop + hh,
                    intArrayOf(0xFFFFFFFF.toInt(), 0xFFEDE9DF.toInt(), 0xFFCFC9BC.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
                tp.reset()
                if (evil > 0.5f) {                           // pointy, crooked
                    val lean = el[i] * ww
                    tp.moveTo(x - ww / 2f, yTop - 1f); tp.lineTo(x + ww / 2f, yTop - 1f)
                    tp.lineTo(x + lean + ww * 0.12f, yTop + hh); tp.lineTo(x + lean - ww * 0.12f, yTop + hh); tp.close()
                    if (i == 4) { tp.reset() }               // a missing tooth
                } else {
                    rf.set(x - ww / 2f, yTop - 2f, x + ww / 2f, yTop + hh)
                    tp.addRoundRect(rf, ww * 0.3f, ww * 0.3f, Path.Direction.CW)
                }
                c.drawPath(tp, tooth)
                c.drawPath(tp, toothEdge)
            }
            // small lower teeth at the bottom when wide open
            if (o > 0.55f) {
                val m = 5
                for (i in 0 until m) {
                    val x = (i - (m - 1) / 2f) * pitch * 0.85f
                    val k = 1f - (2f * x / w) * (2f * x / w)
                    val yb = yc + (lm - yc) * k - 1f
                    val hh = 3f + (o - 0.55f) * 8f
                    rf.set(x - pitch * 0.34f, yb - hh, x + pitch * 0.34f, yb + 1f)
                    tooth.shader = null; tooth.color = 0xFFE8E4DA.toInt()
                    c.drawRoundRect(rf, 2f, 2f, tooth)
                }
            }
            c.restore()
        }
        // lips: a thick line when the mouth is closed, a soft outline when it is open
        tp.reset()
        tp.moveTo(-w / 2f, yc)
        tp.quadTo(0f, 2f * um - yc, w / 2f, yc)
        lipLine.alpha = (255 * (1f - o * 0.8f)).toInt()
        c.drawPath(tp, lipLine)
        lipLine.alpha = 255
        c.drawPath(path, lipEdge)
    }
}

/** Small things he uses: popcorn bag, popcorn bits and tears. */
internal class Props {
    private val red = fill(0xFFD2323A.toInt())
    private val cream = fill(0xFFFFF4DC.toInt())
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = line(0xFF8A1E24.toInt(), 2f)
    private val popA = fill(0xFFFFF6E0.toInt())
    private val popB = fill(0xFFFFE9A8.toInt())
    private val popS = fill(0x33B08040)
    private val tearP = fill(0xCC9ED8FF.toInt())
    private val tearH = fill(0xDDFFFFFF.toInt())
    private val tearLine = line(0x889ED8FF.toInt(), 4f)
    private val path = Path()
    private val clip = Path()
    private val rf = RectF()

    private class Bit(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, var r: Float)
    private val bits = ArrayList<Bit>()

    fun emit(x: Float, y: Float, vx: Float, vy: Float) {
        if (bits.size > 28) return
        bits.add(Bit(x, y, vx, vy, 1.4f + Random.nextFloat() * 0.6f, 4.5f + Random.nextFloat() * 3f))
    }

    fun update(dt: Float) {
        val it = bits.iterator()
        while (it.hasNext()) {
            val b = it.next()
            b.life -= dt; b.vy += 520f * dt; b.x += b.vx * dt; b.y += b.vy * dt
            if (b.life <= 0f) it.remove()
        }
    }

    fun drawBits(c: Canvas) {
        for (b in bits) {
            popA.alpha = (255 * min(1f, b.life * 2f)).toInt()
            c.drawCircle(b.x, b.y, b.r, popA)
            c.drawCircle(b.x + b.r * 0.35f, b.y - b.r * 0.2f, b.r * 0.55f, popB)
        }
        popA.alpha = 255
    }

    /** Striped popcorn bag; (x, y) is where the hand holds it. */
    fun drawBag(c: Canvas, x: Float, y: Float, tilt: Float, full: Boolean) {
        c.save()
        c.translate(x, y)
        c.rotate(tilt)
        val tw = 50f; val bw = 36f; val h = 58f
        path.reset()
        path.moveTo(-tw / 2f, -h * 0.62f); path.lineTo(tw / 2f, -h * 0.62f)
        path.lineTo(bw / 2f, h * 0.38f); path.lineTo(-bw / 2f, h * 0.38f); path.close()
        c.save()
        c.clipPath(path)
        c.drawRect(-tw, -h, tw, h, cream)
        for (i in -3..3 step 2) c.drawRect(i * 7f - 3.5f, -h, i * 7f + 3.5f, h, red)
        shade.shader = LinearGradient(-tw / 2f, 0f, tw / 2f, 0f,
            intArrayOf(0x44000000, 0x00000000, 0x30000000), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(-tw, -h, tw, h, shade)
        c.restore()
        c.drawPath(path, rim)
        if (full) {                                          // popcorn heaped on top
            val spots = floatArrayOf(-18f, -4f, -8f, -12f, 2f, -8f, 12f, -12f, 20f, -3f, -13f, -2f, 6f, 0f, 0f, -18f, 15f, -17f)
            var i = 0
            while (i < spots.size) {
                val px = spots[i]; val py = spots[i + 1] - h * 0.62f
                c.drawCircle(px, py + 1.5f, 8.5f, popS)
                c.drawCircle(px, py, 8.5f, popA)
                c.drawCircle(px + 3f, py - 2.5f, 4.2f, popB)
                i += 2
            }
        }
        c.restore()
    }

    /** Tear streams from under the goggle plus drops that fall away. sob: 0..1 pulse. */
    fun drawTears(c: Canvas, ecx: Float, ecy: Float, er: Float, t: Float, sob: Float) {
        for (side in intArrayOf(-1, 1)) {
            val x0 = ecx + side * er * 0.55f
            val y0 = ecy + er * 0.86f
            val len = 38f + 22f * sob
            tearLine.strokeWidth = 5f + 2f * sob
            c.drawLine(x0, y0, x0 + side * 4f, y0 + len, tearLine)
            for (i in 0 until 3) {
                val ph = (t * 1.7f + i / 3f + (if (side > 0) 0.18f else 0f)) % 1f
                val x = x0 + side * (4f + ph * 7f)
                val y = y0 + ph * (len + 26f)
                val r = 5.4f * (1f - 0.35f * ph)
                path.reset()
                path.moveTo(x, y - r * 1.9f)
                path.quadTo(x + r * 1.1f, y - r * 0.2f, x, y + r)
                path.quadTo(x - r * 1.1f, y - r * 0.2f, x, y - r * 1.9f)
                tearP.alpha = (220 * (1f - ph * 0.8f)).toInt()
                c.drawPath(path, tearP)
                c.drawCircle(x - r * 0.3f, y - r * 0.2f, r * 0.28f, tearH)
            }
            // big drops flung outward when he sobs
            if (sob > 0.55f) {
                for (j in 0 until 2) {
                    val a = (sob - 0.55f) * 2.2f
                    val x = x0 + side * (14f + j * 12f + a * 20f)
                    val y = y0 - 6f + j * 7f + a * 16f * a
                    c.drawCircle(x, y, 4.6f - j, tearP)
                }
            }
        }
        tearP.alpha = 204
    }
}
