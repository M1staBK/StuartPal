package com.stuartpal

import android.graphics.*

/**
 * Doorbell-camera view of him coming up to the screen. The whole of him is transformed as one piece, anchored at
 * his eyes, so head, arms and legs can never drift apart, and nothing is redrawn into a bitmap first.
 */
internal class WalkUp {
    private val fade = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private var fadeHeight = 0f

    /** near: 0 = where he stood, 1 = at the screen. sway (degrees) and hop (pixels) are the waddle of each step. */
    fun draw(c: Canvas, faceX: Float, faceY: Float, body: Float, near: Float, sway: Float, hop: Float, scene: (Canvas) -> Unit) {
        val w = c.width.toFloat()
        val h = c.height.toFloat()
        val grow = 1f + 1.3f * near
        c.saveLayer(0f, 0f, w, h, null)
        c.save()
        c.translate(faceX, faceY + near * body * 0.2f - hop)
        c.rotate(sway, 0f, body * 0.7f * grow)                 // rocks from the feet
        c.scale(grow * (1f + 0.06f * near), grow)              // a little wide, like a doorbell lens
        c.translate(-faceX, -faceY)
        scene(c)
        c.restore()
        // feet fade out below the camera once he is close
        if (near > 0.05f) {
            if (fadeHeight != h) {
                fadeHeight = h
                fade.shader = LinearGradient(0f, h * 0.8f, 0f, h, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, 0f, w, h, fade)
        }
        c.restore()
    }
}
