package me.khanamir.lifeos.gb

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Game Boy sound: two square channels (the first with frequency sweep), the wave channel, noise, the 512 Hz
 * frame sequencer (length, sweep, envelope), panning and master volume, mixed to mono and box-filtered down
 * to the output rate. [tick] takes cycles at the normal (single-speed) clock.
 */
class GbApu(private val rate: Int = 44100) {
    var sink: ((Float) -> Unit)? = null
    /** Game rumble: told when a noise burst or a rising sweep starts (see [me.khanamir.lifeos.retro.Rumble]). */
    var rumble: me.khanamir.lifeos.retro.Rumble? = null
    val wave = ByteArray(16)
    private val reg = IntArray(0x17)   // FF10..FF26 as written
    private var power = true
    private var fsCount = 0; private var fsStep = 0
    private var nr50 = 0x77; private var nr51 = 0xF3

    private inner class Square(val hasSweep: Boolean) {
        var on = false; var dac = false; var duty = 0; var len = 0; var lenOn = false
        var vol = 0; var envInit = 0; var envUp = false; var envPer = 0; var envT = 0
        var freq = 0; var timer = 0; var pos = 0
        var swPer = 0; var swDown = false; var swShift = 0; var swT = 0; var swOn = false; var shadow = 0; var negUsed = false
        fun period() = (2048 - freq) * 4
        fun advance(c: Int) { timer -= c; while (timer <= 0) { timer += period(); pos = (pos + 1) and 7 } }
        fun out() = if (on && DUTY[duty][pos] == 1) vol else 0
        fun sweepCalc(): Int { if (swDown) negUsed = true; val d = shadow shr swShift; val n = if (swDown) shadow - d else shadow + d; if (n > 2047) on = false; return n }
        fun trigger() {
            on = dac; if (len == 0) len = if (lenOn && fsStep and 1 == 1) 63 else 64
            timer = period(); vol = envInit; envT = envPer
            if (hasSweep) { negUsed = false; shadow = freq; swT = if (swPer != 0) swPer else 8; swOn = swPer != 0 || swShift != 0; if (swShift != 0) sweepCalc() }
        }
        fun clockSweep() {
            if (--swT <= 0) {
                swT = if (swPer != 0) swPer else 8
                if (swOn && swPer != 0) { val n = sweepCalc(); if (n <= 2047 && swShift != 0) { freq = n; shadow = n; sweepCalc() } }
            }
        }
        fun clockEnv() { if (envPer != 0 && --envT <= 0) { envT = envPer; if (envUp && vol < 15) vol++ else if (!envUp && vol > 0) vol-- } }
        fun clockLen() { if (lenOn && len > 0 && --len == 0) on = false }
    }
    private val sq1 = Square(true); private val sq2 = Square(false)

    // Wave
    private var wOn = false; private var wDac = false; private var wLen = 0; private var wLenOn = false
    private var wVol = 0; private var wFreq = 0; private var wTimer = 0; private var wPos = 0; private var wSample = 0
    // Noise
    private var nOn = false; private var nDac = false; private var nLen = 0; private var nLenOn = false
    private var nVol = 0; private var nEnvInit = 0; private var nEnvUp = false; private var nEnvPer = 0; private var nEnvT = 0
    private var nShift = 0; private var nWide = true; private var nDiv = 0; private var nTimer = 0; private var lfsr = 0x7FFF
    private fun nPeriod() = NOISE_DIV[nDiv] shl nShift

    // Output
    private var sampleAcc = 0L; private var acc = 0f; private var accN = 0; private var cap = 0f

    fun tick(c: Int) {
        if (power) {
            fsCount += c
            while (fsCount >= 8192) { fsCount -= 8192; frameStep() }
            if (sq1.on) sq1.advance(c); if (sq2.on) sq2.advance(c)
            if (wOn) { wTimer -= c; while (wTimer <= 0) { wTimer += (2048 - wFreq) * 2; wPos = (wPos + 1) and 31; val b = wave[wPos shr 1].toInt() and 0xFF; wSample = if (wPos and 1 == 0) b shr 4 else b and 0xF } }
            if (nOn) { nTimer -= c; while (nTimer <= 0) { nTimer += nPeriod(); val x = (lfsr xor (lfsr shr 1)) and 1; lfsr = (lfsr shr 1) or (x shl 14); if (!nWide) lfsr = (lfsr and 0x40.inv()) or (x shl 6) } }
        }
        acc += mix() * c; accN += c
        sampleAcc += c.toLong() * rate
        while (sampleAcc >= CLOCK) {
            sampleAcc -= CLOCK
            val v = if (accN > 0) acc / accN else 0f
            acc = 0f; accN = 0
            val out = v - cap; cap = v - out * 0.996f
            sink?.invoke(out)
        }
    }

    /** Turning length on when the next frame step won't clock it clocks it once now (a hardware quirk). */
    private fun lenEnable(ch: Square, v: Int) {
        val en = v and 0x40 != 0
        if (!ch.lenOn && en && fsStep and 1 == 1 && ch.len > 0) { if (--ch.len == 0 && v and 0x80 == 0) ch.on = false }
        ch.lenOn = en
    }

    private fun frameStep() {
        if (fsStep and 1 == 0) {
            sq1.clockLen(); sq2.clockLen()
            if (wLenOn && wLen > 0 && --wLen == 0) wOn = false
            if (nLenOn && nLen > 0 && --nLen == 0) nOn = false
        }
        if (fsStep == 2 || fsStep == 6) sq1.clockSweep()
        if (fsStep == 7) { sq1.clockEnv(); sq2.clockEnv(); if (nEnvPer != 0 && --nEnvT <= 0) { nEnvT = nEnvPer; if (nEnvUp && nVol < 15) nVol++ else if (!nEnvUp && nVol > 0) nVol-- } }
        fsStep = (fsStep + 1) and 7
    }

    private fun mix(): Float {
        if (!power) return 0f
        val a0 = if (sq1.dac) sq1.out() / 7.5f - 1f else 0f
        val a1 = if (sq2.dac) sq2.out() / 7.5f - 1f else 0f
        val a2 = if (wDac) (if (wOn) (if (wVol == 0) 0 else wSample shr (wVol - 1)) else 0) / 7.5f - 1f else 0f
        val a3 = if (nDac) (if (nOn && lfsr and 1 == 0) nVol else 0) / 7.5f - 1f else 0f
        var l = 0f; var r = 0f
        if (nr51 and 0x10 != 0) l += a0; if (nr51 and 0x20 != 0) l += a1; if (nr51 and 0x40 != 0) l += a2; if (nr51 and 0x80 != 0) l += a3
        if (nr51 and 0x01 != 0) r += a0; if (nr51 and 0x02 != 0) r += a1; if (nr51 and 0x04 != 0) r += a2; if (nr51 and 0x08 != 0) r += a3
        l *= (((nr50 shr 4) and 7) + 1) / 8f; r *= ((nr50 and 7) + 1) / 8f
        return (l + r) * 0.125f
    }

    fun read(a: Int): Int {
        if (a in 0xFF30..0xFF3F) return wave[a - 0xFF30].toInt() and 0xFF
        if (a == 0xFF26) return (if (power) 0x80 else 0) or 0x70 or (if (sq1.on) 1 else 0) or (if (sq2.on) 2 else 0) or (if (wOn) 4 else 0) or (if (nOn) 8 else 0)
        if (a > 0xFF26) return 0xFF
        return reg[a - 0xFF10] or READ_MASK[a - 0xFF10]
    }

    fun write(a: Int, v: Int) {
        if (a in 0xFF30..0xFF3F) { wave[a - 0xFF30] = v.toByte(); return }
        if (a == 0xFF26) {
            val on = v and 0x80 != 0
            if (power && !on) {
                for (r in 0xFF10..0xFF25) when (r) {
                    0xFF11, 0xFF16, 0xFF1B, 0xFF20 -> {}   // length counters survive power off
                    else -> write(r, 0)
                }
                sq1.duty = 0; sq2.duty = 0; reg[1] = 0; reg[6] = 0; power = false
            }
            else if (!power && on) { power = true; fsStep = 0 }
            return
        }
        if (a > 0xFF26) return
        if (!power) {   // while off only the length counters can be written
            when (a) { 0xFF11 -> sq1.len = 64 - (v and 63); 0xFF16 -> sq2.len = 64 - (v and 63); 0xFF1B -> wLen = 256 - v; 0xFF20 -> nLen = 64 - (v and 63) }
            return
        }
        reg[a - 0xFF10] = v
        when (a) {
            0xFF10 -> { val down = v and 8 != 0; if (sq1.swDown && !down && sq1.negUsed) sq1.on = false; sq1.swPer = (v shr 4) and 7; sq1.swDown = down; sq1.swShift = v and 7 }
            0xFF11 -> { sq1.duty = v shr 6; sq1.len = 64 - (v and 63) }
            0xFF12 -> { sq1.envInit = v shr 4; sq1.envUp = v and 8 != 0; sq1.envPer = v and 7; sq1.dac = v and 0xF8 != 0; if (!sq1.dac) sq1.on = false }
            0xFF13 -> sq1.freq = (sq1.freq and 0x700) or v
            0xFF14 -> { sq1.freq = (sq1.freq and 0xFF) or ((v and 7) shl 8); lenEnable(sq1, v); if (v and 0x80 != 0) { sq1.trigger()
                // Rising sweep on a fresh note: the classic jump sound.
                if (sq1.on && sq1.swPer > 0 && !sq1.swDown && sq1.swShift > 0 && !sq1.envUp) rumble?.sweepUp(sq1.envInit) } }
            0xFF16 -> { sq2.duty = v shr 6; sq2.len = 64 - (v and 63) }
            0xFF17 -> { sq2.envInit = v shr 4; sq2.envUp = v and 8 != 0; sq2.envPer = v and 7; sq2.dac = v and 0xF8 != 0; if (!sq2.dac) sq2.on = false }
            0xFF18 -> sq2.freq = (sq2.freq and 0x700) or v
            0xFF19 -> { sq2.freq = (sq2.freq and 0xFF) or ((v and 7) shl 8); lenEnable(sq2, v); if (v and 0x80 != 0) sq2.trigger() }
            0xFF1A -> { wDac = v and 0x80 != 0; if (!wDac) wOn = false }
            0xFF1B -> wLen = 256 - v
            0xFF1C -> wVol = (v shr 5) and 3
            0xFF1D -> wFreq = (wFreq and 0x700) or v
            0xFF1E -> {
                wFreq = (wFreq and 0xFF) or ((v and 7) shl 8)
                val en = v and 0x40 != 0; if (!wLenOn && en && fsStep and 1 == 1 && wLen > 0) { if (--wLen == 0 && v and 0x80 == 0) wOn = false }; wLenOn = en
                if (v and 0x80 != 0) { wOn = wDac; if (wLen == 0) wLen = if (wLenOn && fsStep and 1 == 1) 255 else 256; wTimer = (2048 - wFreq) * 2; wPos = 0 }
            }
            0xFF20 -> nLen = 64 - (v and 63)
            0xFF21 -> { nEnvInit = v shr 4; nEnvUp = v and 8 != 0; nEnvPer = v and 7; nDac = v and 0xF8 != 0; if (!nDac) nOn = false }
            0xFF22 -> { nShift = v shr 4; nWide = v and 8 == 0; nDiv = v and 7 }
            0xFF23 -> {
                val en = v and 0x40 != 0; if (!nLenOn && en && fsStep and 1 == 1 && nLen > 0) { if (--nLen == 0 && v and 0x80 == 0) nOn = false }; nLenOn = en
                if (v and 0x80 != 0) { nOn = nDac; if (nLen == 0) nLen = if (nLenOn && fsStep and 1 == 1) 63 else 64; lfsr = 0x7FFF; nVol = nEnvInit; nEnvT = nEnvPer; nTimer = nPeriod()
                    // A noise burst starts. Never-ending ones (no fade, no length) are left out; the rest go to rumble.
                    val r = rumble
                    if (r != null && nOn && !nEnvUp && (nEnvPer > 0 || nLenOn)) r.noise(nEnvInit, (NOISE_DIV[nDiv] shl nShift) >= 1024, if (nEnvPer > 0) nEnvPer >= 3 else nLen >= 40) }
            }
            0xFF24 -> nr50 = v
            0xFF25 -> nr51 = v
        }
    }

    fun save(o: DataOutputStream) {
        o.write(wave); for (v in reg) o.writeInt(v); o.writeBoolean(power); o.writeInt(fsCount); o.writeInt(fsStep)
        for (s in arrayOf(sq1, sq2)) {
            o.writeBoolean(s.on); o.writeBoolean(s.dac); o.writeBoolean(s.lenOn); o.writeBoolean(s.envUp); o.writeBoolean(s.swDown); o.writeBoolean(s.swOn)
            for (v in intArrayOf(s.duty, s.len, s.vol, s.envInit, s.envPer, s.envT, s.freq, s.timer, s.pos, s.swPer, s.swShift, s.swT, s.shadow)) o.writeInt(v)
        }
        o.writeBoolean(wOn); o.writeBoolean(wDac); o.writeBoolean(wLenOn); for (v in intArrayOf(wLen, wVol, wFreq, wTimer, wPos, wSample)) o.writeInt(v)
        o.writeBoolean(nOn); o.writeBoolean(nDac); o.writeBoolean(nLenOn); o.writeBoolean(nEnvUp); o.writeBoolean(nWide)
        for (v in intArrayOf(nLen, nVol, nEnvInit, nEnvPer, nEnvT, nShift, nDiv, nTimer, lfsr, nr50, nr51)) o.writeInt(v)
    }
    fun load(i: DataInputStream) {
        i.readFully(wave); for (k in reg.indices) reg[k] = i.readInt(); power = i.readBoolean(); fsCount = i.readInt(); fsStep = i.readInt()
        for (s in arrayOf(sq1, sq2)) {
            s.on = i.readBoolean(); s.dac = i.readBoolean(); s.lenOn = i.readBoolean(); s.envUp = i.readBoolean(); s.swDown = i.readBoolean(); s.swOn = i.readBoolean()
            s.duty = i.readInt(); s.len = i.readInt(); s.vol = i.readInt(); s.envInit = i.readInt(); s.envPer = i.readInt(); s.envT = i.readInt()
            s.freq = i.readInt(); s.timer = i.readInt(); s.pos = i.readInt(); s.swPer = i.readInt(); s.swShift = i.readInt(); s.swT = i.readInt(); s.shadow = i.readInt()
        }
        wOn = i.readBoolean(); wDac = i.readBoolean(); wLenOn = i.readBoolean()
        wLen = i.readInt(); wVol = i.readInt(); wFreq = i.readInt(); wTimer = i.readInt(); wPos = i.readInt(); wSample = i.readInt()
        nOn = i.readBoolean(); nDac = i.readBoolean(); nLenOn = i.readBoolean(); nEnvUp = i.readBoolean(); nWide = i.readBoolean()
        nLen = i.readInt(); nVol = i.readInt(); nEnvInit = i.readInt(); nEnvPer = i.readInt(); nEnvT = i.readInt(); nShift = i.readInt()
        nDiv = i.readInt(); nTimer = i.readInt(); lfsr = i.readInt(); nr50 = i.readInt(); nr51 = i.readInt()
    }

    companion object {
        const val CLOCK = 4194304L
        val DUTY = arrayOf(intArrayOf(0, 0, 0, 0, 0, 0, 0, 1), intArrayOf(1, 0, 0, 0, 0, 0, 0, 1), intArrayOf(1, 0, 0, 0, 0, 1, 1, 1), intArrayOf(0, 1, 1, 1, 1, 1, 1, 0))
        val NOISE_DIV = intArrayOf(8, 16, 32, 48, 64, 80, 96, 112)
        /** Bits that always read back as 1, FF10..FF26. */
        val READ_MASK = intArrayOf(0x80, 0x3F, 0x00, 0xFF, 0xBF, 0xFF, 0x3F, 0x00, 0xFF, 0xBF, 0x7F, 0xFF, 0x9F, 0xFF, 0xBF, 0xFF, 0xFF, 0x00, 0x00, 0xBF, 0x00, 0x00, 0x70)
    }
}
