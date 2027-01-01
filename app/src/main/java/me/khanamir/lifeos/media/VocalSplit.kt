package me.khanamir.lifeos.media

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Separates the centre of a stereo mix (where the lead vocal almost always sits) from the rest, in real time, with
 * no AI model: a short-time Fourier transform, and per frequency a mask of how alike the left and right channels
 * are in level and phase. Within the voice range (about 120 Hz to 8 kHz):
 *  - VOCALS keeps the centre and drops what is panned (guitars, pads, reverb, backing parts);
 *  - MUSIC (karaoke) subtracts the centre from both channels and keeps the rest, in stereo.
 * Bass and kick drum are below the voice range, so karaoke keeps them and vocals mode drops them.
 * Limits, said plainly: instruments mixed dead centre go with the vocal, and a mono or heavily effected vocal
 * separates less cleanly. It is the same kind of result as Audacity's "Vocal Reduction and Isolation", not a
 * studio stem split.
 */
class VocalSplit(private val rate: Int) {
    companion object { const val OFF = 0; const val VOCALS = 1; const val MUSIC = 2; const val N = 2048; const val HOP = N / 4 }

    @Volatile var mode = OFF

    private val win = FloatArray(N) { sqrt(0.5f - 0.5f * cos(2 * PI * it / N).toFloat()) }   // √Hann, used twice (their product, Hann, sums to 2 at a quarter hop)
    private val cosT = FloatArray(N / 2) { cos(-2 * PI * it / N).toFloat() }
    private val sinT = FloatArray(N / 2) { sin(-2 * PI * it / N).toFloat() }
    private val rev = IntArray(N).also { r -> val bits = Integer.numberOfTrailingZeros(N); for (i in 0 until N) r[i] = Integer.reverse(i) ushr (32 - bits) }
    private val inL = FloatArray(N); private val inR = FloatArray(N)      // last N input samples
    private val outL = FloatArray(N); private val outR = FloatArray(N)    // overlap-add buffer
    private val re = FloatArray(N); private val im = FloatArray(N)
    private val lr = FloatArray(N / 2 + 1); private val li = FloatArray(N / 2 + 1); private val rr = FloatArray(N / 2 + 1); private val ri = FloatArray(N / 2 + 1)
    private var fill = 0          // new samples since the last frame
    private val lo = (120f * N / rate).toInt().coerceAtLeast(1)
    private val hi = (8000f * N / rate).toInt().coerceAtMost(N / 2)
    private val fade = (40f * N / rate).toInt().coerceAtLeast(1)   // soft band edges

    /** Samples of delay the processing adds (one frame). */
    val latency = N - HOP

    fun reset() { inL.fill(0f); inR.fill(0f); outL.fill(0f); outR.fill(0f); fill = 0 }

    /**
     * Processes interleaved stereo [buf] (frames × 2) in place. Output is delayed by [latency] samples.
     */
    fun process(buf: FloatArray, frames: Int) {
        var i = 0
        while (i < frames) {
            val take = minOf(HOP - fill, frames - i)
            // Shift in new samples; emit the oldest finished ones.
            for (k in 0 until take) {
                val pos = N - HOP + fill + k
                inL[pos] = buf[(i + k) * 2]; inR[pos] = buf[(i + k) * 2 + 1]
                buf[(i + k) * 2] = outL[fill + k]; buf[(i + k) * 2 + 1] = outR[fill + k]
            }
            fill += take; i += take
            if (fill == HOP) { frame(); fill = 0 }
        }
    }

    private fun frame() {
        // Slide the output buffer, then add this frame.
        System.arraycopy(outL, HOP, outL, 0, N - HOP); java.util.Arrays.fill(outL, N - HOP, N, 0f)
        System.arraycopy(outR, HOP, outR, 0, N - HOP); java.util.Arrays.fill(outR, N - HOP, N, 0f)
        val m = mode
        if (m == OFF) {
            // Pass-through with the same delay, so switching modes never jumps in time.
            for (k in 0 until N) { outL[k] += inL[k] * win[k] * win[k] / 2f; outR[k] += inR[k] * win[k] * win[k] / 2f }
        } else {
            // One complex FFT carries both channels: z = L + iR.
            for (k in 0 until N) { re[k] = inL[k] * win[k]; im[k] = inR[k] * win[k] }
            fft(re, im, false)
            for (k in 0..N / 2) {
                val j = (N - k) % N
                lr[k] = (re[k] + re[j]) / 2; li[k] = (im[k] - im[j]) / 2        // L = (Z[k] + conj Z[N-k]) / 2
                rr[k] = (im[k] + im[j]) / 2; ri[k] = (re[j] - re[k]) / 2        // R = (Z[k] - conj Z[N-k]) / 2i
            }
            for (k in 0..N / 2) {
                // How centred this frequency is: 1 when left and right match in level and phase, 0 when panned or opposed.
                val dot = lr[k] * rr[k] + li[k] * ri[k]
                val pow = lr[k] * lr[k] + li[k] * li[k] + rr[k] * rr[k] + ri[k] * ri[k]
                var c = if (pow > 1e-12f) (2 * dot / pow).coerceIn(0f, 1f) else 0f
                c = c * c * c   // sharper: only clearly centred sound counts
                val band = when { k < lo - fade || k > hi + fade -> 0f; k < lo -> (k - (lo - fade)).toFloat() / fade; k > hi -> ((hi + fade) - k).toFloat() / fade; else -> 1f }
                val mr = (lr[k] + rr[k]) / 2; val mi = (li[k] + ri[k]) / 2
                if (m == VOCALS) {
                    val g = c * band
                    lr[k] = mr * g; li[k] = mi * g; rr[k] = mr * g; ri[k] = mi * g
                } else {
                    val g = c * band
                    lr[k] -= mr * g; li[k] -= mi * g; rr[k] -= mr * g; ri[k] -= mi * g
                }
            }
            // Back to one complex spectrum Y = L + iR, keeping both Hermitian.
            for (k in 0..N / 2) {
                re[k] = lr[k] - ri[k]; im[k] = li[k] + rr[k]
                if (k in 1 until N / 2) { val j = N - k; re[j] = lr[k] + ri[k]; im[j] = -li[k] + rr[k] }
            }
            fft(re, im, true)
            for (k in 0 until N) { outL[k] += re[k] * win[k] / 2f; outR[k] += im[k] * win[k] / 2f }
        }
        System.arraycopy(inL, HOP, inL, 0, N - HOP); System.arraycopy(inR, HOP, inR, 0, N - HOP)
    }

    /** In-place radix-2 FFT; the inverse is scaled by 1/N. */
    private fun fft(x: FloatArray, y: FloatArray, inverse: Boolean) {
        for (i in 0 until N) { val j = rev[i]; if (j > i) { var t = x[i]; x[i] = x[j]; x[j] = t; t = y[i]; y[i] = y[j]; y[j] = t } }
        var len = 2
        while (len <= N) {
            val half = len / 2; val step = N / len
            var s = 0
            while (s < N) {
                var t = 0
                for (k in 0 until half) {
                    val wr = cosT[t]; val wi = if (inverse) -sinT[t] else sinT[t]
                    val a = s + k; val b = a + half
                    val xr = x[b] * wr - y[b] * wi; val xi = x[b] * wi + y[b] * wr
                    x[b] = x[a] - xr; y[b] = y[a] - xi; x[a] += xr; y[a] += xi
                    t += step
                }
                s += len
            }
            len = len shl 1
        }
        if (inverse) { val f = 1f / N; for (i in 0 until N) { x[i] *= f; y[i] *= f } }
    }
}
