package tw.buswake

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.max

object Alarm {
    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var toneLoop: Runnable? = null
    private var vib: Vibrator? = null
    private var savedVol = -1
    private val h = Handler(Looper.getMainLooper())

    private val attrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun defaultUri(): Uri? = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

    fun start(ctx: Context) {
        stop(ctx)
        val s = Store(ctx)
        if (!s.vibeOnly) {
            val am = ctx.getSystemService(AudioManager::class.java)
            try {
                savedVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
                val top = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                am.setStreamVolume(AudioManager.STREAM_ALARM, max(1, (top * s.volume + 50) / 100), 0)
            } catch (e: Exception) {
                savedVol = -1
            }
            if (s.beep) {
                startTone()
            } else {
                val chosen = s.soundUri?.let { Uri.parse(it) }
                if (!(chosen != null && play(ctx, chosen)) && !play(ctx, defaultUri())) startTone()
            }
        }
        val pattern = Stops.VIBES.getOrNull(s.vibe)?.second
            ?: if (s.vibeOnly) Stops.VIBES[0].second!! else return
        vib = if (Build.VERSION.SDK_INT >= 31) {
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Vibrator::class.java)
        }
        try {
            @Suppress("DEPRECATION")
            vib?.vibrate(VibrationEffect.createWaveform(pattern, 0), attrs)
        } catch (e: Exception) {
        }
    }

    private fun play(ctx: Context, uri: Uri?): Boolean {
        if (uri == null) return false
        return try {
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(ctx, uri)
                isLooping = true
                prepare()
                start()
            }
            true
        } catch (e: Exception) {
            player?.release()
            player = null
            false
        }
    }

    private fun startTone() {
        try {
            tone = ToneGenerator(AudioManager.STREAM_ALARM, ToneGenerator.MAX_VOLUME)
            val r = object : Runnable {
                override fun run() {
                    tone?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 800)
                    h.postDelayed(this, 1000)
                }
            }
            toneLoop = r
            r.run()
        } catch (e: Exception) {
        }
    }

    fun stop(ctx: Context) {
        player?.let {
            try { it.stop() } catch (e: Exception) { }
            it.release()
        }
        player = null
        toneLoop?.let { h.removeCallbacks(it) }
        toneLoop = null
        tone?.release()
        tone = null
        vib?.cancel()
        vib = null
        if (savedVol >= 0) {
            try {
                ctx.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedVol, 0)
            } catch (e: Exception) {
            }
            savedVol = -1
        }
    }
}
