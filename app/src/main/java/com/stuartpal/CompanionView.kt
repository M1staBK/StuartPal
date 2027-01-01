package com.stuartpal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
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
import kotlin.math.roundToInt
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

private const val COUCH_W = 640f         // logical size of the couch sprite
private const val COUCH_H = 280f
private const val COUCH_TOP = 282f          // body-sprite y of the top of the couch's backrest
private const val BUCKET_X = 578f           // popcorn bucket position on the couch sprite
private const val BUCKET_BOTTOM = 44f
private const val P_TEAR = 0
private const val P_KERNEL = 1
private const val P_STEAM = 2
private const val P_HEART = 3
private const val P_PEEL = 4
private const val P_RING = 5
private const val P_SPARK = 6

private class Part {
    var type = -1
    var x = 0f; var y = 0f; var vx = 0f; var vy = 0f
    var life = 0f; var max = 1f; var size = 1f; var rot = 0f; var vr = 0f
}

// Arms and legs are smooth tubes of triangles laid along shoulder -> elbow -> hand (hip -> knee -> ankle).
private const val MESH_W = 4
private const val MESH_H = 56

private fun wrapDeg(a: Float): Float {
    var x = a
    while (x > 180f) x -= 360f
    while (x < -180f) x += 360f
    return x
}

/** One arm or leg. side = -1: the one on the picture's left, +1: picture's right. */
private class Limb(val side: Float) {
    var e = 5f      // how far it is lifted away from hanging straight down (degrees)
    var cl = 1f     // how much of that lift goes sideways ...
    var cf = 0f     // ... and how much forwards (turned into screen angle using the yaw)
    var b = 0f      // elbow bend (arms only): extra lift of the forearm on top of [e], in the same plane
    fun set(te: Float, tcl: Float, tcf: Float, k: Float, tb: Float = 0f) {
        e = lerp(e, te, k); cl = lerp(cl, tcl, k); cf = lerp(cf, tcf, k); b = lerp(b, tb, k)
    }

    // ---- soft, rubbery arm physics (arms only) ----
    private var ve = 0f; private var vcl = 0f; private var vcf = 0f; private var vb = 0f
    var lag = 0f            // a slower copy of the arm's screen angle: the hand trails behind it, then catches up with a wobble
    var lagV = 0f

    /** Move towards a pose like a spring: it overshoots a little and settles, the forearm even looser than the upper arm. */
    fun drive(te: Float, tcl: Float, tcf: Float, tb: Float, dt: Float) {
        val h = min(dt, 0.033f)
        ve += (ARM_W2 * (te - e) - ARM_D * ve) * h; e += ve * h
        vcl += (ARM_W2 * (tcl - cl) - ARM_D * 1.3f * vcl) * h; cl += vcl * h
        vcf += (ARM_W2 * (tcf - cf) - ARM_D * 1.3f * vcf) * h; cf += vcf * h
        vb += (FORE_W2 * (tb - b) - FORE_D * vb) * h; b += vb * h
    }

    /** [target] = where the arm points on screen now; [push] = how hard the body's own acceleration shoves the hand (deg/s^2). */
    fun stepLag(target: Float, dt: Float, push: Float) {
        val h = min(dt, 0.033f)
        val err = wrapDeg(target - lag)
        lagV += (LAG_W2 * err - LAG_D * lagV + push) * h
        lag = wrapDeg(lag + lagV * h)
    }

    /** How far the hand trails the arm (degrees, negative = behind a clockwise swing), limited so it never folds over itself. */
    fun flop(target: Float): Float = wrapDeg(lag - target).coerceIn(-18f, 18f)

    fun kick(v: Float) { lagV += v }

    private companion object {
        const val ARM_W2 = 15f * 15f
        const val ARM_D = 2f * 0.9f * 15f
        const val FORE_W2 = 14f * 14f
        const val FORE_D = 2f * 0.9f * 14f
        const val LAG_W2 = 22f * 22f
        const val LAG_D = 2f * 0.75f * 22f
    }
    /** [sd] is the side of the picture this limb is drawn on (it swaps when he faces left); [psi] is signed: negative = turned to his left. */
    fun rot(psi: Float, extra: Float = 0f, sd: Float = side): Float {
        val er = rad(e + extra)
        val x = sin(er) * (sd * cl * cos(psi) + cf * sin(psi))
        val y = cos(er)
        return atan2(-x, y) * 180f / PI_F
    }
    /** How far the forearm is turned against the upper arm on screen (degrees). */
    fun bendScreen(psi: Float, sd: Float = side): Float = wrapDeg(rot(psi, b, sd) - rot(psi, 0f, sd))
}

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
        fun showWheel(x: Float, y: Float)
    }
    var host: Host? = null

    enum class S { IDLE, WALK, RUN, WAVE, LOOK, SIT, SLEEP, WAKE, DRAGGED, FLY, FALLEN, GETUP, FOLLOW, CLIMB, PERCH, SNAP, DANCE, TAUNT, CRY, TANTRUM, WATCH, BIT }
    enum class Mood { HAPPY, CURIOUS, SCARED, DIZZY, SLEEPY, ANGRY, OUCH, SILLY, SAD, CRYING, FURIOUS, LAUGHING, MUNCHING }
    private enum class Bit { BANANA, BUM, TAPGLASS, SNEEZE, HICCUP, LAUGH }
    private enum class T { NONE, PENDING, DRAG, FOLLOW, HOLD, CARRY }

    // ---- quick wheel (double tap and hold) and lock in place
    var locked = false
    /** Where to put a locked Stuart when he is rebuilt (size change, restart). */
    var startAt: Pair<Float, Float>? = null
    fun spot() = cx to cy
    private val followOn get() = context.getSharedPreferences("pal", Context.MODE_PRIVATE).getBoolean("follow", true)

    private fun buzz(kind: Int) {
        if (context.getSharedPreferences("pal", Context.MODE_PRIVATE).getBoolean("vibrate", true)) performHapticFeedback(kind)
    }
    var transformed = false                 // the Transform button: stays until pressed again
    private var morph = 0f                  // 0..1 how far into the red look he is
    private var lastTapUp = 0L
    private val singleTap = Runnable { knock() }
    private val openWheel = Runnable {
        if (touch == T.HOLD) {
            touch = T.NONE
            buzz(android.view.HapticFeedbackConstants.LONG_PRESS)
            host?.showWheel(cx, cy)
        }
    }

    // ---- size / units --------------------------------------------------------------------------------
    private val d = ctx.resources.displayMetrics.density
    private val bodyH = sizeDp * d
    private val ring = ringDp * d
    private val halfH = bodyH * 0.5f
    private val halfW = bodyH * 0.26f
    private val k = bodyH / Spec.FH
    private val G = 2600f * d
    /** Launch speed that carries his feet up [h] pixels. Every jump is sized from his own height, so he jumps the same number of body-heights at any size. */
    private fun jumpV(h: Float) = sqrt(2f * G * h)
    private val jumpMax = bodyH * 0.65f        // highest ledge he jumps onto; anything higher he climbs
    private val winFull = (bodyH + ring * 2).toInt()
    // One window size outside the physics mode, so the window never has to change size while he is moving
    // (a resize lands a frame late and used to flash a mis-placed or clipped sprite).
    private val winSmall = (bodyH * 1.5f).toInt()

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
    /** True when he must not move by himself: inside an app, or sitting on the camera. */
    private var parked = false                  // carried somewhere on his couch: stays there
    private val pinned: Boolean get() = !physics || onCamera || locked || (parked && state == S.WATCH)
    private var grabX = 0f
    private var grabY = 0f
    private val carry = Runnable { if (touch == T.PENDING && state == S.WATCH) startCarry() }

    private fun startCarry() {
        touch = T.CARRY; parked = true; onCamera = false; vx = 0f; vy = 0f
        grabX = cx - fingerX; grabY = cy - fingerY
        buzz(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    /** Only when let go right on the camera; anywhere beside or under it he stays where he is. */
    private fun onCameraSpot(t: Pair<Float, Float>) = abs(cx - t.first) < bodyH * 0.45f && abs(cy - t.second) < bodyH * 0.4f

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
    private var prevArmCx = 0f
    private var armVx = 0f
    private var prevArmVx = 0f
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
    private var climbT = 0f
    private var climbBan = RectF()
    private var climbBanUntil = 0L
    private var mantleT = 0f

    // snap (hop onto the camera)
    private var snapX0 = 0f
    private var snapY0 = 0f
    private var snapX1 = 0f
    private var snapY1 = 0f
    private var snapT = 0f
    private var snapPlat: RectF? = null     // set when the hop ends on an icon / widget instead of the camera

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
    private var tongue = 0f             // 0 tongue in .. 1 stuck right out (bleh!)

    // music / dancing
    private var music = false
    private var beatSync = false
    private var bpm = 118f
    private var beatPulse = 0f
    private var beatClock = 0f
    private var danceHold = 0f          // after a poke or a pick-up he stops dancing for a moment
    // ---- personality: moods, silly bits, couch and popcorn ----
    private var bit = Bit.BANANA
    private var bitFlag = 0                 // which one-off things of the current silly bit have already happened
    private var purpleAntic = false       // rare purple character variant, only during its special antic
    private var lonely = 0f                 // seconds since anyone touched him: too long and he cries
    private var moody = true                // mood swings and mischief on/off (settings)
    private var speech = true               // gibberish speech bubbles on/off (settings)
    private var watchWanted = false
    private var watchCx = 0f
    private var couchAmt = 0f               // 0..1 how far the couch has dropped in
    private var watchAct = 0                // 0 popcorn, 1 laugh, 2 gasp, 3 cheer, 4 look back at you, 5 throw popcorn, 6 doze
    private var watchActT = 0f
    private var watchNext = 3f
    private var chewT = 0f
    private var shakeX = 0f
    private var shakeY = 0f
    private var flush = 0f                  // 0..1 red-faced
    private var tint = 0                    // which colour filter the body is drawn with (see tintF)
    private var zoom = 0f                   // leaning in to the glass
    private var bananaAmt = 0f              // 0..1 banana in his hand
    private var armsOver = false            // hands on his face: arms are drawn in front of the body
    private var bubble = ""
    private var bubbleT = 0f
    private var bubbleDur = 1f
    private var quietLeave = false
    private var prevCyc = 0f
    private var pulse = 0f                  // a quick 0..1 pulse for hiccups and knocks
    private var lastHoleCx = Spec.AXIS
    private var lastHoleRx = 20f
    private var stompT = 0f
    private var steamT = 0f
    private var tearT = 0f
    private var danceEnergy = 0.6f      // 0..1 how lively the music is (from the dance AI): scales how big the moves are
    private var danceAmp = 0.8f
    // 0 pump, 1 disco, 2 twist, 3 jump, 4 sway, 5 cha-cha, 6 Y.M.C.A., 7 chicken, 8 robot, 9 booty shake (back to you), 10 rock out, 11 noodle flail
    private val poolSlow = intArrayOf(4, 1, 5, 11, 2, 9)
    private val poolMid = intArrayOf(0, 6, 1, 8, 2, 5, 10, 4, 7, 9)
    private val poolFast = intArrayOf(0, 3, 7, 10, 3, 11, 2, 1, 9, 6)
    private val danceOk = setOf(S.IDLE, S.WALK, S.RUN, S.WAVE, S.LOOK, S.SIT, S.PERCH, S.SLEEP, S.DANCE)

    private var sizeSkip = 0
    private var subX = 0f
    private var subY = 0f
    private var lastX = Int.MIN_VALUE
    private var lastY = Int.MIN_VALUE
    private var lastSide = 0
    private var running = false
    private var lastNs = 0L
    private val handler = Handler(Looper.getMainLooper())

    // ---- bitmaps -----------------------------------------------------------------------------------------------
    /** A prop sprite (shipped at 2x of its logical width [lw]) shrunk once to just above the size it is drawn at. */
    private fun prop(name: String, lw: Float): Bitmap {
        val src = ctx.assets.open(name).use { BitmapFactory.decodeStream(it) }
        val want = max(8, (lw * k * 1.15f).roundToInt())
        var cur = src
        if (want >= cur.width) return cur
        while (cur.width / 2 >= want) {
            val n = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            if (cur !== src) cur.recycle()
            cur = n
        }
        if (cur.width > want * 1.02f) {
            val h = max(8, (cur.height * want.toFloat() / cur.width).roundToInt())
            val n = Bitmap.createScaledBitmap(cur, want, h, true)
            if (cur !== src) cur.recycle()
            cur = n
        }
        if (cur !== src) src.recycle()
        return cur
    }

    private fun bmp(name: String): Bitmap =
        prescale(ctx.assets.open(name).use { BitmapFactory.decodeStream(it) })

    /**
     * The sprites ship at 2x. Drawing a big bitmap much smaller than it is makes Android skip pixels (shimmer and
     * jagged edges), so shrink it once, in halving steps, to just above the size it is really drawn at.
     */
    private fun prescale(src: Bitmap): Bitmap {
        val want = max(8, (Spec.FW * k * 1.15f).roundToInt())
        if (want >= src.width) return src
        var cur = src
        while (cur.width / 2 >= want) {
            val n = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            if (cur !== src) cur.recycle()
            cur = n
        }
        if (cur.width > want * 1.02f) {
            val h = max(8, (cur.height * want.toFloat() / cur.width).roundToInt())
            val n = Bitmap.createScaledBitmap(cur, want, h, true)
            if (cur !== src) cur.recycle()
            cur = n
        }
        if (cur !== src) src.recycle()
        return cur
    }
    // Loaded on a background thread (there are 19 turn-around frames now); he simply isn't drawn for the first moment.
    private val bBody = arrayOfNulls<Bitmap>(Spec.FRAMES)
    private val bUnder = arrayOfNulls<Bitmap>(Spec.FRAMES)    // opaque filler under the body: nothing can shine through him
    private val bShoe = arrayOfNulls<Bitmap>(Spec.FRAMES)
    @Volatile private var bLeg: Bitmap? = null
    @Volatile private var bArm: Bitmap? = null
    @Volatile private var bIris: Bitmap? = null
    @Volatile private var bCouch: Bitmap? = null
    @Volatile private var bBucket: Bitmap? = null
    @Volatile private var bBanana: Bitmap? = null
    @Volatile private var bPeel: Bitmap? = null
    @Volatile private var bKernel: Bitmap? = null
    @Volatile private var ready = false
    private var loading = false

    private fun loadAll() {
        if (loading) return
        loading = true
        Thread {
            try {
                for (i in 0 until Spec.FRAMES) {
                    bBody[i] = bmp("body_$i.png")
                    bUnder[i] = bmp("under_$i.png")
                    bShoe[i] = bmp("shoe_$i.png")
                }
                bLeg = bmp("legbody.png")
                bArm = bmp("arm.png")
                bIris = bmp("iris.png")
                try {                       // props are optional: if one is missing he just doesn't have it
                    bCouch = prop("couch_back.png", COUCH_W)
                    bBucket = prop("bucket.png", 96f)
                    bBanana = prop("banana.png", 130f)
                    bPeel = prop("peel.png", 120f)
                    bKernel = prop("kernel.png", 28f)
                } catch (_: Throwable) {
                }
                ready = true
            } catch (_: Throwable) {
            }
            postInvalidate()
        }.start()
    }
    private val full = RectF(0f, 0f, Spec.FW, Spec.FH)
    private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    // ---- public control ----------------------------------------------------------------------------------------------
    fun setBounds(w: Int, h: Int, floor: Float) {
        screenW = w; screenH = h; floorY = floor
        if (!placed) {
            placed = true
            cx = w * 0.5f; vx = 0f; vy = 0f
            greet = true
            if (locked) {                       // a locked Stuart cannot fall, so put him straight where he belongs
                val at = startAt
                cx = (at?.first ?: w * 0.5f).coerceIn(halfW, max(halfW, w - halfW))
                cy = (at?.second ?: (floor - halfH)).coerceIn(halfH, max(halfH, floor - halfH))
                greet = false
                setState(if (physics) S.IDLE else S.PERCH)
            } else if (physics) { cy = -bodyH; setState(S.FLY) } else { cy = h * 0.35f; setState(S.PERCH) }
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
            if (!onCamera && (state == S.PERCH || state == S.SLEEP || state == S.WAVE || state == S.LOOK)) {
                softLand = true; av = 0f; setState(S.FLY)
            }
        }
    }

    /** Music state from the service. [sync] = real beats are arriving through [onBeat]; otherwise he keeps his own tempo. */
    fun setMusic(on: Boolean, sync: Boolean, tempo: Float, energy: Float = 0.6f) {
        music = on
        beatSync = sync && on
        if (tempo in 70f..190f) bpm = lerp(bpm, tempo, 0.4f)
        danceEnergy = energy.coerceIn(0f, 1f)
    }

    /** A beat was detected in the music: pop to it and nudge his beat clock into line. */
    fun onBeat(strength: Float) {
        if (!music) return
        beatPulse = max(beatPulse, 0.55f + 0.45f * strength.coerceIn(0f, 1f))
        beatClock += (Math.round(beatClock) - beatClock) * 0.35f
        if (state == S.DANCE) { squash = -0.07f; squashV = 0f }
    }

    /** Sticks his tongue out and mocks you (also used for the test button). */
    fun taunt() {
        if (state in danceOk || state == S.FOLLOW || state == S.GETUP) {
            goal = null; danceHold = 3.4f; actionDur = 2.8f
            setState(S.TAUNT)
        }
    }

    fun dropIn() { startAt = null; placed = false; onCamera = false; setBounds(screenW, screenH, floorY) }

    fun start() {
        loadAll()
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
    /** Highest his centre may go: the empty margin above the sprite's head may poke off the top of the screen. */
    private val ceilingY = halfH - 0.04f * bodyH

    /** Can he stand on [p] without his head hitting the top of the screen? (Icons in the top row can be too high for that.) */
    private fun standable(p: RectF) = p.top - halfH >= ceilingY + 1f * d

    private fun contactOffset() = halfH * abs(cos(angle)) + halfW * abs(sin(angle))
    private fun effMood(): Mood = when {
        state == S.DRAGGED && stateT > 3.5f -> Mood.ANGRY
        state == S.WATCH -> when (watchAct) {
            1 -> Mood.LAUGHING
            2 -> Mood.SCARED
            3 -> Mood.HAPPY
            6 -> Mood.SLEEPY
            else -> Mood.MUNCHING
        }
        else -> mood
    }

    private fun step(dt: Float) {
        t += dt; stateT += dt
        annoy = max(0f, annoy - dt * 0.12f)
        lonely += dt
        if (bubbleT > 0f) bubbleT -= dt
        updateParts(dt)
        if (bumpT > 0f) bumpT -= dt
        squashV += (-squash * 420f - squashV * 16f) * dt
        squash += squashV * dt
        when {
            state == S.DRAGGED -> dragStep(dt)
            state == S.SNAP -> snapStep(dt)
            state == S.CLIMB -> climbStep(dt)
            pinned -> pinnedStep(dt)
            else -> freeStep(dt)
        }
        musicStep(dt)
        brain(dt)
        animate(dt)
        keyboardCheck()
        pushWindow()
        invalidate()
    }

    private fun musicStep(dt: Float) {
        beatPulse = max(0f, beatPulse - dt * 3.2f)
        if (danceHold > 0f) danceHold -= dt
        if (!music) return
        val prev = beatClock
        beatClock += dt * bpm / 60f
        if (!beatSync && floor(beatClock) > floor(prev)) {          // no real beats: keep time himself
            beatPulse = 0.8f
            if (state == S.DANCE) { squash = -0.06f; squashV = 0f }
        }
    }

    private fun pinnedStep(dt: Float) {
        vx = 0f; vy = 0f; grounded = false; standPlat = null
        val ta = if (state == S.FALLEN) fallSide * PI_F / 2f else 0f
        av += (wrapPi(ta - angle) * 90f - av * 7f) * dt     // slightly springy: he swings after being let go
        angle += av * dt
        cx = cx.coerceIn(halfW, max(halfW, screenW - halfW))
        cy = cy.coerceIn(halfH * 0.6f, max(halfH, screenH - halfH * 0.6f))
        if (onCamera) {                                          // sitting on the camera: nothing can push him off
            val tgt = camTarget()
            if (tgt != null) { cx = tgt.first; cy = tgt.second } else onCamera = false
        }
    }

    private fun freeStep(dt: Float) {
        val prevStand = standPlat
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
        if (cy < ceilingY) { cy = ceilingY; vy = abs(vy) * 0.3f }

        // what am I standing on?
        foot = cy + contactOffset()
        standPlat = null
        if (foot < floorY - 2f) {
            for (p in plats) {
                if (cx + halfW * 0.5f < p.left || cx - halfW * 0.5f > p.right) continue
                if (abs(foot - p.top) <= 3f * d) { standPlat = p; break }
            }
        }
        // the launcher redraws and shifts its icons by a few pixels: stay glued to the one I was standing on
        if (standPlat == null && prevStand != null && vy >= 0f && state != S.FLY && foot < floorY - 2f) {
            val np = plats.firstOrNull { sameRect(it, prevStand) }
            if (np != null && abs(foot - np.top) < 14f * d && cx + halfW * 0.5f >= np.left && cx - halfW * 0.5f <= np.right) {
                cy = np.top - contactOffset(); vy = 0f; standPlat = np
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
        val now = SystemClock.uptimeMillis()
        for (p in plats) {
            if (p === standPlat) continue
            if (!standable(p)) continue                          // too close to the top of the screen to stand on: he would loop forever
            if (now < climbBanUntil && sameRect(p, climbBan)) continue
            if (p.top >= foot - 8f * d) continue                 // not above my feet
            if (foot - p.top > 3.2f * bodyH) continue            // too high
            if (foot - p.bottom > 0.9f * bodyH) continue         // its lower edge is out of reach
            val near = if (dir > 0) p.left - edge else edge - p.right
            if (near < -6f * d || near > 10f * d) continue
            climbP = p; climbDir = dir; climbPhase = 0; mantleT = 0f; climbT = 0f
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
        climbT += dt
        if (!standable(p) || climbT > 6f) {                      // can't be stood on, or taking far too long: give up and leave it alone for a while
            climbBan = RectF(p); climbBanUntil = SystemClock.uptimeMillis() + 15_000L
            vy = 0f; softLand = true
            setState(S.FLY)
            return
        }
        facing = climbDir
        val wallX = if (climbDir > 0) p.left - halfW * 0.8f else p.right + halfW * 0.8f
        vx = 0f; vy = 0f; grounded = false; standPlat = null
        av += (wrapPi(0f - angle) * 110f - av * 15f) * dt
        angle += av * dt
        if (climbPhase == 0) {
            cx = lerp(cx, wallX, dt * 14f)
            cy -= 120f * d * dt
            phase += dt * 8f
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
            standable(it) && it.top < foot - bodyH * 0.3f && foot - it.top < jumpMax &&
                abs((it.left + it.right) / 2f - cx) < 5f * bodyH
        }.randomOrNull() ?: return false
        if (foot - p.top > jumpMax) return false                       // too high to jump: he climbs those instead
        val lo = p.left + halfW
        val hi = p.right - halfW
        val tx = if (hi > lo) rnd(lo, hi) else (p.left + p.right) / 2f
        val clear = bodyH * 0.35f                                       // how far his feet clear the ledge at the top of the jump
        val rise = (foot - p.top) + clear
        val vy0 = -jumpV(rise)
        val tUp = -vy0 / G
        val tDown = sqrt(2f * clear / G)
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
        danceHold = 2f
        val tgt = camTarget()
        val slow = hypot(fvx, fvy) < 1400f * d
        if (!physics || locked) {                // inside an app, or locked: he stays right where you let go
            vx = 0f; vy = 0f
            av = (-thv * 0.6f).coerceIn(-8f, 8f)
            if (tgt != null && onCameraSpot(tgt)) {
                startSnap(tgt.first, tgt.second)
            } else {
                setState(S.PERCH)
            }
            return
        }
        // home screen: put him on the camera if he was let go near it (and he stays there) ...
        if (tgt != null && slow && onCameraSpot(tgt)) {
            vx = 0f; vy = 0f
            startSnap(tgt.first, tgt.second)
            return
        }
        // ... or hop him onto the icon / widget he was put on (otherwise he would fall straight through it)
        val p = if (slow) dropTarget() else null
        if (p != null) {
            val lo = p.left + halfW * 0.5f
            val hi = p.right - halfW * 0.5f
            val tx = if (hi > lo) fingerX.coerceIn(lo, hi) else (p.left + p.right) / 2f
            vx = 0f; vy = 0f
            startSnap(tx, p.top - halfH, p)
            return
        }
        vx = (fvx + pendL * thv * cos(th)).coerceIn(-3500f * d, 3500f * d)
        vy = (fvy - pendL * thv * sin(th)).coerceIn(-3500f * d, 3500f * d)
        av = (-thv).coerceIn(-14f, 14f)
        setState(S.FLY)
    }

    /** The icon / widget he was dropped onto: the smallest one under the finger whose top edge his feet have already passed. */
    private fun dropTarget(): RectF? {
        val foot = cy + contactOffset()
        var best: RectF? = null
        for (p in plats) {
            if (fingerX < p.left - halfW * 0.3f || fingerX > p.right + halfW * 0.3f) continue
            if (fingerY > p.bottom) continue                           // finger is below it
            if (foot <= p.top + 6f * d) continue                       // his feet are still above it: normal falling lands him
            if (p.top < fingerY - 3f * bodyH) continue                 // far too high to hop
            if (best == null || p.width() * p.height() < best.width() * best.height()) best = p
        }
        return best
    }

    private fun knock() {                       // a tap: he gets bonked and tumbles over
        idleT = 0f
        danceHold = 3f
        if (state == S.SLEEP) { setState(S.WAKE); return }
        lonely = 0f
        when (state) {
            S.CRY -> { comfort(); return }
            S.WATCH -> { watchPoked(); return }
            S.TANTRUM -> { say("Hmph!", 1.4f, true); endAct(); return }
            S.BIT -> { say("Hehe!", 1.2f, true); endAct(); return }
            else -> {}
        }
        annoy += 1f
        if (onCamera) {
            squash = -0.14f; bumpT = 0.4f
            setState(S.WAVE); actionDur = 1.2f
            return
        }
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
        vy = -jumpV(bodyH * 0.55f)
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
        return Pair(tx, c.top - halfH)          // his feet line (the seat is lowered by SEAT_DROP when sitting)
    }

    private fun startSnap(tx: Float, ty: Float, plat: RectF? = null) {
        snapX0 = cx; snapY0 = cy; snapX1 = tx; snapY1 = ty; snapT = 0f
        snapPlat = plat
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
            squash = -0.12f
            val sp = snapPlat
            snapPlat = null
            if (sp != null) {                    // standing on an icon / widget
                onCamera = false
                standPlat = sp; grounded = true
                setState(S.IDLE)
            } else {                             // sitting on the camera: he stays put until you pick him up
                onCamera = true
                idleT = 0f
                setState(S.PERCH)
            }
        }
    }

    // ---- landing / states ---------------------------------------------------------------------------------------------------------------
    private fun land(imp: Float) {
        if (imp < 120f * d) return
        squash = -min(0.32f, imp / (5200f * d))
        squashV = 0f
        val fling = min(1f, imp / (1100f * d)) * 380f             // arms fly out and wobble back, like in the films
        armA.kick(fling); armB.kick(-fling)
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
        val prev = state
        state = s; stateT = 0f; brainT = 0.4f
        if (s != S.WATCH) parked = false
        if (prev == S.DANCE && s != S.DANCE) testStyle = -1      // a forced test move ends with its dance
        if (s != S.FOLLOW) followVx = 0f
        if (s == S.PERCH) brainT = rnd(3f, 6f)
        mood = when (s) {
            S.IDLE -> if (Random.nextBoolean()) Mood.HAPPY else Mood.CURIOUS
            S.WALK, S.RUN, S.WAVE, S.FOLLOW, S.CLIMB, S.SNAP, S.DANCE -> Mood.HAPPY
            S.TAUNT -> Mood.SILLY
            S.CRY -> Mood.CRYING
            S.TANTRUM -> Mood.FURIOUS
            S.WATCH -> Mood.MUNCHING
            S.BIT -> Mood.SILLY
            S.LOOK, S.PERCH, S.SIT -> Mood.CURIOUS
            S.SLEEP, S.WAKE -> Mood.SLEEPY
            S.DRAGGED, S.FLY -> Mood.SCARED
            S.FALLEN -> if (bigFall) Mood.DIZZY else Mood.OUCH
            S.GETUP -> if (annoy >= 3f) Mood.ANGRY else Mood.CURIOUS
        }
        if (prev == S.WATCH && s != S.WATCH && !quietLeave) {      // he was taken off the couch (dragged, knocked...): stop watching for a while
            watchWanted = false
            CompanionService.onWatchLeft()
        }
        when (s) {
            S.WAVE -> if (Random.nextFloat() < 0.6f) say(gibberish.random(), 1.6f)
            S.TAUNT -> say(arrayOf("Nyah nyah!", "Bleeeh!", "Papoy!").random(), 1.6f)
            S.DANCE -> if (Random.nextFloat() < 0.5f) say(arrayOf("Wooo!", "Banana!", "Bello!").random(), 1.4f)
            S.FALLEN -> say(arrayOf("Ouch!", "Aiiie!", "Poca!").random(), 1.3f)
            else -> {}
        }
    }

    // ---- behaviour ------------------------------------------------------------------------------------------------------------------------------
    private fun brain(dt: Float) {
        if (touch == T.PENDING && SystemClock.uptimeMillis() - downTime > 260) startDrag()
        when (state) {
            S.DRAGGED, S.FLY, S.SNAP, S.CLIMB -> return
            S.CRY, S.TANTRUM, S.BIT -> { bitStep(dt); if (stateT > actionDur) endAct(); return }
            S.WATCH -> { watchBrain(dt); return }
            S.FALLEN -> { if (stateT > fallDur) setState(S.GETUP); return }
            S.GETUP -> {
                if (stateT > 0.8f) {
                    if (moody && annoy >= 3f && Random.nextFloat() < 0.7f) { startTantrum() }      // bonked once too often: tantrum!
                    else if (moody && bigFall && Random.nextFloat() < 0.3f) { startCry() }         // a big fall hurt
                    else if (annoy >= 2f && Random.nextFloat() < 0.5f) { taunt() }      // he got bonked: nyah nyah!
                    else setState(if (pinned) S.PERCH else if (followActive) S.FOLLOW else S.IDLE)
                }
                return
            }
            S.WAKE -> {
                if (stateT > 1.6f) setState(if (pinned) S.PERCH else if (followActive) S.FOLLOW else S.IDLE)
                return
            }
            else -> {}
        }
        // music on: dance (unless he was just poked or picked up)
        if (music && danceHold <= 0f && touch == T.NONE && !followActive && state in danceOk) {
            if (state != S.DANCE) { goal = null; setState(S.DANCE) }
            return
        }
        if (state == S.DANCE) setState(if (pinned) S.PERCH else S.IDLE)
        if (pinned) pinnedBrain(dt) else physicsBrain(dt)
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
            S.WAVE, S.LOOK, S.TAUNT -> if (stateT > actionDur) setState(S.PERCH)
            else -> setState(S.PERCH)
        }
    }

    private fun pinnedAction() {
        if (moody && Random.nextFloat() < 0.12f) {
            if (lonely > 300f) startCry() else startBit(null)
            return
        }
        val r = Random.nextFloat()
        when {
            r < 0.25f -> { setState(S.WAVE); actionDur = 1.6f }
            r < 0.50f -> { setState(S.LOOK); actionDur = rnd(1.5f, 3f) }
            r < 0.68f -> { kickT = 1.6f }
            r < 0.86f -> { setState(S.TAUNT); actionDur = 2.8f }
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
            S.TAUNT -> if (stateT > actionDur) setState(S.IDLE)
            else -> when {
                followActive -> setState(S.FOLLOW)
                goal != null -> pursueGoal(dt)
                else -> {
                    brainT -= dt
                    if (brainT <= 0f) pickAction()
                }
            }
        }
    }

    private fun hop() { if (grounded) { vy = -jumpV(bodyH); squash = 0.18f }; brainT = 1.2f }       // a hop is exactly his own height

    private fun pickAction() {
        if (moody) {
            if (lonely > 300f && Random.nextFloat() < 0.6f) { startCry(); return }       // nobody has played with him for ages
            if (annoy >= 3.2f) { startTantrum(); return }
            if (Random.nextFloat() < 0.07f) { startBit(null); return }                   // messing around
        }
        val r = Random.nextFloat()
        when {
            r < 0.14f -> { facing = if (Random.nextBoolean()) 1 else -1; setState(S.WALK); brainT = rnd(1.5f, 4f) }
            r < 0.22f -> { facing = if (Random.nextBoolean()) 1 else -1; setState(S.RUN); brainT = rnd(1f, 2.2f) }
            r < 0.28f -> hop()
            r < 0.62f -> { if (!startGoal()) hop() }                    // go and visit an icon or widget
            r < 0.72f -> { setState(S.WAVE); actionDur = 1.6f; brainT = 1.6f }
            r < 0.82f -> { setState(S.LOOK); brainT = rnd(1.5f, 3f) }
            r < 0.89f -> { setState(S.TAUNT); actionDur = 2.8f }
            r < 0.96f -> { setState(S.SIT); sitDur = rnd(3f, 7f) }
            else -> { setState(S.IDLE); brainT = rnd(1f, 2.5f) }
        }
    }

    /** Pick an icon / widget to go to: usually one he can just reach, often one higher up. */
    private fun startGoal(): Boolean {
        if (plats.isEmpty()) return false
        val foot = cy + halfH
        val here = standPlat
        val cands = plats.filter { it !== here && standable(it) && (foot - it.top) < 2.5f * bodyH && it.width() > halfW * 1.2f }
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
            if (Random.nextFloat() < 0.35f) { setState(S.TAUNT); actionDur = 2.8f }      // "look where I am!"
            else { setState(S.SIT); sitDur = rnd(3f, 7f) }
            return
        }
        val foot = cy + halfH
        val rise = foot - cur.top
        val gx = (cur.left + cur.right) / 2f
        val dx = gx - cx
        if (grounded && rise > bodyH * 0.3f && rise < jumpMax && abs(dx) < 4.5f * bodyH) {
            if (!jumpToPlatform(cur)) goal = null
            return
        }
        // too high to jump: walk round to the side of it (not underneath) so he can climb it
        val under = rise >= jumpMax && cx > cur.left - halfW && cx < cur.right + halfW
        val tgtX = if (under) (if (cx < gx) cur.left - halfW * 0.85f else cur.right + halfW * 0.85f) else gx
        // otherwise walk towards it
        val wx = tgtX - cx
        facing = if (wx > 0f) 1 else -1
        if (state != S.WALK && state != S.RUN) setState(if (abs(wx) > 8f * bodyH) S.RUN else S.WALK)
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
            val h = min(-dy, bodyH)                                 // never higher than his own height
            vy = -jumpV(h)
            squash = 0.15f
            lastJumpT = t
        }
    }

    // ---- animation ---------------------------------------------------------------------------------------------------------------------------------
    // ---- hand placement: work out the arm pose that really puts the glove on a chosen spot ---------------------------------------
    private var hasBanana = false           // once he has found it, he keeps it

    private fun currentFrame(): Int {
        val ay = abs(yaw).coerceIn(0f, 180f)
        return frameFor(if (yaw < 0f) -min(ay, 90f) * LEFT_K else ay)
    }

    // ---- bending arms: any time a hand has to visit a spot, the elbow folds as much as needed to get it there ------------------
    private class Reach(val sd: Float) {                 // sd -1 = left arm, 1 = right arm
        var cry = false                                 // last sent by crying: keep that arm shape until it is back down
        var on = false                                  // a move wants this hand somewhere right now
        var tx = 0f; var ty = 0f                        // where
        var wantUpper = 79f; var wantLift = 0f; var wantBend = 1f
        var wantInset = 0f; var inset = 0f              // shoulder pulled in towards the middle
        var wantPalm = 0f; var palm = 0f                // 0..1 hand opened flat (to hide behind)
        var amt = 0f                                    // 0 = normal arm, 1 = fully on the spot
        var ang = 0f; var dist = 158f; var upper = 79f; var lift = 0f; var bend = 1f
    }
    private val reachL = Reach(-1f)
    private val reachR = Reach(1f)

    /** Ask a hand to go to (x, y). [upper] = shoulder to elbow, [lift] = shoulder shrug, [bend] = which way the elbow folds. */
    private fun sendHand(r: Reach, x: Float, y: Float, upper: Float = 79f, lift: Float = 0f, bend: Float = 1f,
                         inset: Float = 0f, palm: Float = 0f) {
        r.wantInset = inset; r.wantPalm = palm
        r.cry = state == S.CRY
        r.on = true; r.tx = x; r.ty = y; r.wantUpper = upper; r.wantLift = lift; r.wantBend = bend
    }

    private fun wrapRad(a: Float): Float = rad(wrapDeg(a * 180f / PI_F))

    /** Glide each hand towards its spot, so changing from one spot to the next is a smooth movement. */
    private fun updateReach(r: Reach, dt: Float) {
        if (r.on) {
            val dx = r.tx - (Spec.AXIS + r.sd * (Spec.ARM_LAT - r.wantInset))
            val dy = r.ty - (Spec.SHOULDER_Y - r.wantLift)
            var goal = atan2(dy, dx)
            if (r.sd < 0f && goal < 0f) goal += 2f * PI_F           // the left hand swings out round the left side
            val d = hypot(dx, dy).coerceAtMost(158f)                // the arm never stretches
            if (r.amt < 0.02f) {
                r.ang = goal; r.dist = d; r.upper = r.wantUpper; r.lift = r.wantLift; r.bend = r.wantBend
                r.inset = r.wantInset; r.palm = r.wantPalm
            } else {
                val k = min(1f, dt * (if (state == S.BIT && (bit == Bit.TAPGLASS || bit == Bit.LAUGH)) 40f else 9f))
                r.ang += wrapRad(goal - r.ang) * k
                r.dist = lerp(r.dist, d, k)
                r.upper = lerp(r.upper, r.wantUpper, k)
                r.lift = lerp(r.lift, r.wantLift, k)
                r.bend = lerp(r.bend, r.wantBend, k)
                r.inset = lerp(r.inset, r.wantInset, k)
                r.palm = lerp(r.palm, r.wantPalm, k)
            }
        }
        r.amt = lerp(r.amt, if (r.on) 1f else 0f, min(1f, dt * (if (r.cry && !r.on) 4f else 8f)))
        if (r.amt > 0.1f) armsOver = true
    }

    private fun pose(l: Limb, e: Float, cl: Float, cf: Float, dt: Float, bend: Float = 0f) {
        if (l === armA || l === armB) l.drive(e, cl, cf, bend, dt) else l.set(e, cl, cf, dt * 14f, bend)
    }

    private var yawV = 0f

    private fun animate(dt: Float) {
        armsOver = false
        reachL.on = false; reachR.on = false
        val speed = abs(vx)
        val moving = grounded && speed > 12f * d && physics
        if (moving) phase += dt * (6f + speed / (22f * d))

        // turn to face where he is walking (a real turn-around through the front view)
        val dancing = state == S.DANCE
        val bu = beatClock - floor(beatClock)
        val hop = sin(bu * PI_F)                         // 0 on the beat, 1 half way between beats
        val alt = sin(beatClock * PI_F)                  // swings left / right every beat
        // a new move every 8 beats; the pool of moves depends on how fast the music is
        val pool = if (bpm < 100f) poolSlow else if (bpm < 130f) poolMid else poolFast
        val style = if (testStyle >= 0) testStyle else pool[floor(beatClock / 8f).toInt() % pool.size]
        val ty = when {
            state == S.CLIMB -> climbDir * 76f                 // side-on to the wall, facing it
            state == S.WATCH -> if (watchAct == 4 && watchActT < 2.6f) 28f else 162f      // back to you, watching the screen
            state == S.BIT && bit == Bit.BUM -> if (stateT < 3.6f) 180f else 0f
            moving && (state == S.WALK || state == S.RUN || state == S.FOLLOW) -> facing * 84f
            dancing && style == 9 -> 180f                      // booty shake: back to you
            dancing && style == 8 -> if (floor(beatClock * 2f).toInt() % 2 == 0) 22f else -22f
            state == S.TANTRUM -> sin(t * 6.5f) * 22f
            dancing && style == 2 -> alt * 48f        // past 52 the left side swaps to mirrored frames
            dancing && style == 1 -> alt * 20f
            dancing && style == 4 -> alt * 25f
            dancing && style == 5 -> alt * 18f
            state == S.TAUNT -> sin(t * 5f) * 16f
            else -> 0f
        }
        val yw = if (state == S.WATCH || ty > 100f || abs(yaw) > 100f) 7f else 13f
        val yh = min(dt, 0.033f)                      // spring: eases in and out, no snap at the start of a turn
        yawV += (yw * yw * (ty - yaw) - 2f * yw * yawV) * yh
        yaw += yawV * yh
        val psi = rad(abs(yaw))
        val side = sin(psi)

        val perch = state == S.PERCH || (pinned && state == S.SLEEP) ||
            ((state == S.SIT || state == S.SLEEP) && standPlat != null)
        val floorSit = physics && !onCamera && (state == S.SIT || state == S.SLEEP) && standPlat == null
        var tShift = 0f
        var tSit = 0f
        var tRock = 0f
        var tBob = 0f
        var tLA = 0f
        var tLB = 0f
        val s = sin(phase)

        when {
            state == S.DRAGGED -> {                         // full-on struggle
                val a = sin(t * 18f); val b = sin(t * 18f + 1.6f)
                pose(armA, 140f + a * 30f, 1f, 0.3f, dt); pose(armB, 140f + b * 30f, 1f, 0.3f, dt)
                pose(legA, 25f + sin(t * 20f) * 22f, 0.6f, 0.8f, dt); pose(legB, 25f + sin(t * 20f + 2.4f) * 22f, 0.6f, 0.8f, dt)
                tLA = max(0f, sin(t * 20f)) * 10f; tLB = max(0f, sin(t * 20f + 2.4f)) * 10f
                tRock = sin(t * 15f) * 7f
            }
            state == S.CLIMB -> {
                if (climbPhase == 0) {                       // hand over hand up the side, feet stepping on the wall
                    pose(armA, 112f + 26f * s, 0.2f, 1f, dt, -25f + 17f * s)
                    pose(armB, 112f - 26f * s, 0.2f, 1f, dt, -25f - 17f * s)
                    pose(legA, 34f + 28f * s, 0.15f, 1f, dt); pose(legB, 34f - 28f * s, 0.15f, 1f, dt)
                    tLA = max(0f, s) * 12f; tLB = max(0f, -s) * 12f
                    tBob = abs(s) * 3f
                } else {                                     // pushing himself over the edge: hands on the top, one knee up
                    pose(armA, 40f, 0.2f, 1f, dt, -10f); pose(armB, 40f, 0.2f, 1f, dt, -10f)
                    pose(legA, 82f, 0.15f, 1f, dt); pose(legB, 8f, 0.15f, 1f, dt)
                }
                tRock = 7f * climbDir                        // leaning into the wall
            }
            state == S.SNAP -> {
                pose(armA, 120f, 1f, 0.3f, dt); pose(armB, 120f, 1f, 0.3f, dt)
                pose(legA, 18f, 1f, 0.2f, dt); pose(legB, 18f, 1f, 0.2f, dt)
            }
            state == S.CRY -> {                             // sobbing like a baby: both fists rubbing his eye
                armsOver = true                              // stays true through the wail, so the arms never jump behind him
                val w = sin(t * 9f)
                val wail = sin(t * 1.3f) > 0.85f
                if (wail) {
                    pose(armA, 20f, 1f, 0f, dt); pose(armB, 20f, 1f, 0f, dt)
                } else {
                    val fi = currentFrame()
                    pose(armA, 6f, 1f, 0f, dt); pose(armB, 6f, 1f, 0f, dt)
                    if (Spec.HOLE_RX[fi] >= 1f) {                   // fists rubbing the lower edge of his eye
                        val ex = Spec.EYE_CX[fi]
                        val rx = Spec.HOLE_RX[fi]
                        sendHand(reachL, ex - rx * 0.8f + w * 3f, Spec.HY + Spec.HRY * 0.75f, upper = 72f)
                        sendHand(reachR, ex + rx * 0.95f - w * 3f, Spec.HY + Spec.HRY * 0.65f, bend = -1f)   // elbow out
                    }
                }
                pose(legA, 4f, 1f, 0f, dt); pose(legB, 4f, 1f, 0f, dt)
                tBob = abs(sin(t * 14f)) * 2.5f
                tRock = sin(t * 7f) * 2f + (if (wail) -4f else 0f)
            }
            state == S.TANTRUM -> {                         // stomping, fists pounding, steaming
                val st = sin(t * 13f)
                pose(armA, 35f + 25f * sin(t * 13f + 1f), 1f, 0f, dt, -45f)
                pose(armB, 28f + 25f * sin(t * 13f + 3.5f), 1f, 0f, dt, -60f)
                pose(legA, 22f * max(0f, st), 1f, 0f, dt); pose(legB, 22f * max(0f, -st), 1f, 0f, dt)
                tLA = max(0f, st) * 14f; tLB = max(0f, -st) * 14f
                tRock = st * 8f; tBob = abs(st) * 5f
            }
            state == S.WATCH -> {                           // on the couch, back to you, watching the screen with popcorn
                tShift = 24f                                // sinks into the couch (his legs are hidden behind it, so no sitting pose is needed)
                val wt = watchActT
                pose(legA, 4f, 1f, 0f, dt); pose(legB, 4f, 1f, 0f, dt)
                when (watchAct) {
                    0 -> {                                  // reach into the bucket, lift a handful behind his head, chew
                        val cyc = wt % 3.4f
                        if (cyc < 0.7f) pose(armA, 100f, 1f, 0.2f, dt, 0f)
                        else if (cyc < 1.0f) pose(armA, 98f, 1f, 0.2f, dt, 4f)
                        else pose(armA, 150f, 0.8f, 0f, dt, 60f)
                        pose(armB, 8f, 1f, 0f, dt)
                        if (prevCyc < 0.85f && cyc >= 0.85f) { bucketWin(); spawn(P_KERNEL, fx, fy, rnd(-30f, 30f) * d, -rnd(260f, 380f) * d, 0.9f) }
                        if (prevCyc < 2.4f && cyc >= 2.4f) { toWin(Spec.AXIS + 60f, 110f); spawn(P_KERNEL, fx, fy, rnd(10f, 40f) * d, -rnd(20f, 80f) * d, 0.9f) }
                        prevCyc = cyc
                        if (cyc > 1.8f) { tBob = abs(sin(wt * 12f)) * 2f; tRock = sin(wt * 6f) * 1.5f }
                    }
                    1 -> { pose(armA, 8f, 1f, 0f, dt); pose(armB, 8f, 1f, 0f, dt); tRock = sin(wt * 22f) * 4f; tBob = abs(sin(wt * 16f)) * 3.5f }
                    2 -> { pose(armA, 150f, 1f, 0.2f, dt, 20f); pose(armB, 150f, 1f, 0.2f, dt, 20f); tBob = max(0f, 1f - wt * 3f) * 8f }
                    3 -> {
                        val cw = sin(wt * 9f)
                        pose(armA, 155f + cw * 8f, 1f, 0.2f, dt, 20f); pose(armB, 150f - cw * 8f, 1f, 0.2f, dt, 20f)
                        tRock = cw * 3f; tBob = abs(cw) * 3f
                    }
                    4 -> { pose(armA, 8f, 1f, 0f, dt); pose(armB, 128f, 1f, 0.2f, dt, 42f + sin(wt * 14f) * 26f) }
                    5 -> {                                  // grab a handful and chuck it in the air
                        if (wt < 0.9f) pose(armA, 100f, 1f, 0.2f, dt, 0f) else pose(armA, 160f, 1f, 0.2f, dt, -10f)
                        pose(armB, 8f, 1f, 0f, dt)
                        if (prevCyc < 0.9f && wt >= 0.9f) {
                            bucketWin()
                            for (i in 0 until 7) spawn(P_KERNEL, fx, fy, rnd(-90f, 90f) * d, -rnd(300f, 520f) * d, 1.1f)
                            say("Wheee!", 1.2f)
                        }
                        prevCyc = wt
                    }
                    else -> { pose(armA, 8f, 1f, 0f, dt); pose(armB, 8f, 1f, 0f, dt); tRock = sin(wt * 1.5f) * 4f - 3f }   // dozing off
                }
            }
            state == S.BIT -> {
                val tt = stateT
                pose(legA, 4f, 1f, 0f, dt); pose(legB, 4f, 1f, 0f, dt)
                when (bit) {
                    Bit.BANANA -> {                         // out comes a banana: admire it, smell it, hug it, keep it
                        armsOver = true
                        pose(armA, 6f, 1f, 0f, dt)
                        val fi = currentFrame()
                        pose(armB, 6f, 1f, 0f, dt)
                        when {
                            tt < 2.0f -> sendHand(reachR, Spec.AXIS + 118f, 135f, bend = -1f)           // held out to admire
                            tt < 4.7f -> sendHand(reachR, Spec.MOUTH_CX[fi] + 22f, Spec.MOUTH_Y + 6f)   // up close for a sniff
                            else -> sendHand(reachR, Spec.AXIS, 278f)                                   // hugged to his chest
                        }
                        tRock = if (tt > 4.7f) sin(t * 4f) * 4f else 0f
                    }
                    Bit.BUM -> {                            // turns his back and wiggles his bottom at you
                        if (tt < 3.6f) {
                            pose(armA, 40f, 1f, 0f, dt, -78f); pose(armB, 40f, 1f, 0f, dt, -78f)
                            if (tt > 0.7f) {
                                val w = sin(tt * 15f)
                                tRock = w * 11f; tBob = abs(w) * 3f; tLA = max(0f, w) * 6f; tLB = max(0f, -w) * 6f
                            }
                        } else {
                            pose(armA, 6f, 1f, 0f, dt); pose(armB, 128f, 1f, 0.2f, dt, 42f + sin(t * 14f) * 26f)
                        }
                    }
                    Bit.TAPGLASS -> {                       // leans in and knocks on the screen from the inside
                        armsOver = true
                        pose(armA, 6f, 1f, 0f, dt)
                        pose(armB, 6f, 1f, 0f, dt)
                        if (tt >= 2.2f && tt < 4.3f) tRock = -3f * knockPush(tt)
                    }
                    Bit.LAUGH -> {                          // hands follow the same beats as the spine
                        armsOver = true
                        // arms stay relaxed until it gets too funny; then left pats the belly, right slams the air
                        if (tt > 0.6f && tt < 4.05f) {
                            val pat = max(0f, sin(tt * 19f))
                            sendHand(reachL, Spec.AXIS - 58f + 14f * pat, 318f - 8f * pat)
                            val at = slamAt(tt)
                            sendHand(reachR, Spec.AXIS + at.first, at.second, bend = -1f, palm = 1f)
                            for ((n, hit) in floatArrayOf(1.4f, 2.0f, 3.3f, 3.85f).withIndex())
                                if (tt >= hit && once(2 shl n)) squashV += 0.9f          // the whole body jolts
                        }
                        tRock = 0f                    // the spine does the swaying
                        tBob = 0f                     // the rig moves him; the picture it bends stays still
                        if (once(1)) say("HAHAHA!", 2.2f, true)
                    }
                    Bit.SNEEZE -> {
                        if (tt < 1.4f) {
                            pose(armA, 30f + 20f * tt, 1f, 0.2f, dt); pose(armB, 30f + 20f * tt, 1f, 0.2f, dt)
                            tRock = -(tt / 1.4f) * 8f
                        } else if (tt < 2.2f) {
                            pose(armA, 100f, 1f, 0f, dt); pose(armB, 100f, 1f, 0f, dt)
                            tRock = 12f * max(0f, 1f - (tt - 1.4f) * 2f)
                        } else {
                            armsOver = true
                            pose(armA, 6f, 1f, 0f, dt); pose(armB, 70f, -0.8f, 0.3f, dt, 60f)
                        }
                    }
                    Bit.HICCUP -> {
                        pose(armA, 8f + pulse * 10f, 1f, 0f, dt); pose(armB, 8f + pulse * 10f, 1f, 0f, dt)
                        tBob = pulse * 9f; tRock = pulse * 3f
                    }
                }
            }
            state == S.FLY || (!grounded && physics && !pinned) -> {
                pose(armA, 105f + sin(t * 12f) * 20f, 1f, 0.3f, dt); pose(armB, 105f + sin(t * 12f + 1f) * 20f, 1f, 0.3f, dt)
                pose(legA, 24f + sin(t * 10f) * 8f, 0.7f, 0.7f, dt); pose(legB, 24f + sin(t * 10f + 1.3f) * 8f, 0.7f, 0.7f, dt)
                tLA = 4f; tLB = 4f
            }
            state == S.FALLEN -> {
                pose(armA, 75f, 1f, 0f, dt); pose(armB, 75f, 1f, 0f, dt)
                pose(legA, 18f, 1f, 0f, dt); pose(legB, 18f, 1f, 0f, dt)
            }
            state == S.GETUP -> {
                pose(armA, 55f + sin(t * 12f) * 20f, 1f, 0f, dt); pose(armB, 55f - sin(t * 12f) * 20f, 1f, 0f, dt)
                pose(legA, 6f, 1f, 0f, dt); pose(legB, 6f, 1f, 0f, dt)
            }
            state == S.WAVE -> {
                pose(armA, 6f, 1f, 0f, dt); pose(armB, 128f, 1f, 0.2f, dt, 42f + sin(t * 14f) * 26f)
                pose(legA, 3f, 1f, 0f, dt); pose(legB, 3f, 1f, 0f, dt)
            }
            state == S.WAKE -> {
                pose(armA, 170f + sin(t * 3f) * 6f, 0.7f, 0.3f, dt); pose(armB, 170f + sin(t * 3f) * 6f, 0.7f, 0.3f, dt)
                pose(legA, 3f, 1f, 0f, dt); pose(legB, 3f, 1f, 0f, dt)
            }
            dancing -> {
                when (style) {
                    0 -> {                                   // pump: arms punch up one after the other, elbows folding
                        val h2 = sin(((bu + 0.5f) % 1f) * PI_F)
                        pose(armA, 55f + 95f * hop, 1f, 0.15f, dt, 75f - 67f * hop)
                        pose(armB, 55f + 95f * h2, 1f, 0.15f, dt, 75f - 67f * h2)
                        pose(legA, 4f, 1f, 0f, dt); pose(legB, 4f, 1f, 0f, dt)
                        tLA = max(0f, alt) * 11f; tLB = max(0f, -alt) * 11f
                        tRock = alt * 3f; tBob = hop * 9f
                    }
                    1 -> {                                   // disco point: one arm to the sky, the other hand on the hip, swapping every 4 beats
                        val up = 150f + hop * 15f
                        if (sin(beatClock * PI_F / 4f) > 0f) { pose(armA, up, 1f, 0.1f, dt, 0f); pose(armB, 42f, 1f, 0f, dt, -75f) }
                        else { pose(armB, up, 1f, 0.1f, dt, 0f); pose(armA, 42f, 1f, 0f, dt, -75f) }
                        pose(legA, 3f, 1f, 0f, dt); pose(legB, 3f, 1f, 0f, dt)
                        tLA = max(0f, alt) * 10f; tLB = max(0f, -alt) * 10f
                        tRock = alt * 7f; tBob = hop * 5f
                    }
                    2 -> {                                   // twist: he swivels through his side views, elbows pumping
                        pose(armA, 80f + alt * 25f, 1f, 0.2f, dt, -35f + alt * 15f)
                        pose(armB, 80f - alt * 25f, 1f, 0.2f, dt, -35f - alt * 15f)
                        pose(legA, 8f + alt * 8f, 0.8f, 0.5f, dt); pose(legB, 8f - alt * 8f, 0.8f, 0.5f, dt)
                        tLA = max(0f, alt) * 8f; tLB = max(0f, -alt) * 8f
                        tRock = alt * 5f; tBob = hop * 6f
                    }
                    3 -> {                                   // jump with both hands in the air, hands waving
                        pose(armA, 150f + hop * 18f, 1f, 0.2f, dt, -hop * 22f)
                        pose(armB, 150f + hop * 18f, 1f, 0.2f, dt, -hop * 22f)
                        pose(legA, 14f * hop, 0.8f, 0.6f, dt); pose(legB, 14f * hop, 0.8f, 0.6f, dt)
                        tLA = hop * 16f; tLB = hop * 16f
                        tBob = hop * 20f; tRock = sin(beatClock * PI_F * 0.5f) * 3f
                    }
                    4 -> {                                   // sway: both hands in the air, swaying side to side
                        pose(armA, 160f + alt * 12f, 1f, 0.2f, dt, -18f + alt * 10f)
                        pose(armB, 150f - alt * 12f, 1f, 0.2f, dt, 22f - alt * 10f)
                        pose(legA, 8f, 0.8f, 0.5f, dt); pose(legB, 8f, 0.8f, 0.5f, dt)
                        tLA = max(0f, alt) * 7f; tLB = max(0f, -alt) * 7f
                        tRock = alt * 6f; tBob = hop * 4f
                    }
                    6 -> {                                   // Y.M.C.A.: a letter every two beats
                        when (floor(beatClock / 2f).toInt() % 4) {
                            0 -> { pose(armA, 150f, 1f, 0f, dt); pose(armB, 150f, 1f, 0f, dt) }                           // Y
                            1 -> { pose(armA, 120f, 1f, 0f, dt, 60f); pose(armB, 120f, 1f, 0f, dt, 60f) }                 // M
                            2 -> { pose(armA, 160f, 0.4f, 0.2f, dt, -50f); pose(armB, 70f, 1f, 0f, dt, 40f) }             // C
                            else -> { pose(armA, 168f, 0.3f, 0f, dt, -15f); pose(armB, 168f, 0.3f, 0f, dt, -15f) }        // A
                        }
                        pose(legA, 4f, 1f, 0f, dt); pose(legB, 4f, 1f, 0f, dt)
                        tLA = max(0f, alt) * 6f; tLB = max(0f, -alt) * 6f
                        tBob = hop * 4f; tRock = alt * 2f
                    }
                    7 -> {                                   // chicken dance: elbows out, flapping
                        val flap = sin(beatClock * PI_F * 2f)
                        pose(armA, 80f + 22f * flap, 1f, 0f, dt, -95f); pose(armB, 80f - 22f * flap, 1f, 0f, dt, -95f)
                        pose(legA, 14f, 0.8f, 0.5f, dt); pose(legB, 14f, 0.8f, 0.5f, dt)
                        tLA = max(0f, alt) * 8f; tLB = max(0f, -alt) * 8f
                        tBob = abs(flap) * 7f; tRock = alt * 4f
                    }
                    8 -> {                                   // robot: stiff right-angle arms, snapping every half beat
                        if (floor(beatClock * 2f).toInt() % 2 == 0) { pose(armA, 90f, 1f, 0f, dt, 90f); pose(armB, 90f, 1f, 0f, dt, -90f) }
                        else { pose(armA, 90f, 1f, 0f, dt, -90f); pose(armB, 90f, 1f, 0f, dt, 90f) }
                        pose(legA, 4f, 1f, 0f, dt); pose(legB, 4f, 1f, 0f, dt)
                        tBob = 0f; tRock = 0f
                    }
                    9 -> {                                   // booty shake: back to you, hands on hips
                        val w = sin(beatClock * PI_F * 2f)
                        pose(armA, 40f, 1f, 0f, dt, -78f); pose(armB, 40f, 1f, 0f, dt, -78f)
                        pose(legA, 10f, 1f, 0f, dt); pose(legB, 4f, 1f, 0f, dt)
                        tLA = max(0f, alt) * 8f; tLB = max(0f, -alt) * 8f
                        tRock = w * 11f; tBob = abs(w) * 3f
                    }
                    10 -> {                                  // rock out: head banging, fist in the air, air guitar
                        val hb = sin(beatClock * PI_F * 2f)
                        pose(armA, 160f + 12f * hb, 1f, 0.2f, dt, 10f)
                        pose(armB, 38f + 14f * sin(beatClock * PI_F * 4f), 1f, 0f, dt, -35f)
                        pose(legA, 12f, 0.8f, 0.5f, dt); pose(legB, 4f, 1f, 0f, dt)
                        tLA = max(0f, alt) * 6f
                        tRock = hb * 7f; tBob = abs(hb) * 9f
                    }
                    11 -> {                                  // noodle flail: the rubber arms whip around
                        val w = sin(beatClock * PI_F * 2f)
                        pose(armA, 120f + 50f * w, 1f, 0f, dt, 20f); pose(armB, 120f - 50f * w, 1f, 0f, dt, 20f)
                        pose(legA, 4f, 1f, 0f, dt); pose(legB, 4f, 1f, 0f, dt)
                        tLA = max(0f, alt) * 6f; tLB = max(0f, -alt) * 6f
                        tRock = alt * 4f; tBob = hop * 5f
                    }
                    5 -> {                                   // cha-cha: hands on hips, hips shaking, little kicks
                        pose(armA, 40f, 1f, 0f, dt, -78f); pose(armB, 40f, 1f, 0f, dt, -78f)
                        pose(legA, 4f + max(0f, alt) * 26f, 0.8f, 0.6f, dt); pose(legB, 4f + max(0f, -alt) * 26f, 0.8f, 0.6f, dt)
                        tLA = max(0f, alt) * 12f; tLB = max(0f, -alt) * 12f
                        tRock = alt * 9f; tBob = hop * 5f
                    }
                }
            }
            state == S.TAUNT -> {                            // nyah nyah: elbows out, hands up by the ears, wiggling
                val w = sin(t * 17f)
                pose(armA, 112f + w * 10f, 0.9f, 0.3f, dt, 66f + w * 14f)
                pose(armB, 112f - w * 10f, 0.9f, 0.3f, dt, 66f - w * 14f)
                pose(legA, 4f, 1f, 0f, dt); pose(legB, 4f, 1f, 0f, dt)
                val sw = sin(t * 9f)
                tLA = max(0f, sw) * 6f; tLB = max(0f, -sw) * 6f
                tRock = sin(t * 8f) * 6f; tBob = abs(sin(t * 8f)) * 4f
            }
            perch -> {                                       // legs dangling over an edge
                val kick = if (kickT > 0f) 1f else 0f
                val f = 2.2f + kick * 5f
                val a = 14f + kick * 22f
                pose(legA, sin(t * f) * a + 4f, 0.5f, 0.85f, dt); pose(legB, sin(t * f + PI_F * 0.9f) * a + 4f, 0.5f, 0.85f, dt)
                pose(armA, 8f, 1f, 0f, dt); pose(armB, 8f, 1f, 0f, dt)
                if (state == S.SLEEP) { pose(armA, 3f, 1f, 0f, dt); pose(armB, 3f, 1f, 0f, dt) }
                if ((standPlat != null && physics) || onCamera) tShift = Spec.SEAT_DROP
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
                pose(armA, s * aw, 0.25f, 1f, dt); pose(armB, -s * aw, 0.25f, 1f, dt)
                pose(legA, s * lw, 0.15f, 1f, dt); pose(legB, -s * lw, 0.15f, 1f, dt)
                tLA = max(0f, s) * s * (if (run) 14f else 9f); tLB = max(0f, -s) * -s * (if (run) 14f else 9f)
                tRock = s * (if (run) 4f else 2f) * (1f - side)
                tBob = s * s * (if (run) 7f else 4f)      // rounded bounce, no sharp corner
            }
            else -> {
                pose(armA, 5f + sin(t * 1.6f) * 2f, 1f, 0f, dt); pose(armB, 5f + sin(t * 1.6f + 1f) * 2f, 1f, 0f, dt)
                pose(legA, 0f, 1f, 0f, dt); pose(legB, 0f, 1f, 0f, dt)
            }
        }
        danceAmp = lerp(danceAmp, 0.6f + 0.4f * danceEnergy, dt * 2f)
        if (dancing) { tBob *= danceAmp; tRock *= danceAmp }          // livelier music = bigger moves
        if (bumpT > 0f) { pose(armA, 60f, 1f, 0.2f, dt); pose(armB, 60f, 1f, 0.2f, dt) }
        liftA = lerp(liftA, tLA, dt * 25f); liftB = lerp(liftB, tLB, dt * 25f)
        rock = lerp(rock, tRock, dt * 12f); bob = lerp(bob, tBob, dt * 20f)
        // the hands trail behind the arms and get shoved by his own acceleration (start walking: they swing back)
        val bvxNow = (cx - prevArmCx) / max(dt, 0.001f)
        prevArmCx = cx
        armVx = lerp(armVx, bvxNow, min(1f, dt * 20f))
        val acc = ((armVx - prevArmVx) / max(dt, 0.001f) / d).coerceIn(-1800f, 1800f)
        prevArmVx = armVx
        val aay = abs(yaw).coerceIn(0f, 180f)
        val psiArm = rad(if (yaw < 0f) -aay else aay)
        val rA = armA.rot(psiArm, 0f, -1f)
        val rB = armB.rot(psiArm, 0f, 1f)
        armA.stepLag(rA, dt, acc * 1.5f * cos(rad(rA)))
        armB.stepLag(rB, dt, acc * 1.5f * cos(rad(rB)))
        if (walkingUp()) {
            val g = sin(stateT * PI_F * 2f)
            val back = stateT >= 5f
            val out = if (back) 38f else 16f                   // arms out for balance going backwards
            val swing = if (back) -22f else 14f
            armA.set(out + swing * g, 1f, 0.4f, 1f); armB.set(out - swing * g, 1f, 0.4f, 1f)
            armA.lag = armA.rot(psiArm, 0f, -1f); armA.lagV = 0f
            armB.lag = armB.rot(psiArm, 0f, 1f); armB.lagV = 0f
            val lift = if (back) 24f else 16f
            liftA = max(0f, g) * lift; liftB = max(0f, -g) * lift
            if (back) { yaw = g * 16f; yawV = 0f }                            // hips swing as each foot reaches behind
            bob = 0f; rock = 0f                     // the whole body waddles together instead
        }
        sitAmt = lerp(sitAmt, tSit, dt * 8f)
        shift = lerp(shift, tShift, dt * 10f)
        couchAmt = if (state == S.WATCH) min(1f, couchAmt + dt * 1.6f) else max(0f, couchAmt - dt * 2.5f)
        zoom = if (state == S.BIT && bit == Bit.TAPGLASS) approachAt(stateT) else max(0f, zoom - dt * 3f)
        bananaAmt = lerp(bananaAmt, if (abs(yaw) < 40f && ((state == S.BIT && bit == Bit.BANANA && stateT > 0.5f) ||
            (hasBanana && (state == S.IDLE || state == S.WALK || state == S.LOOK || state == S.SIT)))) 1f else 0f, min(1f, dt * 10f))
        updateReach(reachL, dt); updateReach(reachR, dt)
        morph = approach(morph, if (transformed || purpleAntic) 1f else 0f, dt / 0.85f)
        flush = lerp(flush, if (state == S.TANTRUM) 1f else 0f, min(1f, dt * 3f))
        pulse = max(0f, pulse - dt * 4.5f)
        if (state == S.TANTRUM) { shakeX = rnd(-1f, 1f) * 2.2f * d; shakeY = rnd(-1f, 1f) * 1.5f * d } else { shakeX *= 0.5f; shakeY *= 0.5f }
        tint = when {
            flush > 0.08f -> 1 + (flush * 3.99f).toInt().coerceIn(0, 3)
            couchAmt > 0.5f -> 5 + ((sin(t * 2.3f) + sin(t * 5.9f) + 2f) / 4f * 2.99f).toInt().coerceIn(0, 2)
            else -> 0
        }

        // face --------------------------------------------------------------------------------------------
        val m = effMood()
        if (state == S.TAUNT) {
            lookTx = sin(t * 9f) * 0.9f; lookTy = -0.25f           // eyes rolling around
        } else if (state == S.CLIMB) {
            lookTx = climbDir * 0.6f; lookTy = -0.7f
        } else if (state == S.CRY) {
            lookTx = 0f; lookTy = 0.45f                            // eyes down, full of tears
        } else if (state == S.TANTRUM) {
            lookTx = sin(t * 20f) * 0.5f; lookTy = 0f
        } else if (state == S.WATCH || (state == S.BIT && bit == Bit.TAPGLASS)) {
            lookTx = 0f; lookTy = -0.05f                           // looking straight at the screen / at you
        } else if (dancing) {
            lookTx = alt * 0.7f; lookTy = -0.1f
        } else if (followActive || state == S.DRAGGED) {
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
        var gS = 0.5f       // mouth: smile (+) / frown (-)
        var gO = 0.12f      // mouth: open amount
        var gW = 1f         // mouth: width
        var gT = 0f         // tongue sticking out
        when (m) {
            Mood.HAPPY -> { gTop = 0.15f; gBot = 0.24f; gIris = 1.05f; gS = 0.9f; gO = if (state == S.RUN) 0.45f else 0.22f; gW = 1.05f }
            Mood.CURIOUS -> { gTop = 0.08f; gBot = 0.06f; gS = 0.15f; gO = 0.3f; gW = 0.55f }
            Mood.SCARED -> { gTop = 0f; gBot = 0f; gIris = 0.78f; gS = -0.35f; gO = 0.6f + 0.35f * abs(sin(t * 8f)); gW = 0.85f }
            Mood.DIZZY -> { gTop = 0.1f; gBot = 0.08f; gS = -0.1f; gO = 0.4f + 0.2f * sin(t * 7f); gW = 0.8f }
            Mood.SLEEPY -> { gTop = 0.5f; gBot = 0.28f; gS = 0f; gO = 0.05f; gW = 0.65f }
            Mood.ANGRY -> { gTop = 0.3f; gBot = 0.1f; gTilt = 0.22f; gIris = 0.95f; gS = -0.85f; gO = 0.25f; gW = 1.0f }
            Mood.OUCH -> { gTop = 0.55f; gBot = 0.5f; gS = -0.55f; gO = 0.2f; gW = 0.9f }
            Mood.SILLY -> { gTop = 0.34f; gBot = 0.30f; gIris = 1.1f; gS = 1f; gO = 0.9f; gW = 1.2f; gT = 1f }
            Mood.SAD -> { gTop = 0.36f; gBot = 0.08f; gTilt = -0.26f; gIris = 1.12f; gS = -0.62f; gO = 0.12f; gW = 0.78f }
            Mood.CRYING -> { gTop = 0.44f; gBot = 0.2f; gTilt = -0.3f; gIris = 1.15f; gS = -0.95f + 0.1f * sin(t * 35f); gO = 0.55f + 0.3f * abs(sin(t * 8f)); gW = 1.1f }
            Mood.FURIOUS -> { gTop = 0.4f; gBot = 0.1f; gTilt = 0.3f; gIris = 0.8f; gS = -1f; gO = 0.6f + 0.3f * sin(t * 28f); gW = 1.28f }
            Mood.LAUGHING -> { gTop = 0.4f; gBot = 0.42f; gIris = 0.9f; gS = 1f; gO = 0.8f + 0.15f * sin(t * 16f); gW = 1.25f }
            Mood.MUNCHING -> { gTop = 0.3f; gBot = 0.3f; gS = 0.6f; gO = 0.25f + 0.25f * abs(sin(chewT * 9f)); gW = 0.95f }
        }
        if (state == S.SLEEP) { gTop = 0.56f; gBot = 0.56f; gS = 0f; gO = 0.1f + 0.06f * sin(t * 2f); gW = 0.5f }
        if (state == S.WAKE) { gS = 0f; gO = max(0.1f, sin(stateT * PI_F / 1.6f)); gW = 0.8f }
        if (state == S.BIT) {
            val tt = stateT
            when (bit) {
                Bit.BANANA -> if (tt > 2.0f && tt < 4.7f) { gTop = 0.45f; gBot = 0.25f; gO = 0f; gS = 1f; gW = 0.85f }   // eyes half shut, sniffing
                Bit.TAPGLASS -> { gTop = 0.05f; gBot = 0.05f; gIris = 1.2f; gS = 0.1f; gO = 0.2f + 0.75f * max(0f, knockPush(tt)); gW = 0.75f }
                Bit.SNEEZE -> {
                    if (tt < 1.4f) { gTop = 0.42f; gBot = 0.4f; gS = 0f; gO = 0.35f + tt * 0.3f; gW = 0.9f }
                    else if (tt < 2.2f) { gTop = 0.55f; gBot = 0.5f; gS = -0.3f; gO = 1f; gW = 1.3f }
                }
                Bit.HICCUP -> { gTop = 0.1f; gBot = 0.1f; gS = 0.2f; gO = 0.2f + pulse * 0.6f; gW = 0.8f }
                Bit.BUM -> if (tt >= 3.6f) { gS = 1f; gO = 0.5f; gW = 1.1f }
                Bit.LAUGH -> { gTop = 0.55f; gBot = 0.52f; gS = 1f; gO = 0.85f + 0.15f * sin(t * 17f); gW = 1.05f; gT = 0f }
            }
        }
        if (state == S.BIT && (bit == Bit.BANANA || bit == Bit.SNEEZE || bit == Bit.TAPGLASS)) gT = 0f    // no tongue for these
        if (dancing) {                                   // grinning and chomping to the beat
            gTop = 0.12f; gBot = 0.3f; gIris = 1.05f; gS = 1f
            gO = 0.35f + 0.6f * beatPulse; gW = 1.15f
            if (style == 3) gT = 1f
        }
        val bl = if (blinkLeft > 0f) 1f else 0f
        lidTop = lerp(lidTop, lerp(gTop, 0.52f, bl), dt * 24f)
        lidBot = lerp(lidBot, lerp(gBot, 0.52f, bl), dt * 24f)
        lidTilt = lerp(lidTilt, gTilt, dt * 12f)
        irisScale = lerp(irisScale, gIris, dt * 10f)
        mouthS = lerp(mouthS, gS, dt * 12f)
        mouthO = lerp(mouthO, gO, dt * (if (dancing) 22f else 12f))
        mouthW = lerp(mouthW, gW, dt * 12f)
        tongue = lerp(tongue, gT, dt * 14f)
        hornStep(dt)
        if (hornT > 0f) { gTop = 0.56f; gBot = 0.53f; gO = 0.06f; gW = 0.4f; gT = 0f }     // eyes shut while he blows
        tongueMesh.update(dt, gT)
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

    private val winWatch = (bodyH * 2.0f).toInt()
    private fun desiredWin(): Int = when {
        state == S.BIT && bit == Bit.LAUGH -> winWatch         // room to throw himself about
        zoom > 0.01f || (state == S.BIT && bit == Bit.TAPGLASS) -> min((bodyH * 3.2f).toInt(), max(screenW, winSmall))   // never wider than the screen                // room for him up close
        state == S.WATCH || couchAmt > 0.02f -> winWatch
        physics && !onCamera && followOn -> winFull          // no ring when off, so taps beside him go through
        else -> winSmall
    }

    private fun pushWindow() {
        val side = desiredWin()
        val fx0 = cx - side / 2f
        val fy0 = cy - side / 2f
        val x = floor(fx0).toInt()
        val y = floor(fy0).toInt()
        subX = fx0 - x                      // the window sits on whole pixels: draw him the leftover fraction inside it
        subY = fy0 - y
        if (x != lastX || y != lastY || side != lastSide) {
            lastX = x; lastY = y; lastSide = side
            host?.layout(x, y, side)
        }
    }

    // ---- touch --------------------------------------------------------------------------------------------------------------------------------------------
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (preview) {
            if (e.actionMasked == MotionEvent.ACTION_UP) demo("bonk")
            return true
        }
        val rx = e.rawX
        val ry = e.rawY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lonely = 0f
                downX = rx; downY = ry
                downTime = SystemClock.uptimeMillis()
                fingerX = rx; fingerY = ry
                fvx = 0f; fvy = 0f; prevFvx = 0f
                lastEvT = e.eventTime
                idleT = 0f
                val ex = (rx - cx) / (halfW * 1.5f)
                val ey = (ry - cy) / (halfH * 1.15f)
                if (ex * ex + ey * ey <= 1f) {
                    val wheelOn = context.getSharedPreferences("pal", Context.MODE_PRIVATE).getBoolean("wheel", false)
                    if (wheelOn && downTime - lastTapUp < 320) {     // second tap, still held: the wheel
                        removeCallbacks(singleTap)
                        touch = T.HOLD
                        postDelayed(openWheel, 350)
                    } else touch = T.PENDING
                    if (state == S.WATCH && touch == T.PENDING) postDelayed(carry, 300)
                } else if (physics && !onCamera && !locked && followOn) {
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
                if ((touch == T.PENDING || touch == T.HOLD) && hypot(rx - downX, ry - downY) > 8f * d) {
                    removeCallbacks(openWheel); removeCallbacks(carry)
                    if (state == S.WATCH) startCarry() else startDrag()      // the couch comes with him
                }
                if (touch == T.CARRY) { cx = rx + grabX; cy = ry + grabY }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(carry)
                when (touch) {
                    T.PENDING -> if (e.actionMasked == MotionEvent.ACTION_UP) {
                        val wheelOn = context.getSharedPreferences("pal", Context.MODE_PRIVATE).getBoolean("wheel", false)
                        if (wheelOn) {                              // wait a moment in case a second tap is coming
                            lastTapUp = SystemClock.uptimeMillis()
                            postDelayed(singleTap, 320)
                        } else knock()
                    }
                    T.HOLD -> { removeCallbacks(openWheel); if (e.actionMasked == MotionEvent.ACTION_UP) knock() }
                    T.DRAG -> release()
                    T.CARRY -> if (!locked) {       // not locked: the couch is pulled to the nearest side
                        val half = bodyH * 0.62f
                        watchCx = if (cx < screenW / 2f) half else max(half, screenW - half)
                        parked = false
                    }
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
    private val LEFT_K = 1f             // left frames go to -90, so both directions show the same true side view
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
    private val pTongue = paint(0xFFD94444.toInt())
    private val tongueMesh = TongueMesh()
    private var wearing: List<Wearable> = emptyList()
    private var suited = false
    private var cape: ClothCape? = null
    private var layers = listOf<String>()
    private var cloth: Pair<Int, Int>? = null
    private var partying = false
    private var armWhite: Bitmap? = null
    private var legWhite: Bitmap? = null

    // the party horn: now and then he blows it with his eyes squeezed shut
    private var hornT = 0f
    private var hornNext = 6f

    fun blowHorn() { if (partying) hornT = 1.8f }

    private fun hornStep(dt: Float) {
        if (!partying) { hornT = 0f; return }
        if (hornT > 0f) hornT -= dt
        else if (state == S.IDLE || state == S.PERCH || state == S.SIT) {
            hornNext -= dt
            if (hornNext <= 0f) { hornT = 1.8f; hornNext = rnd(7f, 13f) }
        }
    }

    private val horn = PartyHorn()

    private fun drawHorn(c: Canvas, fi: Int, psi: Float) {
        if (hornT <= 0f || Spec.MOUTH_SC[fi] < 0.3f) return
        val open = max(0f, sin((1.8f - hornT) / 0.9f * PI_F))                 // rolls out twice
        horn.draw(c, Spec.MOUTH_CX[fi], Spec.MOUTH_Y + 4f, psi, open)
    }

    /** The same art with its colour taken out and lifted to white, so sleeves keep their shading. */
    private fun whitened(src: Bitmap, rgb: Int? = null, mean: Float = 190f): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val row = floatArrayOf(0.17f, 0.56f, 0.06f, 0f, 112f)
        val m = FloatArray(20)
        for (r in 0..2) row.copyInto(m, r * 5)
        if (rgb != null) for (r in 0..2) {                 // dye the cloth, keep his shading
            val k = ((rgb shr (16 - 8 * r)) and 0xFF) / mean
            m[r * 5] = 0.299f * k; m[r * 5 + 1] = 0.587f * k; m[r * 5 + 2] = 0.114f * k; m[r * 5 + 4] = 8f
        }
        m[18] = 1f
        Canvas(out).drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(m)
        })
        return out
    }

    fun wear(ids: Set<String>) {
        wearing = Cosmetics.ALL.map { it.first }.filter { it in ids }.mapNotNull { Cosmetics.make(it) }     // suit under hats
        val order = Cosmetics.ALL.map { it.first }
        layers = ids.filter { Wardrobe.has(it) }.sortedBy { order.indexOf(Cosmetics.base(it)) }
        cloth = layers.firstNotNullOfOrNull { Wardrobe.CLOTHES[it] }
        suited = "suit" in ids || cloth != null
        armWhite = null; legWhite = null
        cape = if ("cape" in ids) cape ?: ClothCape() else null
        partying = "party" in ids
        invalidate()
    }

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

    // ---- particles, speech bubble, colour tints -----------------------------------------------------------------------------------
    private val parts = Array(72) { Part() }
    private var partNext = 0
    private val rf2 = RectF()
    private val bubblePath = Path()
    private val pTear = paint(0xDD6EC1FF.toInt())
    private val pTearHi = paint(0xAAFFFFFF.toInt())
    private val pSteam = paint(0xFFFFFFFF.toInt())
    private val pSpark = paint(0xFFFFE066.toInt())
    private val pRing = paint(0xFFFFFFFF.toInt(), Paint.Style.STROKE, 3f)
    private val pHeartText = paint(0xFFFF4D6D.toInt()).apply { textAlign = Paint.Align.CENTER }
    private val pBubble = paint(0xFFFFFFFF.toInt())
    private val pBubbleLine = paint(0xFF2A2A33.toInt(), Paint.Style.STROKE, 2f)
    private val pBText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF202028.toInt(); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER
    }

    // 1..4: more and more red in the face (tantrum), 5..7: the cool flicker of a screen (watching)
    private val tintF: Array<ColorMatrixColorFilter?> = Array(9) { i ->
        when {
            i == 0 -> null
            i <= 4 -> {
                val f = i / 4f
                ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                    1f + 0.03f * f, 0f, 0f, 0f, 0f,
                    0f, 1f - 0.20f * f, 0f, 0f, 0f,
                    0f, 0f, 1f - 0.14f * f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f)))
            }
            i <= 7 -> {
                val f = (i - 4) / 3f
                ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                    1f - 0.10f * f, 0f, 0f, 0f, 0f,
                    0f, 1f - 0.04f * f, 0f, 0f, 0f,
                    0f, 0f, 1f + 0.06f * f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f)))
            }
            else -> ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                0.48f, 0f, 0f, 0f, 62f,
                0f, 0.22f, 0f, 0f, 0f,
                0f, 0f, 0.72f, 0f, 75f,
                0f, 0f, 0f, 1f, 0f)))
        }
    }

    private fun spawn(type: Int, x: Float, y: Float, vx: Float, vy: Float, life: Float, size: Float = 1f) {
        val p = parts[partNext]
        partNext = (partNext + 1) % parts.size
        p.type = type; p.x = x; p.y = y; p.vx = vx; p.vy = vy
        p.life = life; p.max = life; p.size = size
        p.rot = Random.nextFloat() * 360f; p.vr = (Random.nextFloat() - 0.5f) * 500f
    }

    private fun updateParts(dt: Float) {
        for (p in parts) {
            if (p.type < 0) continue
            p.life -= dt
            if (p.life <= 0f) { p.type = -1; continue }
            when (p.type) {
                P_TEAR, P_KERNEL, P_PEEL -> { p.vy += 1900f * d * dt; p.x += p.vx * dt; p.y += p.vy * dt; p.rot += p.vr * dt }
                P_STEAM -> { p.x += p.vx * dt; p.y += p.vy * dt; p.size += dt * 1.3f }
                P_HEART -> { p.x += sin(p.life * 6f) * 22f * d * dt; p.y += p.vy * dt }
                P_SPARK -> { p.x += p.vx * dt; p.y += p.vy * dt; p.vx *= 0.96f; p.vy *= 0.96f }
                P_RING -> p.size += dt * 3.2f
            }
        }
    }

    /** A prop sprite centred at window position (x, y); [lw] x [lh] is its logical size. */
    private fun drawPropWin(c: Canvas, b: Bitmap, x: Float, y: Float, lw: Float, lh: Float, rot: Float, scale: Float) {
        c.save()
        c.translate(x, y)
        if (rot != 0f) c.rotate(rot)
        val w = lw * k * scale
        val h = lh * k * scale
        rf2.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
        c.drawBitmap(b, null, rf2, bp)
        c.restore()
    }

    private fun drawParts(c: Canvas) {
        for (p in parts) {
            if (p.type < 0) continue
            val a = (p.life / p.max).coerceIn(0f, 1f)
            when (p.type) {
                P_TEAR -> {
                    val r = 3.6f * d * p.size
                    c.drawOval(p.x - r * 0.8f, p.y - r * 1.2f, p.x + r * 0.8f, p.y + r * 1.2f, pTear)
                    c.drawCircle(p.x - r * 0.25f, p.y - r * 0.4f, r * 0.26f, pTearHi)
                }
                P_KERNEL -> bKernel?.let { drawPropWin(c, it, p.x, p.y, 28f, 28f, p.rot, 0.9f * p.size) }
                P_PEEL -> bPeel?.let { drawPropWin(c, it, p.x, p.y, 120f, 70f, p.rot, 0.5f * p.size) }
                P_STEAM -> { pSteam.alpha = (150 * a).toInt(); c.drawCircle(p.x, p.y, 4.5f * d * p.size, pSteam) }
                P_HEART -> { pHeartText.alpha = (255 * a).toInt(); pHeartText.textSize = 14f * d * p.size; c.drawText("\u2665", p.x, p.y, pHeartText) }
                P_SPARK -> { pSpark.alpha = (255 * a).toInt(); c.drawCircle(p.x, p.y, 2.6f * d * p.size * (0.4f + 0.6f * a), pSpark) }
                P_RING -> { pRing.alpha = (210 * a).toInt(); c.drawCircle(p.x, p.y, 6f * d * p.size, pRing) }
            }
        }
    }

    private val gibberish = arrayOf("Bello!", "Banana!", "Poopaye!", "Tulaliloo!", "Papoy!", "Bee-do bee-do!", "Kampai!", "Gelato!", "Tank yu!", "Para tu!", "Ba-na-na!", "Underwear!")
    private val cries = arrayOf("Waaah!", "Bwaaa!", "Uwaaah!", "Hnnn...", "Poopaye?")
    private val rants = arrayOf("Aaargh!", "Bababa!", "NOOO!", "Grrr!!", "Poca poca!")

    /** A speech bubble over his head. Quiet lines don't interrupt one that is still being said unless [force]. */
    private fun say(text: String, dur: Float = 2.2f, force: Boolean = false) {
        if (!speech) return
        if (!force && bubbleT > 0.6f) return
        bubble = text; bubbleT = dur; bubbleDur = dur
    }

    private fun drawBubble(c: Canvas) {
        if (bubbleT <= 0f || bubble.isEmpty()) return
        val fadeIn = ((bubbleDur - bubbleT) / 0.15f).coerceIn(0f, 1f)
        val fadeOut = (bubbleT / 0.3f).coerceIn(0f, 1f)
        val a = min(fadeIn, fadeOut)
        var ts = 13f * d
        pBText.textSize = ts
        var tw = pBText.measureText(bubble)
        val maxW = width - 8f * d
        if (tw + 16f * d > maxW) {
            ts = max(8f * d, ts * (maxW - 16f * d) / tw)
            pBText.textSize = ts
            tw = pBText.measureText(bubble)
        }
        val bw = min(tw + 16f * d, maxW)
        val bh = ts + 12f * d
        toWin(Spec.AXIS, 26f)
        val hx = fx
        val hy = fy
        val cxp = hx.coerceIn(bw / 2f + 2f * d, width - bw / 2f - 2f * d)
        var bottom = hy - 7f * d + sin(t * 5f) * 1.2f * d
        if (bottom - bh < 2f * d) bottom = bh + 2f * d
        val pop = 0.8f + 0.2f * fadeIn
        val l = cxp - bw / 2f * pop
        val r = cxp + bw / 2f * pop
        val tp = bottom - bh * pop
        pBubble.alpha = (255 * a).toInt(); pBubbleLine.alpha = (255 * a).toInt(); pBText.alpha = (255 * a).toInt()
        rf.set(l, tp, r, bottom)
        c.drawRoundRect(rf, 9f * d, 9f * d, pBubble)
        val tx = hx.coerceIn(l + 10f * d, r - 10f * d)
        bubblePath.reset()
        bubblePath.moveTo(tx - 5f * d, bottom - 1f)
        bubblePath.lineTo(tx + 1f * d, min(bottom + 7f * d, max(bottom, hy - 1f)))
        bubblePath.lineTo(tx + 5f * d, bottom - 1f)
        c.drawPath(bubblePath, pBubble)
        c.drawRoundRect(rf, 9f * d, 9f * d, pBubbleLine)
        c.drawText(bubble, cxp, tp + bh * pop / 2f + ts * 0.35f, pBText)
    }

    private fun easeOutBounce(x: Float): Float {
        val n = 7.5625f
        val dd = 2.75f
        return when {
            x < 1f / dd -> n * x * x
            x < 2f / dd -> { val u = x - 1.5f / dd; n * u * u + 0.75f }
            x < 2.5f / dd -> { val u = x - 2.25f / dd; n * u * u + 0.9375f }
            else -> { val u = x - 2.625f / dd; n * u * u + 0.984375f }
        }
    }

    // ---- personality: crying, tantrums, silly bits, couch ---------------------------------------------------------------------------
    private fun canAct() = state in danceOk || state == S.FOLLOW || state == S.GETUP

    /** Called from the settings screen / the service. */
    var testStyle = -1                          // forced dance move, -1 = let the music choose

    /** The model inside the app: stays in its box, and a tap bonks him. */
    var preview = false
        set(on) { field = on; if (on) { physics = false; moody = false } }

    private val stopDance = Runnable { setMusic(false, false, 118f) }

    /** Plays one thing on the preview, cutting off whatever he was doing. */
    fun demo(action: String) {
        handler.removeCallbacks(stopDance)
        stopDance.run()
        watchWanted = false
        danceHold = 0f; idleT = 0f
        setState(S.PERCH)
        val n = action.substringAfter(':', "0").toInt()
        when (action.substringBefore(':')) {
            "tongue" -> taunt()
            "dance" -> { setMusic(true, false, 118f); testStyle = n; handler.postDelayed(stopDance, 8000L) }
            "watch" -> { perform(action); setWatch(true) }
            "stop" -> {}
            else -> perform(action)
        }
    }
    private var testWatch = -1                  // forced couch action, -1 = random

    /** Used by the test buttons. Returns true when the couch has to be started first. */
    fun perform(action: String): Boolean {
        val name = action.substringBefore(':')
        val n = action.substringAfter(':', "0").toInt()
        if (name == "watch") {
            testWatch = n
            if (state == S.WATCH) { watchNext = 0f; return false }
            return true
        }
        if (state == S.CRY || state == S.TANTRUM || state == S.BIT || state == S.TAUNT) endAct()
        when (name) {
            "cry" -> startCry()
            "tantrum" -> startTantrum()
            "silly" -> startBit(null)
            "purple" -> startBit(null, purple = true)
            "bit" -> startBit(Bit.values()[n], purple = false)
            "bonk" -> knock()
            else -> if (canAct()) when (name) {
                "walk", "run" -> {
                    facing = if (Random.nextBoolean()) 1 else -1
                    setState(if (name == "run") S.RUN else S.WALK); brainT = 3f
                }
                "hop" -> hop()
                "visit" -> if (!startGoal()) say("Nowhere to go", 1.5f, true)
                "wave" -> { setState(S.WAVE); actionDur = 1.6f; brainT = 1.6f }
                "look" -> { setState(S.LOOK); actionDur = 2.5f; brainT = 2.5f }
                "sit" -> { setState(S.SIT); sitDur = 6f }
                "yawn" -> setState(S.WAKE)
                "fall" -> fall(true)
            }
        }
        return false
    }

    fun setPersonality(moodyOn: Boolean, speechOn: Boolean) {
        moody = moodyOn
        speech = speechOn
        if (!speechOn) bubbleT = 0f
    }

    fun setWatch(on: Boolean) {
        watchWanted = on
        if (on && state != S.WATCH) startWatch()
        else if (!on && state == S.WATCH && stateT > 1f) endWatch()
    }

    private fun startCry() {
        if (!canAct()) return
        goal = null; danceHold = 4f; actionDur = rnd(5.5f, 8f); lonely = 0f; tearT = 0f
        setState(S.CRY)
        say(cries.random(), 1.8f, true)
    }

    private fun startTantrum() {
        if (!canAct()) return
        goal = null; danceHold = 4f; actionDur = rnd(3.8f, 5.2f); annoy = 0f; stompT = 0f; steamT = 0f
        setState(S.TANTRUM)
        say(rants.random(), 1.4f, true)
    }

    private fun startBit(b: Bit?, purple: Boolean = b == null && Random.nextFloat() < 0.05f) {
        if (!canAct()) return
        purpleAntic = purple                       // 5% of random antics, or forced by a test button
        bit = b ?: Bit.values().random()
        hits = 0
        bitFlag = 0; goal = null; danceHold = 2f
        actionDur = when (bit) {
            Bit.BANANA -> 7.4f
            Bit.BUM -> 4.4f
            Bit.TAPGLASS -> 7.3f
            Bit.LAUGH -> 4.4f
            Bit.SNEEZE -> 3.6f
            Bit.HICCUP -> 4f
        }
        setState(S.BIT)
    }

    private fun endAct() {
        val wasCry = state == S.CRY
        purpleAntic = false
        setState(if (pinned) S.PERCH else if (followActive) S.FOLLOW else S.IDLE)
        if (wasCry) say("*sniff*", 1.4f)
    }

    private fun comfort() {
        for (i in 0 until 4) {
            toWin(Spec.AXIS + rnd(-60f, 60f), 40f)
            spawn(P_HEART, fx, fy, 0f, -rnd(40f, 80f) * d, 1.4f, rnd(0.8f, 1.3f))
        }
        say("Hehe!", 1.6f, true)
        setState(if (pinned) S.PERCH else S.IDLE)
        if (!pinned) hop()
    }

    /** One-off events of a silly bit, by time. */
    private fun once(mask: Int): Boolean {
        if ((bitFlag and mask) != 0) return false
        bitFlag = bitFlag or mask
        return true
    }

    private fun spawnTear() {
        val side = if (Random.nextBoolean()) -1f else 1f
        toWin(lastHoleCx + side * max(8f, lastHoleRx) * 0.6f, Spec.HY + Spec.HRY * 0.85f)
        spawn(P_TEAR, fx, fy, side * rnd(10f, 60f) * d, rnd(-60f, 20f) * d, rnd(0.7f, 1.1f), rnd(0.8f, 1.3f))
    }

    private fun spawnSteam() {
        val side = if (Random.nextBoolean()) -1f else 1f
        toWin(Spec.AXIS + side * 70f, 60f)
        spawn(P_STEAM, fx, fy, side * rnd(10f, 35f) * d, -rnd(40f, 90f) * d, 0.8f, 0.6f)
    }

    private fun bitStep(dt: Float) {
        when (state) {
            S.CRY -> {
                tearT -= dt
                if (tearT <= 0f) { tearT = 0.09f; spawnTear() }
                if (stateT > 1.2f && bubbleT <= 0f && Random.nextFloat() < dt * 0.5f) say(cries.random(), 1.5f)
            }
            S.TANTRUM -> {
                steamT -= dt
                if (steamT <= 0f) { steamT = 0.11f; spawnSteam() }
                stompT -= dt
                if (stompT <= 0f) { stompT = 0.48f; squash = -0.10f; squashV = 0f }        // every stomp thumps
                if (bubbleT <= 0f && Random.nextFloat() < dt * 0.9f) say(rants.random(), 1.2f)
            }
            S.BIT -> bitScript()
            else -> {}
        }
    }

    private fun bitScript() {
        val tt = stateT
        when (bit) {
            Bit.LAUGH -> {}                 // its bubble comes with the pose
            Bit.BANANA -> {
                if (tt > 0.5f && once(1)) say("Banana!", 1.6f, true)
                hasBanana = true
                if (tt > 2.4f && once(2)) say("*sniff sniff*", 1.6f, true)
                if (tt > 5.0f && once(4)) say("Ba-na-na!", 1.6f, true)
            }
            Bit.BUM -> {
                if (tt > 0.9f && once(1)) say("Hehe!", 1.6f, true)
                if (tt > 3.7f && once(2)) say("Poopaye!", 1.6f, true)
            }
            Bit.TAPGLASS -> {
                if (tt > 2.3f && once(1)) say("Bello?", 1.6f, true)
                val n = ((tt - 2.2f - 0.3f) / 0.5f + 1f).toInt()     // lands as the fist does
                if (tt >= 2.5f && n in 1..4 && n > bitFlag / 16) {
                    bitFlag = n * 16 or (bitFlag and 15)
                    hits = n
                    if (knockX != 0f) { knockHit[0] = knockX; knockHit[1] = knockY }
                    else { knockHit[0] = Spec.AXIS - 150f; knockHit[1] = Spec.HY + 40f }
                    val force = if (n == 4) 2f else 1f
                    shakeX = 5f * d * force * (if (n % 2 == 0) 1f else -1f); shakeY = 4f * d * force
                    squashV += 1.1f * force
                    buzz(android.view.HapticFeedbackConstants.LONG_PRESS)
                }
                if (tt > 4.8f && once(2)) say("Papoy?", 1.4f, true)
            }
            Bit.SNEEZE -> {
                if (tt > 0.3f && once(1)) say("Ah...", 1.2f, true)
                if (tt > 1.4f && once(2)) {
                    say("ACHOO!", 1.2f, true)
                    squash = -0.22f; squashV = 0f
                    toWin(Spec.AXIS + 20f, 235f)
                    for (i in 0 until 8) spawn(P_SPARK, fx, fy, rnd(-160f, 160f) * d, rnd(-60f, 120f) * d, 0.5f, 0.8f)
                }
                if (tt > 2.4f && once(4)) say("*sniff*", 1.2f, true)
            }
            Bit.HICCUP -> {
                val n = (tt / 0.95f).toInt()
                if (n > bitFlag && tt < actionDur - 0.4f) {
                    bitFlag = n
                    pulse = 1f
                    squash = -0.12f; squashV = 0f
                    say("Hic!", 0.6f, true)
                }
            }
        }
    }

    private fun startWatch() {
        if (!(canAct() || state == S.CRY || state == S.TANTRUM || state == S.BIT || state == S.TAUNT)) return
        goal = null
        watchAct = 0; watchActT = 0f; watchNext = if (testWatch >= 0) 1.5f else rnd(3f, 5f); chewT = 0f; prevCyc = 0f
        val half = bodyH * 0.62f
        watchCx = cx.coerceIn(half, max(half, screenW - half))        // keep the whole couch on screen
        setState(S.WATCH)
        say("Popcorn!", 1.8f, true)
    }

    private fun endWatch() {
        quietLeave = true
        setState(if (pinned) S.PERCH else S.IDLE)
        quietLeave = false
        say("Bello!", 1.6f, true)
        if (!pinned) hop()
    }

    private fun watchPoked() {
        watchAct = 4; watchActT = 0f; watchNext = 3.8f; prevCyc = 0f
        for (i in 0 until 3) {
            toWin(Spec.AXIS + rnd(-50f, 50f), 40f)
            spawn(P_HEART, fx, fy, 0f, -rnd(40f, 80f) * d, 1.3f, 1f)
        }
        say("Bello!", 1.6f, true)
    }

    private fun watchBrain(dt: Float) {
        if (!locked && touch != T.CARRY) cx = lerp(cx, watchCx, min(1f, dt * 4f))     // locked: stays wherever you put him
        if (!watchWanted && stateT > 1.2f) { endWatch(); return }
        chewT += dt
        watchActT += dt
        watchNext -= dt
        if (watchNext <= 0f) pickWatchAct()
    }

    private fun pickWatchAct() {
        val r = Random.nextFloat()
        watchAct = if (testWatch >= 0) testWatch else when {
            r < 0.34f -> 0       // eat popcorn
            r < 0.46f -> 1       // laugh
            r < 0.56f -> 2       // gasp
            r < 0.66f -> 3       // cheer
            r < 0.76f -> 4       // look back at you
            r < 0.88f -> 5       // throw popcorn
            else -> 6            // doze off
        }
        testWatch = -1
        watchActT = 0f
        prevCyc = 0f
        watchNext = when (watchAct) {
            0 -> rnd(3.5f, 6f)
            4 -> 3.4f
            6 -> rnd(4f, 6f)
            else -> rnd(2.2f, 3.4f)
        }
        when (watchAct) {
            1 -> say(arrayOf("Hehehe!", "Hahaha!", "Ha ha ha!").random(), 1.6f)
            2 -> say("Ooooh!", 1.4f)
            3 -> say(arrayOf("Yeeey!", "Banana!", "Wooo!").random(), 1.5f)
            4 -> say("Bello?", 1.6f)
            6 -> say("Zzz...", 1.8f)
        }
    }

    /** Window position of the popcorn bucket's opening (sets fx, fy). */
    private fun bucketWin() {
        val e = easeOutBounce(couchAmt.coerceIn(0f, 1f))
        val oy = height / 2f + subY + (COUCH_TOP - Spec.FH / 2f) * k - (1f - e) * bodyH * 1.1f
        fx = width / 2f + subX + (BUCKET_X - COUCH_W / 2f) * k
        fy = oy + (BUCKET_BOTTOM - 130f + 12f) * k
    }

    private fun drawCouch(c: Canvas) {
        val couch = bCouch ?: return
        val e = easeOutBounce(couchAmt.coerceIn(0f, 1f))
        val a = (couchAmt * 3f).coerceIn(0f, 1f)
        val ox = width / 2f + subX
        val oy = height / 2f + subY + (COUCH_TOP - Spec.FH / 2f) * k - (1f - e) * bodyH * 1.1f
        bp.alpha = (255 * a).toInt()
        rf2.set(ox - COUCH_W / 2f * k, oy, ox + COUCH_W / 2f * k, oy + COUCH_H * k)
        c.drawBitmap(couch, null, rf2, bp)
        bBucket?.let {
            val bx = ox + (BUCKET_X - COUCH_W / 2f) * k
            rf2.set(bx - 48f * k, oy + (BUCKET_BOTTOM - 130f) * k, bx + 48f * k, oy + BUCKET_BOTTOM * k)
            c.drawBitmap(it, null, rf2, bp)
        }
        bp.alpha = 255
    }

    private fun toWin(px: Float, py: Float) {
        val dx = (px - Spec.FW / 2f) * k
        val dy = (py - Spec.FH / 2f) * k
        val ca = cos(angle); val sa = sin(angle)
        fx = width / 2f + subX + dx * ca - dy * sa
        fy = height / 2f + subY + dx * sa + dy * ca
    }

    override fun onDraw(c: Canvas) {
        if (!ready) return
        // the window is still being resized (it lands a frame after we ask): skip that one odd frame instead of drawing it misplaced
        // (never more than a few frames in a row, in case the system gives the window a slightly different size)
        if (lastSide != 0 && (width != lastSide || height != lastSide)) {
            if (sizeSkip < 6) { sizeSkip++; return }
        } else {
            sizeSkip = 0
        }
        // walking up to knock: perspective view of him coming closer
        if (zoom > 0.01f) {
            val faceX = width / 2f + subX
            val faceY = height / 2f + subY + (Spec.HY - Spec.FH / 2f) * k
            val g = if (walkingUp()) sin(stateT * PI_F * 2f) else 0f       // one foot per step
            val dir = if (stateT < 3f) 1f else -1f
            walkUp.draw(c, faceX, faceY, bodyH, zoom, g * 4f * dir, abs(g) * bodyH * 0.04f) { drawHim(it) }
            drawCracks(c)
        } else {
            if (state == S.BIT && bit == Bit.LAUGH) {
                toWin(0f, 0f)
                val ox = fx
                val oy = fy
                noArms = true
                laughRig.draw(c, stateT, ox, oy, k) { drawHim(it) }       // his own art, suit and hat included
                noArms = false
                c.save()
                c.translate(ox, oy)
                c.scale(k, k)
                bentBody = true
                laughArms(c, stateT)
                bentBody = false
                c.restore()
            } else drawHim(c)
        }
    }

    private val walkUp = WalkUp()
    private val laughRig = LaughRig()
    private var noArms = false

    /** His own sleeves and gloves: relaxed, then the left pats his belly while the right slams the air. */
    private fun laughArms(c: Canvas, tt: Float) {
        val arm = bArm ?: return
        val laughing = smoothStep((tt - 0.6f) / 0.3f) * (1f - smoothStep((tt - 4.0f) / 0.35f))
        val sy = Spec.SHOULDER_Y
        for (side in floatArrayOf(-1f, 1f)) {
            laughRig.move(Spec.AXIS + side * Spec.ARM_LAT, sy)
            val sx = laughRig.out[0]
            val syNow = laughRig.out[1]
            var tx = sx + side * 16f
            var ty = syNow + 156f
            if (side < 0f) {
                laughRig.move(Spec.AXIS - 48f, 352f - 12f * max(0f, sin(tt * 19f)))
                tx = lerp(tx, laughRig.out[0], laughing); ty = lerp(ty, laughRig.out[1], laughing)
            } else if (tt > 0.6f && tt < 4.25f) {
                val at = slamAt(tt)
                tx = Spec.AXIS + at.first; ty = at.second
            }
            var dx = tx - sx
            var dy = ty - syNow
            val d = max(1f, hypot(dx, dy))
            val reach = min(d, 156f)
            dx /= d; dy /= d
            val hx = if (side > 0f) max(sx + dx * reach, sx + 18f) else sx + dx * reach
            val hy = syNow + dy * reach
            // two equal bones: the elbow sits out to the side of the line from shoulder to hand
            val bow = sqrt(max(0f, 79f * 79f - reach * reach / 4f)) + 6f
            var nx = -dy
            var ny = dx
            if (nx * side < 0f) { nx = -nx; ny = -ny }
            var ex = (sx + hx) / 2f + nx * (bow - 6f)
            var ey = (syNow + hy) / 2f + ny * (bow - 6f)
            // elbows stay as close to his sides as when idle; the extra bend goes downwards
            val extra = (ex - sx) * side - 20f
            if (extra > 0f) { ex -= side * extra; ey += extra * 0.5f }
            armFar = false
            keepFront = true
            frontPass = true; drawSleeve(c, arm, sx, syNow, ex, ey, hx, hy)
            frontPass = false
            keepFront = false
        }
    }

    private fun walkingUp() = state == S.BIT && bit == Bit.TAPGLASS && (stateT < 2f || (stateT >= 5f && stateT < 7f))

    private fun stepped(q: Float): Float {
        val f = q - floor(q)
        return ((floor(q) + f * f * (3f - 2f * f)) / 4f).coerceIn(0f, 1f)
    }

    /** How close he is: 0 = his own spot, 1 = at the glass, a bit over 1 while he squashes his face on it. */
    private fun approachAt(tt: Float): Float = when {
        tt < 2f -> stepped(tt * 2f)
        tt < 4.2f -> 1f
        tt < 5f -> 1f + 0.12f * sin((tt - 4.2f) / 0.8f * PI_F)
        tt < 7f -> 1f - stepped((tt - 5f) * 2f)
        else -> 0f
    }

    private val cracks = GlassCracks()
    private val knockHit = FloatArray(2)
    private var hits = 0

    private fun drawCracks(c: Canvas) {
        if (hits == 0 || state != S.BIT || bit != Bit.TAPGLASS) return
        val grow = 2.3f             // where the glass was when he hit it: cracks stay there as he walks away
        val alpha = ((6.6f - stateT) / 1.2f).coerceIn(0f, 1f)        // heals as he backs away
        for (i in 0 until hits) {
            val x = width / 2f + subX + (knockHit[0] - Spec.AXIS + (i - 1.5f) * 9f) * k * grow
            val y = height / 2f + subY + (Spec.HY - Spec.FH / 2f) * k + bodyH * 0.2f + (knockHit[1] + (i % 2) * 12f - Spec.HY) * k * grow
            cracks.draw(c, x, y, bodyH * (0.35f + 0.1f * i), 31 + i, alpha)
        }
    }

    /** The slamming hand: time, x from his middle, y. Slow wind up, fast whip down, a little rebound. */
    private val slamKeys = arrayOf(
        floatArrayOf(0.6f, 112f, 290f), floatArrayOf(1.2f, 120f, 40f), floatArrayOf(1.4f, 138f, 385f),
        floatArrayOf(1.5f, 138f, 350f), floatArrayOf(1.82f, 115f, 35f), floatArrayOf(2.0f, 138f, 390f),
        floatArrayOf(2.14f, 136f, 345f), floatArrayOf(2.45f, 105f, 10f), floatArrayOf(2.65f, 160f, 45f),
        floatArrayOf(2.85f, 80f, 15f), floatArrayOf(3.08f, 125f, 0f), floatArrayOf(3.3f, 142f, 395f),
        floatArrayOf(3.42f, 138f, 350f), floatArrayOf(3.66f, 115f, 60f), floatArrayOf(3.85f, 140f, 385f),
        floatArrayOf(4.05f, 112f, 300f))

    private fun slamAt(tt: Float): Pair<Float, Float> {
        var i = 0
        while (i < slamKeys.size - 2 && tt > slamKeys[i + 1][0]) i++
        val a = slamKeys[i]
        val b = slamKeys[i + 1]
        val u = ((tt - a[0]) / (b[0] - a[0])).coerceIn(0f, 1f)
        val e = if (b[2] - a[2] > 200f) u * u * u else smoothStep(u)      // downward slams accelerate
        return lerp(a[1], b[1], e) to lerp(a[2], b[2], e)
    }

    private fun smoothStep(v: Float): Float { val t = v.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    private fun drawHim(c: Canvas) {
        val m = effMood()
        // He turns for real, both ways: there is no mirroring any more, so the light always comes from his upper left
        // and the goggle sweeps smoothly across his face when he turns through the front view.
        val flip = yaw < 0f
        val ay = abs(yaw).coerceIn(0f, 180f)                            // 180 = his back
        val spriteYaw = if (flip) -min(ay, 90f) * LEFT_K else ay        // turning left uses the real left-turning sprites
        val fi = frameFor(spriteYaw)
        lastHoleCx = Spec.HOLE_CX[fi]
        lastHoleRx = Spec.HOLE_RX[fi]
        val psi = rad(if (flip) -ay else ay)                            // signed turn, for the limbs
        val cs = cos(psi)
        // arm/leg A stays on the picture's left and B on the right, so nothing jumps across when he turns through the front view;
        // only which arm is nearer to us changes
        val sdA = -1f
        val sdB = 1f
        val body = bBody[fi] ?: return
        val under = bUnder[fi] ?: return
        val shoe = bShoe[fi] ?: return
        val legBmp = bLeg ?: return
        val armBmp = bArm ?: return

        c.save()
        c.translate(width / 2f + subX + shakeX, height / 2f + subY + shakeY)
        c.rotate(Math.toDegrees(angle.toDouble()).toFloat())
        val kk = k
        c.scale(kk, kk)
        c.translate(-Spec.FW / 2f, -Spec.FH / 2f)
        // squash & stretch around his feet
        c.translate(Spec.FW / 2f, Spec.FH)
        c.scale(1f - squash * 0.6f, 1f + squash)
        c.translate(-Spec.FW / 2f, -Spec.FH)
        c.translate(0f, shift + sitAmt * 52f)
        bp.colorFilter = tintF[tint]
        val lidRed = if (morph > 0.01f) redF[(morph * 8f).roundToInt().coerceIn(0, 8)] else tintF[tint]
        pLid.colorFilter = lidRed; pLidEdge.colorFilter = lidRed      // eyelids match the skin

        // far leg, near leg
        for (id in layers) if (id == "ninja" || id == "space") Wardrobe.draw(c, context.assets, "${id}b", fi)
        drawLeg(c, legB, sdB, sdB * Spec.LEG_LAT * cs, liftB, psi, legBmp, shoe)
        drawLeg(c, legA, sdA, sdA * Spec.LEG_LAT * cs, liftA, psi, legBmp, shoe)

        c.save()
        c.translate(0f, -bob)
        c.rotate(rock, Spec.AXIS, Spec.HIP_Y)
        val nearFront = ay >= 22f
        val fromBehind = ay > 110f
        val watching = state == S.WATCH || couchAmt > 0.3f
        val farArm = if (flip) armA else armB
        val nearArm = if (flip) armB else armA
        val farSd = if (flip) sdA else sdB
        val nearSd = -farSd
        // normally the far arm is behind the body and the near one in front once he is turned; with his hands on his face (armsOver) or
        // seen from behind both are in front; on the couch both are behind him (the couch covers them)
        val profile = abs(cs) < 0.65f
        armCs = cs
        noFront = watching
        turnFarSd = if (nearFront && !fromBehind) farSd else 0f
        curBody = body
        mirrorLight = fi >= 38                  // frames 38..45 are the mirrored left-side views
        val farBefore = watching || profile || (!armsOver && !fromBehind)
        val nearBefore = watching || (!armsOver && !fromBehind && !nearFront)
        // facing us or facing away, every pose is layered like the wave: the whole arm behind the torso first
        val sideOn = abs(cs) < 0.6f
        cape?.draw(c, psi, cx / k + rock * 4f, cy / k - bob, front = false)
        if (farBefore || !sideOn) drawArm(c, farArm, farSd, farSd * Spec.ARM_LAT * cs, psi, armBmp)
        if (nearBefore || !sideOn) drawArm(c, nearArm, nearSd, nearSd * Spec.ARM_LAT * cs, psi, armBmp)
        if (morph > 0.01f) drawRedWig(c, fi, psi, morph, behind = true)
        c.drawBitmap(under, null, full, bp)                               // solid filler: the body can never be see-through
        drawEye(c, fi, if (flip) -1f else 1f, ay)
        drawPart(c, body)
        if (morph > 0.01f) drawRedWig(c, fi, psi, morph, behind = false)
        for (item in wearing) item.draw(c, psi, cx / k + rock * 4f, cy / k - bob)
        cape?.draw(c, psi, cx / k + rock * 4f, cy / k - bob, front = true)
        for (id in layers) Wardrobe.draw(c, context.assets, id, fi)
        if ("ninja" !in layers) drawMouth(c, fi)        // the mask covers it
        drawHorn(c, fi, psi)
        if (sideOn) {
            if (!farBefore) drawArm(c, farArm, farSd, farSd * Spec.ARM_LAT * cs, psi, armBmp)
            if (!nearBefore) drawArm(c, nearArm, nearSd, nearSd * Spec.ARM_LAT * cs, psi, armBmp)
            drawStrapOver(c, body, nearSd * Spec.ARM_LAT * cs)
        } else if (!watching) {                   // any hand lying over him comes to the front, in every animation
            frontPass = true
            drawArm(c, farArm, farSd, farSd * Spec.ARM_LAT * cs, psi, armBmp)
            drawArm(c, nearArm, nearSd, nearSd * Spec.ARM_LAT * cs, psi, armBmp)
            frontPass = false
        }
        c.restore()
        c.restore()
        bp.colorFilter = null
        if (couchAmt > 0.01f) drawCouch(c)
        drawFx(c, m)
    }

    /** Redraw just the denim around the shoulder, so the arm comes out from under the strap. */
    private fun drawStrapOver(c: Canvas, body: Bitmap, dx: Float) {
        if (noArms || suited) return
        c.save()
        clipPath.reset()
        clipPath.addCircle(Spec.AXIS + dx, Spec.SHOULDER_Y - 24f, 40f, Path.Direction.CW)
        c.clipPath(clipPath)
        c.drawBitmap(denimOf(body), null, full, bp)
        c.restore()
    }

    private val denimCache = object : LinkedHashMap<Bitmap, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Bitmap, Bitmap>?) = size > 6
    }

    private fun denimOf(src: Bitmap): Bitmap = denimCache[src] ?: run {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val col = px[i]
            val r = (col shr 16) and 0xFF
            val b = col and 0xFF
            if (b <= r + 12) px[i] = 0            // keep only the blue cloth
        }
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).also { denimCache[src] = it }
    }

    /** The turn-around sprite closest to [yaw] degrees (the frames are not evenly spaced: every 5 degrees up to 90, then every 10 round to his back). */
    private fun frameFor(yaw: Float): Int {
        var best = 0
        var bd = Float.MAX_VALUE
        for (i in 0 until Spec.FRAMES) {
            val dd = abs(Spec.YAWS[i] - yaw)
            if (dd < bd) { bd = dd; best = i }
        }
        return best
    }

    // Each limb is a tube of triangles textured with one cross-section of your own art, so its shading stays and it can bend
    // any way without tearing. The gloves are separate rigid pieces mounted on the wrists.
    private val meshV = FloatArray((MESH_W + 1) * (MESH_H + 1) * 2)
    private val pathX = FloatArray(64)
    private val pathY = FloatArray(64)
    private val pathL = FloatArray(64)
    private var pathN = 0
    private var armCs = 1f                        // cos of the body's turn, for reaching hands
    private var armTex: Bitmap? = null
    private var legTex: Bitmap? = null
    private var gloveBmp: Bitmap? = null
    private val pCuff = paint(0xFF2E2E36.toInt())
    private val pCuffShine = paint(0x33FFFFFF)

    /** One row of a limb sprite (given in sprite pixels of a 648 wide picture), stretched into a texture. */
    private fun crossSection(src: Bitmap, x: Int, y: Int, w: Int): Bitmap {
        val k = src.width / 648f
        val row = Bitmap.createBitmap(src, (x * k).toInt(), (y * k).toInt(), (w * k).roundToInt(), 1)
        return Bitmap.createScaledBitmap(row, row.width, 64, true)
    }

    private fun pathStart(x: Float, y: Float) { pathN = 0; pathAdd(x, y) }

    private fun pathAdd(x: Float, y: Float) {
        if (pathN >= pathX.size) return
        pathX[pathN] = x; pathY[pathN] = y
        pathL[pathN] = if (pathN == 0) 0f else pathL[pathN - 1] + hypot(x - pathX[pathN - 1], y - pathY[pathN - 1])
        pathN++
    }

    private fun pathCurve(cx: Float, cy: Float, x: Float, y: Float, steps: Int) {
        val x0 = pathX[pathN - 1]
        val y0 = pathY[pathN - 1]
        for (i in 1..steps) {
            val u = i / steps.toFloat()
            val v = 1f - u
            pathAdd(v * v * x0 + 2f * v * u * cx + u * u * x, v * v * y0 + 2f * v * u * cy + u * u * y)
        }
    }

    private fun pathCubic(ax: Float, ay: Float, bx: Float, by: Float, x: Float, y: Float, steps: Int) {
        val x0 = pathX[pathN - 1]
        val y0 = pathY[pathN - 1]
        for (i in 1..steps) {
            val u = i / steps.toFloat()
            val v = 1f - u
            pathAdd(v * v * v * x0 + 3f * v * v * u * ax + 3f * v * u * u * bx + u * u * u * x,
                    v * v * v * y0 + 3f * v * v * u * ay + 3f * v * u * u * by + u * u * u * y)
        }
    }

    private fun pointAt(along: Float, out: FloatArray) {
        var i = 1
        while (i < pathN - 1 && pathL[i] < along) i++
        val seg = max(0.001f, pathL[i] - pathL[i - 1])
        val u = ((along - pathL[i - 1]) / seg).coerceIn(0f, 1f)
        out[0] = lerp(pathX[i - 1], pathX[i], u)
        out[1] = lerp(pathY[i - 1], pathY[i], u)
    }

    private val ptA = FloatArray(2)
    private val ptB = FloatArray(2)
    private val ptC = FloatArray(2)

    /** Lay the texture along the current path: width [w0] at the start to [w1] at the end, the start rounded over [cap]. */

    private var shoulderSide = 1f
    private var outSign = 1f
    private var hang = 0f

    private fun drawTube(c: Canvas, tex: Bitmap, w0: Float, w1: Float, cap: Float, skin: Boolean, depth: ((Float) -> Float)? = null) {
        val len = pathL[pathN - 1] - if (w0 == 43f) 11f else 0f     // an arm ends inside its cuff, not mid-glove
        if (len < 1f) return
        for (j in 0..MESH_H) {
            val along = tubeFrom + (len - tubeFrom).coerceAtLeast(0f) * j / MESH_H
            pointAt(along, ptA)
            pointAt(max(0f, along - 6f), ptB)
            pointAt(min(len, along + 6f), ptC)
            val tx = ptC[0] - ptB[0]
            val ty = ptC[1] - ptB[1]
            val tl = max(0.001f, hypot(tx, ty))
            var w = lerp(w0, w1, along / len) * (depth?.invoke(along / len) ?: 1f)
            if (!skin && along < cap) {
                val q = 1f - along / cap
                w *= max(0.25f, sqrt(max(0f, 1f - q * q)))
            }
            val nx = ty / tl                                    // across the limb; turns smoothly with it, never flips
            val ny = -tx / tl
            var plus = w / 2f
            var minus = w / 2f
            if (skin) {
                if (j == 0) {                                   // which edge faces away from him, and does the arm hang
                    outSign = if (nx * shoulderSide - ny * 0.6f >= 0f) 1f else -1f
                    hang = ((pathY[pathN - 1] - pathY[0]) / 110f).coerceIn(0f, 1f) * abs(shoulderSide)
                }
                // outside: one round slope from under the strap down into the arm
                val q = (along / 70f).coerceAtMost(1f)
                val outer = w / 2f * (0.08f + 0.92f * sqrt(q * (2f - q)))
                // inside: meets the strap, spreads over his side, then tucks back into the arm
                val r = (along / 96f).coerceAtMost(1f)
                val inner = w / 2f * (0.85f + 0.15f * min(1f, along / 44f)) + 4f * hang * sin(3.14159f * r)
                plus = if (outSign > 0f) outer else inner
                minus = if (outSign > 0f) inner else outer
            }
            for (m in 0..MESH_W) {
                val u = m / MESH_W.toFloat()
                val off = -minus + (plus + minus) * u
                val k2 = (j * (MESH_W + 1) + m) * 2
                meshV[k2] = ptA[0] + off * nx
                meshV[k2 + 1] = ptA[1] + off * ny
            }
        }
        c.drawBitmapMesh(tex, MESH_W, MESH_H, meshV, 0, null, 0, bp)
        if (skin && morph > 0.01f) {
            bp.alpha = (255 * morph).toInt()
            c.drawBitmapMesh(skinOf(tex), MESH_W, MESH_H, meshV, 0, null, 0, bp)
            bp.alpha = 255
        }
    }

    private fun smooth01(x: Float): Float { val t = x.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    /** Bend of the arm [s] pixels down from the shoulder: the elbow turn [bs] around the elbow, the trailing hand [fl] towards the tip. */
    /** An arm whose hand has been sent somewhere: the elbow sits where the shoulder and hand circles cross, so nothing stretches. */
    private fun drawBentArm(c: Canvas, arm: Bitmap, r: Reach) {
        val a = smooth01(r.amt)
        val total = 158f                                                // real length, shoulder to glove
        val upper = lerp(total / 2f, r.upper, a)
        val fore = total - upper
        val lat = r.sd * (Spec.ARM_LAT - r.inset * a)
        val turn = lat * (abs(armCs) - 1f)                              // the shoulder follows the body round
        val sx = Spec.AXIS + lat
        val sy = Spec.SHOULDER_Y - r.lift * a
        val ang = lerp(PI_F / 2f, r.ang, a)                             // from hanging straight down
        val d = lerp(total, r.dist, a).coerceIn(max(1f, abs(fore - upper)), total)
        val ux = cos(ang)
        val uy = sin(ang)
        val along0 = (upper * upper - fore * fore + d * d) / (2f * d)
        val out = sqrt(max(0f, upper * upper - along0 * along0)) * r.bend
        val ex = sx + ux * along0 + uy * out
        val ey = sy + uy * along0 - ux * out
        val hx = sx + ux * d
        val hy = sy + uy * d
        drawSleeve(c, arm, sx + turn, sy, ex + turn, ey, hx + turn, hy)
        if (r.sd > 0f) drawHeldBanana(c, hx + turn, hy, 0f)
    }

    private val bodyOutline = Path()
    private var bentBody = false            // true while the laugh rig is bending him
    private var tubeFrom = 0f               // paint the arm only from this far along
    private var frontPass = false           // second pass: arms that cross in front of him
    private var noFront = false
    private var armFar = false
    private var keepFront = false
    private var mirrorLight = false
    private val flipCache = HashMap<Bitmap, Bitmap>()

    private fun flippedLight(b: Bitmap): Bitmap = flipCache.getOrPut(b) {
        Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { setScale(-1f, 1f) }, false)
    }
    private var turnFarSd = 0f
    private var curBody: Bitmap? = null

    private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k
    private fun halfBody(y: Float): Float {
        if (y <= 385f) return 117f
        val q = ((y - 385f) / 67f).coerceAtMost(1f)
        return 117f * sqrt(max(0f, 1f - q * q * 0.82f))
    }

    private fun traceBody() {
        bodyOutline.reset()
        for (i in 0..41) {
            val y = 130f + 16f * if (i <= 20) i else 41 - i
            var x = Spec.AXIS + if (i <= 20) halfBody(y) else -halfBody(y)
            var yy = y
            if (bentBody) { laughRig.move(x, y); x = laughRig.out[0]; yy = laughRig.out[1] }
            if (i == 0) bodyOutline.moveTo(x, yy) else bodyOutline.lineTo(x, yy)
        }
        bodyOutline.close()
    }

    /**
     * Every arm in every animation is drawn here, the way the wave looks: shoulder on his side, upper arm and elbow
     * beside his body, and only the forearm ever crossing in front.
     */
    private fun drawSleeve(c: Canvas, arm: Bitmap, sx: Float, sy: Float, ex: Float, ey: Float, hx: Float, hy: Float) {
        // turned sideways the shoulder really is in front of him, so the move is drawn as given
        if (abs(armCs) < 0.6f) { paintArm(c, arm, sx, sy - 14f, ex, ey, hx, hy); return }
        val w = smoothStep((abs(armCs) - 0.6f) / 0.32f)
        val side = if (sx < Spec.AXIS) -1f else 1f
        // no move may drag the shoulder in toward his face
        val restX = Spec.AXIS + side * Spec.ARM_LAT
        val restY = Spec.SHOULDER_Y
        var rootX = restX
        var rootY = restY
        if (bentBody) { laughRig.move(restX, restY); rootX = laughRig.out[0]; rootY = laughRig.out[1] }
        val leanX = rootX - restX
        val leanY = rootY - restY
        // the elbow stays outside his outline
        var elbowY = ey.coerceIn(rootY - 79f, rootY + 79f)
        val elbowX = Spec.AXIS + leanX + side * max((ex - leanX - Spec.AXIS) * side, halfBody(elbowY - leanY) + 36f)
        val upper = hypot(elbowX - rootX, elbowY - rootY)
        if (upper > 88f) elbowY = rootY + (elbowY - rootY) * 88f / upper
        // the forearm reaches as far toward the target as its own length allows
        val reach = hypot(hx - elbowX, hy - elbowY)
        val short = if (reach > 104f) 104f / reach else 1f
        val handX = elbowX + (hx - elbowX) * short
        val handY = elbowY + (hy - elbowY) * short

        // turning: glide between the facing arm and the side-view arm, so the shoulder never jumps
        val gx = mix(sx + leanX, rootX, w); val gy = mix(sy - 14f + leanY, rootY, w)
        val jx = mix(ex + leanX, elbowX, w); val jy = mix(ey + leanY, elbowY, w)
        val kx = mix(hx + leanX, handX, w); val ky = mix(hy + leanY, handY, w)
        val onHim = abs(kx - leanX - Spec.AXIS) < halfBody(ky - leanY) + 8f
        val eating = !noFront && side > 0f && state == S.BIT && bit == Bit.BANANA && ky < gy + 30f
        val over = eating || (!noFront && (keepFront || (onHim && (armsOver || !armFar))))
        if (frontPass != over) return                        // each arm is painted once, in one piece
        c.save()
        if (!over) { traceBody(); c.clipOutPath(bodyOutline) }
        if (eating) {
            // banana arm: the whole arm, shoulder -> wide rounded elbow -> hand
            val lift = ((gy - ky - 30f) / 100f).coerceIn(0f, 1f)   // 1 = held up to admire, 0 = mouth or chest
            paintArm(c, arm, gx - 6f, gy - 24f, gx, gy, kx, ky, via = floatArrayOf(
                gx + 46f + 8f * lift, gy + 30f - 10f * lift, kx + 72f - 18f * lift, mix(gy + 100f, ky + 73f, lift)))
        } else paintArm(c, arm, gx, gy, jx, jy, kx, ky, soft = over && armsOver)
        c.restore()
        if (over && !armsOver && w < 1f) curBody?.let { drawStrapOver(c, it, gx - Spec.AXIS) }
    }

    /** Even out the path points, then relax the corners. Both ends stay where they are. */
    private fun smoothPath() {
        val n = min(40, pathX.size)
        val len = pathL[pathN - 1]
        val xs = FloatArray(n)
        val ys = FloatArray(n)
        for (i in 0 until n) { pointAt(len * i / (n - 1), ptA); xs[i] = ptA[0]; ys[i] = ptA[1] }
        repeat(30) {
            var px = xs[0]
            var py = ys[0]
            for (i in 1 until n - 1) {
                val x = xs[i]
                val y = ys[i]
                xs[i] = (px + 2f * x + xs[i + 1]) / 4f
                ys[i] = (py + 2f * y + ys[i + 1]) / 4f
                px = x
                py = y
            }
        }
        pathStart(xs[0], ys[0])
        for (i in 1 until n) pathAdd(xs[i], ys[i])
    }

    private val pFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPath = Path()

    /** Skin behind the arm mesh: a solid core so bends never pinch. */
    private fun armFill(c: Canvas, tex: Bitmap, sx: Float, sy: Float, side: Float) {
        val len = pathL[pathN - 1]
        fun layer(t: Bitmap, alpha: Int) {
            val mid = t.getPixel(t.width / 2, t.height / 2)
            val edge = t.getPixel(t.width * (if (side < 0f) 1 else 4) / 5, t.height / 2)
            pFill.colorFilter = bp.colorFilter
            pFill.shader = null
            pFill.color = mid
            pFill.alpha = alpha
            pFill.style = Paint.Style.STROKE
            pFill.strokeWidth = 35f
            pFill.strokeCap = Paint.Cap.ROUND
            pFill.strokeJoin = Paint.Join.ROUND
            fillPath.reset()
            var started = false
            for (i in 0 until pathN) {
                if (pathL[i] < max(tubeFrom, 30f) || pathL[i] > len - 28f) continue
                if (started) fillPath.lineTo(pathX[i], pathY[i]) else fillPath.moveTo(pathX[i], pathY[i])
                started = true
            }
            if (started) c.drawPath(fillPath, pFill)
        }
        layer(tex, 255)
        if (morph > 0.01f) layer(skinOf(tex), (255 * morph).toInt())
    }

    private val pRim = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPath = Path()

    /** A mesh has jagged edges: run a fine anti-aliased line, in the texture's own edge colour, down both sides. */
    private fun smoothEdges(c: Canvas, tex: Bitmap) {
        if (pathL[pathN - 1] < 1f) return
        pRim.style = Paint.Style.STROKE
        pRim.strokeWidth = 1.6f
        pRim.strokeCap = Paint.Cap.ROUND
        pRim.strokeJoin = Paint.Join.ROUND
        pRim.colorFilter = bp.colorFilter
        for (col in intArrayOf(0, MESH_W)) {
            rimPath.reset()
            for (j in 0..MESH_H) {
                val i = (j * (MESH_W + 1) + col) * 2
                if (j == 0) rimPath.moveTo(meshV[i], meshV[i + 1]) else rimPath.lineTo(meshV[i], meshV[i + 1])
            }
            pRim.color = tex.getPixel(tex.width * (if (col == 0) 6 else 93) / 100, tex.height / 2)
            c.drawPath(rimPath, pRim)
        }
    }

    /** The glove cut-out has some arm skin round its edge: clear those yellow pixels. */
    private fun cleanGlove(src: Bitmap): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        for (y in 0 until out.height) for (x in 0 until out.width) {
            val p = out.getPixel(x, y)
            val r = (p shr 16) and 255
            val g = (p shr 8) and 255
            val b = p and 255
            if (r > 80 && g > 50 && b < g * 0.6f) out.setPixel(x, y, 0)
        }
        return out
    }

    /** The arm itself: round at the shoulder and elbow, glove on the wrist. */
    private fun paintArm(c: Canvas, arm: Bitmap, sx: Float, sy: Float, ex: Float, ey: Float, hx: Float, hy: Float,
                         straight: Boolean = false, inFront: Boolean = false, soft: Boolean = false, via: FloatArray? = null) {
        val skin = armTex ?: crossSection(arm, 287, 640, 83).also { armTex = it }
        val tex0 = if (suited) armWhite ?: whitened(skin, cloth?.first).also { armWhite = it } else skin
        val tex = if (mirrorLight) flippedLight(tex0) else tex0   // lit from the same side as the mirrored body
        val glove = gloveBmp ?: run {
            val k = arm.width / 648f
            cleanGlove(Bitmap.createBitmap(arm, (281 * k).toInt(), (813 * k).toInt(), (90 * k).toInt(), (76 * k).toInt()))
        }.also { gloveBmp = it }
        val upperLen = max(1f, hypot(ex - sx, ey - sy))
        val foreLen = max(1f, hypot(hx - ex, hy - ey))
        val side = ((sx - Spec.AXIS) / 40f).coerceIn(-1f, 1f)

        // the root sits inside the body, so the shoulder grows out of his side as one rounded shape
        // (it starts inwards and opposite to where the upper arm goes, so it never doubles back on itself)
        if (straight) {
            pathStart(sx, sy)
            pathCurve(ex, ey, hx, hy, 30)
        } else {
            // one continuous rubber curve from shoulder to hand, pulled towards the elbow: no crease, no fold
            if (via != null) {
                pathStart(sx - side * 22f, sy - 8f)
                pathCurve(sx - side * 4f, sy - 6f, sx, sy, 8)
            } else if (inFront) pathStart(sx, sy) else if (soft) {
                // crossing in front: the root still grows out of his side, from below if the arm goes up, from above if down
                val lead = ((sy - ey) / 30f).coerceIn(-1f, 1f) * 14f
                pathStart(sx - side * 32f, sy + lead)
                pathCurve(sx - side * 12f, sy + lead * 0.85f, sx, sy, 8)
            } else {
                pathStart(sx - side * 26f, sy - 14f)
                pathCurve(sx - side * 6f, sy - 8f, sx, sy, 8)
            }
            if (via != null) pathCubic(via[0], via[1], via[2], via[3], hx, hy, 40)
            else if (soft) pathCurve(ex, ey, hx, hy, 30)     // one soft bend, no elbow knob
            else pathCubic(lerp(sx, ex, 0.72f), lerp(sy, ey, 0.72f), lerp(hx, ex, 0.72f), lerp(hy, ey, 0.72f), hx, hy, 30)
        }
        smoothPath()
        c.save()

        shoulderSide = side
        armFill(c, tex, sx, sy, side)
        drawTube(c, tex, 43f, 40f, 20f, !straight)        // same thickness all the way, so the elbow never puffs up

        smoothEdges(c, if (morph > 0.5f) skinOf(tex) else tex)

        // glove and cuff turn with the forearm
        val fx0 = pathX[pathN - 1] - pathX[pathN - 3]
        val fy0 = pathY[pathN - 1] - pathY[pathN - 3]
        val deg = atan2(fy0, fx0) * 180f / PI_F - 90f
        c.save()
        c.translate(hx, hy)
        c.rotate(deg)
        // the glove is always the idle size
        rf.set(-22f, -15f, 22f, 23f)
        c.drawBitmap(glove, null, rf, bp)
        rf.set(-21f, -18f, 21f, -8f)
        c.drawRoundRect(rf, 5f, 5f, pCuff)
        rf.set(-12f, -16.5f, 4f, -14f)
        c.drawRoundRect(rf, 1.2f, 1.2f, pCuffShine)
        c.restore()
        c.restore()
    }

    private fun drawArm(c: Canvas, l: Limb, sd: Float, dx: Float, psi: Float, arm: Bitmap) {
        armFar = sd == turnFarSd
        if (noArms) return
        if (l === armA && state == S.BIT && bit == Bit.TAPGLASS && stateT > 1.7f && stateT < 5f) { drawKnockArm(c, sd, dx, arm); return }
        val r = if (l === armA) reachL else if (l === armB) reachR else null
        if (r != null && r.amt > 0.02f) {
            if (r.cry && abs(armCs) >= 0.6f && Spec.HOLE_RX[currentFrame()] >= 1f) drawCryArm(c, arm, r)
            else drawBentArm(c, arm, r)
            return
        }
        val ru = l.rot(psi, 0f, sd)
        val bs = l.bendScreen(psi, sd).coerceIn(-80f, 80f)
        // no trailing while touching his face; less trailing the more the elbow is bent
        val fl = if (armsOver) 0f else l.flop(ru) * (1f - abs(bs) / 60f).coerceIn(0f, 1f)
        // upper arm and forearm are half each; a loose arm trails a little at the elbow and a bit more at the hand
        val half = 79f
        val a1 = rad(ru + fl * 0.3f)
        val a2 = rad(ru + bs + fl)
        val sx = Spec.AXIS + dx
        val ex = sx - sin(a1) * half
        val ey = Spec.SHOULDER_Y + cos(a1) * half
        val hx = ex - sin(a2) * half                                    // where the glove ends up (for holding a banana)
        val hy = ey + cos(a2) * half
        drawSleeve(c, arm, sx, Spec.SHOULDER_Y, ex, ey, hx, hy)
        if (l === armB) drawHeldBanana(c, hx, hy, 0f)
    }

    /**
     * Crying: shoulders on his sides like every other pose, elbows outside his outline, and only the forearms
     * crossing in front to rub the goggle.
     */
    private fun drawCryArm(c: Canvas, arm: Bitmap, r: Reach) {
        val a = smooth01(r.amt)
        val fi = currentFrame()
        val ex = Spec.EYE_CX[fi]
        val rx = Spec.HOLE_RX[fi]
        val rub = sin(t * 9f) * 3f
        val side = r.sd
        val near = side < 0f
        val sx = Spec.AXIS + side * Spec.ARM_LAT
        val sy = Spec.SHOULDER_Y
        val elbowX = lerp(sx + side * 8f, sx + side * 34f, a)
        val elbowY = lerp(sy + 78f, sy - 40f, a)
        val handX = lerp(sx + side * 16f, if (near) ex - rx * 0.5f + rub else ex + rx * 0.5f - rub, a)
        val handY = lerp(sy + 156f, Spec.HY + Spec.HRY * 0.45f, a)
        val facing = abs(armCs) >= 0.6f
        val over = !noFront && abs(handX - Spec.AXIS) < halfBody(handY) + 8f
        if (facing && frontPass != over) return              // rubbing his eye: the whole arm is in front, unbroken
        c.save()
        if (facing && !over) { traceBody(); c.clipOutPath(bodyOutline) }
        paintArm(c, arm, sx, sy, elbowX, elbowY, handX, handY, soft = facing)
        c.restore()
    }

    /** -0.45 = fist drawn back, 1 = knuckles on the glass. A knock lands every half second from 2.5 s. */
    private fun knockPush(tt: Float): Float {
        for (i in 0 until 4) {
            val u = tt - (2.5f + i * 0.5f)
            if (u >= -0.3f && u < -0.09f) return -0.45f * sin((u + 0.3f) / 0.21f * PI_F / 2f)
            if (u >= -0.09f && u < 0f) { val q = (u + 0.09f) / 0.09f; return -0.45f + 1.45f * q * q }
            if (u >= 0f && u < 0.2f) return (1f - u / 0.2f) * (1f - u / 0.2f)
        }
        return 0f
    }

    private var knockX = 0f
    private var knockY = 0f
    private val pGlove = paint(0xFF232329.toInt())

    /** Elbow low and out, forearm upright, fist beside his face; the last beat is an open hand on the glass. */
    private fun drawKnockArm(c: Canvas, sd: Float, dx: Float, arm: Bitmap) {
        val tt = stateT
        val up = ((tt - 1.7f) / 0.45f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) } *
            (1f - ((tt - 4.7f) / 0.3f).coerceIn(0f, 1f))
        val push = knockPush(tt)
        val open = tt >= 4.2f
        val sx = Spec.AXIS + dx
        val sy = Spec.SHOULDER_Y
        // from hanging at his side to the raised pose
        val ex = sx + sd * lerp(8f, 62f - 8f * push, up)
        val ey = sy + lerp(78f, 46f - 6f * push, up)
        val hx = ex + sd * lerp(4f, 24f - 30f * push, up)
        val hy = ey + lerp(78f, -78f + 6f * push, up)
        val near = 1f + 0.22f * push * up + (if (open) 0.14f * up else 0f)
        knockX = sx + (hx - sx) * near
        knockY = sy + (hy - sy) * near
        c.save()
        drawSleeve(c, arm, sx, sy, ex, ey, hx, hy)
        if (open && up > 0.8f) {                     // three fingers and a thumb spread on the glass
            pGlove.strokeWidth = 17f; pGlove.style = Paint.Style.STROKE
            for (f in -1..1) c.drawLine(hx + f * 9f, hy - 6f, hx + f * 23f, hy - 40f + abs(f) * 6f, pGlove)
            c.drawLine(hx - sd * 10f, hy + 4f, hx - sd * 34f, hy - 8f, pGlove)
            pGlove.style = Paint.Style.FILL
            c.drawCircle(hx, hy, 22f, pGlove)
        }
        c.restore()
    }

    /** The banana in his right hand, kept upright whatever the arm does. */
    private fun drawHeldBanana(c: Canvas, hx: Float, hy: Float, armTurn: Float) {
        val banana = bBanana ?: return
        if (bananaAmt <= 0.02f) return
        c.save()
        c.translate(hx, hy)
        c.rotate(25f - armTurn)
        val sc = bananaAmt
        rf2.set(-60f * sc, -60f * sc - 14f, 60f * sc, 60f * sc - 14f)
        c.drawBitmap(banana, null, rf2, bp)
        c.restore()
    }

    private fun drawLeg(c: Canvas, l: Limb, sd: Float, dx: Float, lift: Float, psi: Float, legBmp: Bitmap, shoe: Bitmap) {
        val denim = legTex ?: crossSection(legBmp, 272, 890, 105).also { legTex = it }
        val tex = if (suited) legWhite ?: whitened(denim, cloth?.second, 85f).also { legWhite = it } else denim
        val sy = 1f - 0.6f * sitAmt
        val turn = l.rot(psi, 0f, sd)
        val a = rad(turn)
        val reach = 58f                                                 // hip to ankle
        val hipX = Spec.AXIS + dx
        val ankleX = hipX - sin(a) * reach
        val ankleY = Spec.HIP_Y + cos(a) * reach - lift
        // the hip stays up in the body; a lifted foot folds the knee instead of pulling the whole leg off
        val kneeX = (hipX + ankleX) / 2f + sd * lift * 0.8f
        val kneeY = (Spec.HIP_Y + ankleY) / 2f
        c.save()
        c.scale(1f, sy, 0f, Spec.HIP_Y)
        pathStart(hipX, Spec.HIP_Y - 16f)
        pathAdd(hipX, Spec.HIP_Y)
        pathCurve(kneeX, kneeY, ankleX, ankleY, 18)
        drawTube(c, tex, 52f, 50f, 1f, false)
        c.translate(ankleX - Spec.AXIS, ankleY - (Spec.HIP_Y + reach))
        c.rotate(turn, Spec.AXIS, Spec.HIP_Y + reach)
        c.drawBitmap(shoe, null, full, bp)
        c.restore()
    }

    /** The eye sits recessed behind the goggle glass, so it slides sideways as he turns. */
    private fun drawEye(c: Canvas, fi: Int, turn: Float, ay: Float) {
        if (Spec.HOLE_RX[fi] < 1f) return                       // turned right round: the goggle is on the far side, no eye to draw
        val hcx = Spec.HOLE_CX[fi]
        val hrx = max(1f, Spec.HOLE_RX[fi])
        val ecx = Spec.EYE_CX[fi]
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
        drawEyeContent(c, turn, ay)
        c.restore()
    }

    private fun drawEyeContent(c: Canvas, turn: Float, ay: Float) {
        eyeRect.set(-ER * 0.94f + 3f, -ER * 0.94f, ER * 0.94f + 3f, ER * 0.94f)
        c.drawOval(eyeRect, pSclera)

        // iris (cut from your picture), kept inside the eyeball; looks ahead while walking
        var lx = lookX
        lx += turn * min(1f, ay / 50f) * 0.55f                  // looks where he is turned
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
        bIris?.let { c.drawBitmap(it, null, rf, bp) }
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

    /** Solid red transformation colour, strength 0..1. */
    private val redF: Array<ColorMatrixColorFilter> = Array(9) { i ->
        val f = i / 8f
        ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            1f - 0.20f * f, 0f, 0f, 0f, 60f * f,
            0f, 1f - 0.75f * f, 0f, 0f, 0f,
            0f, 0f, 1f - 0.75f * f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f)))
    }

    // ---- only his skin turns red: goggles, clothes and gloves keep their own colours ---------------------------------------
    private val redSkin = object : LinkedHashMap<Bitmap, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Bitmap, Bitmap>?) = size > 14    // keep memory small
    }

    /** A copy of [src] holding just its skin-coloured pixels, already red; everything else is see-through. */
    private fun skinOf(src: Bitmap): Bitmap = redSkin[src] ?: run {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val hsv = FloatArray(3)
        for (i in px.indices) {
            val col = px[i]
            val a = col ushr 24
            if (a == 0) continue
            android.graphics.Color.colorToHSV(col, hsv)
            px[i] = if (hsv[0] in 15f..62f && hsv[1] > 0.45f && hsv[2] > 0.2f) {
                val r = min(255, (((col shr 16) and 0xFF) * 0.8f + 60f).toInt())
                val g = (((col shr 8) and 0xFF) * 0.25f).toInt()
                val b = ((col and 0xFF) * 0.25f).toInt()
                (a shl 24) or (r shl 16) or (g shl 8) or b
            } else 0
        }
        val out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        redSkin[src] = out
        out
    }

    /** A body part, with the red skin faded in on top while he is transformed. */
    private fun drawPart(c: Canvas, b: Bitmap) {
        c.drawBitmap(b, null, full, bp)
        if (morph <= 0.01f) return
        bp.alpha = (255 * morph).toInt()
        c.drawBitmap(skinOf(b), null, full, bp)
        bp.alpha = 255
    }

    /** One tuft of fur, fur flowing to the right. Drawn once in a few variants, then reused all over the head. */
    private val tuftBmps: Array<Bitmap> by lazy {       // curls cut from the reference picture
        Array(3) { n -> ctx.assets.open("curl_$n.png").use { BitmapFactory.decodeStream(it) } }
    }

    private fun makeTuft(seed: Int): Bitmap {
        val bmp = Bitmap.createBitmap(208, 208, Bitmap.Config.ARGB_8888)     // local -52..52 at twice the resolution
        val c = Canvas(bmp)
        c.scale(2f, 2f)
        c.translate(52f, 52f)
        c.drawCircle(0f, 0f, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF8F0D0D.toInt() })
        val fur = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        val rnd = Random(7 + seed)
        val colours = intArrayOf(0xFF9E1111.toInt(), 0xFFC81A1A.toInt(), 0xFFE52B22.toInt(), 0xFFFF6A52.toInt())
        val counts = intArrayOf(130, 120, 90, 30)
        val strand = Path()
        for (layer in colours.indices) {
            fur.color = colours[layer]
            repeat(counts[layer]) {
                val a = rnd.nextFloat() * 6.2832f
                val q = sqrt(rnd.nextFloat()) * 25f
                val x = cos(a) * q
                val y = sin(a) * q
                val dir = atan2(y, x + 18f) + (rnd.nextFloat() - 0.5f) * 1.2f
                val len = 7f + rnd.nextFloat() * 11f
                val bend = (rnd.nextFloat() - 0.5f) * 8f
                strand.reset()
                strand.moveTo(x, y)
                strand.quadTo(x + cos(dir) * len * 0.5f - sin(dir) * bend, y + sin(dir) * len * 0.5f + cos(dir) * bend,
                    x + cos(dir) * len, y + sin(dir) * len)
                fur.strokeWidth = 0.7f + rnd.nextFloat() * 0.9f
                c.drawPath(strand, fur)
            }
        }
        return bmp
    }

    /** Where each tuft grows: { angle round the head (0 = front), distance from the middle, height, size }. */
    private val wigTufts: List<FloatArray> by lazy {
        val out = ArrayList<FloatArray>()
        out.add(floatArrayOf(0f, 0f, 2f, 50f))                                                 // tall crown
        for (i in 0 until 6) out.add(floatArrayOf(i * 60f + 30f, 56f, 14f, 46f))                    // top
        for (i in 0 until 10) out.add(floatArrayOf(i * 36f + 18f, 88f, 34f, 42f))                  // hairline
        for (a in intArrayOf(82, 114, 180, 246, 278)) out.add(floatArrayOf(a.toFloat(), 122f, 66f, 50f))   // big side puffs
        for (a in intArrayOf(96, 146, 214, 264)) out.add(floatArrayOf(a.toFloat(), 112f, 112f, 44f))      // lower puffs
        for (a in intArrayOf(130, 163, 197, 230)) out.add(floatArrayOf(a.toFloat(), 92f, 110f, 34f))      // nape
        out.add(floatArrayOf(14f, 92f, 50f, 20f))                                                // loose curl on the forehead
        out
    }
    private val wigPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /**
     * Furry red clown wig that turns with him. Each tuft has a place around the head, so front, sides and back all look
     * right. Tufts on the far side are drawn [behind] the body, the rest in front of it.
     */
    private fun drawRedWig(c: Canvas, fi: Int, psi: Float, progress: Float, behind: Boolean) {
        val p = progress.coerceIn(0f, 1f)
        if (p <= 0f) return
        c.save()
        // keep the goggle clear of the fur while it faces us
        if (!behind && Spec.HOLE_RX[fi] >= 1f) {
            val goggle = Path()
            val rx = Spec.HOLE_RX[fi] * 1.25f
            goggle.addOval(Spec.EYE_CX[fi] - rx, Spec.HY - ER * 1.25f, Spec.EYE_CX[fi] + rx, Spec.HY + ER * 1.25f, Path.Direction.CW)
            c.clipOutPath(goggle)
        }
        c.scale(p, p, Spec.AXIS, 50f)
        val head = if (abs(psi) <= PI_F / 2f) rad(Spec.YAWS[fi]) else psi   // same angle as the body frame
        // far tufts first, so nearer ones overlap them
        for (tuft in wigTufts.sortedBy { it[1] * cos(rad(it[0]) + head) }) {
            val turn = rad(tuft[0]) + head
            val depth = tuft[1] * cos(turn)
            if ((depth < -1f) != behind) continue
            val x = Spec.AXIS + tuft[1] * sin(turn)
            val y = tuft[2] + depth * 0.06f                           // we look down on him very slightly
            val size = tuft[3] / 32f
            c.save()
            c.translate(x, y)
            c.rotate(Math.toDegrees(atan2(tuft[2] - 75f, tuft[1] * sin(rad(tuft[0]))).toDouble()).toFloat())
            c.scale(size, size)
            rf.set(-52f, -52f, 52f, 52f)
            c.drawBitmap(tuftBmps[((tuft[0] + tuft[2]).toInt()) % 3], null, rf, wigPaint)
            c.restore()
        }
        c.restore()
    }

    /** One smooth parametric mouth: no sprite swapping, so it never pops between expressions. Big enough to read at phone size. */
    private fun drawMouth(c: Canvas, fi: Int) {
        val sc = Spec.MOUTH_SC[fi]
        if (sc < 0.12f) return
        val mcx = Spec.MOUTH_CX[fi]
        val w = 88f * mouthW
        val wide = max(sc, 0.34f)                              // side view: a readable half smile, never a stray sliver
        val room = (113f - w / 2f * wide).coerceAtLeast(0f)
        val s = mouthS.coerceIn(-1f, 1f)
        val o = mouthO.coerceIn(0f, 1f)
        val yc = -s * 13f                                      // mouth corners rise when smiling
        val um = 5f * s - o * 4f                               // middle of the upper lip
        val lm = um + 3f + o * 52f + max(0f, s) * 9f * o       // middle of the lower lip
        c.save()
        c.translate(mcx.coerceIn(Spec.AXIS - room, Spec.AXIS + room), Spec.MOUTH_Y - 9f * tongue)
        c.scale(wide, 1f)
        mp.reset()
        mp.moveTo(-w / 2f, yc)
        mp.quadTo(0f, 2f * um - yc, w / 2f, yc)
        val cyl = (lm - 0.25f * yc) / 0.75f
        mp.cubicTo(w * 0.5f, cyl, -w * 0.5f, cyl, -w / 2f, yc)
        mp.close()
        c.drawPath(mp, pMouthDark)
        if (o > 0.1f) {
            c.save()
            c.clipPath(mp)
            val th = min(12f, 3f + o * 16f)                    // teeth along the top lip
            rf.set(-w * 0.42f, um - 4f, w * 0.42f, um + th)
            c.drawRoundRect(rf, 4f, 4f, pTeeth)
            if (o > 0.3f || tongue > 0.03f) {                  // back of the tongue, inside
                rf.set(-w * 0.32f, lm - o * 17f, w * 0.32f, lm + 8f)
                c.drawOval(rf, pTongue)
            }
            c.restore()
        }
        if ((purpleAntic || transformed) && o > 0.12f) {
            // Uneven little fangs: crooked, playful teeth rather than a second mouth/face.
            c.save()
            c.clipPath(mp)
            val fang = Path()
            val toothPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF4D8.toInt(); style = Paint.Style.FILL }
            fang.moveTo(-w * 0.28f, um - 3f); fang.lineTo(-w * 0.12f, um - 1f); fang.lineTo(-w * 0.23f, um + 18f); fang.close()
            c.drawPath(fang, toothPaint)
            fang.reset()
            fang.moveTo(w * 0.08f, um - 2f); fang.lineTo(w * 0.27f, um - 3f); fang.lineTo(w * 0.17f, um + 20f); fang.close()
            c.drawPath(fang, toothPaint)
            c.restore()
        }
        // lips: a thick line when the mouth is closed, a soft outline when it is open
        tmp.reset()
        tmp.moveTo(-w / 2f, yc)
        tmp.quadTo(0f, 2f * um - yc, w / 2f, yc)
        pMouthLine.alpha = (255 * (1f - o * 0.8f)).toInt()
        c.drawPath(tmp, pMouthLine)
        pMouthLine.alpha = 255
        c.drawPath(mp, pLip)

        // tongue out: a triangle mesh that shoots out over the lower lip and wobbles (bleh!)
        tongueMesh.draw(c, lm)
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
        if (m == Mood.ANGRY || m == Mood.FURIOUS) {
            toWin(Spec.AXIS + 128f, 14f)
            val s = 12f * k + sin(t * 18f) * 1.5f * k
            c.drawLine(fx - s, fy - s * 0.2f, fx - s * 0.2f, fy - s * 0.2f, pAnger)
            c.drawLine(fx + s * 0.2f, fy - s * 0.2f, fx + s, fy - s * 0.2f, pAnger)
            c.drawLine(fx - s * 0.2f, fy - s, fx - s * 0.2f, fy - s * 0.2f, pAnger)
            c.drawLine(fx - s * 0.2f, fy + s * 0.2f, fx - s * 0.2f, fy + s, pAnger)
        }
        if (state == S.DANCE) {                                   // music notes floating up
            for (i in 0 until 3) {
                val ph = (beatClock * 0.5f + i / 3f) % 1f
                val side = if (i % 2 == 0) -1f else 1f
                toWin(Spec.AXIS + side * 150f, 70f)
                pText.textSize = 28f * k
                pText.alpha = (255 * (1f - ph)).toInt()
                c.drawText(if (i == 1) "\u266B" else "\u266A", fx + side * ph * 40f * k, fy - ph * 100f * k, pText)
            }
            pText.alpha = 255
        }
        if (state == S.SLEEP || (state == S.WATCH && watchAct == 6)) {
            toWin(Spec.AXIS + 100f, 6f)
            for (i in 0 until 3) {
                val ph = (t * 0.5f + i / 3f) % 1f
                pText.textSize = (22f + i * 8f) * k
                pText.alpha = (255 * (1f - ph)).toInt()
                c.drawText("z", fx + ph * 34f * k, fy - ph * 70f * k, pText)
            }
            pText.alpha = 255
        }
        drawParts(c)
        drawBubble(c)
    }
}
