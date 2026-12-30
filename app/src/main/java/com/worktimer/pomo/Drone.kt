package com.worktimer.pomo

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper

/**
 * Танпура во время работы: бесшовная петля из res/raw/tanpura_<тоника>_<струна>.ogg.
 * Вступает плавно, когда идёт работа, и плавно затихает на перерыве, паузе и после «Стоп».
 * Звук идёт по громкости мультимедиа.
 */
object Drone {
    val NOTES = listOf(
        "C (до)", "C♯ (до-диез)", "D (ре)", "D♯ (ре-диез)", "E (ми)", "F (фа)",
        "F♯ (фа-диез)", "G (соль)", "G♯ (соль-диез)", "A (ля)", "A♯ (ля-диез)", "B (си)",
    )

    private val handler = Handler(Looper.getMainLooper())
    private var pool: SoundPool? = null
    private var loadedKey: String? = null
    private var soundId = 0
    private var loaded = false
    private var streamId = 0
    private var volume = 0f        // текущая громкость 0..1
    private var target = 0f        // куда идём
    private var wanted = false     // должна ли звучать
    private var fadeMs = 3000L
    private var app: Context? = null

    private val previewStop = Runnable { if (previewing) { previewing = false; wanted = false; fadeTo(0f, 1500) } }
    private var previewing = false

    private fun pool(): SoundPool = pool ?: SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .build().also { p ->
            p.setOnLoadCompleteListener { _, id, status ->
                if (id == soundId && status == 0) {
                    loaded = true
                    if (wanted) startStream()
                }
            }
            pool = p
        }

    private fun key(tonic: Int, first: String) = "tanpura_%02d_%s".format(tonic, first)

    /** Вызывается при каждом изменении состояния таймера. */
    fun update(ctx: Context, s: TimerState) {
        if (previewing) return
        val want = Config.tanpura(ctx) && s.running && s.phase == Phase.WORK
        if (want) play(ctx, Config.tanpuraTonic(ctx), Config.tanpuraFirst(ctx), Config.tanpuraVolume(ctx), 3000)
        else if (wanted) {
            wanted = false
            fadeTo(0f, 1800)
        }
    }

    /** Прослушать в настройках (10 секунд). */
    fun preview(ctx: Context, tonic: Int, first: String, vol: Int) {
        previewing = true
        handler.removeCallbacks(previewStop)
        play(ctx, tonic, first, vol, 800)
        handler.postDelayed(previewStop, 10_000)
    }

    fun stopPreview() {
        if (!previewing) return
        handler.removeCallbacks(previewStop)
        previewing = false
        wanted = false
        fadeTo(0f, 600)
    }

    private fun play(ctx: Context, tonic: Int, first: String, vol: Int, fade: Long) {
        app = ctx.applicationContext
        val k = key(tonic, first)
        wanted = true
        fadeMs = fade
        target = (vol.coerceIn(0, 100) / 100f)
        if (k != loadedKey) {
            val p = pool()
            if (streamId != 0) { p.stop(streamId); streamId = 0 }
            if (soundId != 0) p.unload(soundId)
            val res = app!!.resources.getIdentifier(k, "raw", app!!.packageName)
            if (res == 0) return
            loaded = false
            loadedKey = k
            volume = 0f
            soundId = p.load(app, res, 1)
            return // начнётся по окончании загрузки
        }
        if (loaded) startStream()
    }

    private fun startStream() {
        val p = pool ?: return
        if (streamId == 0) {
            volume = 0f
            streamId = p.play(soundId, 0f, 0f, 1, -1, 1f)
        }
        fadeTo(target, fadeMs)
    }

    // ----- плавная громкость -----
    private var fadeFrom = 0f
    private var fadeTarget = 0f
    private var fadeStart = 0L
    private var fadeLen = 1L

    private val fadeStep = object : Runnable {
        override fun run() {
            val p = pool ?: return
            val f = ((System.currentTimeMillis() - fadeStart).toFloat() / fadeLen).coerceIn(0f, 1f)
            volume = fadeFrom + (fadeTarget - fadeFrom) * f
            // квадрат — на слух ровнее
            val v = volume * volume
            if (streamId != 0) p.setVolume(streamId, v, v)
            if (f < 1f) handler.postDelayed(this, 40)
            else if (fadeTarget == 0f && streamId != 0) {
                p.stop(streamId)
                streamId = 0
            }
        }
    }

    private fun fadeTo(to: Float, ms: Long) {
        handler.removeCallbacks(fadeStep)
        fadeFrom = volume
        fadeTarget = to
        fadeStart = System.currentTimeMillis()
        fadeLen = ms.coerceAtLeast(1L)
        handler.post(fadeStep)
    }
}
