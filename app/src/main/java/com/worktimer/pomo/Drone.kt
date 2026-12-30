package com.worktimer.pomo

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.sin

/**
 * Фон во время работы: свой аудиофайл (по кругу) или поющая чаша.
 * Чаша не крутится из файла, а синтезируется непрерывно — поэтому без щелчков и пауз на стыке.
 * Плавно вступает, когда идёт работа, и затихает на перерыве, паузе и после «Стоп».
 * Звук идёт по громкости мультимедиа.
 */
object Drone {
    /** Встроенная чаша по умолчанию — средняя. */
    const val BOWL = "bowl172"

    /** Встроенные чаши: источник → название. */
    val BOWLS = listOf(
        "bowl98" to "Поющая чаша, очень большая (~98 Гц)",
        "bowl131" to "Поющая чаша, большая (~131 Гц)",
        "bowl172" to "Поющая чаша, средняя (~172 Гц)",
        "bowl262" to "Поющая чаша, малая (~262 Гц)",
    )

    fun isBowl(source: String) = source.startsWith("bowl")

    fun bowlName(source: String): String =
        BOWLS.firstOrNull { it.first == source }?.second ?: BOWLS[2].second

    private fun bowlHz(source: String): Double =
        source.removePrefix("bowl").toDoubleOrNull() ?: 172.0

    // ---------- источники звука ----------

    private interface Voice {
        fun start()
        fun pause()
        fun setVolume(v: Float)
        fun release()
    }

    /** Свой файл через MediaPlayer, по кругу. */
    private class FileVoice(ctx: Context, uri: Uri, onReady: () -> Unit) : Voice {
        private val mp = MediaPlayer()
        var ready = false

        init {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(ctx, uri)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnPreparedListener { ready = true; onReady() }
            mp.prepareAsync()
        }

        override fun start() { if (ready && !mp.isPlaying) mp.start() }
        override fun pause() { runCatching { if (mp.isPlaying) mp.pause() } }
        override fun setVolume(v: Float) { runCatching { mp.setVolume(v, v) } }
        override fun release() { runCatching { mp.stop() }; mp.release() }
    }

    /**
     * Поющая чаша: основной тон и негармоничные обертоны (×2.71, ×5.15, ×8.21),
     * каждая мода расщеплена надвое — медленные биения; обертоны тихо «плавают».
     */
    private class BowlVoice(f0: Double) : Voice {
        private val sr = 44100
        private val track: AudioTrack
        private val thread: Thread
        @Volatile private var alive = true
        @Volatile private var playing = false

        // множитель, громкость, расщепление (Гц), глубина плавания, период плавания (с)
        private val modes = arrayOf(
            doubleArrayOf(1.00, 1.00, 0.75, 0.10, 12.0),
            doubleArrayOf(2.71, 0.34, 1.25, 0.35, 8.0),
            doubleArrayOf(5.15, 0.10, 2.00, 0.50, 4.8),
            doubleArrayOf(8.21, 0.035, 2.75, 0.60, 3.4),
        )
        private val inc = DoubleArray(8)
        private val ph = DoubleArray(8)
        private val lfoInc = DoubleArray(4)
        private val lfoPh = DoubleArray(4)
        private val breathInc = 2 * PI / (24.0 * sr)
        private var breathPh = 0.3

        init {
            for (i in modes.indices) {
                val f = f0 * modes[i][0]
                inc[2 * i] = 2 * PI * f / sr
                inc[2 * i + 1] = 2 * PI * (f + modes[i][2]) / sr
                ph[2 * i] = i * 1.3
                ph[2 * i + 1] = i * 2.1 + 0.7
                lfoInc[i] = 2 * PI / (modes[i][4] * sr)
                lfoPh[i] = i * 0.9
            }
            val min = AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sr)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(min, sr / 4 * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.setVolume(0f)
            thread = Thread({ loop() }, "bowl").apply { priority = Thread.MAX_PRIORITY; start() }
        }

        private fun loop() {
            val buf = ShortArray(1024)
            val gain = 0.7 / 2.9
            val wrap = 2 * PI * 1000
            while (alive) {
                if (!playing) {
                    try { Thread.sleep(30) } catch (e: InterruptedException) { }
                    continue
                }
                for (n in buf.indices) {
                    var s = 0.0
                    for (i in modes.indices) {
                        val a = modes[i][1] * (1 + modes[i][3] * sin(lfoPh[i]))
                        s += a * (sin(ph[2 * i]) + 0.8 * sin(ph[2 * i + 1]))
                        ph[2 * i] += inc[2 * i]
                        ph[2 * i + 1] += inc[2 * i + 1]
                        lfoPh[i] += lfoInc[i]
                    }
                    s *= (1 + 0.08 * sin(breathPh)) * gain
                    breathPh += breathInc
                    buf[n] = (s.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                }
                for (k in ph.indices) if (ph[k] > wrap) ph[k] -= wrap
                for (k in lfoPh.indices) if (lfoPh[k] > wrap) lfoPh[k] -= wrap
                if (breathPh > wrap) breathPh -= wrap
                if (alive && playing) track.write(buf, 0, buf.size)
            }
        }

        override fun start() {
            if (!playing) { playing = true; runCatching { track.play() } }
        }

        override fun pause() {
            if (playing) { playing = false; runCatching { track.pause() } }
        }

        override fun setVolume(v: Float) { runCatching { track.setVolume(v) } }

        override fun release() {
            alive = false
            playing = false
            runCatching { track.pause(); track.flush() }
            runCatching { thread.join(300) }
            runCatching { track.release() }
        }
    }

    // ---------- управление ----------

    private val handler = Handler(Looper.getMainLooper())
    private var voice: Voice? = null
    private var voiceSource: String? = null
    private var ready = false
    private var volume = 0f
    private var target = 0f
    private var wanted = false
    private var fadeMs = 3000L
    private var previewing = false

    private val previewStop = Runnable {
        if (previewing) { previewing = false; wanted = false; fadeTo(0f, 1500) }
    }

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
        if (source != voiceSource || voice == null) {
            release()
            try {
                if (isBowl(source)) {
                    voice = BowlVoice(bowlHz(source))
                    ready = true
                } else {
                    ready = false
                    lateinit var fv: FileVoice
                    fv = FileVoice(app, Uri.parse(source)) {
                        if (voice === fv) {
                            ready = true
                            if (wanted) { fv.start(); fadeTo(target, fadeMs) }
                        }
                    }
                    voice = fv
                }
            } catch (e: Exception) {
                voice = null
                wanted = false
                return false
            }
            voiceSource = source
            volume = 0f
            if (!ready) return true // начнём, когда файл загрузится
        }
        if (ready) {
            voice?.start()
            fadeTo(target, fadeMs)
        }
        return true
    }

    private fun release() {
        handler.removeCallbacks(fadeStep)
        voice?.release()
        voice = null
        voiceSource = null
        ready = false
        volume = 0f
    }

    // ----- плавная громкость -----
    private var fadeFrom = 0f
    private var fadeTarget = 0f
    private var fadeStart = 0L
    private var fadeLen = 1L

    private val fadeStep = object : Runnable {
        override fun run() {
            val v0 = voice ?: return
            val f = ((System.currentTimeMillis() - fadeStart).toFloat() / fadeLen).coerceIn(0f, 1f)
            volume = fadeFrom + (fadeTarget - fadeFrom) * f
            v0.setVolume(volume * volume)  // на слух ровнее
            if (f < 1f) handler.postDelayed(this, 40)
            else if (fadeTarget == 0f) v0.pause()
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
