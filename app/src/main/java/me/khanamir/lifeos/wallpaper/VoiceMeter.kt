package me.khanamir.lifeos.wallpaper

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How loud voices are around the phone, for the AI wallpaper. Plain Kotlin (tested): feed it 16 kHz samples,
 * read [level] (0..1) and [speaking].
 *
 * Tuned for speech rather than music: only the voice band (300 Hz to 3.4 kHz) counts, and it measures against
 * the room's own background noise, which it keeps learning, so a quiet voice a few metres away still registers
 * while a steady fan or traffic hum doesn't.
 */
class VoiceDetector(private val rate: Int = 16_000) {
    // Two biquads: high-pass at 300 Hz, low-pass at 3.4 kHz.
    private val hp = Biquad.highPass(300.0, rate); private val lp = Biquad.lowPass(3400.0, rate)
    var floorDb = -60.0; private set
    var level = 0f; private set
    var speaking = false; private set
    private var hangMs = 0
    /** Last 64 levels, newest last: a short history for drawing. */
    val history = FloatArray(64); private var hi = 0
    /** True once real sound has arrived (all zeros means the microphone is blocked or silenced). */
    var heard = false; private set

    fun feed(buf: ShortArray, n: Int) {
        if (n <= 0) return
        var sum = 0.0; var any = false
        for (i in 0 until n) {
            val x = buf[i] / 32768.0
            if (buf[i].toInt() != 0) any = true
            val y = lp.step(hp.step(x)); sum += y * y
        }
        if (any) heard = true
        val db = 20 * log10(sqrt(sum / n) + 1e-9)
        // Background noise: drops quickly to quiet moments, rises only slowly (so speech doesn't become "background").
        floorDb = if (db < floorDb) floorDb + (db - floorDb) * 0.2 else floorDb + (db - floorDb) * 0.004
        floorDb = floorDb.coerceIn(-90.0, -20.0)
        // Very sensitive: 4 dB above the room is already a voice; about 30 dB above is full.
        val target = ((db - floorDb - 4.0) / 26.0).coerceIn(0.0, 1.0).toFloat()
        level += (target - level) * (if (target > level) 0.6f else 0.15f)
        val ms = n * 1000 / rate
        if (level > 0.16f) { speaking = true; hangMs = 700 } else if (hangMs > 0) { hangMs -= ms; if (hangMs <= 0) speaking = false }
        history[hi] = level; hi = (hi + 1) % history.size
    }
    /** History in time order, oldest first. */
    fun ordered(out: FloatArray) { for (k in out.indices) out[k] = history[(hi + k * history.size / out.size) % history.size] }

    class Biquad(private val b0: Double, private val b1: Double, private val b2: Double, private val a1: Double, private val a2: Double) {
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0
        fun step(x: Double): Double { val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2; x2 = x1; x1 = x; y2 = y1; y1 = y; return y }
        companion object {
            private fun make(f: Double, rate: Int, high: Boolean): Biquad {
                val w = 2 * PI * f / rate; val q = 0.707; val al = sin(w) / (2 * q); val c = cos(w); val a0 = 1 + al
                return if (high) Biquad((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - al) / a0)
                else Biquad((1 - c) / 2 / a0, (1 - c) / a0, (1 - c) / 2 / a0, -2 * c / a0, (1 - al) / a0)
            }
            fun highPass(f: Double, rate: Int) = make(f, rate, true)
            fun lowPass(f: Double, rate: Int) = make(f, rate, false)
        }
    }
}

/**
 * The microphone side: listens only while the AI wallpaper is on screen, analyses the sound as it arrives and
 * keeps nothing (no recording, no file, no network). Android shows its microphone dot while it listens.
 */
object VoiceMeter {
    val det = VoiceDetector()
    @Volatile private var run = false
    @Volatile private var gen = 0
    private var th: Thread? = null
    /** True if the microphone gave nothing but silence for a while (Android may silence it in the background). */
    @Volatile var blocked = false; private set
    val allowed get() = permitted

    @Volatile private var permitted = false
    private var users = 0   // the wallpaper and its preview can both be showing
    @Synchronized fun start(ctx: Context) {
        users++
        permitted = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!permitted || run) return
        run = true; blocked = false; val my = ++gen
        th = Thread({ loop(my) }, "lifeos-voice").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1; start() }
    }
    @Synchronized fun stop() { users = (users - 1).coerceAtLeast(0); if (users == 0) { run = false; gen++; th = null } }

    @Suppress("MissingPermission")
    private fun loop(my: Int) {
        val rate = 16_000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(2048)
        // Voice recognition input: tuned for speech and free of the phone's automatic gain on most phones.
        val rec = try { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2) } catch (e: Exception) { null }
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { try { rec?.release() } catch (_: Exception) {}; blocked = true; run = false; return }
        val buf = ShortArray(512)
        var silentMs = 0
        try {
            rec.startRecording()
            while (run && gen == my) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) { Thread.sleep(20); continue }
                det.feed(buf, n)
                var any = false; for (i in 0 until n) if (buf[i].toInt() != 0) { any = true; break }
                silentMs = if (any) 0 else silentMs + n * 1000 / rate
                blocked = silentMs > 3000
            }
        } catch (e: Exception) { blocked = true }
        finally { try { rec.stop() } catch (_: Exception) {}; try { rec.release() } catch (_: Exception) {} }
    }
}
