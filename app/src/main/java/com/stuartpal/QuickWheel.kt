package com.stuartpal

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Everything that can go in a slot of the quick wheel. "lock" is always there; the rest are chosen in the app. */
object QuickActions {
    const val MAX_SLOTS = 7
    const val DEFAULT = "dance,wave,sit,hide"
    val ALL = listOf(
        "dance" to "Dance", "wave" to "Wave", "sit" to "Sit", "walk" to "Walk", "hop" to "Hop",
        "yawn" to "Stretch", "banana" to "Banana", "tongue" to "Tongue", "cry" to "Cry",
        "tantrum" to "Tantrum", "couch" to "Couch", "drop" to "Drop in", "hide" to "Hide",
        "red" to "Red mode", "size" to "Size",
        "gaming" to "Gaming desk",
        "laugh" to "Laugh", "follow" to "Follow finger")

    fun chosen(saved: String?): List<String> =
        (saved ?: DEFAULT).split(',').filter { id -> ALL.any { it.first == id } }.take(MAX_SLOTS)

    fun label(id: String) = ALL.firstOrNull { it.first == id }?.second ?: id
}

/** One matching set of line icons, all drawn on a 24 x 24 grid with the same rounded stroke. */
object Icons {
    fun draw(c: Canvas, id: String, x: Float, y: Float, size: Float, color: Int) {
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(line).apply { style = Paint.Style.FILL }
        c.save()
        c.translate(x - size / 2f, y - size / 2f)
        c.scale(size / 24f, size / 24f)
        fun l(vararg p: Float) {
            val path = Path().apply { moveTo(p[0], p[1]); var i = 2; while (i < p.size) { lineTo(p[i], p[i + 1]); i += 2 } }
            c.drawPath(path, line)
        }
        when (id) {
            "lock", "unlock" -> {
                c.drawRoundRect(5f, 11f, 19f, 21f, 3f, 3f, line)
                if (id == "lock") { c.drawArc(8f, 3f, 16f, 11f, 180f, 180f, false, line); l(8f, 7f, 8f, 11f); l(16f, 7f, 16f, 11f) }
                else { c.drawArc(8f, 2f, 16f, 10f, 180f, 180f, false, line); l(8f, 6f, 8f, 11f) }
                c.drawCircle(12f, 16f, 1.4f, fill)
            }
            "dance" -> { c.drawCircle(7f, 18f, 3f, fill); c.drawCircle(17f, 16f, 3f, fill); l(10f, 18f, 10f, 6f, 20f, 4f, 20f, 16f) }
            "wave" -> { l(8f, 13f, 8f, 6f); l(11f, 12f, 11f, 4f); l(14f, 12f, 14f, 5f); l(17f, 13f, 17f, 8f)
                c.drawArc(5f, 9f, 17f, 21f, 0f, 180f, false, line); l(5f, 15f, 4f, 11f) }
            "sit" -> { l(7f, 3f, 7f, 13f, 17f, 13f); l(7f, 13f, 7f, 21f); l(17f, 13f, 17f, 21f) }
            "walk" -> { c.drawCircle(13f, 4f, 2f, fill); l(13f, 8f, 11f, 14f, 8f, 21f); l(11f, 14f, 15f, 17f, 16f, 21f); l(8f, 11f, 13f, 8f, 17f, 12f) }
            "hop" -> { l(12f, 16f, 12f, 4f); l(7f, 9f, 12f, 4f, 17f, 9f); l(5f, 20f, 19f, 20f) }
            "yawn" -> { val p = Path().apply { moveTo(20f, 14f); cubicTo(14f, 17f, 7f, 10f, 10f, 3f); cubicTo(1f, 5f, 1f, 21f, 12f, 21f); cubicTo(16f, 21f, 19f, 18f, 20f, 14f) }; c.drawPath(p, line) }
            "banana" -> { val p = Path().apply { moveTo(4f, 15f); cubicTo(9f, 17f, 15f, 14f, 17f, 5f); cubicTo(24f, 14f, 15f, 24f, 4f, 15f) }; c.drawPath(p, line); l(17f, 5f, 16f, 3f) }
            "tongue" -> { c.drawCircle(12f, 12f, 9f, line); l(7f, 13f, 17f, 13f); c.drawArc(9f, 9f, 15f, 19f, 0f, 180f, false, line) }
            "cry" -> { val p = Path().apply { moveTo(12f, 3f); cubicTo(16f, 9f, 19f, 12f, 19f, 15f); cubicTo(19f, 23f, 5f, 23f, 5f, 15f); cubicTo(5f, 12f, 8f, 9f, 12f, 3f) }; c.drawPath(p, line) }
            "tantrum" -> l(13f, 2f, 5f, 14f, 11f, 14f, 10f, 22f, 19f, 10f, 13f, 10f, 13f, 2f)
            "couch" -> { l(5f, 11f, 5f, 6f, 19f, 6f, 19f, 11f); l(2f, 11f, 5f, 11f, 5f, 15f, 19f, 15f, 19f, 11f, 22f, 11f, 22f, 18f, 2f, 18f, 2f, 11f); l(5f, 18f, 5f, 21f); l(19f, 18f, 19f, 21f) }
            "drop" -> { l(12f, 3f, 12f, 15f); l(7f, 10f, 12f, 15f, 17f, 10f); l(5f, 20f, 19f, 20f) }
            "red" -> { c.drawCircle(12f, 12f, 8f, Paint(fill).apply { this.color = Color.parseColor("#E53935") }); l(12f, 1f, 12f, 3f); l(4f, 4f, 6f, 6f); l(20f, 4f, 18f, 6f) }
            "size" -> { l(5f, 19f, 19f, 5f); l(11f, 5f, 19f, 5f, 19f, 13f); l(5f, 11f, 5f, 19f, 13f, 19f) }
            "run" -> { c.drawCircle(15f, 4f, 2f, fill); l(14f, 8f, 11f, 13f, 15f, 16f, 13f, 21f); l(11f, 13f, 7f, 18f, 3f, 18f); l(9f, 9f, 14f, 8f, 17f, 12f, 21f, 11f); l(2f, 8f, 5f, 8f); l(2f, 12f, 6f, 12f) }
            "visit" -> { l(12f, 22f, 6f, 13f); l(12f, 22f, 18f, 13f); c.drawArc(5f, 3f, 19f, 17f, 140f, 260f, false, line); c.drawCircle(12f, 10f, 2.5f, line) }
            "look" -> { c.drawCircle(10f, 10f, 7f, line); l(15f, 15f, 21f, 21f) }
            "bonk" -> l(12f, 2f, 14f, 8f, 20f, 5f, 17f, 11f, 22f, 14f, 16f, 15f, 17f, 21f, 12f, 17f, 7f, 21f, 8f, 15f, 2f, 14f, 7f, 11f, 4f, 5f, 10f, 8f, 12f, 2f)
            "fall" -> { c.drawCircle(6f, 17f, 2.5f, fill); l(9f, 18f, 15f, 17f, 21f, 20f); l(12f, 17f, 14f, 12f); l(5f, 7f, 8f, 10f); l(11f, 4f, 11f, 8f); l(18f, 6f, 16f, 9f) }
            "santa" -> { l(4f, 17f, 9f, 7f, 14f, 5f, 19f, 9f); l(14f, 9f, 16f, 17f); c.drawRoundRect(3f, 17f, 18f, 21f, 2f, 2f, line); c.drawCircle(19.5f, 11f, 2.2f, fill) }
            "gaming" -> { c.drawRoundRect(3f, 4f, 21f, 15f, 2f, 2f, line); l(2f, 19f, 22f, 19f); l(5f, 19f, 5f, 23f); l(19f, 19f, 19f, 23f); l(12f, 15f, 12f, 19f) }
            "laugh" -> { c.drawCircle(12f, 12f, 10f, line); l(7f, 9f, 9f, 8f, 11f, 10f); l(13f, 10f, 15f, 8f, 17f, 9f); c.drawArc(7f, 9f, 17f, 19f, 0f, 180f, true, fill) }
            "follow" -> { l(9f, 12f, 9f, 3f); l(9f, 3f, 12f, 3f, 12f, 11f, 18f, 13f, 17f, 21f, 9f, 21f, 4f, 14f, 6f, 13f, 9f, 16f, 9f, 12f) }
            "suit" -> { l(8f, 3f, 3f, 7f, 3f, 21f, 21f, 21f, 21f, 7f, 16f, 3f); l(8f, 3f, 12f, 14f, 16f, 3f); l(9f, 6f, 15f, 10f, 15f, 6f, 9f, 10f, 9f, 6f) }
            "party" -> { l(12f, 4f, 5f, 21f, 19f, 21f, 12f, 4f); l(9f, 12f, 15f, 14f); l(7f, 17f, 16f, 19f); c.drawCircle(12f, 3f, 2f, fill) }
            "chef" -> { l(7f, 13f, 7f, 21f, 17f, 21f, 17f, 13f); c.drawCircle(7f, 9f, 4f, line); c.drawCircle(12f, 7f, 4.5f, line); c.drawCircle(17f, 9f, 4f, line) }
            "wizard" -> { l(2f, 20f, 22f, 20f); l(6f, 20f, 13f, 3f, 18f, 20f); c.drawCircle(12f, 14f, 1.5f, fill) }
            in Wardrobe.CLOTHES.keys -> l(8f, 4f, 3f, 8f, 6f, 12f, 8f, 11f, 8f, 21f, 16f, 21f, 16f, 11f, 18f, 12f, 21f, 8f, 16f, 4f, 12f, 7f, 8f, 4f)
            "chain" -> { c.drawArc(5f, -4f, 19f, 16f, 0f, 180f, false, line); c.drawCircle(12f, 19f, 3f, line) }
            "cape" -> l(8f, 4f, 4f, 21f, 12f, 17f, 20f, 21f, 16f, 4f, 8f, 4f)
            "shades" -> { c.drawCircle(7f, 13f, 4f, fill); c.drawCircle(17f, 13f, 4f, fill); l(2f, 10f, 22f, 10f) }
            "hide" -> { val p = Path().apply { moveTo(3f, 12f); cubicTo(7f, 5f, 17f, 5f, 21f, 12f); cubicTo(17f, 19f, 7f, 19f, 3f, 12f) }; c.drawPath(p, line); c.drawCircle(12f, 12f, 3f, line); l(4f, 20f, 20f, 4f) }
        }
        c.restore()
    }
}

/** An [Icons] icon as a drawable, so the app's buttons use exactly the same set as the wheel. */
class IconDrawable(private val id: String, private val color: Int, private val px: Int) : Drawable() {
    override fun draw(canvas: Canvas) = Icons.draw(canvas, id, bounds.exactCenterX(), bounds.exactCenterY(), px.toFloat(), color)
    override fun getIntrinsicWidth() = px
    override fun getIntrinsicHeight() = px
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** The wheel itself: a full-screen layer with pearl bubbles in a ring around him. Tap one, or tap elsewhere to close. */
class WheelView(
    context: Context,
    private val atX: Float,
    private val atY: Float,
    private val slots: List<String>,
    private val pick: (String?) -> Unit
) : View(context) {
    private val d = resources.displayMetrics.density
    private val bubble = 30f * d
    private val ring = 96f * d
    private val born = System.currentTimeMillis()
    private val font = resources.getFont(R.font.fredoka)
    private val spot = IntArray(2)

    /** Middle of the wheel, pushed in from the screen edges so every bubble stays reachable. */
    private fun middle(): Pair<Float, Float> {
        getLocationOnScreen(spot)
        val m = ring + bubble + 14f * d
        val x = (atX - spot[0]).coerceIn(min(m, width / 2f), maxOf(width - m, width / 2f))
        val y = (atY - spot[1]).coerceIn(min(m, height / 2f), maxOf(height - m, height / 2f))
        return Pair(x, y)
    }

    private fun place(i: Int, grow: Float): Pair<Float, Float> {
        val (mx, my) = middle()
        val a = -Math.PI / 2 + i * 2 * Math.PI / slots.size
        return Pair(mx + (cos(a) * ring * grow).toFloat(), my + (sin(a) * ring * grow).toFloat())
    }

    override fun onDraw(c: Canvas) {
        val t = ((System.currentTimeMillis() - born) / 180f).coerceIn(0f, 1f)
        val grow = 1f - (1f - t) * (1f - t) * (1f - t)
        c.drawColor(Color.argb((40 * grow).toInt(), 23, 38, 77))
        val face = Paint(Paint.ANTI_ALIAS_FLAG)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = Color.parseColor("#D6E2FA") }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font; textSize = 11f * d; textAlign = Paint.Align.CENTER; color = Color.parseColor("#17264D")
        }
        slots.forEachIndexed { i, id ->
            val (x, y) = place(i, grow)
            val r = bubble * (0.5f + 0.5f * grow)
            val locked = id == "unlock"
            face.shader = RadialGradient(x - r * 0.4f, y - r * 0.5f, r * 2f,
                if (locked) Color.parseColor("#3B6CF6") else Color.WHITE,
                if (locked) Color.parseColor("#2557EB") else Color.parseColor("#E3EBFC"), Shader.TileMode.CLAMP)
            face.setShadowLayer(8f * d, 0f, 3f * d, Color.argb(70, 37, 87, 235))
            c.drawCircle(x, y, r, face)
            c.drawCircle(x, y, r, edge)
            val ink = if (locked) Color.WHITE else Color.parseColor("#2557EB")
            Icons.draw(c, id, x, y - 6f * d, 22f * d, ink)
            text.color = if (locked) Color.WHITE else Color.parseColor("#17264D")
            val name = when (id) { "lock" -> "Lock"; "unlock" -> "Unlock"; else -> QuickActions.label(id) }
            c.drawText(name, x, y + 17f * d, text)
        }
        if (t < 1f) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val hit = slots.indices.firstOrNull { val (x, y) = place(it, 1f); hypot(e.x - x, e.y - y) <= bubble * 1.15f }
            pick(hit?.let { slots[it] })
        }
        return true
    }
}
