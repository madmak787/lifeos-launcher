package me.khanamir.lifeos.nes

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * The sound chip: two pulse channels, triangle, noise and delta (DMC) samples, with the frame sequencer,
 * the console's non-linear mixer and its filters. Samples (mono, [rate] Hz) go to [sink].
 */
class Apu(private val nes: Nes, private val rate: Int = 44100) {
    var sink: ((Float) -> Unit)? = null
    /** Game rumble: told when a noise burst or a rising sweep starts (see [me.khanamir.lifeos.retro.Rumble]). */
    var rumble: me.khanamir.lifeos.retro.Rumble? = null
    private var cycle = 0L
    private var framePeriod = 4; private var frameValue = 0; private var frameIrq = true; private var fcCycle = 0
    private val p1 = Pulse(1); private val p2 = Pulse(2); private val tri = Triangle(); private val noise = Noise(); private val dmc = Dmc()
    private val sr = 1789773.0 / rate
    private val f1 = HighPass(rate, 90f); private val f2 = HighPass(rate, 440f); private val f3 = LowPass(rate, 14000f)

    fun step() {
        val c1 = cycle; cycle++; val c2 = cycle
        if (c1 % 2 == 0L) { p1.stepTimer(); p2.stepTimer(); noise.stepTimer(); dmc.stepTimer() }
        tri.stepTimer()
        stepFrame()
        if ((c1 / sr).toLong() != (c2 / sr).toLong()) sink?.invoke(f3.step(f2.step(f1.step(output()))))
    }

    private fun output(): Float {
        val pulse = PULSE[p1.output() + p2.output()]
        val tnd = TND[3 * tri.output() + 2 * noise.output() + dmc.output()]
        return pulse + tnd
    }

    private fun quarter() { p1.stepEnvelope(); p2.stepEnvelope(); tri.stepCounter(); noise.stepEnvelope() }
    private fun half() { p1.stepSweep(); p2.stepSweep(); p1.stepLength(); p2.stepLength(); tri.stepLength(); noise.stepLength() }
    /** NTSC frame sequencer, in CPU cycles since the last $4017 write. */
    private fun stepFrame() {
        fcCycle++
        if (framePeriod == 4) when (fcCycle) {
            7457, 22371 -> quarter(); 14913 -> { quarter(); half() }
            29828 -> if (frameIrq) nes.cpu.irqLines = nes.cpu.irqLines or 1
            29829 -> { quarter(); half(); if (frameIrq) nes.cpu.irqLines = nes.cpu.irqLines or 1 }
            29830 -> { if (frameIrq) nes.cpu.irqLines = nes.cpu.irqLines or 1; fcCycle = 0 }
        } else when (fcCycle) {
            7457, 22371 -> quarter(); 14913, 37281 -> { quarter(); half() }; 37282 -> fcCycle = 0
        }
    }

    fun read(a: Int): Int {
        if (a != 0x4015) return 0
        var r = 0
        if (p1.length > 0) r = r or 1; if (p2.length > 0) r = r or 2; if (tri.length > 0) r = r or 4; if (noise.length > 0) r = r or 8; if (dmc.curLength > 0) r = r or 16
        if (nes.cpu.irqLines and 1 != 0) r = r or 0x40
        if (nes.cpu.irqLines and 2 != 0) r = r or 0x80
        nes.cpu.irqLines = nes.cpu.irqLines and 1.inv()     // reading clears the frame IRQ
        return r
    }

    fun write(a: Int, v: Int) {
        when (a) {
            0x4000 -> p1.control(v); 0x4001 -> p1.sweep(v); 0x4002 -> p1.timerLow(v); 0x4003 -> p1.timerHigh(v)
            0x4004 -> p2.control(v); 0x4005 -> p2.sweep(v); 0x4006 -> p2.timerLow(v); 0x4007 -> p2.timerHigh(v)
            0x4008 -> tri.control(v); 0x400A -> tri.timerLow(v); 0x400B -> tri.timerHigh(v)
            0x400C -> noise.control(v); 0x400E -> noise.period(v); 0x400F -> noise.lengthLoad(v)
            0x4010 -> dmc.control(v); 0x4011 -> dmc.value = v and 0x7F; 0x4012 -> dmc.address = 0xC000 or (v shl 6); 0x4013 -> dmc.sampleLength = (v shl 4) or 1
            0x4015 -> {
                p1.enabled = v and 1 != 0; p2.enabled = v and 2 != 0; tri.enabled = v and 4 != 0; noise.enabled = v and 8 != 0; dmc.enabled = v and 16 != 0
                if (!p1.enabled) p1.length = 0; if (!p2.enabled) p2.length = 0; if (!tri.enabled) tri.length = 0; if (!noise.enabled) noise.length = 0
                if (!dmc.enabled) dmc.curLength = 0 else if (dmc.curLength == 0) dmc.restart()
                nes.cpu.irqLines = nes.cpu.irqLines and 2.inv()
            }
            0x4017 -> {
                framePeriod = 4 + ((v shr 7) and 1); frameIrq = (v shr 6) and 1 == 0; frameValue = 0; fcCycle = if (cycle % 2 == 0L) -3 else -4
                if (!frameIrq) nes.cpu.irqLines = nes.cpu.irqLines and 1.inv()
                if (framePeriod == 5) { quarter(); half() }
            }
        }
    }

    // ---- Channels ----
    private inner class Pulse(val ch: Int) {
        var enabled = false; var lengthOn = true; var length = 0
        var timerPeriod = 0; var timerValue = 0; var duty = 0; var dutyValue = 0
        var sweepReload = false; var sweepOn = false; var sweepNeg = false; var sweepShift = 0; var sweepPeriod = 0; var sweepValue = 0
        var envOn = false; var envLoop = false; var envStart = false; var envPeriod = 0; var envValue = 0; var envVolume = 0; var constVol = 0
        fun control(v: Int) { duty = (v shr 6) and 3; lengthOn = (v shr 5) and 1 == 0; envLoop = !lengthOn; envOn = (v shr 4) and 1 == 0; envPeriod = v and 15; constVol = v and 15; envStart = true }
        fun sweep(v: Int) { sweepOn = (v shr 7) and 1 == 1; sweepPeriod = ((v shr 4) and 7) + 1; sweepNeg = (v shr 3) and 1 == 1; sweepShift = v and 7; sweepReload = true }
        fun timerLow(v: Int) { timerPeriod = (timerPeriod and 0xFF00) or v }
        fun timerHigh(v: Int) {
            if (enabled) length = LENGTH[v shr 3]; timerPeriod = (timerPeriod and 0x00FF) or ((v and 7) shl 8); envStart = true; dutyValue = 0
            // Rising sweep on a fresh note (period getting shorter): the classic jump sound.
            if (enabled && sweepOn && sweepNeg && sweepShift > 0 && lengthOn) rumble?.sweepUp(if (envOn) 15 else constVol)
        }
        fun stepTimer() { if (timerValue == 0) { timerValue = timerPeriod; dutyValue = (dutyValue + 1) % 8 } else timerValue-- }
        fun stepEnvelope() {
            if (envStart) { envVolume = 15; envValue = envPeriod; envStart = false }
            else if (envValue > 0) envValue--
            else { if (envVolume > 0) envVolume-- else if (envLoop) envVolume = 15; envValue = envPeriod }
        }
        fun doSweep() { val delta = timerPeriod shr sweepShift; if (sweepNeg) { timerPeriod -= delta; if (ch == 1) timerPeriod-- } else timerPeriod += delta }
        fun stepSweep() {
            if (sweepReload) { if (sweepOn && sweepValue == 0) doSweep(); sweepValue = sweepPeriod; sweepReload = false }
            else if (sweepValue > 0) sweepValue--
            else { if (sweepOn) doSweep(); sweepValue = sweepPeriod }
        }
        fun stepLength() { if (lengthOn && length > 0) length-- }
        fun output(): Int {
            if (!enabled || length == 0 || DUTY[duty][dutyValue] == 0 || timerPeriod < 8 || timerPeriod > 0x7FF) return 0
            return if (envOn) envVolume else constVol
        }
    }

    private inner class Triangle {
        var enabled = false; var lengthOn = true; var length = 0
        var timerPeriod = 0; var timerValue = 0; var dutyValue = 0; var counterPeriod = 0; var counterValue = 0; var counterReload = false
        fun control(v: Int) { lengthOn = (v shr 7) and 1 == 0; counterPeriod = v and 0x7F }
        fun timerLow(v: Int) { timerPeriod = (timerPeriod and 0xFF00) or v }
        fun timerHigh(v: Int) { if (enabled) length = LENGTH[v shr 3]; timerPeriod = (timerPeriod and 0x00FF) or ((v and 7) shl 8); timerValue = timerPeriod; counterReload = true }
        fun stepTimer() { if (timerValue == 0) { timerValue = timerPeriod; if (length > 0 && counterValue > 0) dutyValue = (dutyValue + 1) % 32 } else timerValue-- }
        fun stepLength() { if (lengthOn && length > 0) length-- }
        fun stepCounter() { if (counterReload) counterValue = counterPeriod else if (counterValue > 0) counterValue--; if (lengthOn) counterReload = false }
        fun output(): Int { if (!enabled || length == 0 || counterValue == 0 || timerPeriod < 3) return 0; return TRIANGLE[dutyValue] }
    }

    private inner class Noise {
        var enabled = false; var mode = false; var shiftReg = 1; var lengthOn = true; var length = 0
        var timerPeriod = 0; var timerValue = 0; var periodIndex = 0
        var envOn = false; var envLoop = false; var envStart = false; var envPeriod = 0; var envValue = 0; var envVolume = 0; var constVol = 0
        fun control(v: Int) { lengthOn = (v shr 5) and 1 == 0; envLoop = !lengthOn; envOn = (v shr 4) and 1 == 0; envPeriod = v and 15; constVol = v and 15; envStart = true }
        fun period(v: Int) { mode = v and 0x80 != 0; periodIndex = v and 0x0F; timerPeriod = NOISE[periodIndex] }
        fun lengthLoad(v: Int) {
            if (enabled) length = LENGTH[v shr 3]; envStart = true
            // A noise burst starts. Looping ones (engines, wind) are left out; the rest go to rumble.
            val r = rumble
            if (r != null && enabled && lengthOn) {
                val long = if (envOn) envPeriod >= 5 else length >= 40
                r.noise(if (envOn) 15 else constVol, periodIndex >= 10, long)
            }
        }
        fun stepTimer() {
            if (timerValue == 0) { timerValue = timerPeriod; val sh = if (mode) 6 else 1; val b1 = shiftReg and 1; val b2 = (shiftReg shr sh) and 1; shiftReg = (shiftReg shr 1) or ((b1 xor b2) shl 14) }
            else timerValue--
        }
        fun stepEnvelope() {
            if (envStart) { envVolume = 15; envValue = envPeriod; envStart = false }
            else if (envValue > 0) envValue--
            else { if (envVolume > 0) envVolume-- else if (envLoop) envVolume = 15; envValue = envPeriod }
        }
        fun stepLength() { if (lengthOn && length > 0) length-- }
        fun output(): Int { if (!enabled || length == 0 || shiftReg and 1 == 1) return 0; return if (envOn) envVolume else constVol }
    }

    private inner class Dmc {
        var enabled = false; var value = 0; var address = 0; var sampleLength = 0; var curAddress = 0; var curLength = 0
        var shiftReg = 0; var bitCount = 0; var tickPeriod = 0; var tickValue = 0; var loop = false; var irq = false
        fun control(v: Int) { irq = v and 0x80 != 0; loop = v and 0x40 != 0; tickPeriod = DMC[v and 0x0F]; if (!irq) nes.cpu.irqLines = nes.cpu.irqLines and 2.inv() }
        fun restart() { curAddress = address; curLength = sampleLength }
        fun stepTimer() {
            if (!enabled) return
            if (curLength > 0 && bitCount == 0) {
                nes.cpu.stall += 4
                shiftReg = nes.read(curAddress); bitCount = 8
                curAddress++; if (curAddress > 0xFFFF) curAddress = 0x8000
                curLength--
                if (curLength == 0) { if (loop) restart() else if (irq) nes.cpu.irqLines = nes.cpu.irqLines or 2 }
            }
            if (tickValue == 0) {
                tickValue = tickPeriod
                if (bitCount != 0) { if (shiftReg and 1 == 1) { if (value <= 125) value += 2 } else if (value >= 2) value -= 2; shiftReg = shiftReg shr 1; bitCount-- }
            } else tickValue--
        }
        fun output() = value
    }

    fun save(o: DataOutputStream) { o.writeLong(cycle); o.writeInt(framePeriod); o.writeInt(frameValue); o.writeBoolean(frameIrq); o.writeInt(fcCycle) }
    fun load(i: DataInputStream) { cycle = i.readLong(); framePeriod = i.readInt(); frameValue = i.readInt(); frameIrq = i.readBoolean(); fcCycle = i.readInt() }

    private class HighPass(rate: Int, cutoff: Float) {
        private val rc = 1f / (2f * Math.PI.toFloat() * cutoff); private val dt = 1f / rate; private val a = rc / (rc + dt)
        private var prevX = 0f; private var prevY = 0f
        fun step(x: Float): Float { val y = a * (prevY + x - prevX); prevX = x; prevY = y; return y }
    }
    private class LowPass(rate: Int, cutoff: Float) {
        private val rc = 1f / (2f * Math.PI.toFloat() * cutoff); private val dt = 1f / rate; private val a = dt / (rc + dt)
        private var prevY = 0f
        fun step(x: Float): Float { prevY += a * (x - prevY); return prevY }
    }

    companion object {
        val LENGTH = intArrayOf(10, 254, 20, 2, 40, 4, 80, 6, 160, 8, 60, 10, 14, 12, 26, 14, 12, 16, 24, 18, 48, 20, 96, 22, 192, 24, 72, 26, 16, 28, 32, 30)
        val DUTY = arrayOf(intArrayOf(0, 1, 0, 0, 0, 0, 0, 0), intArrayOf(0, 1, 1, 0, 0, 0, 0, 0), intArrayOf(0, 1, 1, 1, 1, 0, 0, 0), intArrayOf(1, 0, 0, 1, 1, 1, 1, 1))
        val TRIANGLE = intArrayOf(15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15)
        val NOISE = intArrayOf(4, 8, 16, 32, 64, 96, 128, 160, 202, 254, 380, 508, 762, 1016, 2034, 4068)
        val DMC = intArrayOf(214, 190, 170, 160, 143, 127, 113, 107, 95, 80, 71, 64, 53, 42, 36, 27)
        val PULSE = FloatArray(31) { if (it == 0) 0f else (95.52 / (8128.0 / it + 100)).toFloat() }
        val TND = FloatArray(203) { if (it == 0) 0f else (163.67 / (24329.0 / it + 100)).toFloat() }
    }
}
