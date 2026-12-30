package com.worktimer.pomo

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper

/**
 * Фон во время работы: свой аудиофайл или встроенная ровная поющая чаша, по кругу.
 * Плавно вступает, когда идёт работа, и затихает на перерыве, паузе и после «Стоп».
 * Звук идёт по громкости мультимедиа.
 */
object Drone {
    const val BOWL = "bowl"

    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var playingSource: String? = null
    private var prepared = false
    private var volume = 0f
    private var target = 0f
    private var wanted = false
    private var fadeMs = 3000L
    private var previewing = false

    private val previewStop = Runnable {
        if (previewing) { previewing = false; wanted = false; fadeTo(0f, 1500) }
    }

    private fun uriFor(ctx: Context, source: String): Uri =
        if (source == BOWL) Uri.parse("android.resource://${ctx.packageName}/${R.raw.bowl_drone}")
        else Uri.parse(source)

    /** Вызывается при каждом изменении состояния таймера. */
    fun update(ctx: Context, s: TimerState) {
        if (previewing) return
        val want = Config.bgSound(ctx) && s.running && s.phase == Phase.WORK
        if (want) play(ctx, Config.bgSource(ctx), Config.bgVolume(ctx), 3000)
        else if (wanted) {
            wanted = false
            fadeTo(0f, 1800)
        }
    }

    /** Прослушать в настройках (15 секунд). Возвращает false, если файл не открылся. */
    fun preview(ctx: Context, source: String, vol: Int): Boolean {
        previewing = true
        handler.removeCallbacks(previewStop)
        val ok = play(ctx, source, vol, 800)
        if (ok) handler.postDelayed(previewStop, 15_000) else previewing = false
        return ok
    }

    fun stopPreview() {
        if (!previewing) return
        handler.removeCallbacks(previewStop)
        previewing = false
        wanted = false
        fadeTo(0f, 600)
    }

    private fun play(ctx: Context, source: String, vol: Int, fade: Long): Boolean {
        val app = ctx.applicationContext
        wanted = true
        fadeMs = fade
        target = vol.coerceIn(0, 100) / 100f
        if (source != playingSource || player == null) {
            release()
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                mp.setDataSource(app, uriFor(app, source))
                mp.isLooping = true
                mp.setVolume(0f, 0f)
                mp.setOnPreparedListener {
                    if (player !== mp) return@setOnPreparedListener
                    prepared = true
                    if (wanted) { it.start(); fadeTo(target, fadeMs) }
                }
                mp.setOnErrorListener { _, _, _ ->
                    if (player === mp) release()
                    true
                }
                mp.prepareAsync()
            } catch (e: Exception) {
                mp.release()
                wanted = false
                return false
            }
            player = mp
            playingSource = source
            prepared = false
            volume = 0f
            return true
        }
        val mp = player ?: return false
        if (prepared) {
            if (!mp.isPlaying) mp.start()
            fadeTo(target, fadeMs)
        }
        return true
    }

    private fun release() {
        handler.removeCallbacks(fadeStep)
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        playingSource = null
        prepared = false
        volume = 0f
    }

    // ----- плавная громкость -----
    private var fadeFrom = 0f
    private var fadeTarget = 0f
    private var fadeStart = 0L
    private var fadeLen = 1L

    private val fadeStep = object : Runnable {
        override fun run() {
            val mp = player ?: return
            val f = ((System.currentTimeMillis() - fadeStart).toFloat() / fadeLen).coerceIn(0f, 1f)
            volume = fadeFrom + (fadeTarget - fadeFrom) * f
            val v = volume * volume  // на слух ровнее
            runCatching { mp.setVolume(v, v) }
            if (f < 1f) handler.postDelayed(this, 40)
            else if (fadeTarget == 0f) runCatching { if (mp.isPlaying) mp.pause() }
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
