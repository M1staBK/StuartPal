package com.stuartpal

import android.graphics.*
import kotlin.math.*
import kotlin.random.Random

/** Impact-broken glass: uneven spokes, broken rings between them, faint shards and a crushed centre. */
internal class GlassCracks {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val shard = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val path = Path()

    fun draw(c: Canvas, x: Float, y: Float, size: Float, seed: Int, alpha: Float) {
        val rnd = Random(seed)
        val spokes = 13
        val steps = 5
        val px = Array(spokes) { FloatArray(steps + 1) }
        val py = Array(spokes) { FloatArray(steps + 1) }
        for (i in 0 until spokes) {
            var a = (i + rnd.nextFloat() * 0.7f) * 2f * PI.toFloat() / spokes
            val reach = size * (0.45f + rnd.nextFloat() * rnd.nextFloat() * 1.2f)
            var r = 0f
            px[i][0] = x; py[i][0] = y
            for (j in 1..steps) {
                r += reach * (0.08f + 0.06f * j)
                a += (rnd.nextFloat() - 0.5f) * 0.22f
                px[i][j] = x + cos(a) * r
                py[i][j] = y + sin(a) * r
            }
        }
        fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, width: Float, a: Float) {
            line.strokeWidth = size * width
            line.alpha = (255 * a * alpha).toInt()
            c.drawLine(x1, y1, x2, y2, line)
        }
        for (i in 0 until spokes) {
            val k = (i + 1) % spokes
            // flat pieces catching the light
            for (j in 0 until 3) if (rnd.nextFloat() < 0.35f) {
                path.reset()
                path.moveTo(px[i][j], py[i][j]); path.lineTo(px[i][j + 1], py[i][j + 1])
                path.lineTo(px[k][j + 1], py[k][j + 1]); path.close()
                shard.alpha = ((14 + rnd.nextInt(46)) * alpha).toInt()
                c.drawPath(path, shard)
            }
            // spokes thin out as they travel
            for (j in 0 until steps) stroke(px[i][j], py[i][j], px[i][j + 1], py[i][j + 1], 0.016f - 0.0028f * j, 0.95f - 0.1f * j)
            // ring cracks: straight chords, many missing
            for (j in 1..3) if (rnd.nextFloat() < 0.75f - 0.15f * j) {
                val j2 = (j + rnd.nextInt(2)).coerceAtMost(steps)
                stroke(px[i][j], py[i][j], px[k][j2], py[k][j2], 0.006f, 0.75f)
            }
            // hairline branch
            val j = 2 + rnd.nextInt(2)
            val a = atan2(py[i][j] - y, px[i][j] - x) + if (rnd.nextBoolean()) 0.55f else -0.55f
            val len = size * (0.08f + 0.2f * rnd.nextFloat())
            stroke(px[i][j], py[i][j], px[i][j] + cos(a) * len, py[i][j] + sin(a) * len, 0.004f, 0.6f)
        }
        // powdered glass where the fist landed
        for (n in 0 until 70) {
            val a = rnd.nextFloat() * 6.2832f
            val r = rnd.nextFloat() * rnd.nextFloat() * size * 0.17f
            val b = a + 1f + rnd.nextFloat() * 1.5f
            val l = size * (0.012f + 0.04f * rnd.nextFloat())
            val sx = x + cos(a) * r
            val sy = y + sin(a) * r
            stroke(sx, sy, sx + cos(b) * l, sy + sin(b) * l, 0.006f, 0.4f + 0.6f * rnd.nextFloat())
        }
    }
}
