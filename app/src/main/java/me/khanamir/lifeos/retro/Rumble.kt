package me.khanamir.lifeos.retro

/**
 * Game rumble worked out from the sound chip. Old consoles had no rumble, but their sound effects say what is
 * happening: a low, long noise burst is an explosion or a crash, a short sharp one is a shot or a hit, and a
 * square wave that sweeps upward is usually a jump. The sound chips report those moments here ([noise],
 * [sweepUp]); this class sorts out game effects from music and calls [out] with one of the kinds below.
 *
 * Music drums also use the noise channel, so hits that come at a steady beat, or very many in a row, are
 * treated as music and left out (a crash still gets through). Effects closer together than [GAP_MS] merge,
 * unless the newer one is stronger. Times come from [now] (milliseconds), so it can be tested.
 */
class Rumble(private val now: () -> Long = { System.nanoTime() / 1_000_000 }, private val out: (Int) -> Unit) {
    companion object {
        const val JUMP = 1; const val SHOT = 2; const val HIT = 3; const val CRASH = 4
        const val GAP_MS = 70L
        /** Hits within this many ms are looked at to tell a drum beat from effects. */
        const val WINDOW_MS = 1600L
    }

    /** Off while paused, fast-forwarding, or when the player turns rumble off. */
    @Volatile var enabled = true
    private val times = LongArray(8); private var count = 0
    private var last = Long.MIN_VALUE / 2; private var lastKind = 0

    /**
     * A noise burst started. [vol] 0–15 (starting loudness), [low] a low rumbly pitch, [long] it fades slowly.
     * Constant, never-ending noise (engines, wind) is not reported by the chips.
     */
    fun noise(vol: Int, low: Boolean, long: Boolean) {
        if (!enabled || vol < 6) return
        val t = now()
        remember(t)
        val kind = when {
            low && long -> CRASH
            low -> HIT
            long && vol >= 12 -> HIT
            else -> SHOT
        }
        if (busy(t) || (kind != CRASH && music(t))) return
        if (kind == SHOT && vol < 9) return
        emit(kind, t)
    }

    /** A square-wave note with a rising pitch sweep started: usually a jump. */
    fun sweepUp(vol: Int) {
        if (!enabled || vol < 6) return
        emit(JUMP, now())
    }

    private fun remember(t: Long) {
        if (count == times.size) { System.arraycopy(times, 1, times, 0, times.size - 1); count-- }
        times[count++] = t
    }

    private fun recent(t: Long): Int { var n = 0; for (i in 0 until count) if (t - times[i] <= WINDOW_MS) n++; return n }
    /** Very many noise hits in a short time: a drum part or a sound that keeps restarting. */
    fun busy(t: Long = now()) = recent(t) >= 7

    /** True when the recent noise hits look like a drum part: many of them, or evenly spaced. */
    fun music(t: Long = now()): Boolean {
        val n = recent(t)
        if (n >= 7) return true
        if (n < 4) return false
        // The last four gaps: steady (within 20% of their average) means a beat.
        val k = minOf(4, n - 1)
        var lo = Long.MAX_VALUE; var hi = 0L; var sum = 0L
        for (i in count - k until count) { val g = times[i] - times[i - 1]; lo = minOf(lo, g); hi = maxOf(hi, g); sum += g }
        val avg = sum / k
        return avg > 0 && hi - lo <= avg / 5
    }

    private fun emit(kind: Int, t: Long) {
        if (t - last < GAP_MS && kind <= lastKind) return
        last = t; lastKind = kind
        out(kind)
    }
}
