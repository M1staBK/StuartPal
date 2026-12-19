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
import kotlin.math.floor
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
private fun rad(d: Float) = d * PI_F / 180f

/**
 * The buddy. The overlay WINDOW is small and the simulation moves it around.
 *  - physics = true  (home screen): gravity, walking, climbing icons, jumping between them.
 *  - physics = false (inside apps): he stays exactly where you put him and just perches there.
 * He is drawn from turn-around sprites made from your picture, so walking sideways shows his real side view.
 */
class CompanionView(private val ctx: Context, sizeDp: Float, ringDp: Float = 38f) : View(ctx) {

    interface Host {
        fun layout(x: Int, y: Int, size: Int)
        fun setTouchable(on: Boolean)
    }
    var host: Host? = null

    enum class S { IDLE, WALK, RUN, WAVE, LOOK, SIT, SLEEP, WAKE, DRAGGED, FLY, FALLEN, GETUP, FOLLOW, CLIMB, PERCH, SNAP, WATCH, TRANSFORM, RESTORE }
    enum class Mood { HAPPY, CURIOUS, SCARED, DIZZY, SLEEPY, ANGRY, OUCH, LAUGH, CRY, EVIL }
    private enum class T { NONE, PENDING, DRAG, FOLLOW }

    // ---- size / units --------------------------------------------------------------------------------
    private val d = ctx.resources.displayMetrics.density
    private val bodyH = sizeDp * d
    private val ring = ringDp * d
    private val halfH = bodyH * 0.5f
    private val halfW = bodyH * 0.26f
    private val k = bodyH / Spec.FH
    private val G = 2600f * d
    private val winFull = (bodyH + ring * 2).toInt()
    private val winPin = (bodyH * 1.2f).toInt()
    private val winDrag = (bodyH * 1.5f).toInt()
    private val winWatch = (bodyH * 1.3f).toInt()

    // ---- world -----------------------------------------------------------------------------------------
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

    // ---- simulation state -------------------------------------------------------------------------------
    private var cx = 0f
    private var cy = 0f
    private var vx = 0f
    private var vy = 0f
    private var angle = 0f
    private var av = 0f
    private var facing = 1
    private var yaw = 0f                // signed degrees: 0 = facing you, +-90 = side view
    private var state = S.FLY
    private var stateT = 0f
    private var mood = Mood.SCARED
    private var t = 0f
    private var grounded = false
    private var squash = 0f
    private var squashV = 0f
    private var softLand = false
    private var edgeChecked = false
    private var bumpT = 0f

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
    private var goal: RectF? = null
    private var goalT = 0f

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
    private val armA = Limb(-1f)
    private val armB = Limb(1f)
    private val legA = Limb(-1f)
    private val legB = Limb(1f)
    private var liftA = 0f
    private var liftB = 0f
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
    private var mouthS = 0.4f           // -1 frown .. +1 smile
    private var mouthO = 0.1f           // 0 closed .. 1 wide open
    private var mouthW = 1f
    private var tongueUp = 0f

    // evil (purple) form, watching + popcorn
    private var evilPhase = 0           // 0 normal, 1 transforming, 2 evil, 3 changing back
    private var evilAmt = 0f
    private var evilVis = 0f
    private var evilT = 0f
    private var evilDur = 18f
    private var watching = false
    private var forceWatchUntil = 0L
    private var watchSub = 0            // 0 munching, 1 laughing, 2 gasping, 3 crying
    private var watchT = 3f
    private var pendingSub = -1
    private var couchAmt = 0f
    private val mouthPainter = MouthPainter()
    private val props = Props()

    private var lastX = Int.MIN_VALUE
    private var lastY = Int.MIN_VALUE
    private var lastSide = 0
    private var running = false
    private var lastNs = 0L
    private val handler = Handler(Looper.getMainLooper())

    // ---- bitmaps -----------------------------------------------------------------------------------------------
    private fun bmp(name: String): Bitmap = ctx.assets.open(name).use { BitmapFactory.decodeStream(it) }
    private val bBody = Array(Spec.FRAMES) { bmp("body_$it.png") }
    private val bShoe = Array(Spec.FRAMES) { bmp("shoe_$it.png") }
    private val bBodyP = Array(Spec.FRAMES) { bmp("body_${it}_p.png") }
    private val bLeg = bmp("legbody.png")
    private val bLegP = bmp("legbody_p.png")
    private val bArmUp = bmp("arm_up.png")
    private val bArmUpP = bmp("arm_up_p.png")
    private val bArmFo = bmp("arm_fo.png")
    private val bArmFoP = bmp("arm_fo_p.png")
    private val bHair = bmp("hair.png")
    private val bCouch = bmp("couch.png")
    private val bIris = bmp("iris.png")
    private val full = RectF(0f, 0f, Spec.FW, Spec.FH)
    private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    // ---- public control ----------------------------------------------------------------------------------------------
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

    fun setPlatforms(list: List<RectF>) { rawPlats = list; refreshPlats() }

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

    fun setWatching(b: Boolean) { watching = b }
    fun forceWatch(sec: Float) { forceWatchUntil = System.currentTimeMillis() + (sec * 1000).toLong() }
    fun forceCry() { forceWatch(14f); pendingSub = 3; if (state == S.WATCH) { watchSub = 3; watchT = 6f; pendingSub = -1 } }
    fun forceEvil() { if (evilPhase == 0 && state != S.DRAGGED && state != S.SNAP) setState(S.TRANSFORM) }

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

    // ---- simulation -----------------------------------------------------------------------------------------------------
    private fun contactOffset() = halfH * abs(cos(angle)) + halfW * abs(sin(angle))
    private fun effMood(): Mood = when {
        state == S.DRAGGED && stateT > 3.5f -> Mood.ANGRY
        state == S.WATCH -> when (watchSub) { 1 -> Mood.LAUGH; 2 -> Mood.SCARED; 3 -> Mood.CRY; else -> Mood.CURIOUS }
        evilAmt > 0.5f && (mood == Mood.HAPPY || mood == Mood.CURIOUS || mood == Mood.SLEEPY) -> Mood.EVIL
        else -> mood
    }

    private fun step(dt: Float) {
        t += dt; stateT += dt
        annoy = max(0f, annoy - dt * 0.12f)
        if (bumpT > 0f) bumpT -= dt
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
        val ta = if (state == S.FALLEN) fallSide * PI_F / 2f else if (state == S.WATCH && watchSub == 1) -0.07f else 0f
        av += (wrapPi(ta - angle) * 90f - av * 7f) * dt     // slightly springy: he swings after being let go
        angle += av * dt
        cx = cx.coerceIn(halfW, max(halfW, screenW - halfW))
        cy = cy.coerceIn(halfH * 0.6f, max(halfH, screenH - halfH * 0.6f))
    }

    private fun freeStep(dt: Float) {
        val evSp = if (evilPhase == 2) 1.4f else 1f
        val walking = state == S.WALK || state == S.RUN || state == S.FOLLOW
        if (grounded) {
            val target = when (state) {
                S.WALK -> facing * 70f * d * evSp
                S.RUN -> facing * 200f * d * evSp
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
        val prevCx = cx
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

        // icons and widgets are solid from the sides: bump into them (or climb them)
        if (abs(angle) < 0.6f) sideCollisions(prevCx)

        val c = contactOffset()
        var foot = cy + c
        // ...and you can land on top of them (one-way: you can jump up through from below)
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

    private fun sideCollisions(prevCx: Float) {
        val bt = cy + halfH
        val tp = cy - halfH
        for (p in plats) {
            if (bt <= p.top + 6f * d || tp >= p.bottom - 6f * d) continue      // above or below it
            val l = cx - halfW
            val r = cx + halfW
            if (r <= p.left || l >= p.right) continue
            if (prevCx + halfW > p.left && prevCx - halfW < p.right) continue  // already in its column (jumping up through it)
            val fromLeft = prevCx < (p.left + p.right) / 2f
            cx = if (fromLeft) p.left - halfW else p.right + halfW
            if (state == S.WALK || state == S.RUN || state == S.FOLLOW) {
                vx = 0f
                if (state != S.FOLLOW) { facing = if (fromLeft) -1 else 1; bumpT = 0.35f; squash = -0.08f }
            } else {
                vx = -vx * 0.3f
            }
        }
    }

    // ---- climbing --------------------------------------------------------------------------------------------------------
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
            if (near < -6f * d || near > 10f * d) continue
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

    private fun sameRect(a: RectF, b: RectF) = abs(a.left - b.left) < 12f * d && abs(a.top - b.top) < 12f * d

    /** Jump onto [target] (or a random reachable platform above him). */
    private fun jumpToPlatform(target: RectF? = null): Boolean {
        val foot = cy + halfH
        val p = target ?: plats.filter {
            it.top < foot - bodyH * 0.35f && foot - it.top < 2.5f * bodyH &&
                abs((it.left + it.right) / 2f - cx) < 5f * bodyH
        }.randomOrNull() ?: return false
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

    // ---- drag / throw ---------------------------------------------------------------------------------------------------------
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
        goal = null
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
            if (tgt != null && hypot(cx - tgt.first, cy - tgt.second) < bodyH * 3.5f) {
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
        if (state == S.WATCH) { watchSub = 2; watchT = 1.3f; squash = 0.16f; return }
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

    // ---- camera perch ------------------------------------------------------------------------------------------------------------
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

    // ---- landing / states ---------------------------------------------------------------------------------------------------------------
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
            S.LOOK, S.PERCH, S.SIT, S.WATCH -> Mood.CURIOUS
            S.SLEEP, S.WAKE -> Mood.SLEEPY
            S.DRAGGED, S.FLY, S.TRANSFORM -> Mood.SCARED
            S.FALLEN -> if (bigFall) Mood.DIZZY else if (Random.nextFloat() < 0.3f) Mood.CRY else Mood.OUCH
            S.GETUP -> if (annoy >= 3f) Mood.ANGRY else Mood.CURIOUS
            S.RESTORE -> Mood.DIZZY
        }
        if (s == S.FALLEN && mood == Mood.CRY) fallDur += 1.4f
        if (s == S.WATCH) {
            watchSub = 0; watchT = rnd(2f, 3.5f)
            if (pendingSub >= 0) { watchSub = pendingSub; watchT = 6f; pendingSub = -1 }
        }
        if (s == S.TRANSFORM) evilPhase = 1
        if (s == S.RESTORE) evilPhase = 3
    }

    // ---- behaviour ------------------------------------------------------------------------------------------------------------------------------
    private fun brain(dt: Float) {
        if (touch == T.PENDING && SystemClock.uptimeMillis() - downTime > 260) startDrag()
        if (evilPhase == 2) {
            evilAmt = lerp(evilAmt, 1f, dt * 6f)
            evilT += dt
            if (evilT > evilDur && (state == S.IDLE || state == S.PERCH || state == S.WATCH || state == S.WALK || state == S.SIT)) setState(S.RESTORE)
        }
        when (state) {
            S.DRAGGED, S.FLY, S.SNAP, S.CLIMB -> return
            S.FALLEN -> { if (stateT > fallDur) setState(S.GETUP); return }
            S.TRANSFORM -> {
                evilAmt = min(1f, stateT / 2.2f)
                if (stateT > 2.4f) { evilPhase = 2; evilT = 0f; evilDur = rnd(14f, 24f); evilAmt = 1f; setState(if (!physics) S.PERCH else S.IDLE) }
                return
            }
            S.RESTORE -> {
                evilAmt = max(0f, 1f - stateT / 1.6f)
                if (stateT > 1.8f) { evilPhase = 0; evilAmt = 0f; setState(if (!physics) S.PERCH else S.IDLE) }
                return
            }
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

    private fun maybeEvil(): Boolean {
        if (evilPhase != 0 || Random.nextFloat() > 0.012f) return false     // rare: roughly once every few minutes
        setState(S.TRANSFORM)
        return true
    }

    private fun watchBrain(dt: Float) {
        watchT -= dt
        if (watchT <= 0f) {
            val r = Random.nextFloat()
            when {
                r < 0.04f && evilPhase == 0 -> { setState(S.TRANSFORM); return }
                r < 0.40f -> { watchSub = 1; watchT = rnd(3.5f, 5.2f) }      // laugh
                r < 0.50f -> { watchSub = 3; watchT = rnd(4.2f, 6f) }        // cry
                r < 0.60f -> { watchSub = 2; watchT = 1.4f }                 // gasp
                else -> { watchSub = 0; watchT = rnd(3f, 5f) }               // munch popcorn
            }
        }
        if (watchSub == 1 && Random.nextFloat() < dt * 16f) {                // popcorn flies out while laughing
            props.emit(Spec.MOUTH_CX[0] + rnd(-12f, 12f), Spec.MOUTH_Y + 10f, rnd(-120f, 120f), -rnd(120f, 300f))
        }
        if (watchSub == 0 && Random.nextFloat() < dt * 1.2f) {
            props.emit(armA.hx + rnd(-8f, 8f), armA.hy - 30f, rnd(-40f, 40f), -rnd(60f, 140f))
        }
    }

    private fun pinnedBrain(dt: Float) {
        if (kickT > 0f) kickT -= dt
        val wantWatch = watching || System.currentTimeMillis() < forceWatchUntil
        when (state) {
            S.WATCH -> if (!wantWatch) setState(S.PERCH) else watchBrain(dt)
            S.PERCH -> {
                if (wantWatch) { setState(S.WATCH); return }
                idleT += dt
                if (idleT > 30f) setState(S.SLEEP)
                else {
                    brainT -= dt
                    if (brainT <= 0f) pinnedAction()
                }
            }
            S.SLEEP -> if (wantWatch) setState(S.WAKE)
            S.WAVE, S.LOOK -> if (wantWatch) setState(S.WATCH) else if (stateT > actionDur) setState(S.PERCH)
            else -> setState(S.PERCH)
        }
    }

    private fun pinnedAction() {
        if (maybeEvil()) return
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
        val wantWatch = System.currentTimeMillis() < forceWatchUntil
        when (state) {
            S.WATCH -> if (!wantWatch || followActive) setState(S.IDLE) else watchBrain(dt)
            S.SLEEP -> setState(S.WAKE)
            S.PERCH -> setState(S.IDLE)
            S.SIT -> when {
                followActive -> setState(S.FOLLOW)
                stateT > sitDur -> setState(S.IDLE)
            }
            S.FOLLOW -> followBrain()
            else -> when {
                followActive -> setState(S.FOLLOW)
                wantWatch && grounded -> setState(S.WATCH)
                goal != null -> pursueGoal(dt)
                else -> {
                    brainT -= dt
                    if (brainT <= 0f) pickAction()
                }
            }
        }
    }

    private fun hop() { if (grounded) { vy = -950f * d; squash = 0.18f }; brainT = 1.2f }

    private fun pickAction() {
        if (maybeEvil()) return
        val r = Random.nextFloat()
        when {
            r < 0.14f -> { facing = if (Random.nextBoolean()) 1 else -1; setState(S.WALK); brainT = rnd(1.5f, 4f) }
            r < 0.22f -> { facing = if (Random.nextBoolean()) 1 else -1; setState(S.RUN); brainT = rnd(1f, 2.2f) }
            r < 0.28f -> hop()
            r < 0.62f -> { if (!startGoal()) hop() }                    // go and visit an icon or widget
            r < 0.72f -> { setState(S.WAVE); actionDur = 1.6f; brainT = 1.6f }
            r < 0.82f -> { setState(S.LOOK); brainT = rnd(1.5f, 3f) }
            r < 0.93f -> { setState(S.SIT); sitDur = rnd(3f, 7f) }
            else -> { setState(S.IDLE); brainT = rnd(1f, 2.5f) }
        }
    }

    /** Pick an icon / widget to go to: usually one he can just reach, often one higher up. */
    private fun startGoal(): Boolean {
        if (plats.isEmpty()) return false
        val foot = cy + halfH
        val here = standPlat
        val cands = plats.filter { it !== here && (foot - it.top) < 2.5f * bodyH && it.width() > halfW * 1.2f }
        if (cands.isEmpty()) return false
        val higher = cands.filter { it.top < foot - bodyH * 0.3f }
        val pool = if (higher.isNotEmpty() && Random.nextFloat() < 0.65f) higher else cands
        goal = pool.random()
        goalT = 14f
        return true
    }

    private fun pursueGoal(dt: Float) {
        val g = goal ?: return
        goalT -= dt
        val cur = plats.firstOrNull { sameRect(it, g) }
        if (cur == null || goalT <= 0f) { goal = null; return }
        goal = cur
        val sp = standPlat
        if (sp != null && sameRect(sp, cur)) {                      // arrived: sit on it with legs dangling
            goal = null
            setState(S.SIT); sitDur = rnd(3f, 7f)
            return
        }
        val foot = cy + halfH
        val rise = foot - cur.top
        val gx = (cur.left + cur.right) / 2f
        val dx = gx - cx
        if (grounded && rise > bodyH * 0.3f && rise < 2.5f * bodyH && abs(dx) < 4.5f * bodyH) {
            if (!jumpToPlatform(cur)) goal = null
            return
        }
        // otherwise walk towards it
        facing = if (dx > 0f) 1 else -1
        if (state != S.WALK && state != S.RUN) setState(if (abs(dx) > 8f * bodyH) S.RUN else S.WALK)
        brainT = 0.5f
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

    // ---- animation ---------------------------------------------------------------------------------------------------------------------------------
    private fun pose(l: Limb, e: Float, cl: Float, cf: Float, dt: Float, bend: Float = 0f) =
        l.set(e, cl, cf, dt * 14f, bend)

    private fun smooth01(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    private fun animate(dt: Float) {
        val speed = abs(vx)
        val moving = grounded && speed > 12f * d && physics
        if (moving) phase += dt * (6f + speed / (22f * d))
        armA.ikWant = false; armB.ikWant = false

        evilVis = if (evilPhase == 1) (evilAmt + 0.25f * sin(t * 38f) * (1f - evilAmt)).coerceIn(0f, 1f) else evilAmt
        couchAmt = lerp(couchAmt, if (state == S.WATCH) 1f else 0f, dt * 5f)
        props.update(dt)

        // turn to face where he is walking (a real turn-around through the front view)
        val ty = if (moving && (state == S.WALK || state == S.RUN || state == S.FOLLOW)) facing * 84f else 0f
        yaw = lerp(yaw, ty, dt * 9f)
        val psi = rad(abs(yaw))
        val side = sin(psi)
        val cs = cos(psi)

        val perch = state == S.PERCH || (!physics && state == S.SLEEP) || state == S.WATCH ||
            ((state == S.SIT || state == S.SLEEP) && standPlat != null)
        val floorSit = physics && (state == S.SIT || state == S.SLEEP) && standPlat == null
        var tShift = 0f
        var tSit = 0f
        var tRock = 0f
        var tBob = 0f
        var tLA = 0f
        var tLB = 0f
        val s = sin(phase)
        val mood0 = effMood()
        val sob = (sin(t * 3.3f) * 0.5f + 0.5f).let { it * it }
        val mouthPt = Spec.MOUTH_CX[0] to (Spec.MOUTH_Y + 8f)
        val bagA = 92f to 372f
        var chewing = false

        when {
            state == S.TRANSFORM -> {                        // shaking violently while he turns purple
                pose(armA, 110f + sin(t * 33f) * 35f, 1f, 0.2f, dt); pose(armB, 110f + sin(t * 33f + 1.5f) * 35f, 1f, 0.2f, dt)
                pose(legA, 15f + sin(t * 30f) * 12f, 0.7f, 0.7f, dt); pose(legB, 15f - sin(t * 30f) * 12f, 0.7f, 0.7f, dt)
                tRock = sin(t * 31f) * 9f * min(1f, stateT * 2f); tBob = abs(sin(t * 27f)) * 6f
                squash = 0.12f * sin(t * 29f); squashV = 0f
            }
            state == S.RESTORE -> {
                pose(armA, 35f, 1f, 0f, dt, 20f); pose(armB, 35f, 1f, 0f, dt, 20f)
                tRock = sin(t * 24f) * 6f * (1f - stateT / 1.8f)
            }
            state == S.DRAGGED -> {                         // full-on struggle
                val a = sin(t * 18f); val b = sin(t * 18f + 1.6f)
                pose(armA, 140f + a * 30f, 1f, 0.3f, dt, 25f * a); pose(armB, 140f + b * 30f, 1f, 0.3f, dt, 25f * b)
                pose(legA, 25f + sin(t * 20f) * 22f, 0.6f, 0.8f, dt); pose(legB, 25f + sin(t * 20f + 2.4f) * 22f, 0.6f, 0.8f, dt)
                tLA = max(0f, sin(t * 20f)) * 10f; tLB = max(0f, sin(t * 20f + 2.4f)) * 10f
                tRock = sin(t * 15f) * 7f
            }
            state == S.CLIMB -> {
                pose(armA, 150f + s * 22f, 0.5f, 0.85f, dt, 15f); pose(armB, 150f - s * 22f, 0.5f, 0.85f, dt, 15f)
                pose(legA, 14f + s * 12f, 0.6f, 0.8f, dt); pose(legB, 14f - s * 12f, 0.6f, 0.8f, dt)
                tLA = max(0f, s) * 14f; tLB = max(0f, -s) * 14f
                tRock = s * 3f
                if (climbPhase == 1) { pose(armA, 70f, 1f, 0f, dt); pose(armB, 70f, 1f, 0f, dt) }
            }
            state == S.SNAP -> {
                pose(armA, 120f, 1f, 0.3f, dt); pose(armB, 120f, 1f, 0.3f, dt)
                pose(legA, 18f, 1f, 0.2f, dt); pose(legB, 18f, 1f, 0.2f, dt)
            }
            state == S.FLY || (!grounded && physics) -> {
                pose(armA, 105f + sin(t * 12f) * 20f, 1f, 0.3f, dt); pose(armB, 105f + sin(t * 12f + 1f) * 20f, 1f, 0.3f, dt)
                pose(legA, 24f + sin(t * 10f) * 8f, 0.7f, 0.7f, dt); pose(legB, 24f + sin(t * 10f + 1.3f) * 8f, 0.7f, 0.7f, dt)
                tLA = 4f; tLB = 4f
            }
            state == S.FALLEN -> {
                pose(legA, 18f, 1f, 0f, dt); pose(legB, 18f, 1f, 0f, dt)
                if (mood == Mood.CRY) {                      // sits there rubbing his eyes
                    armA.reach(110f + cos(t * 9f) * 6f, 134f + sin(t * 9f) * 5f)
                    armB.reach(152f + cos(t * 9f + PI_F) * 6f, 134f + sin(t * 9f + PI_F) * 5f)
                    tRock = sin(t * 17f) * 2.5f
                } else { pose(armA, 75f, 1f, 0f, dt); pose(armB, 75f, 1f, 0f, dt) }
            }
            state == S.GETUP -> {
                pose(armA, 55f + sin(t * 12f) * 20f, 1f, 0f, dt); pose(armB, 55f - sin(t * 12f) * 20f, 1f, 0f, dt)
                pose(legA, 6f, 1f, 0f, dt); pose(legB, 6f, 1f, 0f, dt)
            }
            state == S.WATCH -> {                            // on the couch with a bag of popcorn
                pose(legA, 6f + sin(t * 2.2f) * 9f, 0.5f, 0.85f, dt); pose(legB, 6f + sin(t * 2.2f + 2.4f) * 9f, 0.5f, 0.85f, dt)
                armA.reach(bagA.first + sin(t * 20f) * (if (watchSub == 1) 3f else 0f), bagA.second)
                when (watchSub) {
                    0 -> {                                   // hand: bag -> mouth -> chew
                        val u = (t * 0.72f) % 1f
                        val p = sin(u * 2f * PI_F - PI_F / 2f) * 0.5f + 0.5f
                        armB.reach(lerp(112f, mouthPt.first + 4f, p), lerp(352f, mouthPt.second - 2f, p))
                        chewing = p > 0.82f
                        tBob = if (chewing) abs(sin(t * 12f)) * 1.5f else 0f
                    }
                    1 -> {                                   // big laugh: slaps his knee, whole body shakes
                        armB.reach(228f, 392f - max(0f, sin(t * 12f)) * 22f)
                        tRock = sin(t * 11f) * 4f; tBob = abs(sin(t * 13f)) * 7f
                    }
                    2 -> {                                   // gasp: hands to cheeks
                        armA.reach(76f, 222f); armB.reach(250f, 222f)
                    }
                    else -> {                                // crying: both hands rub his eyes
                        armA.reach(110f + cos(t * 9f) * 6f, 134f + sin(t * 9f) * 5f)
                        armB.reach(152f + cos(t * 9f + PI_F) * 6f, 134f + sin(t * 9f + PI_F) * 5f)
                        tRock = sin(t * 17f) * 2.2f; tBob = abs(sin(t * 8.5f)) * 3f * (0.4f + sob)
                    }
                }
            }
            state == S.WAVE -> {
                pose(armA, 6f, 1f, 0f, dt); pose(armB, 150f + sin(t * 14f) * 20f, 1f, 0.2f, dt, 12f * sin(t * 14f))
                pose(legA, 3f, 1f, 0f, dt); pose(legB, 3f, 1f, 0f, dt)
            }
            state == S.WAKE -> {
                pose(armA, 170f + sin(t * 3f) * 6f, 0.7f, 0.3f, dt); pose(armB, 170f + sin(t * 3f) * 6f, 0.7f, 0.3f, dt)
                pose(legA, 3f, 1f, 0f, dt); pose(legB, 3f, 1f, 0f, dt)
            }
            perch -> {                                       // legs dangling over an edge
                val kick = if (kickT > 0f) 1f else 0f
                val f = 2.2f + kick * 5f
                val a = 14f + kick * 22f
                pose(legA, sin(t * f) * a + 4f, 0.5f, 0.85f, dt); pose(legB, sin(t * f + PI_F * 0.9f) * a + 4f, 0.5f, 0.85f, dt)
                pose(armA, 8f, 1f, 0f, dt); pose(armB, 8f, 1f, 0f, dt)
                if (state == S.SLEEP) { pose(armA, 3f, 1f, 0f, dt); pose(armB, 3f, 1f, 0f, dt) }
                if (standPlat != null && physics) tShift = Spec.SEAT_DROP
            }
            floorSit -> {
                tSit = 1f
                pose(armA, 25f, 1f, 0f, dt); pose(armB, 25f, 1f, 0f, dt)
                pose(legA, 10f, 1f, 0f, dt); pose(legB, 10f, 1f, 0f, dt)
            }
            moving -> {                                      // arms and legs swing front/back, which you see in his side view
                val run = speed > 120f * d
                val aw = if (run) 34f else 20f
                val lw = if (run) 38f else 26f
                pose(armA, s * aw, 0.25f, 1f, dt, 10f + 8f * abs(s)); pose(armB, -s * aw, 0.25f, 1f, dt, 10f + 8f * abs(s))
                pose(legA, s * lw, 0.15f, 1f, dt); pose(legB, -s * lw, 0.15f, 1f, dt)
                tLA = max(0f, s) * (if (run) 14f else 9f); tLB = max(0f, -s) * (if (run) 14f else 9f)
                tRock = s * (if (run) 4f else 2f) * (1f - side)
                tBob = abs(s) * (if (run) 7f else 4f)
            }
            else -> {
                if (evilPhase == 2) {                        // evil: arms bent up like claws
                    pose(armA, 45f + sin(t * 5f) * 8f, 1f, 0.2f, dt, 40f); pose(armB, 45f + sin(t * 5f + 1f) * 8f, 1f, 0.2f, dt, 40f)
                } else {
                    pose(armA, 5f + sin(t * 1.6f) * 2f, 1f, 0f, dt); pose(armB, 5f + sin(t * 1.6f + 1f) * 2f, 1f, 0f, dt)
                }
                pose(legA, 0f, 1f, 0f, dt); pose(legB, 0f, 1f, 0f, dt)
            }
        }
        if (bumpT > 0f) { pose(armA, 60f, 1f, 0.2f, dt); pose(armB, 60f, 1f, 0.2f, dt) }
        liftA = lerp(liftA, tLA, dt * 25f); liftB = lerp(liftB, tLB, dt * 25f)
        rock = lerp(rock, tRock, dt * 12f); bob = lerp(bob, tBob, dt * 20f)
        sitAmt = lerp(sitAmt, tSit, dt * 8f)
        shift = lerp(shift, tShift, dt * 10f)
        armA.solve(Spec.AXIS - Spec.ARM_LAT * cs, Spec.SHOULDER_Y, psi, dt)
        armB.solve(Spec.AXIS + Spec.ARM_LAT * cs, Spec.SHOULDER_Y, psi, dt)

        // face -----------------------------------------------------------------------------------------------
        val m = mood0
        if (followActive || state == S.DRAGGED) {
            lookTx = ((fingerX - cx) / (bodyH * 0.8f)).coerceIn(-1f, 1f)
            lookTy = ((fingerY - cy) / (bodyH * 0.8f)).coerceIn(-1f, 1f)
        } else if (state == S.WATCH && watchSub != 3) {
            lookTx = 0f + sin(t * 0.7f) * 0.25f; lookTy = -0.35f          // staring at the screen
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
        var gS = 0.5f       // mouth: smile (+) / frown (-)
        var gO = 0.12f      // mouth: open amount
        var gW = 1f         // mouth: width
        when (m) {
            Mood.HAPPY -> { gTop = 0.15f; gBot = 0.24f; gIris = 1.05f; gS = 0.9f; gO = if (state == S.RUN) 0.45f else 0.22f; gW = 1.05f }
            Mood.CURIOUS -> { gTop = 0.08f; gBot = 0.06f; gS = 0.15f; gO = 0.3f; gW = 0.55f }
            Mood.SCARED -> { gTop = 0f; gBot = 0f; gIris = 0.78f; gS = -0.35f; gO = 0.6f + 0.35f * abs(sin(t * 8f)); gW = 0.85f }
            Mood.DIZZY -> { gTop = 0.1f; gBot = 0.08f; gS = -0.1f; gO = 0.4f + 0.2f * sin(t * 7f); gW = 0.8f }
            Mood.SLEEPY -> { gTop = 0.5f; gBot = 0.28f; gS = 0f; gO = 0.05f; gW = 0.65f }
            Mood.ANGRY -> { gTop = 0.3f; gBot = 0.1f; gTilt = 0.22f; gIris = 0.95f; gS = -0.85f; gO = 0.25f; gW = 1.0f }
            Mood.OUCH -> { gTop = 0.55f; gBot = 0.5f; gS = -0.55f; gO = 0.2f; gW = 0.9f }
            Mood.LAUGH -> {                                   // eyes squeezed shut, huge open mouth, like the popcorn clip
                gTop = 0.46f; gBot = 0.52f; gIris = 1f; gS = 1f; gO = 0.9f + 0.1f * sin(t * 13f); gW = 1.3f
                tongueUp = 0.5f + 0.5f * sin(t * 10f)
            }
            Mood.CRY -> {
                gTop = 0.5f; gBot = 0.45f; gTilt = -0.2f; gS = -0.8f; gO = 0.55f + 0.3f * sob; gW = 1.15f
                tongueUp = sob
            }
            Mood.EVIL -> { gTop = 0.3f; gBot = 0.12f; gTilt = 0.25f; gIris = 0.6f; gS = 0.75f; gO = 0.5f + 0.12f * sin(t * 9f); gW = 1.15f }
        }
        if (state == S.WATCH && watchSub == 0) { gS = 0.6f; gW = 0.9f; gO = if (chewing) 0.12f + 0.3f * (sin(t * 14f) * 0.5f + 0.5f) else 0.12f }
        if (state == S.SLEEP) { gTop = 0.56f; gBot = 0.56f; gS = 0f; gO = 0.1f + 0.06f * sin(t * 2f); gW = 0.5f }
        if (state == S.WAKE) { gS = 0f; gO = max(0.1f, sin(stateT * PI_F / 1.6f)); gW = 0.8f }
        if (m != Mood.LAUGH && m != Mood.CRY) tongueUp = lerp(tongueUp, 0f, dt * 6f)
        val bl = if (blinkLeft > 0f) 1f else 0f
        lidTop = lerp(lidTop, lerp(gTop, 0.52f, bl), dt * 24f)
        lidBot = lerp(lidBot, lerp(gBot, 0.52f, bl), dt * 24f)
        lidTilt = lerp(lidTilt, gTilt, dt * 12f)
        irisScale = lerp(irisScale, gIris, dt * 10f)
        mouthS = lerp(mouthS, gS, dt * 12f)
        mouthO = lerp(mouthO, gO, dt * 12f)
        mouthW = lerp(mouthW, gW, dt * 12f)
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
        state == S.DRAGGED || state == S.SNAP || state == S.FALLEN || state == S.GETUP || evilAmt > 0.02f -> winDrag
        state == S.WATCH || couchAmt > 0.02f -> winWatch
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

    // ---- touch --------------------------------------------------------------------------------------------------------------------------------------------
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
                    goal = null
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

    // ---- drawing --------------------------------------------------------------------------------------------------------------------------------------------------
    private fun paint(col: Int, style: Paint.Style = Paint.Style.FILL, w: Float = 0f) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = col; this.style = style; strokeWidth = w
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }

    private val ER = Spec.HRY
    private val pBase = paint(0xFF26262C.toInt())
    private val pSclera = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            -14f, -18f, ER * 1.5f,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFF3F1EA.toInt(), 0xFFC9C8C2.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
    }
    private val pVignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(
            0f, 0f, ER,
            intArrayOf(0x00000000, 0x00000000, 0x66000000), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP
        )
    }
    private val pLid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, -ER, 0f, ER,
            intArrayOf(0xFFC98512.toInt(), 0xFFE8A62A.toInt(), 0xFFF2BE45.toInt()),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
    }
    private val pLidEdge = paint(0x55782800, Paint.Style.STROKE, 1.6f)
    private val pGlint = paint(0xCCFFFFFF.toInt())
    private val pMouthDark = paint(0xFF2A0C10.toInt())
    private val pMouthLine = paint(0xFF3A160E.toInt(), Paint.Style.STROKE, 3.4f)
    private val pLip = paint(0x883A160E.toInt(), Paint.Style.STROKE, 1.8f)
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
    private val clipPath = Path()
    private val tmp = Path()
    private val mp = Path()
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
        val mirror = yaw < 0f
        val ay = abs(yaw).coerceIn(0f, 89.9f)
        val fi = ay / 90f * (Spec.FRAMES - 1)
        val i0 = min(floor(fi).toInt(), Spec.FRAMES - 2)
        val fr = fi - i0
        val psi = rad(ay)
        val cs = cos(psi)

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
        if (mirror) c.scale(-1f, 1f, Spec.AXIS, 0f)

        if (couchAmt > 0.02f) drawCouch(c)

        // far leg, near leg
        drawLeg(c, legB, +Spec.LEG_LAT * cs, liftB, psi, i0, fr)
        drawLeg(c, legA, -Spec.LEG_LAT * cs, liftA, psi, i0, fr)

        c.save()
        c.translate(0f, -bob)
        c.rotate(rock, Spec.AXIS, Spec.HIP_Y)
        val bFront = armB.ikAmt > 0.3f
        if (!bFront) drawArm(c, armB, +Spec.ARM_LAT * cs)         // far arm, behind the body
        drawEye(c, i0, fr, mirror, ay)
        pair(c, bBody[i0], bBodyP[i0], 255)
        if (fr > 0.02f) pair(c, bBody[i0 + 1], bBodyP[i0 + 1], (255 * fr).toInt())
        drawHair(c, i0, fr, psi)
        drawMouth(c, i0, fr)
        if (m == Mood.CRY) {
            val ecx = lerp(Spec.EYE_CX[i0], Spec.EYE_CX[i0 + 1], fr)
            props.drawTears(c, ecx, Spec.HY, ER, t, (sin(t * 3.3f) * 0.5f + 0.5f).let { it * it })
        }
        if (couchAmt > 0.3f) props.drawBag(c, armA.hx + 3f, armA.hy - 14f, 6f * sin(t * 2f) + (if (watchSub == 1) sin(t * 20f) * 3f else 0f), true)
        props.drawBits(c)
        drawArm(c, armA, -Spec.ARM_LAT * cs)                      // near arm, in front
        if (bFront) drawArm(c, armB, +Spec.ARM_LAT * cs)
        c.restore()
        c.restore()
        drawFx(c, m)
    }

    /** Draws the normal sprite, the purple one, or a blend of both while he is changing. */
    private fun pair(c: Canvas, n: Bitmap, p: Bitmap, a: Int) {
        val e = evilVis
        if (e < 0.02f) { bp.alpha = a; c.drawBitmap(n, null, full, bp) }
        else if (e > 0.98f) { bp.alpha = a; c.drawBitmap(p, null, full, bp) }
        else {
            bp.alpha = a; c.drawBitmap(n, null, full, bp)
            bp.alpha = (a * e).toInt(); c.drawBitmap(p, null, full, bp)
        }
        bp.alpha = 255
    }

    private fun drawArm(c: Canvas, l: Limb, dx: Float) {
        val ax = Spec.AXIS
        c.save()
        c.translate(dx, 0f)
        c.rotate(l.t1, ax, Spec.SHOULDER_Y)
        c.scale(1f, l.s1, ax, Spec.SHOULDER_Y)
        pair(c, bArmUp, bArmUpP, 255)
        c.restore()
        c.save()                                                 // forearm + glove, hinged at the elbow
        c.translate(l.ex - ax, l.ey - Spec.ELBOW_Y)
        c.rotate(l.t2, ax, Spec.ELBOW_Y)
        c.scale(1f, l.s2, ax, Spec.ELBOW_Y)
        pair(c, bArmFo, bArmFoP, 255)
        c.restore()
    }

    private fun drawLeg(c: Canvas, l: Limb, dx: Float, lift: Float, psi: Float, i0: Int, fr: Float) {
        val sy = 1f - 0.6f * sitAmt
        c.save()
        c.translate(dx, -lift)
        c.scale(1f, sy, 0f, Spec.HIP_Y)
        c.rotate(l.fkAngle(psi), Spec.AXIS, Spec.HIP_Y)
        pair(c, bLeg, bLegP, 255)
        c.drawBitmap(bShoe[i0], null, full, bp)
        if (fr > 0.02f) {
            bp.alpha = (255 * fr).toInt()
            c.drawBitmap(bShoe[i0 + 1], null, full, bp)
            bp.alpha = 255
        }
        c.restore()
    }

    /** A chunky couch in his own soft style: he sits on the seat with his legs over the front. */
    private fun drawCouch(c: Canvas) {
        val a = couchAmt.coerceIn(0f, 1f)
        val left = Spec.AXIS - Spec.COUCH_W / 2f
        val top = Spec.COUCH_SEAT_Y - Spec.COUCH_SEAT_IN
        val sc = 0.55f + 0.45f * (1f - (1f - a) * (1f - a)) + 0.06f * sin(a * PI_F)
        c.save()
        c.scale(sc, sc, Spec.AXIS, top + Spec.COUCH_H)
        bp.alpha = (255 * min(1f, a * 2f)).toInt()
        rf.set(left, top, left + Spec.COUCH_W, top + Spec.COUCH_H)
        c.drawBitmap(bCouch, null, rf, bp)
        bp.alpha = 255
        c.restore()
    }

    /** Wild purple hair grows on top of his head; the goggles are cut out so they stay in front. */
    private fun drawHair(c: Canvas, i0: Int, fr: Float, psi: Float) {
        val a = evilVis
        if (a < 0.02f) return
        val hcx = lerp(Spec.HOLE_CX[i0], Spec.HOLE_CX[i0 + 1], fr)
        val hrx = max(1f, lerp(Spec.HOLE_RX[i0], Spec.HOLE_RX[i0 + 1], fr))
        c.save()
        clipPath.reset()
        val rx = hrx * 1.24f + 22f * sin(psi) + 3f
        clipPath.addOval(hcx - rx, Spec.HY - ER * 1.2f, hcx + rx, Spec.HY + ER * 1.2f, Path.Direction.CW)
        c.clipOutPath(clipPath)
        val g = (0.35f + 0.65f * a) * (1f + 0.1f * sin(a * PI_F)) * (1f + 0.02f * sin(t * 9f))
        c.translate(Spec.AXIS, Spec.HAIR_Y)
        c.scale(g, g)
        bp.alpha = (255 * min(1f, a * 1.7f)).toInt()
        rf.set(-Spec.HAIR_W / 2f, -Spec.HAIR_H / 2f, Spec.HAIR_W / 2f, Spec.HAIR_H / 2f)
        c.drawBitmap(bHair, null, rf, bp)
        bp.alpha = 255
        c.restore()
    }

    /** The eye sits recessed behind the goggle glass, so it slides sideways as he turns. */
    private fun drawEye(c: Canvas, i0: Int, fr: Float, mirror: Boolean, ay: Float) {
        val hcx = lerp(Spec.HOLE_CX[i0], Spec.HOLE_CX[i0 + 1], fr)
        val hrx = max(1f, lerp(Spec.HOLE_RX[i0], Spec.HOLE_RX[i0 + 1], fr))
        val ecx = lerp(Spec.EYE_CX[i0], Spec.EYE_CX[i0 + 1], fr)
        val hy = Spec.HY
        c.save()
        clipPath.reset()
        clipPath.addOval(hcx - hrx * 1.05f, hy - ER * 1.05f, hcx + hrx * 1.05f, hy + ER * 1.05f, Path.Direction.CW)
        c.clipPath(clipPath)
        c.drawRect(hcx - hrx * 1.1f, hy - ER * 1.1f, hcx + hrx * 1.1f, hy + ER * 1.1f, pBase)
        val sx = max(0.02f, hrx / ER)
        c.translate(ecx, hy)
        c.scale(sx, 1f)
        clipPath.reset(); clipPath.addCircle(0f, 0f, ER * 1.02f, Path.Direction.CW)
        c.clipPath(clipPath)
        drawEyeContent(c, mirror, ay)
        c.restore()
    }

    private fun drawEyeContent(c: Canvas, mirror: Boolean, ay: Float) {
        eyeRect.set(-ER * 0.94f + 3f, -ER * 0.94f, ER * 0.94f + 3f, ER * 0.94f)
        c.drawOval(eyeRect, pSclera)

        // iris (cut from your picture), kept inside the eyeball; looks ahead while walking
        var lx = if (mirror) -lookX else lookX
        lx += min(1f, ay / 50f) * 0.55f
        var ox = 0.05f * ER + lx * 0.48f * ER
        var oy = 0.03f * ER + lookY * 0.42f * ER
        val dist = hypot(ox, oy)
        val lim = 0.5f * ER
        if (dist > lim) { ox *= lim / dist; oy *= lim / dist }
        val half = Spec.IRIS / 2f * irisScale
        c.save()
        c.translate(ox, oy)
        if (effMood() == Mood.DIZZY) c.rotate(t * 520f)
        rf.set(-half, -half, half, half)
        c.drawBitmap(bIris, null, rf, bp)
        c.restore()
        c.drawCircle(ox - half * 0.35f, oy - half * 0.4f, half * 0.16f, pGlint)

        // eyelids; tilt makes him look angry
        val top = -ER + 2f * ER * lidTop
        val bot = ER - 2f * ER * lidBot
        val tilt = lidTilt * ER
        tmp.reset()
        tmp.moveTo(-ER * 1.1f, -ER * 1.1f)
        tmp.lineTo(ER * 1.1f, -ER * 1.1f)
        tmp.lineTo(ER * 1.1f, top + tilt)
        tmp.quadTo(0f, top + 0.18f * ER, -ER * 1.1f, top - tilt)
        tmp.close()
        c.drawPath(tmp, pLid)
        c.drawPath(tmp, pLidEdge)
        tmp.reset()
        tmp.moveTo(-ER * 1.1f, ER * 1.1f)
        tmp.lineTo(ER * 1.1f, ER * 1.1f)
        tmp.lineTo(ER * 1.1f, bot)
        tmp.quadTo(0f, bot - 0.1f * ER, -ER * 1.1f, bot)
        tmp.close()
        c.drawPath(tmp, pLid)
        c.drawPath(tmp, pLidEdge)
        c.drawCircle(0f, 0f, ER, pVignette)
    }

    /** One smooth parametric mouth with proper teeth and tongue. */
    private fun drawMouth(c: Canvas, i0: Int, fr: Float) {
        val sc = lerp(Spec.MOUTH_SC[i0], Spec.MOUTH_SC[i0 + 1], fr)
        if (sc < 0.12f) return
        val mcx = lerp(Spec.MOUTH_CX[i0], Spec.MOUTH_CX[i0 + 1], fr)
        c.save()
        c.translate(mcx, Spec.MOUTH_Y)
        c.scale(sc, 1f)
        mouthPainter.draw(c, 58f * mouthW, mouthS.coerceIn(-1f, 1f), mouthO.coerceIn(0f, 1f), evilVis, tongueUp)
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
