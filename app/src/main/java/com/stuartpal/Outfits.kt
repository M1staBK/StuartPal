package com.stuartpal

import android.graphics.*
import kotlin.math.*

/* Sprite units: head centre x 162, top of head y 25, goggle top about 50, mouth ends about 265. */

private fun solid(colour: Long) = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour.toInt() }
private fun lit(light: Long, dark: Long) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    shader = LinearGradient(50f, 0f, 280f, 0f, light.toInt(), dark.toInt(), Shader.TileMode.CLAMP)
}
private fun headX(psi: Float) = Spec.AXIS + 8f * sin(psi)

internal class Crown : Wearable {
    private val gold = lit(0xFFFFE27A, 0xFFC68A10)
    private val back = solid(0xFF9C6D0C)
    private val gem = solid(0xFFD8263C)
    private val path = Path()

    override fun draw(c: Canvas, psi: Float, headX: Float, headY: Float) {
        val cx = headX(psi)
        for (front in booleanArrayOf(false, true)) {
            if (front) {
                path.reset()
                path.moveTo(cx - 72f, 24f); path.lineTo(cx + 72f, 24f); path.lineTo(cx + 74f, 46f)
                path.quadTo(cx, 62f, cx - 74f, 46f); path.close()
                c.drawPath(path, gold)
            }
            for (i in 0 until 8) {
                val a = i * PI.toFloat() / 4f + psi
                if ((cos(a) >= 0f) != front) continue
                val x = cx + 66f * sin(a)
                val w = 7f + 14f * abs(cos(a))
                path.reset(); path.moveTo(x - w, 28f); path.lineTo(x, -16f); path.lineTo(x + w, 28f); path.close()
                c.drawPath(path, if (front) gold else back)
                c.drawCircle(x, -18f, 6f, if (front) gold else back)
                if (front && cos(a) > 0.3f) c.drawCircle(x, 41f, 7f * cos(a), gem)
            }
        }
    }
}

internal class ChefHat : Wearable {
    private val cloth = lit(0xFFFFFFFF, 0xFFC9C9D2)
    private val crease = solid(0x33505068).apply { style = Paint.Style.STROKE; strokeWidth = 3f; strokeCap = Paint.Cap.ROUND }
    private val path = Path()

    override fun draw(c: Canvas, psi: Float, headX: Float, headY: Float) {
        val cx = headX(psi)
        c.drawCircle(cx - 48f, -8f, 42f, cloth)
        c.drawCircle(cx + 48f, -8f, 42f, cloth)
        c.drawCircle(cx, -26f, 52f, cloth)
        path.reset()
        path.moveTo(cx - 66f, -6f); path.lineTo(cx + 66f, -6f); path.lineTo(cx + 74f, 42f)
        path.quadTo(cx, 60f, cx - 74f, 42f); path.close()
        c.drawPath(path, cloth)
        for (i in 0 until 12) {                                   // pleats turn with him
            val a = i * PI.toFloat() / 6f + psi
            if (cos(a) > 0.25f) c.drawLine(cx + 58f * sin(a), 4f, cx + 66f * sin(a), 38f + 8f * cos(a), crease)
        }
    }
}

internal class WizardHat : Wearable {
    private val felt = lit(0xFF7A55D6, 0xFF35206E)
    private val trim = lit(0xFFFFD75A, 0xFFB98512)
    private val path = Path()

    override fun draw(c: Canvas, psi: Float, headX: Float, headY: Float) {
        val cx = headX(psi)
        c.drawOval(cx - 116f, 26f, cx + 116f, 56f, felt)
        val tip = cx - 34f * cos(psi) - 30f * sin(psi)            // the point flops toward the back
        path.reset()
        path.moveTo(cx - 74f, 40f)
        path.quadTo(cx - 34f, -40f, tip, -108f)
        path.quadTo(cx + 34f, -60f, cx + 74f, 40f)
        path.quadTo(cx, 56f, cx - 74f, 40f); path.close()
        c.drawPath(path, felt)
        path.reset()
        path.moveTo(cx - 74f, 30f); path.quadTo(cx, 46f, cx + 74f, 30f); path.lineTo(cx + 74f, 42f)
        path.quadTo(cx, 58f, cx - 74f, 42f); path.close()
        c.drawPath(path, trim)
        for ((f, y) in listOf(0.2f to 2f, -0.7f to 14f, 1.9f to -10f, -2.3f to -4f, 3.1f to 10f)) {
            val a = f + psi
            if (cos(a) > 0.25f) star(c, cx + 44f * sin(a), y, 10f * cos(a), 10f)
        }
    }

    private fun star(c: Canvas, x: Float, y: Float, rx: Float, ry: Float) {
        path.reset()
        for (i in 0 until 10) {
            val a = i * PI.toFloat() / 5f
            val k = if (i % 2 == 0) 1f else 0.45f
            val px = x + rx * k * sin(a); val py = y - ry * k * cos(a)
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close(); c.drawPath(path, trim)
    }
}

internal class Headphones : Wearable {
    private val band = solid(0xFF2B2D38).apply { style = Paint.Style.STROKE; strokeWidth = 13f; strokeCap = Paint.Cap.ROUND }
    private val cup = lit(0xFFE8465A, 0xFF8E1426)
    private val pad = solid(0xFF23242D)
    private val path = Path()

    override fun draw(c: Canvas, psi: Float, headX: Float, headY: Float) {
        val left = Spec.AXIS + 116f * sin(psi - PI.toFloat() / 2f)
        val right = Spec.AXIS + 116f * sin(psi + PI.toFloat() / 2f)
        path.reset(); path.moveTo(left, 108f); path.cubicTo(left, -12f, right, -12f, right, 108f)
        c.drawPath(path, band)
        for (s in floatArrayOf(-1f, 1f)) {
            val a = psi + s * PI.toFloat() / 2f
            if (cos(a) < -0.3f) continue                          // that ear is round the back
            val x = Spec.AXIS + 118f * sin(a)
            val w = 13f + 21f * max(0f, cos(a))
            c.drawOval(x - w - 4f, 76f, x + w + 4f, 160f, pad)
            c.drawOval(x - w, 84f, x + w, 152f, cup)
        }
    }
}

internal class Scarf : Wearable {
    private val wool = lit(0xFFE8475B, 0xFF97172B)
    private val stripe = solid(0xFFF4F0E6).apply { style = Paint.Style.STROKE; strokeWidth = 7f }
    private val path = Path()

    private fun top(th: Float, psi: Float) = 270f + 12f * max(0f, cos(th - psi))

    override fun draw(c: Canvas, psi: Float, headX: Float, headY: Float) {
        val half = PI.toFloat() / 2f
        path.reset()
        for (i in 0..24) {
            val th = -half + i * half / 12f
            val x = Spec.AXIS + 120f * sin(th)
            if (i == 0) path.moveTo(x, top(th, psi)) else path.lineTo(x, top(th, psi))
        }
        for (i in 24 downTo 0) {
            val th = -half + i * half / 12f
            path.lineTo(Spec.AXIS + 120f * sin(th), top(th, psi) + 26f)
        }
        path.close()
        c.drawPath(path, wool)
        val a = 0.55f + psi                                       // the hanging end, sewn at one spot
        if (cos(a) > 0.2f) {
            val x = Spec.AXIS + 118f * sin(a)
            val w = 17f * cos(a)
            val y = top(a, psi) + 18f
            c.drawRoundRect(x - w, y, x + w, y + 66f, 6f, 6f, wool)
            for (dy in floatArrayOf(40f, 54f)) c.drawLine(x - w, y + dy, x + w, y + dy, stripe)
        }
    }
}
