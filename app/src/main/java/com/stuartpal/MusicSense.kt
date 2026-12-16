package com.stuartpal

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.audiofx.Visualizer
import android.os.SystemClock
import kotlin.math.max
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
    }

    /** Bass-energy beat detector: a beat is a clear jump of the 40-180 Hz energy above its recent average. */
    private fun analyse(fft: ByteArray, samplingRateMilliHz: Int) {
        val binHz = samplingRateMilliHz / 1000f / fft.size
        if (binHz <= 0f) return
        val k0 = max(1, (40f / binHz).roundToInt())
        val k1 = minOf(fft.size / 2 - 1, max(k0, (180f / binHz).roundToInt()))
        var bass = 0f
        for (k in k0..k1) {
            val re = fft[2 * k].toInt()
            val im = fft[2 * k + 1].toInt()
            bass += sqrt((re * re + im * im).toFloat())
        }
        bass /= (k1 - k0 + 1)
        avg = if (avg == 0f) bass else avg * 0.93f + bass * 0.07f
        val now = SystemClock.elapsedRealtime()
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
