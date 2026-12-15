package com.stuartpal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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

/** Geometry of the sprite pieces (generated from your picture; all in sprite pixels). */
object Spec {
    const val FW = 324f
    const val FH = 510f
    const val HX = 131.1f           // goggle opening (eye) centre + radius
    const val HY = 105.6f
    const val HR = 58.8f
    const val IRIS_SIZE = 41.7f
    const val MX = 148.35f          // mouth centre and size of the baked frown
    const val MY = 205.2f
    const val MW = 113.1f
    const val MH = 39.0f
    const val SHL_X = 45f
    const val SHR_X = 283.5f
    const val SH_Y = 253.5f
    const val HIPL_X = 120f
    const val HIP_Y = 421.5f
    const val AXIS = 162f
    const val SEAT_DROP = 108f      // how far the sprite sinks when he sits on an edge
}

/**
 * The buddy. The overlay WINDOW is small and the simulation moves it around.
 *  - physics = true  (home screen): gravity, walking, climbing icons, jumping between them.
 *  - physics = false (inside apps): he stays exactly where you put him and just perches there.
 */
class CompanionView(private val ctx: Context, sizeDp: Float, ringDp: Float = 38f) : View(ctx) {

    interface Host {
        fun layout(x: Int, y: Int, size: Int)
        fun setTouchable(on: Boolean)
    }
    var host: Host? = null

    enum class S { IDLE, WALK, RUN, WAVE, LOOK, SIT, SLEEP, WAKE, DRAGGED, FLY, FALLEN, GETUP, FOLLOW, CLIMB, PERCH, SNAP }
    enum class Mood { HAPPY, CURIOUS, SCARED, DIZZY, SLEEPY, ANGRY, OUCH }
    private enum class T { NONE, PENDING, DRAG, FOLLOW }

    // ---- size / units ----------------------------------------------------------------------
    private val d = ctx.resources.displayMetrics.density
    private val bodyH = sizeDp * d
    private val ring = ringDp * d
    private val halfH = bodyH * 0.5f
    private val halfW = bodyH * 0.26f
    private val k = bodyH / Spec.FH
    private val G = 2600f * d
    private val winFull = (bodyH + ring * 2).toInt()
    private val winPin = (bodyH * 1.15f).toInt()
    private val winDrag = (bodyH * 1.5f).toInt()

    // ---- world --------------------------------------------------------------------------------
    private var screenW = 1080
    private var screenH = 2400
    private var floorY = 2300f
    private var placed = false
    private var plats: List<RectF> = emptyList()
    private var rawPlats: List<RectF> = emptyList()
    private var camera: RectF? = null
    private var kb: RectF? = null
    private var standPlat: RectF? = null
    private var physics = true
    private var touchThrough = false
    private var onCamera = false

    // ---- simulation state -----------------------------------------------------------------------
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
    private var softLand = false
    private var edgeChecked = false

    private var brainT = 1f
    private var sitDur = 4f
    private var actionDur = 1.6f
    private var fallDur = 1.2f
    private var fallSide = 1
    private var forceFall = false
    private var bigFall = false
    private var greet = true
    private var annoy = 0f
    private var idleT = 0f
    private var kickT = 0f

    // climbing
    private var climbP: RectF? = null
    private var climbDir = 1
    private var climbPhase = 0
    private var mantleT = 0f

    // snap (hop onto the camera)
    private var snapX0 = 0f
    private var snapY0 = 0f
    private var snapX1 = 0f
    private var snapY1 = 0f
    private var snapT = 0f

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

    // held by the head: pendulum
    private var th = 0f
    private var thv = 0f
    private var pendL = bodyH * 0.3f

    // pose
    private var phase = 0f
    private var armL = 5f
    private var armR = 5f
    private var legAL = 0f
    private var legAR = 0f
    private var liftL = 0f
    private var liftR = 0f
    private var rock = 0f
    private var bob = 0f
    private var sitAmt = 0f
    private var shift = 0f

    // face
    private var lookX = 0f
    private var lookY = 0f
    private var lookTx = 0f
    private var lookTy = 0f
    private var lookT = 0f
    private var blinkT = 3f
    private var blinkLeft = 0f
    private var lidTop = 0.2f
    private var lidBot = 0.16f
    private var lidTilt = 0f
    private var irisScale = 1f
    private var mouthOpen = 0f

    private var lastX = Int.MIN_VALUE
    private var lastY = Int.MIN_VALUE
    private var lastSide = 0
    private var running = false
    private var lastNs = 0L
    private val handler = Handler(Looper.getMainLooper())

    // ---- bitmaps ---------------------------------------------------------------------------------
    private fun bmp(name: String): Bitmap = ctx.assets.open(name).use { BitmapFactory.decodeStream(it) }
    private val bTorso = bmp("torso.png")
    private val bArmL = bmp("armL.png")
    private val bArmR = bmp("armR.png")
    private val bLeg = bmp("legL.png")
    private val bLower = bmp("lower.png")
    private val bIris = bmp("iris.png")
    private val bMouth = bmp("mouth.png")
    private val full = RectF(0f, 0f, Spec.FW, Spec.FH)
    private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    // ---- public control ------------------------------------------------------------------------------
    fun setBounds(w: Int, h: Int, floor: Float) {
        screenW = w; screenH = h; floorY = floor
        if (!placed) {
            placed = true
            cx = w * 0.5f; vx = 0f; vy = 0f
            greet = true
            if (physics) { cy = -bodyH; setState(S.FLY) } else { cy = h * 0.35f; setState(S.PERCH) }
        } else {
            cx = cx.coerceIn(halfW, max(halfW, w - halfW))
            cy = cy.coerceIn(halfH, max(halfH, (if (physics) floor else h.toFloat()) - halfH))
            if (onCamera) camTarget()?.let { cx = it.first; cy = it.second }
        }
        refreshPlats()
    }

    fun setPlatforms(list: List<RectF>) {
        rawPlats = list
        refreshPlats()
    }

    fun setCamera(r: RectF?) {
        camera = r
        val tgt = camTarget()
        if (onCamera && tgt != null && state != S.DRAGGED) { cx = tgt.first; cy = tgt.second }
        if (tgt == null) onCamera = false
        refreshPlats()
    }

    fun setKeyboard(r: RectF?) { kb = r }

    private fun refreshPlats() {
        val l = ArrayList<RectF>(rawPlats)
        val c = camera
        if (c != null && c.top > bodyH * 0.8f) {
            l.add(RectF(c.left - halfW * 0.3f, c.top, c.right + halfW * 0.3f, c.bottom))
        }
        plats = if (physics) l else emptyList()
    }

    fun setPhysics(p: Boolean) {
        if (physics == p) return
        physics = p
        refreshPlats()
        followActive = false
        if (!p) {                               // entering an app: stay exactly where he is
            vx = 0f; vy = 0f; softLand = false
            if (state != S.DRAGGED && state != S.SNAP && state != S.FALLEN && state != S.GETUP && state != S.WAKE) {
                setState(S.PERCH)
            }
            idleT = 0f
        } else {                                // back on the home screen: gravity returns, gently
            if (state == S.PERCH || state == S.SLEEP || state == S.WAVE || state == S.LOOK) {
                softLand = true; av = 0f; setState(S.FLY)
            }
        }
    }

    fun dropIn() { placed = false; onCamera = false; setBounds(screenW, screenH, floorY) }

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
                handler.postDelayed({
                    if (running) Choreographer.getInstance().postFrameCallback(this)
                }, 70)
            } else {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    // ---- simulation -------------------------------------------------------------------------------------
    private fun contactOffset() = halfH * abs(cos(angle)) + halfW * abs(sin(angle))
    private fun effMood(): Mood = if (state == S.DRAGGED && stateT > 3.5f) Mood.ANGRY else mood

    private fun step(dt: Float) {
        t += dt; stateT += dt
        annoy = max(0f, annoy - dt * 0.12f)
        squashV += (-squash * 420f - squashV * 16f) * dt
        squash += squashV * dt
        when {
            state == S.DRAGGED -> dragStep(dt)
            state == S.SNAP -> snapStep(dt)
            state == S.CLIMB -> climbStep(dt)
            !physics -> pinnedStep(dt)
            else -> freeStep(dt)
        }
        brain(dt)
        animate(dt)
        keyboardCheck()
        pushWindow()
        invalidate()
    }

    private fun pinnedStep(dt: Float) {
        vx = 0f; vy = 0f; grounded = false; standPlat = null
        val ta = if (state == S.FALLEN) fallSide * PI_F / 2f else 0f
        av += (wrapPi(ta - angle) * 90f - av * 7f) * dt     // slightly springy: he swings after being let go
        angle += av * dt
        cx = cx.coerceIn(halfW, max(halfW, screenW - halfW))
        cy = cy.coerceIn(halfH * 0.6f, max(halfH, screenH - halfH * 0.6f))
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
            if (walking && tryClimb()) return          // icons are climbable
            val sp = standPlat                          // don't always walk off an icon's edge
            if (sp != null && (state == S.WALK || state == S.RUN)) {
                val ahead = cx + facing * halfW
                val atEdge = ahead < sp.left || ahead > sp.right
                if (atEdge && !edgeChecked) { edgeChecked = true; if (Random.nextFloat() < 0.6f) facing = -facing }
                if (!atEdge) edgeChecked = false
            }
        } else {
            vx *= (1f - 0.25f * dt)
        }
        vy += G * dt
        if (softLand && vy > 1000f * d) vy = 1000f * d
        val foot0 = cy + contactOffset()
        cx += vx * dt
        cy += vy * dt

        if (state == S.FLY) {
            angle += av * dt
            av *= (1f - 0.3f * dt)
        } else {
            val ta = when (state) {
                S.FALLEN -> fallSide * PI_F / 2f
                S.RUN -> facing * 0.12f
                S.FOLLOW -> facing * 0.07f
                else -> 0f
            }
            av += (wrapPi(ta - angle) * 110f - av * 15f) * dt
            angle += av * dt
        }

        val c = contactOffset()
        var foot = cy + c
        // one-way platforms (icons, widgets, the camera hole)
        var landed: RectF? = null
        if (vy >= 0f) {
            for (p in plats) {
                if (cx + halfW * 0.5f < p.left || cx - halfW * 0.5f > p.right) continue
                if (foot0 <= p.top + 4f * d && foot >= p.top && (landed == null || p.top < landed.top)) landed = p
            }
        }
        if (landed != null) {
            cy = landed.top - c
            val imp = vy
            land(imp)
            vy = if (imp > 450f * d) -imp * 0.3f else 0f
        } else if (foot > floorY) {
            cy = floorY - c
            if (vy > 0f) {
                val imp = vy
                land(imp)
                vy = if (imp > 450f * d) -imp * 0.3f else 0f
            }
        }
        // walls and ceiling
        val wx = halfW * abs(cos(angle)) + halfH * abs(sin(angle))
        if (cx < wx) { cx = wx; vx = abs(vx) * 0.4f; if (state == S.WALK || state == S.RUN) facing = 1 }
        if (cx > screenW - wx) { cx = screenW - wx; vx = -abs(vx) * 0.4f; if (state == S.WALK || state == S.RUN) facing = -1 }
        if (cy < halfH) { cy = halfH; vy = abs(vy) * 0.3f }

        // what am I standing on?
        foot = cy + contactOffset()
        standPlat = null
        if (foot < floorY - 2f) {
            for (p in plats) {
                if (cx + halfW * 0.5f < p.left || cx - halfW * 0.5f > p.right) continue
                if (abs(foot - p.top) <= 3f * d) { standPlat = p; break }
            }
        }
        grounded = foot >= floorY - 2f || standPlat != null
    }

    // ---- climbing -----------------------------------------------------------------------------------------
    private fun tryClimb(): Boolean {
        val dir = when (state) {
            S.FOLLOW -> if (followVx > 0f) 1 else if (followVx < 0f) -1 else 0
            else -> facing
        }
        if (dir == 0) return false
        val foot = cy + halfH
        val edge = cx + dir * halfW
        for (p in plats) {
            if (p === standPlat) continue
            if (p.top >= foot - 8f * d) continue                 // not above my feet
            if (foot - p.top > 3.2f * bodyH) continue            // too high
            if (foot - p.bottom > 0.9f * bodyH) continue         // its lower edge is out of reach
            val near = if (dir > 0) p.left - edge else edge - p.right
            if (near < -6f * d || near > 8f * d) continue
            climbP = p; climbDir = dir; climbPhase = 0; mantleT = 0f
            vx = 0f; vy = 0f
            setState(S.CLIMB)
            return true
        }
        return false
    }

    private fun climbStep(dt: Float) {
        val old = climbP
        if (old == null || !physics) { setState(S.FLY); return }
        // the launcher may have redrawn its icons: find the same one again
        val p = plats.firstOrNull { abs(it.left - old.left) < 10f * d && abs(it.top - old.top) < 10f * d }
        if (p == null) { setState(S.FLY); return }
        climbP = p
        val wallX = if (climbDir > 0) p.left - halfW * 0.8f else p.right + halfW * 0.8f
        vx = 0f; vy = 0f; grounded = false; standPlat = null
        av += (wrapPi(0f - angle) * 110f - av * 15f) * dt
        angle += av * dt
        if (climbPhase == 0) {
            cx = lerp(cx, wallX, dt * 14f)
            cy -= 120f * d * dt
            phase += dt * 9f
            if (cy + halfH <= p.top + 3f * d) { climbPhase = 1; mantleT = 0f }
        } else {
            mantleT += dt
            val u = (mantleT / 0.4f).coerceIn(0f, 1f)
            val topX = if (climbDir > 0) p.left + halfW * 1.2f else p.right - halfW * 1.2f
            cx = lerp(wallX, topX, u)
            cy = p.top - halfH
            if (u >= 1f) { squash = -0.1f; grounded = true; standPlat = p; setState(S.IDLE) }
        }
    }

    private fun jumpToPlatform(): Boolean {
        val foot = cy + halfH
        val cands = plats.filter {
            it.top < foot - bodyH * 0.35f && foot - it.top < 2.4f * bodyH &&
                abs((it.left + it.right) / 2f - cx) < 5f * bodyH
        }
        val p = cands.randomOrNull() ?: return false
        val lo = p.left + halfW
        val hi = p.right - halfW
        val tx = if (hi > lo) rnd(lo, hi) else (p.left + p.right) / 2f
        val rise = (foot - p.top) + bodyH * 0.5f
        val vy0 = -sqrt(2f * G * rise)
        val tUp = -vy0 / G
        val tDown = sqrt(2f * bodyH * 0.5f / G)
        val vx0 = ((tx - cx) / (tUp + tDown)).coerceIn(-450f * d, 450f * d)
        facing = if (vx0 >= 0f) 1 else -1
        vx = vx0; vy = vy0; grounded = false
        softLand = true; squash = 0.2f; av = 0f
        setState(S.FLY)
        return true
    }

    // ---- drag / throw -------------------------------------------------------------------------------------------
    /** Held by the head with a finger: a real pendulum, plus him wriggling to get free. */
    private fun dragStep(dt: Float) {
        if (SystemClock.uptimeMillis() - lastMoveMs > 60) {
            val f = max(0f, 1f - 8f * dt)
            fvx *= f; fvy *= f
        }
        val ax = ((fvx - prevFvx) / max(dt, 0.001f)).coerceIn(-9000f * d, 9000f * d)
        prevFvx = fvx
        val len = pendL * (1f + 0.16f * sin(t * 17f))
        val burst = 1f + 1.3f * max(0f, sin(t * 1.9f))               // every couple of seconds he tries to break free
        val amp = (26f + 16f * min(stateT / 3f, 1f)) * burst
        val struggle = amp * sin(t * 21f + 1.7f * sin(t * 3.3f))
        val acc = (-G * sin(th) - ax * cos(th)) / len - 3.2f * thv + struggle
        thv += acc * dt
        th += thv * dt
        if (th > 1.5f) { th = 1.5f; thv = -abs(thv) * 0.3f }
        if (th < -1.5f) { th = -1.5f; thv = abs(thv) * 0.3f }
        cx = fingerX + len * sin(th)
        cy = fingerY + len * cos(th)
        angle = -th
        av = -thv
        squash = 0.10f + 0.09f * sin(t * 17f); squashV = 0f      // squirm: stretch and squash
        grounded = false
        standPlat = null
    }

    private fun startDrag() {
        touch = T.DRAG
        onCamera = false
        idleT = 0f
        val dx = cx - fingerX
        val dy = cy - fingerY
        pendL = hypot(dx, dy).coerceIn(bodyH * 0.18f, bodyH * 0.36f)
        th = atan2(dx, max(dy, pendL * 0.6f)).coerceIn(-1.2f, 1.2f)
        thv = 0f
        prevFvx = fvx
        setState(S.DRAGGED)
    }

    private fun release() {
        squash = -0.12f
        if (!physics) {                          // inside an app: he stays right where you let go
            vx = 0f; vy = 0f
            av = (-thv * 0.6f).coerceIn(-8f, 8f)
            val tgt = camTarget()
            if (tgt != null && hypot(cx - tgt.first, cy - tgt.second) < bodyH * 2.6f) {
                startSnap(tgt.first, tgt.second)
            } else {
                setState(S.PERCH)
            }
            return
        }
        vx = (fvx + pendL * thv * cos(th)).coerceIn(-3500f * d, 3500f * d)
        vy = (fvy - pendL * thv * sin(th)).coerceIn(-3500f * d, 3500f * d)
        av = (-thv).coerceIn(-14f, 14f)
        setState(S.FLY)
    }

    private fun knock() {                       // a tap: he gets bonked and tumbles over
        idleT = 0f
        if (state == S.SLEEP) { setState(S.WAKE); return }
        annoy += 1f
        if (!physics) {
            bigFall = false
            fallSide = if (Random.nextBoolean()) 1 else -1
            fallDur = rnd(1.0f, 1.5f)
            av = fallSide * 4f
            setState(S.FALLEN)
            return
        }
        forceFall = true
        val dir = if (Random.nextBoolean()) 1 else -1
        vx = dir * 140f * d
        vy = -650f * d
        av = dir * 5f
        grounded = false
        setState(S.FLY)
    }

    // ---- camera perch ---------------------------------------------------------------------------------------------
    /** Where his body centre goes so that he sits on top of the camera hole (landscape). */
    private fun camTarget(): Pair<Float, Float>? {
        val c = camera ?: return null
        if (c.top < bodyH * 0.8f) return null           // portrait: no room above the hole
        val tx = ((c.left + c.right) / 2f).coerceIn(halfW, max(halfW, screenW - halfW))
        return Pair(tx, c.top - bodyH * 0.27f)
    }

    private fun startSnap(tx: Float, ty: Float) {
        snapX0 = cx; snapY0 = cy; snapX1 = tx; snapY1 = ty; snapT = 0f
        setState(S.SNAP)
    }

    private fun snapStep(dt: Float) {
        snapT += dt
        val u = (snapT / 0.6f).coerceIn(0f, 1f)
        val e = u * u * (3f - 2f * u)
        cx = lerp(snapX0, snapX1, e)
        cy = lerp(snapY0, snapY1, e) - sin(u * PI_F) * bodyH * 0.5f
        angle = sin(u * 2f * PI_F) * 0.25f * (1f - u)
        vx = 0f; vy = 0f
        if (u >= 1f) {
            cx = snapX1; cy = snapY1; angle = 0f; av = 0f
            onCamera = true
            squash = -0.12f
            setState(if (physics) S.IDLE else S.PERCH)
        }
    }

    // ---- landing / states ------------------------------------------------------------------------------------------------
    private fun land(imp: Float) {
        if (imp < 120f * d) return
        squash = -min(0.32f, imp / (5200f * d))
        squashV = 0f
        if (state == S.FLY) {
            if (softLand) { softLand = false; setState(S.IDLE); return }
            val tilt = abs(wrapPi(angle))
            when {
                forceFall || imp > 1500f * d || tilt > 1.15f -> fall(imp > 1900f * d)
                greet -> { greet = false; setState(S.WAVE); brainT = 1.8f; actionDur = 1.8f }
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

    private fun setState(s: S) {
        state = s; stateT = 0f; brainT = 0.4f
        if (s != S.FOLLOW) followVx = 0f
        if (s == S.PERCH) brainT = rnd(3f, 6f)
        mood = when (s) {
            S.IDLE -> if (Random.nextBoolean()) Mood.HAPPY else Mood.CURIOUS
            S.WALK, S.RUN, S.WAVE, S.FOLLOW, S.CLIMB, S.SNAP -> Mood.HAPPY
            S.LOOK, S.PERCH, S.SIT -> Mood.CURIOUS
            S.SLEEP, S.WAKE -> Mood.SLEEPY
            S.DRAGGED, S.FLY -> Mood.SCARED
            S.FALLEN -> if (bigFall) Mood.DIZZY else Mood.OUCH
            S.GETUP -> if (annoy >= 3f) Mood.ANGRY else Mood.CURIOUS
        }
    }

    // ---- behaviour -------------------------------------------------------------------------------------------------------------
    private fun brain(dt: Float) {
        if (touch == T.PENDING && SystemClock.uptimeMillis() - downTime > 260) startDrag()
        when (state) {
            S.DRAGGED, S.FLY, S.SNAP, S.CLIMB -> return
            S.FALLEN -> { if (stateT > fallDur) setState(S.GETUP); return }
            S.GETUP -> {
                if (stateT > 0.8f) setState(if (!physics) S.PERCH else if (followActive) S.FOLLOW else S.IDLE)
                return
            }
            S.WAKE -> {
                if (stateT > 1.6f) setState(if (!physics) S.PERCH else if (followActive) S.FOLLOW else S.IDLE)
                return
            }
            else -> {}
        }
        if (!physics) pinnedBrain(dt) else physicsBrain(dt)
    }

    private fun pinnedBrain(dt: Float) {
        if (kickT > 0f) kickT -= dt
        when (state) {
            S.PERCH -> {
                idleT += dt
                if (idleT > 30f) setState(S.SLEEP)
                else {
                    brainT -= dt
                    if (brainT <= 0f) pinnedAction()
                }
            }
            S.SLEEP -> {}
            S.WAVE, S.LOOK -> if (stateT > actionDur) setState(S.PERCH)
            else -> setState(S.PERCH)
        }
    }

    private fun pinnedAction() {
        val r = Random.nextFloat()
        when {
            r < 0.30f -> { setState(S.WAVE); actionDur = 1.6f }
            r < 0.60f -> { setState(S.LOOK); actionDur = rnd(1.5f, 3f) }
            r < 0.80f -> { kickT = 1.6f }
            else -> setState(S.WAKE)                              // a big stretch and yawn
        }
        if (state == S.PERCH) brainT = rnd(4f, 8f)
    }

    private fun physicsBrain(dt: Float) {
        when (state) {
            S.SLEEP -> setState(S.WAKE)
            S.PERCH -> setState(S.IDLE)
            S.SIT -> when {
                followActive -> setState(S.FOLLOW)
                stateT > sitDur -> setState(S.IDLE)
            }
            S.FOLLOW -> followBrain()
            else -> when {
                followActive -> setState(S.FOLLOW)
                else -> {
                    brainT -= dt
                    if (brainT <= 0f) pickAction()
                }
            }
        }
    }

    private fun hop() { if (grounded) { vy = -950f * d; squash = 0.18f }; brainT = 1.2f }

    private fun pickAction() {
        val r = Random.nextFloat()
        when {
            r < 0.26f -> { facing = if (Random.nextBoolean()) 1 else -1; setState(S.WALK); brainT = rnd(1.5f, 4f) }
            r < 0.36f -> { facing = if (Random.nextBoolean()) 1 else -1; setState(S.RUN); brainT = rnd(1f, 2.2f) }
            r < 0.44f -> hop()
            r < 0.54f -> { if (!jumpToPlatform()) hop() }
            r < 0.64f -> { setState(S.WAVE); actionDur = 1.6f; brainT = 1.6f }
            r < 0.75f -> { setState(S.LOOK); brainT = rnd(1.5f, 3f) }
            r < 0.87f -> { setState(S.SIT); sitDur = rnd(3f, 7f) }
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
        if (grounded && dy < -bodyH * 0.9f && t - lastJumpT > 0.8f) {      // finger is up high: jump
            val h = min(-dy, 260f * d)
            vy = -sqrt(2f * G * h)
            squash = 0.15f
            lastJumpT = t
        }
    }

    // ---- animation ----------------------------------------------------------------------------------------------------------------
    private fun animate(dt: Float) {
        val speed = abs(vx)
        val moving = grounded && speed > 12f * d && physics
        if (moving) phase += dt * (6f + speed / (22f * d))

        var tAL = 5f + sin(t * 1.6f) * 2f
        var tAR = 5f + sin(t * 1.6f + 1f) * 2f
        var tGL = 0f
        var tGR = 0f
        var tLL = 0f
        var tLR = 0f
        var tRock = 0f
        var tBob = 0f
        val perch = state == S.PERCH || (!physics && state == S.SLEEP) ||
            ((state == S.SIT || state == S.SLEEP) && standPlat != null)
        val floorSit = physics && (state == S.SIT || state == S.SLEEP) && standPlat == null
        var tShift = 0f
        var tSit = 0f

        when {
            state == S.DRAGGED -> {                         // full-on struggle
                tAL = 140f + sin(t * 18f) * 30f; tAR = 140f + sin(t * 18f + 1.6f) * 30f
                tGL = sin(t * 20f) * 40f; tGR = sin(t * 20f + 2.4f) * 40f
                tLL = max(0f, sin(t * 20f)) * 10f; tLR = max(0f, sin(t * 20f + 2.4f)) * 10f
                tRock = sin(t * 15f) * 7f
            }
            state == S.CLIMB -> {
                val s = sin(phase)
                tAL = 150f + s * 22f; tAR = 150f - s * 22f
                tGL = 14f + s * 10f; tGR = 14f - s * 10f
                tLL = max(0f, s) * 14f; tLR = max(0f, -s) * 14f
                tRock = s * 3f
                if (climbPhase == 1) { tAL = 70f; tAR = 70f }
            }
            state == S.SNAP -> { tAL = 120f; tAR = 120f; tGL = 18f; tGR = 18f }
            state == S.FLY || (!grounded && physics) -> {
                tAL = 105f + sin(t * 12f) * 20f; tAR = 105f + sin(t * 12f + 1f) * 20f
                tGL = 24f + sin(t * 10f) * 8f; tGR = 24f + sin(t * 10f + 1.3f) * 8f
                tLL = 4f; tLR = 4f
            }
            state == S.FALLEN -> { tAL = 75f; tAR = 75f; tGL = 18f; tGR = 18f }
            state == S.GETUP -> { tAL = 55f + sin(t * 12f) * 20f; tAR = 55f - sin(t * 12f) * 20f }
            state == S.WAVE -> { tAL = 6f; tAR = 150f + sin(t * 14f) * 20f }
            state == S.WAKE -> { tAL = 170f + sin(t * 3f) * 6f; tAR = tAL }
            perch -> {
                val kick = if (kickT > 0f) 1f else 0f
                val f = 2.2f + kick * 5f
                val a = 12f + kick * 20f
                tGL = sin(t * f) * a; tGR = sin(t * f + PI_F * 0.9f) * a
                tAL = 8f; tAR = 8f
                if (state == S.SLEEP) { tGL *= 0.2f; tGR *= 0.2f; tAL = 3f; tAR = 3f }
                if (standPlat != null && physics) tShift = Spec.SEAT_DROP
            }
            floorSit -> { tSit = 1f; tAL = 25f; tAR = 25f }
            moving -> {
                val run = speed > 120f * d
                val s = sin(phase)
                tAL = 8f + s * (if (run) 24f else 12f); tAR = 8f - s * (if (run) 24f else 12f)
                tLL = max(0f, s) * (if (run) 14f else 9f); tLR = max(0f, -s) * (if (run) 14f else 9f)
                tGL = s * 8f; tGR = -s * 8f
                tRock = s * (if (run) 5f else 3f)
                tBob = abs(s) * (if (run) 7f else 4f)
            }
        }
        legAL = lerp(legAL, tGL, dt * 18f); legAR = lerp(legAR, tGR, dt * 18f)
        liftL = lerp(liftL, tLL, dt * 25f); liftR = lerp(liftR, tLR, dt * 25f)
        armL = lerp(armL, tAL, dt * 14f); armR = lerp(armR, tAR, dt * 14f)
        rock = lerp(rock, tRock, dt * 12f); bob = lerp(bob, tBob, dt * 20f)
        sitAmt = lerp(sitAmt, tSit, dt * 8f)
        shift = lerp(shift, tShift, dt * 10f)

        // face --------------------------------------------------------------------------------------
        val m = effMood()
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
        if (blinkT <= 0f) { blinkLeft = 0.14f; blinkT = rnd(2f, 5f) }
        if (blinkLeft > 0f) blinkLeft -= dt
        var gTop = 0.2f
        var gBot = 0.16f
        var gTilt = 0f
        var gIris = 1f
        var gMouth = 0f
        when (m) {
            Mood.HAPPY -> { gTop = 0.15f; gBot = 0.24f; gIris = 1.05f }
            Mood.CURIOUS -> { gTop = 0.08f; gBot = 0.06f }
            Mood.SCARED -> { gTop = 0f; gBot = 0f; gIris = 0.78f; gMouth = 0.6f + 0.4f * abs(sin(t * 7f)) }
            Mood.DIZZY -> { gTop = 0.1f; gBot = 0.08f; gMouth = 0.5f }
            Mood.SLEEPY -> { gTop = 0.5f; gBot = 0.28f }
            Mood.ANGRY -> { gTop = 0.3f; gBot = 0.1f; gTilt = 0.22f; gIris = 0.95f }
            Mood.OUCH -> { gTop = 0.55f; gBot = 0.5f }
        }
        if (state == S.SLEEP) { gTop = 0.56f; gBot = 0.56f; gMouth = 0.12f + 0.06f * sin(t * 2f) }
        if (state == S.WAKE) gMouth = max(0f, sin(stateT * PI_F / 1.6f))
        val bl = if (blinkLeft > 0f) 1f else 0f
        lidTop = lerp(lidTop, lerp(gTop, 0.52f, bl), dt * 24f)
        lidBot = lerp(lidBot, lerp(gBot, 0.52f, bl), dt * 24f)
        lidTilt = lerp(lidTilt, gTilt, dt * 12f)
        irisScale = lerp(irisScale, gIris, dt * 10f)
        mouthOpen = lerp(mouthOpen, gMouth, dt * 14f)
    }

    private fun keyboardCheck() {
        val kr = kb
        if (touch != T.NONE) return
        val body = RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        val over = kr != null && RectF.intersects(kr, body)
        if (over != touchThrough) {
            touchThrough = over
            host?.setTouchable(!over)          // typing passes straight through him
            alpha = if (over) 0.5f else 1f
        }
    }

    private fun desiredWin(): Int = when {
        physics -> winFull
        state == S.DRAGGED || state == S.SNAP || state == S.FALLEN || state == S.GETUP -> winDrag
        else -> winPin
    }

    private fun pushWindow() {
        val side = desiredWin()
        val x = (cx - side / 2f).toInt()
        val y = (cy - side / 2f).toInt()
        if (x != lastX || y != lastY || side != lastSide) {
            lastX = x; lastY = y; lastSide = side
            host?.layout(x, y, side)
        }
    }

    // ---- touch --------------------------------------------------------------------------------------------------------------------------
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
                idleT = 0f
                val ex = (rx - cx) / (halfW * 1.5f)
                val ey = (ry - cy) / (halfH * 1.15f)
                if (ex * ex + ey * ey <= 1f) {
                    touch = T.PENDING
                } else if (physics) {
                    touch = T.FOLLOW                 // inside the ring: he runs to your finger
                    followActive = true
                } else {
                    touch = T.NONE
                    return false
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

    // ---- drawing --------------------------------------------------------------------------------------------------------------------------
    private fun paint(col: Int, style: Paint.Style = Paint.Style.FILL, w: Float = 0f) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = col; this.style = style; strokeWidth = w
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }

    private val pBase = paint(0xFF2E2E35.toInt())
    private val pSclera = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            Spec.HX - 14f, Spec.HY - 18f, Spec.HR * 1.5f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFF3F1EA.toInt(), 0xFFC9C8C2.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
    }
    private val pVignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            Spec.HX, Spec.HY, Spec.HR,
            intArrayOf(0x00000000, 0x00000000, 0x66000000), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP
        )
    }
    private val pLid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, Spec.HY - Spec.HR, 0f, Spec.HY + Spec.HR,
            intArrayOf(0xFFC98512.toInt(), 0xFFE8A62A.toInt(), 0xFFF2BE45.toInt()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
    }
    private val pLidEdge = paint(0x55782800, Paint.Style.STROKE, 1.6f)
    private val pGlint = paint(0xCCFFFFFF.toInt())
    private val pMouthDark = paint(0xFF2A0C10.toInt())
    private val pTongue = paint(0xFFC4505E.toInt())
    private val pTeeth = paint(0xFFEDEBE4.toInt())
    private val pStar = paint(0xFFFFF176.toInt())
    private val pDrop = paint(0xCC7EC8FF.toInt())
    private val pAnger = paint(0xFFE53935.toInt(), Paint.Style.STROKE, 3f)
    private val pText = paint(0xFFFFFFFF.toInt()).apply {
        textAlign = Paint.Align.CENTER; isFakeBoldText = true
        setShadowLayer(3f, 0f, 0f, 0xFF000000.toInt())
    }
    private val eyeRect = RectF()
    private val eyePath = Path().apply {
        addOval(
            Spec.HX - Spec.HR * 1.04f, Spec.HY - Spec.HR * 1.04f,
            Spec.HX + Spec.HR * 1.04f, Spec.HY + Spec.HR * 1.04f, Path.Direction.CW
        )
    }
    private val tmp = Path()
    private val rf = RectF()
    private var fx = 0f
    private var fy = 0f

    private fun toWin(px: Float, py: Float) {
        val dx = (px - Spec.FW / 2f) * k
        val dy = (py - Spec.FH / 2f) * k
        val ca = cos(angle); val sa = sin(angle)
        fx = width / 2f + dx * ca - dy * sa
        fy = height / 2f + dx * sa + dy * ca
    }

    override fun onDraw(c: Canvas) {
        val m = effMood()
        c.save()
        c.translate(width / 2f, height / 2f)
        c.rotate(Math.toDegrees(angle.toDouble()).toFloat())
        c.scale(k, k)
        c.translate(-Spec.FW / 2f, -Spec.FH / 2f)
        // squash & stretch around his feet
        c.translate(Spec.FW / 2f, Spec.FH)
        c.scale(1f - squash * 0.6f, 1f + squash)
        c.translate(-Spec.FW / 2f, -Spec.FH)
        c.translate(0f, shift + sitAmt * 52f)

        drawLegs(c)
        c.save()
        c.translate(0f, -bob)
        c.rotate(rock, Spec.AXIS, Spec.HIP_Y)
        c.drawBitmap(bLower, null, full, bp)
        drawArm(c, bArmL, Spec.SHL_X, armL)
        drawArm(c, bArmR, Spec.SHR_X, -armR)
        drawEye(c)
        c.drawBitmap(bTorso, null, full, bp)
        drawMouth(c, m)
        c.restore()
        c.restore()
        drawFx(c, m)
    }

    private fun drawArm(c: Canvas, b: Bitmap, sx: Float, a: Float) {
        c.save()
        c.rotate(a, sx, Spec.SH_Y)
        c.drawBitmap(b, null, full, bp)
        c.restore()
    }

    private fun drawLegs(c: Canvas) {
        val sy = 1f - 0.6f * sitAmt
        c.save()                                   // left leg
        c.translate(0f, -liftL)
        c.scale(1f, sy, 0f, Spec.HIP_Y)
        c.rotate(legAL, Spec.HIPL_X, Spec.HIP_Y)
        c.drawBitmap(bLeg, null, full, bp)
        c.restore()
        c.save()                                   // right leg = mirrored left leg
        c.translate(0f, -liftR)
        c.scale(1f, sy, 0f, Spec.HIP_Y)
        c.scale(-1f, 1f, Spec.AXIS, 0f)
        c.rotate(legAR, Spec.HIPL_X, Spec.HIP_Y)
        c.drawBitmap(bLeg, null, full, bp)
        c.restore()
    }

    private fun drawEye(c: Canvas) {
        val hx = Spec.HX
        val hy = Spec.HY
        val r = Spec.HR
        c.save()
        c.clipPath(eyePath)
        c.drawRect(hx - r * 1.1f, hy - r * 1.1f, hx + r * 1.1f, hy + r * 1.1f, pBase)
        eyeRect.set(hx - r * 0.94f + 3f, hy - r * 0.94f, hx + r * 0.94f + 3f, hy + r * 0.94f)
        c.drawOval(eyeRect, pSclera)

        // iris (cut from your picture), kept inside the eyeball
        var ox = 0.05f * r + lookX * 0.48f * r
        var oy = 0.03f * r + lookY * 0.42f * r
        val dist = hypot(ox, oy)
        val lim = 0.5f * r
        if (dist > lim) { ox *= lim / dist; oy *= lim / dist }
        val half = Spec.IRIS_SIZE / 2f * irisScale
        c.save()
        c.translate(hx + ox, hy + oy)
        if (effMood() == Mood.DIZZY) c.rotate(t * 520f)
        rf.set(-half, -half, half, half)
        c.drawBitmap(bIris, null, rf, bp)
        c.restore()
        c.drawCircle(hx + ox - half * 0.35f, hy + oy - half * 0.4f, half * 0.16f, pGlint)

        // eyelids; tilt makes him look angry
        val top = hy - r + 2f * r * lidTop
        val bot = hy + r - 2f * r * lidBot
        val tilt = lidTilt * r
        tmp.reset()
        tmp.moveTo(hx - r * 1.1f, hy - r * 1.1f)
        tmp.lineTo(hx + r * 1.1f, hy - r * 1.1f)
        tmp.lineTo(hx + r * 1.1f, top + tilt)
        tmp.quadTo(hx, top + 0.18f * r, hx - r * 1.1f, top - tilt)
        tmp.close()
        c.drawPath(tmp, pLid)
        c.drawPath(tmp, pLidEdge)
        tmp.reset()
        tmp.moveTo(hx - r * 1.1f, hy + r * 1.1f)
        tmp.lineTo(hx + r * 1.1f, hy + r * 1.1f)
        tmp.lineTo(hx + r * 1.1f, bot)
        tmp.quadTo(hx, bot - 0.1f * r, hx - r * 1.1f, bot)
        tmp.close()
        c.drawPath(tmp, pLid)
        c.drawPath(tmp, pLidEdge)

        c.drawCircle(hx, hy, r, pVignette)
        c.restore()
    }

    private fun mouthOval(c: Canvas, w: Float, h: Float) {
        val mx = Spec.MX
        val my = Spec.MY
        rf.set(mx - w / 2f, my - h / 2f, mx + w / 2f, my + h / 2f)
        c.drawOval(rf, pMouthDark)
        c.save()
        tmp.reset(); tmp.addOval(rf, Path.Direction.CW)
        c.clipPath(tmp)
        rf.set(mx - w * 0.3f, my + h * 0.1f, mx + w * 0.3f, my + h * 0.7f)
        c.drawOval(rf, pTongue)
        rf.set(mx - w * 0.38f, my - h / 2f - 2f, mx + w * 0.38f, my - h / 2f + max(5f, h * 0.2f))
        c.drawRoundRect(rf, 3f, 3f, pTeeth)
        c.restore()
    }

    private fun drawMouth(c: Canvas, m: Mood) {
        val mx = Spec.MX
        val my = Spec.MY
        if (mouthOpen > 0.08f && (state == S.WAKE || state == S.SLEEP || m == Mood.SCARED || m == Mood.DIZZY)) {
            val sleeping = state == S.SLEEP
            mouthOval(
                c,
                if (sleeping) 22f else 30f + 24f * mouthOpen,
                if (sleeping) 10f + 14f * mouthOpen else 14f + 56f * mouthOpen
            )
            return
        }
        // the crescent cut from your picture: frown as drawn, flipped for a smile
        var sx = 1f
        var sy = 1f
        var flip = 1f
        var dy = 0f
        when (m) {
            Mood.HAPPY -> { flip = -1f; sx = 0.9f; sy = 0.9f; dy = -6f }
            Mood.CURIOUS -> { flip = -1f; sx = 0.45f; sy = 0.35f; dy = -3f }
            Mood.SLEEPY -> { flip = -1f; sx = 0.5f; sy = 0.18f }
            Mood.ANGRY -> { sx = 0.85f; sy = 1.15f; dy = 2f }
            Mood.OUCH -> { sx = 0.8f; sy = 0.95f }
            else -> { sx = 0.6f; sy = 0.6f }
        }
        c.save()
        c.translate(mx, my + dy)
        c.scale(sx, sy * flip)
        rf.set(-Spec.MW / 2f, -Spec.MH / 2f, Spec.MW / 2f, Spec.MH / 2f)
        c.drawBitmap(bMouth, null, rf, bp)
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
        if (m == Mood.DIZZY) {
            toWin(Spec.AXIS, 4f)
            val hx = fx
            val hy = fy
            for (i in 0 until 3) {
                val a = t * 5f + i * 2.09f
                star(c, hx + cos(a) * 50f * k, hy + sin(a) * 15f * k, 11f * k)
            }
        }
        if (state == S.DRAGGED || m == Mood.SCARED) {            // sweat drops flying off
            for (i in 0 until 3) {
                val ph = (t * 1.8f + i * 0.33f) % 1f
                val side = if (i % 2 == 0) -1f else 1f
                toWin(Spec.AXIS + side * 130f, 40f)
                c.drawCircle(fx + side * ph * 40f * k, fy - 12f * k + ph * 70f * k, (5.5f - 3f * ph) * k, pDrop)
            }
        }
        if (m == Mood.ANGRY) {
            toWin(Spec.AXIS + 128f, 14f)
            val s = 12f * k + sin(t * 18f) * 1.5f * k
            c.drawLine(fx - s, fy - s * 0.2f, fx - s * 0.2f, fy - s * 0.2f, pAnger)
            c.drawLine(fx + s * 0.2f, fy - s * 0.2f, fx + s, fy - s * 0.2f, pAnger)
            c.drawLine(fx - s * 0.2f, fy - s, fx - s * 0.2f, fy - s * 0.2f, pAnger)
            c.drawLine(fx - s * 0.2f, fy + s * 0.2f, fx - s * 0.2f, fy + s, pAnger)
        }
        if (state == S.SLEEP) {
            toWin(Spec.AXIS + 100f, 6f)
            for (i in 0 until 3) {
                val ph = (t * 0.5f + i / 3f) % 1f
                pText.textSize = (22f + i * 8f) * k
                pText.alpha = (255 * (1f - ph)).toInt()
                c.drawText("z", fx + ph * 34f * k, fy - ph * 70f * k, pText)
            }
            pText.alpha = 255
        }
    }
}
