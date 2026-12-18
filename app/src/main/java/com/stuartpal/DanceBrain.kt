package com.stuartpal

import kotlin.math.exp
import kotlin.math.max

/**
 * Decides WHEN he should dance. Not just "is any sound playing": it weighs three kinds of evidence and ignores podcasts,
 * calls, notification sounds, talking videos and games.
 *
 *  1. What Android says is playing (music / speech / video / game / system sound), no permission needed.
 *  2. Which app is in front (a music app vs a call or podcast app).
 *  3. What the sound itself looks like (steady beat, bass, pauses, jumpiness), when the microphone permission is given.
 *
 * The evidence is added up as a logistic score, smoothed over a few seconds, and has hysteresis so he doesn't flicker.
 * The weights were tuned on synthetic audio (club/pop/slow/fast music, ballads, speech with pauses, noise), not on a big
 * real-world data set: the status line on the settings screen shows the live score so they can be adjusted in [audioLogit].
 */
class DanceBrain {
    var dancing = false
        private set
    var probability = 0f
        private set
    var reason = "nothing playing"
        private set
    var energy = 0.6f
        private set
    var tempo = 0f
        private set

    private var smooth = 0f
    private var onTicks = 0
    private var offTicks = 0

    private fun sigmoid(z: Float) = 1f / (1f + exp(-z))

    private val musicApps = setOf(
        "com.spotify.music", "com.google.android.apps.youtube.music", "com.apple.android.music", "com.amazon.mp3",
        "com.soundcloud.android", "com.deezer.android", "deezer.android.app", "com.jio.media.jiobeats", "com.gaana",
        "com.bsbportal.music", "com.aspiro.tidal", "com.pandora.android", "com.audiomack", "com.shazam.android",
        "com.sec.android.app.music", "com.miui.player", "com.google.android.music", "tunein.player",
    )
    private val talkApps = setOf(
        "com.whatsapp", "org.telegram.messenger", "us.zoom.videomeetings", "com.google.android.apps.meetings",
        "com.microsoft.teams", "com.skype.raider", "com.google.android.dialer", "com.samsung.android.incallui",
        "com.google.android.apps.podcasts", "com.audible.application", "com.netflix.mediaclient", "in.startv.hotstar",
        "tv.twitch.android.app", "com.amazon.avod.thirdpartyclient",
    )

    private val videoApps = setOf(
        "com.google.android.youtube", "com.netflix.mediaclient", "in.startv.hotstar", "com.amazon.avod.thirdpartyclient",
        "com.mxtech.videoplayer.ad", "org.videolan.vlc", "com.jio.media.ondemand", "com.sonyliv", "com.graymatrix.did",
        "tv.twitch.android.app",
    )

    /** Is a video app in front with sound playing (so he can sit down and watch it with you)? */
    fun looksLikeVideo(kind: MusicSense.Kind, fgPkg: String?): Boolean =
        fgPkg != null && fgPkg in videoApps && kind != MusicSense.Kind.SYSTEM && kind != MusicSense.Kind.GAME

    /** Logit contribution of the sound itself. */
    private fun audioLogit(f: MusicSense.Feat): Float {
        if (f.level < 0.3f) return -2f                                   // basically silent
        var z = -1.2f
        z += 3.6f * f.periodicity                                        // a steady beat
        z += 4.0f * (f.bassShare - 0.20f).coerceIn(-0.2f, 0.4f)          // bass-heavy like music
        z += 3.0f * (f.hiShare - 0.05f).coerceIn(-0.05f, 0.3f)           // some treble (hats, cymbals)
        z -= 3.0f * f.pauses                                             // speech is full of pauses
        z -= 1.5f * max(0f, f.dynamics - 0.6f)                           // and jumps in loudness
        z -= 4.0f * max(0f, f.hiShare - 0.40f)                           // all treble = hiss, not music
        return z
    }

    /** Call about every 0.7 s. Returns whether he should be dancing now. */
    fun update(playing: Boolean, kind: MusicSense.Kind, feat: MusicSense.Feat?, fgPkg: String?, forced: Boolean): Boolean {
        if (forced) {
            probability = 1f; dancing = true; onTicks = 4; offTicks = 0; reason = "test dance"; smooth = 1f
            return true
        }
        if (!playing) {
            smooth = 0f; probability = 0f; onTicks = 0; offTicks++
            reason = "nothing playing"
            if (offTicks >= 4) dancing = false                           // short gaps between tracks don't stop him
            return dancing
        }
        var z = when (kind) {
            MusicSense.Kind.MUSIC -> 1.6f
            MusicSense.Kind.SPEECH -> -3.5f
            MusicSense.Kind.SYSTEM -> -3.5f
            MusicSense.Kind.GAME -> -2.5f
            MusicSense.Kind.VIDEO -> -0.3f
            else -> 0.4f
        }
        if (fgPkg != null) {
            if (fgPkg in musicApps) z += 1.0f else if (fgPkg in talkApps) z -= 1.2f
        }
        if (feat != null) z += audioLogit(feat)
        val p = sigmoid(z)
        smooth = smooth * 0.55f + p * 0.45f
        probability = smooth
        if (smooth > 0.62f) { onTicks++; offTicks = 0 } else if (smooth < 0.42f) { offTicks++; onTicks = 0 }
        if (!dancing && onTicks >= 2) dancing = true
        if (dancing && offTicks >= 4) dancing = false

        reason = when {
            kind == MusicSense.Kind.SPEECH -> "it is talking, not music"
            kind == MusicSense.Kind.SYSTEM -> "a call or notification sound"
            kind == MusicSense.Kind.GAME -> "game sound"
            smooth >= 0.42f -> "sounds like music"
            feat != null -> "doesn't sound like music"
            else -> "not sure it is music"
        }
        if (feat != null) {
            tempo = feat.bpm
            energy = (0.3f + 0.5f * feat.periodicity + 0.8f * (feat.bassShare - 0.15f)).coerceIn(0f, 1f)
        } else {
            tempo = 0f; energy = 0.6f
        }
        return dancing
    }
}
