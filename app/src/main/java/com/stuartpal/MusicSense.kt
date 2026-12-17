package com.stuartpal

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.audiofx.Visualizer
import android.os.SystemClock
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Knows WHEN music is playing and (if you allow the microphone permission) WHERE THE BEATS ARE.
 *
 *  - Playing or not: AudioManager.isMusicActive (no permission needed). That is what makes him start and stop dancing.
 *  - Beats: the system audio-effect Visualizer on the output mix. It needs the RECORD_AUDIO permission, which Android
 *    requires for any audio analysis. Nothing is recorded or stored: only the strength of the bass is looked at.
 *    If the phone refuses it (some do), he simply keeps his own steady tempo while music plays.
 */
class MusicSense(private val ctx: Context, private val onBeat: (Float) -> Unit) {
    private val am = ctx.getSystemService(AudioManager::class.java)
    private var viz: Visualizer? = null
    private var retryAt = 0L

    /** What Android says is playing (needs no permission). */
    enum class Kind { NONE, MUSIC, SPEECH, VIDEO, GAME, SYSTEM, UNKNOWN }

    /** What the sound itself looks like over the last few seconds (needs the microphone permission, see class comment). */
    class Feat(
        val level: Float,          // loudness (average spectrum magnitude)
        val periodicity: Float,    // 0..1 how steady the beat is
        val bassShare: Float,      // share of the energy that is bass
        val hiShare: Float,        // share that is treble / hiss
        val pauses: Float,         // share of the time that is near-silent (speech has lots)
        val dynamics: Float,       // how much the loudness jumps around (speech is jumpy)
        val bpm: Float,            // tempo from the beat pattern (0 = unknown)
    )

    // ring of per-frame spectrum summaries, written by the Visualizer thread and read by [features]
    private val lock = Any()
    private val ringN = 160
    private val rTotal = FloatArray(ringN)
    private val rBass = FloatArray(ringN)
    private val rHi = FloatArray(ringN)
    private val rFlux = FloatArray(ringN)
    private var rHead = 0
    private var rCount = 0
    private var rBins = 1
    private var prevMag = FloatArray(0)
    private var lastFrameT = 0L
    private var framePeriodMs = 50f

    // used from the Visualizer thread only
    private var avg = 0f
    private var lastBeat = 0L
    private val gaps = ArrayDeque<Long>()

    @Volatile var bpm = 118f
        private set
    @Volatile private var lastBeatSeen = 0L

    /** True while real beats are being detected (so the view can follow them instead of its own clock). */
    val synced: Boolean
        get() = viz != null && SystemClock.elapsedRealtime() - lastBeatSeen < 4500

    val hasPermission: Boolean
        get() = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun isPlaying(): Boolean = try { am.isMusicActive } catch (_: Exception) { false }

    /** Music, a talk, a video, a game, a notification...? Android tags every sound with what it is for. */
    fun playbackKind(): Kind {
        try {
            val list = am.activePlaybackConfigurations
            if (list.isNullOrEmpty()) return Kind.NONE
            var music = false; var speech = false; var video = false
            var game = false; var system = false; var other = false
            for (cfg in list) {
                val a = cfg.audioAttributes
                when (a.usage) {
                    AudioAttributes.USAGE_GAME -> game = true
                    AudioAttributes.USAGE_ALARM, AudioAttributes.USAGE_NOTIFICATION, AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
                    AudioAttributes.USAGE_VOICE_COMMUNICATION, AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING,
                    AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY, AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE,
                    AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, AudioAttributes.USAGE_ASSISTANT -> system = true
                    else -> when (a.contentType) {
                        AudioAttributes.CONTENT_TYPE_MUSIC -> music = true
                        AudioAttributes.CONTENT_TYPE_SPEECH -> speech = true
                        AudioAttributes.CONTENT_TYPE_MOVIE -> video = true
                        else -> other = true
                    }
                }
            }
            return when {
                music -> Kind.MUSIC
                video -> Kind.VIDEO
                speech -> Kind.SPEECH
                game -> Kind.GAME
                other -> Kind.UNKNOWN
                system -> Kind.SYSTEM
                else -> Kind.NONE
            }
        } catch (_: Throwable) {
            return Kind.UNKNOWN
        }
    }

    /** Summary of the last ~3-8 seconds of sound, or null while there is not enough yet (or no analysis is running). */
    fun features(): Feat? {
        if (viz == null) return null
        synchronized(lock) {
            val n = rCount
            if (n < 50) return null
            fun at(a: FloatArray, i: Int) = a[(rHead - n + i + ringN) % ringN]
            var sumT = 0f; var sumB = 0f; var sumH = 0f
            for (i in 0 until n) { sumT += at(rTotal, i); sumB += at(rBass, i); sumH += at(rHi, i) }
            val mean = sumT / n
            var varSum = 0f
            var quiet = 0
            for (i in 0 until n) {
                val d = at(rTotal, i) - mean
                varSum += d * d
                if (at(rTotal, i) < 0.25f * mean) quiet++
            }
            val level = mean / rBins
            val dynamics = sqrt(varSum / n) / (mean + 1e-6f)
            // how regular is the rhythm? autocorrelation of the onset curve over beat-sized lags (60..180 bpm)
            var fm = 0f
            for (i in 0 until n) fm += at(rFlux, i)
            fm /= n
            var den = 0f
            for (i in 0 until n) { val x = at(rFlux, i) - fm; den += x * x }
            var best = 0f
            var bestLag = 0
            if (den > 1e-9f) {
                val dt = framePeriodMs / 1000f
                val lagMin = max(2, (0.33f / dt).roundToInt())
                val lagMax = min(n / 2, (1.0f / dt).roundToInt())
                for (lag in lagMin..lagMax) {
                    var acc = 0f
                    for (i in 0 until n - lag) acc += (at(rFlux, i) - fm) * (at(rFlux, i + lag) - fm)
                    val r = acc / den * n / (n - lag)
                    if (r > best) { best = r; bestLag = lag }
                }
            }
            var bpmEst = if (bestLag > 0) 60f / (bestLag * framePeriodMs / 1000f) else 0f
            if (bpmEst > 0f) {
                while (bpmEst < 80f) bpmEst *= 2f
                while (bpmEst > 170f) bpmEst /= 2f
            }
            return Feat(
                level = level,
                periodicity = best.coerceIn(0f, 1f),
                bassShare = sumB / (sumT + 1e-6f),
                hiShare = sumH / (sumT + 1e-6f),
                pauses = quiet.toFloat() / n,
                dynamics = dynamics,
                bpm = bpmEst,
            )
        }
    }

    fun setListening(on: Boolean) { if (on) start() else stop() }

    private fun start() {
        if (viz != null || !hasPermission) return
        val now = SystemClock.elapsedRealtime()
        if (now < retryAt) return
        retryAt = now + 20_000L
        try {
            val v = Visualizer(0)
            v.setEnabled(false)
            v.setCaptureSize(minOf(Visualizer.getCaptureSizeRange()[1], 1024))
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vz: Visualizer?, waveform: ByteArray?, samplingRate: Int) {}
                override fun onFftDataCapture(vz: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                    if (fft != null) analyse(fft, samplingRate)
                }
            }, Visualizer.getMaxCaptureRate(), false, true)
            v.setEnabled(true)
            viz = v
            lastBeatSeen = now
        } catch (_: Throwable) {
            stop()
        }
    }

    fun stop() {
        viz?.let {
            try { it.setEnabled(false) } catch (_: Throwable) {}
            try { it.release() } catch (_: Throwable) {}
        }
        viz = null
        avg = 0f
        gaps.clear()
        synchronized(lock) { rCount = 0; rHead = 0; lastFrameT = 0L }
    }

    /** One spectrum frame: feeds the feature ring (music-or-not) and the bass-energy beat detector. */
    private fun analyse(fft: ByteArray, samplingRateMilliHz: Int) {
        val binHz = samplingRateMilliHz / 1000f / fft.size
        if (binHz <= 0f) return
        val nb = fft.size / 2
        val kLo = max(1, (40f / binHz).roundToInt())
        val kBassHi = min(nb - 1, max(kLo, (180f / binHz).roundToInt()))
        val kHiLo = min(nb - 1, max(kBassHi + 1, (4000f / binHz).roundToInt()))
        val kTop = min(nb - 1, max(kHiLo, (12000f / binHz).roundToInt()))
        val kFlux = min(nb - 1, max(kBassHi, (8000f / binHz).roundToInt()))
        if (prevMag.size != nb) prevMag = FloatArray(nb)
        var total = 0f; var bassSum = 0f; var hiSum = 0f; var pos = 0f; var fluxBase = 0f
        for (k in kLo..kTop) {
            val re = fft[2 * k].toInt()
            val im = fft[2 * k + 1].toInt()
            val m = sqrt((re * re + im * im).toFloat())
            total += m
            if (k <= kBassHi) bassSum += m
            if (k >= kHiLo) hiSum += m
            if (k <= kFlux) {
                val dm = m - prevMag[k]
                if (dm > 0f) pos += dm
                fluxBase += m
            }
            prevMag[k] = m
        }
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (lastFrameT != 0L) {
                val dtMs = (now - lastFrameT).toFloat().coerceIn(10f, 200f)
                framePeriodMs = framePeriodMs * 0.95f + dtMs * 0.05f
            }
            lastFrameT = now
            rTotal[rHead] = total; rBass[rHead] = bassSum; rHi[rHead] = hiSum
            rFlux[rHead] = pos / (fluxBase + 1f)
            rHead = (rHead + 1) % ringN
            if (rCount < ringN) rCount++
            rBins = kTop - kLo + 1
        }

        // beat detector: a beat is a clear jump of the 40-180 Hz energy above its recent average
        val bass = bassSum / (kBassHi - kLo + 1)
        avg = if (avg == 0f) bass else avg * 0.93f + bass * 0.07f
        if (bass > 5f && bass > avg * 1.35f + 2f && now - lastBeat > 280) {
            val gap = now - lastBeat
            lastBeat = now
            lastBeatSeen = now
            if (gap in 300..1000) {
                gaps.addLast(gap)
                if (gaps.size > 10) gaps.removeFirst()
                if (gaps.size >= 4) {
                    val med = gaps.sorted()[gaps.size / 2]
                    bpm = (60000f / med).coerceIn(70f, 180f)
                }
            }
            onBeat(((bass - avg) / (avg + 1f)).coerceIn(0f, 1f))
        }
    }
}
