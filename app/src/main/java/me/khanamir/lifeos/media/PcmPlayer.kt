package me.khanamir.lifeos.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import me.khanamir.lifeos.data.Diag

/**
 * Plays a song by decoding it to samples (MediaExtractor + MediaCodec) and writing them to an AudioTrack, so LIFE.OS
 * can change the sound itself: used for "Vocals only" and "Music only". Plays in the same audio session as the
 * normal player, so the equalizer, balance and volume apply too. Files and normal web links; not live radio.
 */
class PcmPlayer(
    private val ctx: Context,
    private val uri: Uri,
    private val session: Int,
    private val attrs: AudioAttributes,
    private val onReady: () -> Unit,
    private val onDone: () -> Unit,
    private val onError: (String) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = true
    @Volatile private var paused = false
    @Volatile private var seekTo = -1L
    @Volatile var durationMs = 0L; private set
    @Volatile private var baseMs = 0L            // position at the last (re)start of the track's clock
    @Volatile private var baseHead = 0L
    @Volatile private var rate = 44100
    private var track: AudioTrack? = null
    @Volatile var split: VocalSplit? = null; private set
    private val lock = Object()
    private var volL = 1f; private var volR = 1f

    var mode: Int
        get() = split?.mode ?: VocalSplit.OFF
        set(v) { split?.mode = v; pendingMode = v }
    @Volatile private var pendingMode = VocalSplit.OFF

    private val thread = Thread({ run() }, "lifeos-pcm").apply { priority = Thread.MAX_PRIORITY }

    fun start(startMs: Long, mode: Int) { pendingMode = mode; seekTo = startMs.coerceAtLeast(0); thread.start() }

    fun play() { synchronized(lock) { paused = false; lock.notifyAll() }; try { track?.play() } catch (_: Exception) {} }
    fun pause() { paused = true; try { track?.pause() } catch (_: Exception) {} }
    val isPlaying get() = !paused && running
    fun seek(ms: Long) { seekTo = ms.coerceAtLeast(0); synchronized(lock) { lock.notifyAll() } }
    fun setVolume(l: Float, r: Float) { volL = l; volR = r; try { track?.setStereoVolume(l, r) } catch (_: Exception) {} }

    /** Where the listener is, allowing for what's still in the buffer and the separator's delay. */
    fun position(): Long {
        val t = track ?: return baseMs
        val head = try { t.playbackHeadPosition.toLong() and 0xFFFFFFFFL } catch (_: Exception) { return baseMs }
        val lat = (split?.latency ?: 0) * 1000L / rate
        return (baseMs + (head - baseHead) * 1000 / rate - lat).coerceIn(0, if (durationMs > 0) durationMs else Long.MAX_VALUE)
    }

    fun release() { running = false; synchronized(lock) { lock.notifyAll() }; try { thread.interrupt() } catch (_: Exception) {} }

    private fun run() {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        var t: AudioTrack? = null
        try {
            ex.setDataSource(ctx, uri, null)
            val ti = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: throw IllegalStateException("No sound in this file")
            ex.selectTrack(ti)
            val fmt = ex.getTrackFormat(ti)
            durationMs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) / 1000 else 0
            rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0); codec.start()
            val sp = VocalSplit(rate).also { it.mode = pendingMode }; split = sp
            val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            t = AudioTrack.Builder().setAudioAttributes(attrs)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(minBuf * 2, rate * 8 / 5))
                .apply { if (session > 0) setSessionId(session) }.build()
            track = t; t.setStereoVolume(volL, volR)
            val info = MediaCodec.BufferInfo()
            var inDone = false; var outChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var pcmFloat = false
            var f = FloatArray(0)
            var ready = false
            while (running) {
                val s = seekTo
                if (s >= 0) {
                    seekTo = -1
                    ex.seekTo(s * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    codec.flush(); inDone = false; sp.reset()
                    t.pause(); t.flush()
                    baseMs = maxOf(0L, ex.sampleTime / 1000); baseHead = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                    if (!paused) t.play()
                }
                if (paused) { synchronized(lock) { while (paused && running && seekTo < 0) lock.wait(250) }; continue }
                if (!inDone) {
                    val ii = codec.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) { codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 5000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    outChannels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    pcmFloat = of.containsKey(MediaFormat.KEY_PCM_ENCODING) && of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    continue
                }
                if (oi < 0) continue
                val ob = codec.getOutputBuffer(oi)!!
                ob.position(info.offset); ob.limit(info.offset + info.size)
                // To interleaved stereo floats (mono is doubled; more than two channels keep front left and right).
                val frames = if (pcmFloat) info.size / 4 / outChannels else info.size / 2 / outChannels
                if (f.size < frames * 2) f = FloatArray(frames * 2)
                if (pcmFloat) { val fb = ob.order(java.nio.ByteOrder.nativeOrder()).asFloatBuffer(); for (k in 0 until frames) { f[k * 2] = fb.get(k * outChannels); f[k * 2 + 1] = fb.get(k * outChannels + if (outChannels > 1) 1 else 0) } }
                else { val sb = ob.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer(); for (k in 0 until frames) { f[k * 2] = sb.get(k * outChannels) / 32768f; f[k * 2 + 1] = sb.get(k * outChannels + if (outChannels > 1) 1 else 0) / 32768f } }
                codec.releaseOutputBuffer(oi, false)
                sp.mode = pendingMode
                sp.process(f, frames)
                if (!ready) { ready = true; if (!paused) t.play(); main.post(onReady) }
                // Non-blocking writes, so pausing, seeking or closing never leaves this thread stuck on a full buffer.
                var off = 0
                while (off < frames * 2 && running && seekTo < 0) {
                    if (paused) { synchronized(lock) { while (paused && running && seekTo < 0) lock.wait(250) }; continue }
                    val w = t.write(f, off, frames * 2 - off, AudioTrack.WRITE_NON_BLOCKING)
                    if (w < 0) break
                    if (w == 0) Thread.sleep(5) else off += w
                }
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    // Let the last samples (and the separator's delay) play out, then finish.
                    val tail = FloatArray(sp.latency * 2); sp.process(tail, sp.latency); t.write(tail, 0, tail.size, AudioTrack.WRITE_BLOCKING)
                    t.stop()
                    val end = System.currentTimeMillis() + 3000
                    while (running && (t.playbackHeadPosition.toLong() and 0xFFFFFFFFL) - baseHead < ((durationMs - baseMs) * rate / 1000) && System.currentTimeMillis() < end) Thread.sleep(50)
                    if (running) main.post(onDone)
                    break
                }
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            Diag.caught("pcm player", e)
            if (running) main.post { onError(e.message ?: "Couldn't play this") }
        } finally {
            try { codec?.stop() } catch (_: Exception) {}; try { codec?.release() } catch (_: Exception) {}
            try { ex.release() } catch (_: Exception) {}
            try { t?.release() } catch (_: Exception) {}
            track = null
        }
    }
}
