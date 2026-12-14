package com.stuartpal

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private const val PI_F = Math.PI.toFloat()
private fun wrapPi(a: Float): Float {
    var x = a
    while (x > PI_F) x -= 2 * PI_F
    while (x < -PI_F) x += 2 * PI_F
    return x
}
private fun approach(v: Float, target: Float, step: Float) =
    if (v < target) min(v + step, target) else max(v - step, target)
private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t.coerceIn(0f, 1f)
private fun rnd(a: Float, b: Float) = a + Random.nextFloat() * (b - a)

/**
 * The whole buddy lives in this view. The overlay WINDOW is small (body + a "touch ring"),
 * and the simulation moves that window around the screen every frame.
 * Anything you touch inside the ring but outside his body makes him run to your finger.
 */
class CompanionView(ctx: Context, sizeDp: Float, ringDp: Float = 38f) : View(ctx) {

    interface Host { fun moveTo(x: Int, y: Int) }
    var host: Host? = null

    enum class S { IDLE, WALK, RUN, WAVE, LOOK, SIT, SLEEP, WAKE, DRAGGED, FLY, FALLEN, GETUP, FOLLOW }
    enum class Mood { HAPPY, CURIOUS, SCARED, DIZZY, SLEEPY, ANGRY, OUCH }
    private enum class T { NONE, PENDING, DRAG, FOLLOW }

    // ---- size / units ------------------------------------------------------------------
    private val d = ctx.resources.displayMetrics.density
    private val bodyH = sizeDp * d
    private val ring = ringDp * d
    val winSize = (bodyH + ring * 2).toInt()
    private val halfH = bodyH * 0.5f
    private val halfW = bodyH * 0.33f
    private val k = bodyH / 100f           // sprite is designed in a 100-unit tall box
    private val G = 2600f * d              // gravity (px/s^2), a bit cartoony

    // ---- world -------------------------------------------------------------------------
    private var screenW = 1080
    private var screenH = 2400
    private var floorY = 2300f
    private var placed = false

    // ---- simulation state ----------------------------------------------------------------
    private var cx = 0f
    private var cy = 0f
    private var vx = 0f
    private var vy = 0f
    private var angle = 0f
    private var av = 0f
    private var facing = 1
    private var state = S.FLY
    private var stateT = 0f
    private var mood = Mood.SCARED
    private var t = 0f
    private var grounded = false
    private var squash = 0f
    private var squashV = 0f

    // behaviour
    private var roaming = true
    private var brainT = 1f
    private var sitDur = 4f
    private var fallDur = 1.2f
    private var fallSide = 1
    private var forceFall = false
    private var bigFall = false
    private var greet = true
    private var annoy = 0f

    // touch
    private var touch = T.NONE
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var fingerX = 0f
    private var fingerY = 0f
    private var fvx = 0f
    private var fvy = 0f
    private var prevFvx = 0f
    private var lastEvT = 0L
    private var lastMoveMs = 0L
    private var followActive = false
    private var followVx = 0f
    private var lastJumpT = -10f

    // held-by-the-head pendulum
    private var th = 0f
    private var thv = 0f
    private var pendL = bodyH * 0.36f

    // pose / face
    private var phase = 0f
    private var legL = 0f
    private var legR = 0f
    private var armA = 0.3f
    private var armB = 0.3f
    private var lookX = 0f
    private var lookY = 0f
    private var lookTx = 0f
    private var lookTy = 0f
    private var lookT = 0f
    private var blinkT = 3f
    private var blinkLeft = 0f
    private var eyeOpen = 1f

    private var lastX = Int.MIN_VALUE
    private var lastY = Int.MIN_VALUE
    private var running = false
    private var lastNs = 0L
    private val handler = Handler(Looper.getMainLooper())

    // ---- public control -----------------------------------------------------------------
    fun setBounds(w: Int, h: Int, floor: Float) {
        screenW = w; screenH = h; floorY = floor
        if (!placed) {
            placed = true
            cx = w * 0.5f; cy = -bodyH; vx = 0f; vy = 0f
            greet = true
            setState(S.FLY)
        } else {
            cx = cx.coerceIn(halfH, max(halfH, w - halfH))
            if (cy + halfH > floor) cy = floor - halfH
        }
    }

    fun setRoaming(r: Boolean) {
        if (roaming == r) return
        roaming = r
        if (r && state == S.SIT) sitDur = min(sitDur, stateT + 0.6f)
    }

    fun start() {
        if (running) return
        running = true
        lastNs = System.nanoTime()
        Choreographer.getInstance().postFrameCallback(cb)
    }

    fun pause() {
        running = false
        handler.removeCallbacksAndMessages(null)
        Choreographer.getInstance().removeFrameCallback(cb)
    }

    override fun onDetachedFromWindow() {
        pause()
        super.onDetachedFromWindow()
    }

    private val cb = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            val now = System.nanoTime()
            val dt = min(0.05f, (now - lastNs) / 1e9f)
            lastNs = now
            step(dt)
            if (state == S.SLEEP && touch == T.NONE) {
                // sleeping = low frame rate, saves battery
                handler.postDelayed({
                    if (running) Choreographer.getInstance().postFrameCallback(this)
                }, 70)
            } else {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    // ---- simulation ---------------------------------------------------------------------
    private fun contactOffset() = halfH * abs(cos(angle)) + halfW * abs(sin(angle))

    private fun effMood(): Mood =
        if (state == S.DRAGGED && stateT > 3.5f) Mood.ANGRY else mood

    private fun step(dt: Float) {
        t += dt; stateT += dt
        annoy = max(0f, annoy - dt * 0.12f)
        squashV += (-squash * 420f - squashV * 16f) * dt
        squash += squashV * dt
        if (state == S.DRAGGED) dragStep(dt) else freeStep(dt)
        brain(dt)
        animate(dt)
        pushWindow()
        invalidate()
    }

    private fun freeStep(dt: Float) {
        val walking = state == S.WALK || state == S.RUN || state == S.FOLLOW
        if (grounded) {
            val target = when (state) {
                S.WALK -> facing * 70f * d
                S.RUN -> facing * 200f * d
                S.FOLLOW -> followVx
                else -> 0f
            }
            vx = approach(vx, target, (if (walking) 1800f else 2400f) * d * dt)
        } else {
            vx *= (1f - 0.25f * dt)
        }
        vy += G * dt
        cx += vx * dt
        cy += vy * dt

        if (state == S.FLY) {
            angle += av * dt
            av *= (1f - 0.3f * dt)
        } else {
            val ta = when (state) {
                S.FALLEN -> fallSide * PI_F / 2f
                S.RUN -> facing * 0.18f
                S.FOLLOW -> facing * 0.10f
                S.SLEEP -> facing * 0.12f
                else -> 0f
            }
            av += (wrapPi(ta - angle) * 110f - av * 15f) * dt
            angle += av * dt
        }

        // floor
        val c = contactOffset()
        if (cy + c > floorY) {
            cy = floorY - c
            if (vy > 0f) {
                val imp = vy
                land(imp)
                vy = if (imp > 450f * d) -imp * 0.3f else 0f
            }
        }
        // walls + ceiling
        val wx = halfW * abs(cos(angle)) + halfH * abs(sin(angle))
        if (cx < wx) {
            cx = wx; vx = abs(vx) * 0.4f
            if (state == S.WALK || state == S.RUN) facing = 1
        }
        if (cx > screenW - wx) {
            cx = screenW - wx; vx = -abs(vx) * 0.4f
            if (state == S.WALK || state == S.RUN) facing = -1
        }
        if (cy < halfH) { cy = halfH; vy = abs(vy) * 0.3f }

        grounded = cy + contactOffset() >= floorY - 2f
    }

    /** Held by the head with a finger: a real pendulum, plus him wriggling to get free. */
    private fun dragStep(dt: Float) {
        if (SystemClock.uptimeMillis() - lastMoveMs > 60) {
            val f = max(0f, 1f - 8f * dt)
            fvx *= f; fvy *= f
        }
        val ax = ((fvx - prevFvx) / max(dt, 0.001f)).coerceIn(-9000f * d, 9000f * d)
        prevFvx = fvx
        val len = pendL * (1f + 0.14f * sin(t * 17f))            // kicks / stretches
        val amp = 26f + 14f * min(stateT / 3f, 1f)               // struggles harder over time
        val struggle = amp * sin(t * 21f + 1.7f * sin(t * 3.3f))
        val acc = (-G * sin(th) - ax * cos(th)) / len - 3.5f * thv + struggle
        thv += acc * dt
        th += thv * dt
        if (th > 1.5f) { th = 1.5f; thv = -abs(thv) * 0.3f }
        if (th < -1.5f) { th = -1.5f; thv = abs(thv) * 0.3f }
        cx = fingerX + len * sin(th)
        cy = fingerY + len * cos(th)
        angle = -th
        av = -thv
        val c = contactOffset()
        if (cy + c > floorY) cy = floorY - c
        grounded = false
    }

    private fun land(imp: Float) {
        if (imp < 120f * d) return
        squash = -min(0.32f, imp / (5200f * d))
        squashV = 0f
        if (state == S.FLY) {
            val tilt = abs(wrapPi(angle))
            when {
                forceFall || imp > 1500f * d || tilt > 1.15f -> fall(imp > 1900f * d)
                greet -> { greet = false; setState(S.WAVE); brainT = 1.8f }
                else -> setState(S.IDLE)
            }
        }
    }

    private fun fall(big: Boolean) {
        forceFall = false
        bigFall = big
        fallSide = if (wrapPi(angle) >= 0f) 1 else -1
        fallDur = if (big) rnd(1.8f, 2.4f) else rnd(1.0f, 1.5f)
        setState(S.FALLEN)
    }

    private fun knock() {                       // a tap: he gets bonked and tumbles over
        annoy += 1f
        forceFall = true
        val dir = if (Random.nextBoolean()) 1 else -1
        vx = dir * 140f * d
        vy = -650f * d
        av = dir * 5f
        grounded = false
        setState(S.FLY)
    }

    private fun startDrag() {
        touch = T.DRAG
        val dx = cx - fingerX
        val dy = cy - fingerY
        pendL = hypot(dx, dy).coerceIn(bodyH * 0.18f, bodyH * 0.4f)
        th = atan2(dx, max(dy, pendL * 0.6f)).coerceIn(-1.2f, 1.2f)
        thv = 0f
        prevFvx = fvx
        setState(S.DRAGGED)
    }

    private fun release() {                     // throw with the finger's velocity
        vx = (fvx + pendL * thv * cos(th)).coerceIn(-3500f * d, 3500f * d)
        vy = (fvy - pendL * thv * sin(th)).coerceIn(-3500f * d, 3500f * d)
        av = (-thv).coerceIn(-14f, 14f)
        setState(S.FLY)
    }

    private fun setState(s: S) {
        state = s; stateT = 0f; brainT = 0.4f
        if (s != S.FOLLOW) followVx = 0f
        mood = when (s) {
            S.IDLE -> if (Random.nextBoolean()) Mood.HAPPY else Mood.CURIOUS
            S.WALK, S.RUN, S.WAVE, S.FOLLOW -> Mood.HAPPY
            S.LOOK -> Mood.CURIOUS
            S.SIT -> if (roaming) Mood.CURIOUS else Mood.SLEEPY
            S.SLEEP, S.WAKE -> Mood.SLEEPY
            S.DRAGGED, S.FLY -> Mood.SCARED
            S.FALLEN -> if (bigFall) Mood.DIZZY else Mood.OUCH
            S.GETUP -> if (annoy >= 3f) Mood.ANGRY else Mood.CURIOUS
        }
    }

    // ---- behaviour ------------------------------------------------------------------------
    private fun brain(dt: Float) {
        if (touch == T.PENDING && SystemClock.uptimeMillis() - downTime > 260) startDrag()
        when (state) {
            S.DRAGGED, S.FLY -> {}
            S.FALLEN -> if (stateT > fallDur) setState(S.GETUP)
            S.GETUP -> if (stateT > 0.8f) setState(if (followActive) S.FOLLOW else S.IDLE)
            S.WAKE -> if (stateT > 1.6f) setState(if (followActive) S.FOLLOW else S.IDLE)
            S.SLEEP -> if (roaming || followActive) setState(S.WAKE)
            S.SIT -> when {
                followActive -> setState(S.FOLLOW)
                roaming -> if (stateT > sitDur) setState(S.IDLE)
                else -> if (stateT > 7f) setState(S.SLEEP)
            }
            S.FOLLOW -> followBrain()
            else -> { // IDLE, WALK, RUN, WAVE, LOOK
                when {
                    followActive -> setState(S.FOLLOW)
                    !roaming -> setState(S.SIT)          // you opened another app: sit down
                    else -> {
                        brainT -= dt
                        if (brainT <= 0f) pickAction()
                    }
                }
            }
        }
    }

    private fun pickAction() {
        val r = Random.nextFloat()
        when {
            r < 0.30f -> { facing = if (Random.nextBoolean()) 1 else -1; setState(S.WALK); brainT = rnd(1.5f, 4f) }
            r < 0.42f -> { facing = if (Random.nextBoolean()) 1 else -1; setState(S.RUN); brainT = rnd(1f, 2.2f) }
            r < 0.52f -> { if (grounded) { vy = -950f * d; squash = 0.18f }; brainT = 1.2f }
            r < 0.64f -> { setState(S.WAVE); brainT = 1.6f }
            r < 0.78f -> { setState(S.LOOK); brainT = rnd(1.5f, 3f) }
            r < 0.88f -> { setState(S.SIT); sitDur = rnd(3f, 7f) }
            else -> { setState(S.IDLE); brainT = rnd(1f, 2.5f) }
        }
    }

    private fun followBrain() {
        if (!followActive) { setState(S.IDLE); mood = Mood.HAPPY; return }
        val dx = fingerX - cx
        val dy = fingerY - cy
        val adx = abs(dx)
        if (adx > halfW * 0.5f) facing = if (dx > 0) 1 else -1
        val dir = if (dx > 0) 1f else -1f
        followVx = if (adx < halfW * 0.9f) 0f else dir * min(230f * d, 50f * d + adx * 5f)
        if (grounded && dy < -bodyH * 0.9f && t - lastJumpT > 0.8f) {   // finger is up high: jump
            val h = min(-dy, 260f * d)
            vy = -sqrt(2f * G * h)
            squash = 0.15f
            lastJumpT = t
        }
    }

    private fun animate(dt: Float) {
        val speed = abs(vx)
        val moving = grounded && speed > 12f * d
        if (moving) phase += dt * (6f + speed / (22f * d))

        var tl = 0f; var tr = 0f
        var ta = 0.3f + sin(t * 2f) * 0.04f
        var tb = ta
        when {
            state == S.DRAGGED -> {
                tl = sin(t * 22f) * 7f; tr = sin(t * 22f + 2.4f) * 7f
                ta = 2.5f + sin(t * 26f) * 0.5f; tb = 2.5f + sin(t * 26f + 1.8f) * 0.5f
            }
            !grounded -> {
                tl = 3f; tr = 3f
                ta = 2.1f + sin(t * 14f) * 0.4f; tb = 2.1f + sin(t * 14f + 1f) * 0.4f
            }
            state == S.FALLEN -> { ta = 0.5f; tb = 0.5f }
            state == S.GETUP -> { ta = 1.0f + sin(t * 12f) * 0.3f; tb = ta }
            state == S.WAVE -> { ta = 2.7f + sin(t * 14f) * 0.45f; tb = 0.25f }
            state == S.WAKE -> { ta = 2.8f; tb = 2.8f }
            state == S.SLEEP -> { ta = 0.15f; tb = 0.15f }
            state == S.SIT -> { ta = 0.5f; tb = 0.5f }
            moving -> {
                val sw = sin(phase) * (if (speed > 120f * d) 1.0f else 0.6f)
                ta = 0.35f + sw; tb = 0.35f - sw
                tl = max(0f, sin(phase)) * 7f; tr = max(0f, -sin(phase)) * 7f
            }
        }
        legL = lerp(legL, tl, dt * 25f); legR = lerp(legR, tr, dt * 25f)
        armA = lerp(armA, ta, dt * 14f); armB = lerp(armB, tb, dt * 14f)

        // eyes: look at the finger, otherwise wander
        if (followActive || state == S.DRAGGED) {
            lookTx = ((fingerX - cx) / (bodyH * 0.8f)).coerceIn(-1f, 1f)
            lookTy = ((fingerY - cy) / (bodyH * 0.8f)).coerceIn(-1f, 1f)
        } else if (moving) {
            lookTx = facing * 0.7f; lookTy = 0f
        } else {
            lookT -= dt
            if (lookT <= 0f) { lookT = rnd(0.8f, 2.5f); lookTx = rnd(-1f, 1f); lookTy = rnd(-0.5f, 0.5f) }
        }
        lookX = lerp(lookX, lookTx, dt * 10f)
        lookY = lerp(lookY, lookTy, dt * 10f)

        blinkT -= dt
        if (blinkT <= 0f) { blinkLeft = 0.13f; blinkT = rnd(2f, 5f) }
        if (blinkLeft > 0f) blinkLeft -= dt
        val base = when (effMood()) {
            Mood.HAPPY, Mood.CURIOUS, Mood.SCARED, Mood.DIZZY -> 1f
            Mood.ANGRY -> 0.8f
            Mood.SLEEPY -> if (state == S.SLEEP) 0f else 0.45f
            Mood.OUCH -> 0f
        }
        eyeOpen = lerp(eyeOpen, if (blinkLeft > 0f) 0f else base, dt * 22f)
    }

    private fun pushWindow() {
        val x = (cx - winSize / 2f).toInt()
        val y = (cy - winSize / 2f).toInt()
        if (x != lastX || y != lastY) {
            lastX = x; lastY = y
            host?.moveTo(x, y)
        }
    }

    // ---- touch ------------------------------------------------------------------------------
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val rx = e.rawX
        val ry = e.rawY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = rx; downY = ry
                downTime = SystemClock.uptimeMillis()
                fingerX = rx; fingerY = ry
                fvx = 0f; fvy = 0f; prevFvx = 0f
                lastEvT = e.eventTime
                val ex = (rx - cx) / (halfW * 1.5f)
                val ey = (ry - cy) / (halfH * 1.15f)
                if (ex * ex + ey * ey <= 1f) {
                    touch = T.PENDING                    // on his body: tap or drag
                } else {
                    touch = T.FOLLOW                     // in the ring: he runs to your finger
                    followActive = true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dtE = (e.eventTime - lastEvT) / 1000f
                if (dtE > 0.001f) {
                    fvx = lerp(fvx, (rx - fingerX) / dtE, 0.4f)
                    fvy = lerp(fvy, (ry - fingerY) / dtE, 0.4f)
                }
                lastEvT = e.eventTime
                lastMoveMs = SystemClock.uptimeMillis()
                fingerX = rx; fingerY = ry
                if (touch == T.PENDING && hypot(rx - downX, ry - downY) > 8f * d) startDrag()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                when (touch) {
                    T.PENDING -> if (e.actionMasked == MotionEvent.ACTION_UP) knock()
                    T.DRAG -> release()
                    else -> {}
                }
                followActive = false
                touch = T.NONE
            }
        }
        return true
    }

    // ---- drawing ----------------------------------------------------------------------------
    private fun paint(col: Int, style: Paint.Style = Paint.Style.FILL, w: Float = 0f) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = col; this.style = style; strokeWidth = w
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }

    private val pYellow = paint(0xFFFFD83B.toInt())
    private val pYellowO = paint(0xFFD6A300.toInt(), Paint.Style.STROKE, 1.6f)
    private val pDenim = paint(0xFF3F6FB8.toInt())
    private val pDenimD = paint(0xFF2E5496.toInt())
    private val pBlack = paint(0xFF1E1E22.toInt())
    private val pBlackS = paint(0xFF1E1E22.toInt(), Paint.Style.STROKE, 2.2f)
    private val pHair = paint(0xFF1E1E22.toInt(), Paint.Style.STROKE, 1.6f)
    private val pGray = paint(0xFFB9BCC4.toInt())
    private val pGrayD = paint(0xFF55575E.toInt())
    private val pRim = paint(0xFF55575E.toInt(), Paint.Style.STROKE, 1.2f)
    private val pWhite = paint(0xFFFFFFFF.toInt())
    private val pBrown = paint(0xFF6A3E1C.toInt())
    private val pMouth = paint(0xFF5A1D1D.toInt())
    private val pArmO = paint(0xFFD6A300.toInt(), Paint.Style.STROKE, 10f)
    private val pArm = paint(0xFFFFD83B.toInt(), Paint.Style.STROKE, 8f)
    private val pStar = paint(0xFFFFF176.toInt())
    private val pText = paint(0xFFFFFFFF.toInt()).apply {
        textAlign = Paint.Align.CENTER; isFakeBoldText = true
        setShadowLayer(3f, 0f, 0f, 0xFF000000.toInt())
    }
    private val bodyPath = Path().apply {
        addRoundRect(RectF(-25f, -42f, 25f, 36f), 25f, 25f, Path.Direction.CW)
    }
    private val eyePath = Path().apply { addCircle(0f, 0f, 10.5f, Path.Direction.CW) }
    private val tmp = Path()
    private val rf = RectF()

    override fun onDraw(c: Canvas) {
        val m = effMood()
        c.save()
        c.translate(width / 2f, height / 2f)
        c.rotate(Math.toDegrees(angle.toDouble()).toFloat())
        c.scale(k, k)
        c.translate(0f, 50f)
        c.scale(1f - squash * 0.6f, 1f + squash)       // squash & stretch around his feet
        c.translate(0f, -50f)
        c.scale(facing.toFloat(), 1f)
        drawBody(c, m)
        c.restore()
        drawFx(c, m)
    }

    private fun shoe(c: Canvas, x: Float, y: Float) {
        rf.set(x - 9f, y, x + 9f, y + 10f)
        c.drawOval(rf, pBlack)
    }

    private fun arm(c: Canvas, side: Float, ang: Float) {
        val sx = side * 24f
        val sy = 2f
        val hx = sx + side * sin(ang) * 19f
        val hy = sy + cos(ang) * 19f
        c.drawLine(sx, sy, hx, hy, pArmO)
        c.drawLine(sx, sy, hx, hy, pArm)
        c.drawCircle(hx, hy, 5f, pBlack)
    }

    private fun drawBody(c: Canvas, m: Mood) {
        val sitting = state == S.SIT || state == S.SLEEP
        c.save()
        if (sitting) c.translate(0f, 6f)

        // legs + shoes
        if (sitting) {
            shoe(c, -15f, 34f); shoe(c, 15f, 34f)
        } else {
            c.drawRect(-17f, 30f, -5f, 44f - legL, pDenim); shoe(c, -11f, 40f - legL)
            c.drawRect(5f, 30f, 17f, 44f - legR, pDenim); shoe(c, 11f, 40f - legR)
        }

        // capsule body + overalls + goggle strap
        c.drawPath(bodyPath, pYellow)
        c.save()
        c.clipPath(bodyPath)
        c.drawRect(-30f, 10f, 30f, 45f, pDenim)
        c.drawRect(-30f, -27f, 30f, -13f, pGrayD)
        c.restore()
        c.drawPath(bodyPath, pYellowO)
        c.drawRect(-25f, -1f, -16f, 12f, pDenim)
        c.drawRect(16f, -1f, 25f, 12f, pDenim)
        rf.set(-8f, 18f, 8f, 30f)
        c.drawRoundRect(rf, 3f, 3f, pDenimD)

        arm(c, -1f, armB)
        arm(c, 1f, armA)

        // the one big eye
        val ex = 4f
        val ey = -20f
        c.drawCircle(ex, ey, 15.5f, pGrayD)
        c.drawCircle(ex, ey, 13.5f, pGray)
        c.drawCircle(ex, ey, 10.5f, pWhite)
        c.save()
        c.translate(ex, ey)
        c.clipPath(eyePath)
        val dizzy = m == Mood.DIZZY
        val px = if (dizzy) cos(t * 9f) * 4f else lookX * facing * 4.5f
        val py = if (dizzy) sin(t * 9f) * 4f else lookY * 4f
        val pr = when (m) { Mood.SCARED -> 3.4f; Mood.HAPPY -> 5.2f; else -> 4.6f }
        c.drawCircle(px, py, pr, pBrown)
        c.drawCircle(px, py, pr * 0.5f, pBlack)
        c.drawCircle(px - 1.8f, py - 1.8f, 1.5f, pWhite)
        val tilt = when (m) { Mood.ANGRY -> 5f; Mood.OUCH -> -4f; else -> 0f }
        val lid = 26f * (1f - eyeOpen)
        tmp.reset()
        tmp.moveTo(-13f, -13f); tmp.lineTo(13f, -13f)
        tmp.lineTo(13f, -13f + lid + tilt); tmp.lineTo(-13f, -13f + lid - tilt)
        tmp.close()
        c.drawPath(tmp, pYellow)
        c.restore()
        if (eyeOpen < 0.15f) {                              // closed-eye curve
            tmp.reset()
            tmp.moveTo(ex - 8f, ey + 1f); tmp.quadTo(ex, ey + 7f, ex + 8f, ey + 1f)
            c.drawPath(tmp, pBlackS)
        }
        c.drawCircle(ex, ey, 10.5f, pRim)

        // mouth
        val mx = 3f
        val my = 6f
        when {
            state == S.WAKE -> {                            // big yawn
                val s = 4f + 4f * max(0f, sin(stateT * PI_F / 1.6f))
                c.drawOval(mx - s * 0.8f, my, mx + s * 0.8f, my + s * 1.5f + 2f, pMouth)
            }
            state == S.SLEEP -> c.drawCircle(mx, my + 3f, 2.2f + sin(t * 2f) * 0.8f, pMouth)
            else -> when (m) {
                Mood.HAPPY -> {
                    tmp.reset(); tmp.moveTo(mx - 7f, my); tmp.quadTo(mx, my + 9f, mx + 7f, my)
                    c.drawPath(tmp, pBlackS)
                }
                Mood.CURIOUS -> c.drawCircle(mx + 1f, my + 3f, 2.6f, pMouth)
                Mood.SCARED -> c.drawOval(mx - 5f, my, mx + 5f, my + 11f, pMouth)
                Mood.SLEEPY -> c.drawLine(mx - 4f, my + 2f, mx + 4f, my + 2f, pBlackS)
                Mood.ANGRY -> {
                    rf.set(mx - 7f, my, mx + 7f, my + 7f)
                    c.drawRoundRect(rf, 2f, 2f, pWhite); c.drawRoundRect(rf, 2f, 2f, pBlackS)
                    c.drawLine(mx - 3.5f, my, mx - 3.5f, my + 7f, pBlackS)
                    c.drawLine(mx + 3.5f, my, mx + 3.5f, my + 7f, pBlackS)
                }
                Mood.OUCH -> {
                    tmp.reset(); tmp.moveTo(mx - 7f, my + 4f)
                    tmp.quadTo(mx - 3.5f, my, mx, my + 4f); tmp.quadTo(mx + 3.5f, my + 8f, mx + 7f, my + 4f)
                    c.drawPath(tmp, pBlackS)
                }
                Mood.DIZZY -> {
                    val s = 3f + sin(t * 8f) * 1.5f
                    c.drawOval(mx - s, my, mx + s, my + s * 2f, pMouth)
                }
            }
        }

        // hair tuft
        c.drawLine(0f, -42f, -5f, -52f, pHair)
        c.drawLine(0f, -42f, 1f, -54f, pHair)
        c.drawLine(0f, -42f, 6f, -51f, pHair)
        c.restore()
    }

    private fun star(c: Canvas, x: Float, y: Float, r: Float) {
        tmp.reset()
        for (i in 0 until 10) {
            val rr = if (i % 2 == 0) r else r * 0.45f
            val a = -PI_F / 2f + i * PI_F / 5f
            val px = x + cos(a) * rr
            val py = y + sin(a) * rr
            if (i == 0) tmp.moveTo(px, py) else tmp.lineTo(px, py)
        }
        tmp.close()
        c.drawPath(tmp, pStar)
    }

    private fun drawFx(c: Canvas, m: Mood) {
        val hx = width / 2f + sin(angle) * 45f * k
        val hy = height / 2f - cos(angle) * 45f * k - 8f * k
        if (m == Mood.DIZZY) {
            for (i in 0 until 3) {
                val a = t * 5f + i * 2.09f
                star(c, hx + cos(a) * 16f * k, hy + sin(a) * 5f * k, 3.4f * k)
            }
        }
        if (state == S.SLEEP) {
            for (i in 0 until 3) {
                val ph = (t * 0.5f + i / 3f) % 1f
                pText.textSize = (7f + i * 2.5f) * k
                pText.alpha = (255 * (1f - ph)).toInt()
                c.drawText("z", hx + (8f + ph * 10f) * k, hy - ph * 22f * k, pText)
            }
            pText.alpha = 255
        }
    }
}
