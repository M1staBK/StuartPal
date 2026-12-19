package com.stuartpal

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val PI_R = Math.PI.toFloat()
private fun rad(d: Float) = d * PI_R / 180f
private fun deg(r: Float) = r * 180f / PI_R
private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t.coerceIn(0f, 1f)
private fun wrap180(a: Float): Float { var x = a; while (x > 180f) x -= 360f; while (x < -180f) x += 360f; return x }

/**
 * One arm (two bones, so the elbow bends) or one leg (rigid).
 * side = -1: the one on the picture's left, +1: picture's right.
 * Poses are either FK (lift + direction) or IK (hand goes to a point), blended smoothly.
 */
internal class Limb(val side: Float) {
    var e = 5f          // lift away from hanging straight down (degrees)
    var cl = 1f         // how much of that lift goes sideways ...
    var cf = 0f         // ... and how much forwards (turned into a screen angle using the yaw)
    var bend = 0f       // elbow bend (degrees)

    var ikWant = false
    var tx = 0f         // IK target (sprite coordinates)
    var ty = 0f
    var ikAmt = 0f

    var t1 = 0f; var t2 = 0f     // final screen rotations of the two bones
    var s1 = 1f; var s2 = 1f     // stretch (rubbery arms)
    var ex = 0f; var ey = 0f     // elbow position
    var hx = 0f; var hy = 0f     // hand position

    fun set(te: Float, tcl: Float, tcf: Float, k: Float, tb: Float = 0f) {
        e = mix(e, te, k); cl = mix(cl, tcl, k); cf = mix(cf, tcf, k); bend = mix(bend, tb, k)
    }

    fun reach(x: Float, y: Float) { ikWant = true; tx = x; ty = y }

    fun fkAngle(psi: Float): Float {
        val er = rad(e)
        val x = sin(er) * (side * cl * cos(psi) + cf * sin(psi))
        return deg(atan2(-x, cos(er)))
    }

    /** sx, sy: shoulder (or hip) position in sprite coordinates. */
    fun solve(sx: Float, sy: Float, psi: Float, dt: Float, l1: Float = Spec.L1, l2: Float = Spec.L2) {
        ikAmt = mix(ikAmt, if (ikWant) 1f else 0f, dt * 10f)
        val a1 = fkAngle(psi)
        val a2 = a1 + bend
        var f1 = a1; var f2 = a2
        var sc = 1f
        if (ikAmt > 0.002f) {
            var dx = tx - sx; var dy = ty - sy
            var d = hypot(dx, dy)
            val total = l1 + l2
            if (d > total) {
                sc = min(d / total, 1.5f)                       // rubbery: the arm stretches to reach
                val maxd = total * sc - 0.5f
                if (d > maxd) { dx *= maxd / d; dy *= maxd / d; d = maxd }
            }
            d = max(d, 1f)
            val L1 = l1 * sc; val L2 = l2 * sc
            val a = (L1 * L1 - L2 * L2 + d * d) / (2f * d)
            val h = sqrt(max(0f, L1 * L1 - a * a))
            val ux = dx / d; val uy = dy / d
            val px = -uy; val py = ux
            val c1x = sx + a * ux + h * px; val c1y = sy + a * uy + h * py
            val c2x = sx + a * ux - h * px; val c2y = sy + a * uy - h * py
            val s1c = c1y + 0.6f * (c1x - Spec.AXIS) * side
            val s2c = c2y + 0.6f * (c2x - Spec.AXIS) * side
            val ex0 = if (s1c >= s2c) c1x else c2x
            val ey0 = if (s1c >= s2c) c1y else c2y
            val i1 = deg(atan2(-(ex0 - sx), ey0 - sy))
            val i2 = deg(atan2(-(sx + dx - ex0), sy + dy - ey0))
            f1 = a1 + wrap180(i1 - a1) * ikAmt
            f2 = a2 + wrap180(i2 - a2) * ikAmt
        }
        t1 = f1; t2 = f2
        s1 = mix(1f, sc, ikAmt); s2 = s1
        ex = sx - sin(rad(t1)) * l1 * s1
        ey = sy + cos(rad(t1)) * l1 * s1
        hx = ex - sin(rad(t2)) * l2 * s2
        hy = ey + cos(rad(t2)) * l2 * s2
    }
}
