package me.khanamir.lifeos.gb

import me.khanamir.lifeos.retro.Console
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * A Game Boy, or a Game Boy Color for Color games: memory map, timer, joypad, serial (where test ROMs print),
 * OAM DMA, the Color's HDMA, double speed and VRAM/WRAM banks, starting as the boot ROM leaves things.
 * Original Game Boy games run as on the original, in the shades picked with [shadeSet].
 */
class Gb(rom: ByteArray, sampleRate: Int = 44100) : Console {
    val cart = GbCart(rom)
    val cgb = cart.cgbFlag and 0x80 != 0
    val cpu = GbCpu(this)
    val ppu = GbPpu(this)
    val apu = GbApu(sampleRate)
    private val wram = ByteArray(0x8000)
    private val hram = ByteArray(0x7F)
    var ie = 0
    var iflag = 0x01
    private var svbk = 1
    var doubleSpeed = false; private var key1Prep = false
    private var div = 0xABCC; private var tima = 0; private var tma = 0; private var tac = 0
    private var p1 = 0x30
    private var sb = 0; private var sc = 0
    /** What the game has sent out of the link port (Blargg's test ROMs print their results here). */
    val serialOut = StringBuilder()
    private var dmaReg = 0xFF
    private var hdmaSrc = 0; private var hdmaDst = 0; private var hdmaLen = 0; private var hdmaActive = false; private var hdmaDone = true

    init { powerOn() }

    private fun powerOn() {
        cpu.sp = 0xFFFE; cpu.pc = 0x100; cpu.ime = false; cpu.halted = false; cpu.stopped = false
        if (cgb) { cpu.a = 0x11; cpu.f = 0x80; cpu.b = 0; cpu.c = 0; cpu.d = 0xFF; cpu.e = 0x56; cpu.h = 0; cpu.l = 0x0D }
        else { cpu.a = 0x01; cpu.f = 0xB0; cpu.b = 0; cpu.c = 0x13; cpu.d = 0; cpu.e = 0xD8; cpu.h = 0x01; cpu.l = 0x4D }
        ie = 0; iflag = 0x01; svbk = 1; doubleSpeed = false; key1Prep = false
        div = 0xABCC; tima = 0; tma = 0; tac = 0; p1 = 0x30; sb = 0; sc = 0; dmaReg = 0xFF
        hdmaActive = false; hdmaDone = true
        apu.write(0xFF26, 0x80); apu.write(0xFF24, 0x77); apu.write(0xFF25, 0xF3)
        ppu.writeLcdc(0); ppu.writeLcdc(0x91); ppu.bgp = 0xFC; ppu.obp0 = 0xFF; ppu.obp1 = 0xFF
    }

    fun irq(bit: Int) { iflag = iflag or (1 shl bit) }

    private val wramBank get() = if (cgb) (svbk and 7).let { if (it == 0) 1 else it } else 1

    fun read(a: Int): Int = when {
        a < 0x8000 -> cart.read(a)
        a < 0xA000 -> ppu.readVram(a)
        a < 0xC000 -> cart.read(a)
        a < 0xD000 -> wram[a - 0xC000].toInt() and 0xFF
        a < 0xE000 -> wram[wramBank * 0x1000 + (a - 0xD000)].toInt() and 0xFF
        a < 0xFE00 -> read(a - 0x2000)
        a < 0xFEA0 -> ppu.readOam(a)
        a < 0xFF00 -> 0xFF
        a < 0xFF80 -> readIo(a)
        a < 0xFFFF -> hram[a - 0xFF80].toInt() and 0xFF
        else -> ie
    }

    fun write(a: Int, v: Int) {
        when {
            a < 0x8000 -> cart.write(a, v)
            a < 0xA000 -> ppu.writeVram(a, v)
            a < 0xC000 -> cart.write(a, v)
            a < 0xD000 -> wram[a - 0xC000] = v.toByte()
            a < 0xE000 -> wram[wramBank * 0x1000 + (a - 0xD000)] = v.toByte()
            a < 0xFE00 -> write(a - 0x2000, v)
            a < 0xFEA0 -> ppu.writeOam(a, v)
            a < 0xFF00 -> {}
            a < 0xFF80 -> writeIo(a, v)
            a < 0xFFFF -> hram[a - 0xFF80] = v.toByte()
            else -> ie = v
        }
    }

    private fun readIo(a: Int): Int = when (a) {
        0xFF00 -> {
            var r = 0xCF or (p1 and 0x30)
            if (p1 and 0x10 == 0) r = r and (((if (buttons and 128 != 0) 1 else 0) or (if (buttons and 64 != 0) 2 else 0) or (if (buttons and 16 != 0) 4 else 0) or (if (buttons and 32 != 0) 8 else 0))).inv()
            if (p1 and 0x20 == 0) r = r and (buttons and 0x0F).inv()
            r and 0xFF
        }
        0xFF01 -> sb
        0xFF02 -> sc or (if (cgb) 0x7C else 0x7E)
        0xFF04 -> div shr 8
        0xFF05 -> tima
        0xFF06 -> tma
        0xFF07 -> tac or 0xF8
        0xFF0F -> iflag or 0xE0
        in 0xFF10..0xFF3F -> apu.read(a)
        0xFF40 -> ppu.lcdc
        0xFF41 -> ppu.readStat()
        0xFF42 -> ppu.scy
        0xFF43 -> ppu.scx
        0xFF44 -> ppu.ly
        0xFF45 -> ppu.lyc
        0xFF46 -> dmaReg
        0xFF47 -> ppu.bgp
        0xFF48 -> ppu.obp0
        0xFF49 -> ppu.obp1
        0xFF4A -> ppu.wy
        0xFF4B -> ppu.wx
        0xFF4D -> if (cgb) 0x7E or (if (doubleSpeed) 0x80 else 0) or (if (key1Prep) 1 else 0) else 0xFF
        0xFF4F -> if (cgb) 0xFE or ppu.vbk else 0xFF
        0xFF55 -> if (!cgb) 0xFF else if (hdmaActive) hdmaLen else if (hdmaDone) 0xFF else 0x80 or hdmaLen
        0xFF68 -> if (cgb) ppu.bcps or 0x40 else 0xFF
        0xFF69 -> if (cgb) ppu.readPal(false) else 0xFF
        0xFF6A -> if (cgb) ppu.ocps or 0x40 else 0xFF
        0xFF6B -> if (cgb) ppu.readPal(true) else 0xFF
        0xFF70 -> if (cgb) 0xF8 or svbk else 0xFF
        else -> 0xFF
    }

    private fun writeIo(a: Int, v: Int) {
        when (a) {
            0xFF00 -> p1 = v and 0x30
            0xFF01 -> sb = v
            0xFF02 -> { sc = v; if (v and 0x81 == 0x81) { serialOut.append(sb.toChar()); if (serialOut.length > 4096) serialOut.delete(0, 2048); sb = 0xFF; sc = sc and 0x7F; irq(3) } }
            0xFF04 -> { if (tac and 4 != 0 && div and TIMER_BIT[tac and 3] != 0) timaInc(); div = 0 }
            0xFF05 -> tima = v
            0xFF06 -> tma = v
            0xFF07 -> tac = v and 7
            0xFF0F -> iflag = v and 0x1F
            in 0xFF10..0xFF3F -> apu.write(a, v)
            0xFF40 -> ppu.writeLcdc(v)
            0xFF41 -> ppu.writeStat(v)
            0xFF42 -> ppu.scy = v
            0xFF43 -> ppu.scx = v
            0xFF45 -> ppu.writeLyc(v)
            0xFF46 -> { dmaReg = v; val src = v shl 8; for (i in 0 until 160) ppu.oam[i] = read(src + i).toByte() }
            0xFF47 -> ppu.bgp = v
            0xFF48 -> ppu.obp0 = v
            0xFF49 -> ppu.obp1 = v
            0xFF4A -> ppu.wy = v
            0xFF4B -> ppu.wx = v
            0xFF4D -> if (cgb) key1Prep = v and 1 != 0
            0xFF4F -> if (cgb) ppu.vbk = v and 1
            0xFF51 -> hdmaSrc = (hdmaSrc and 0x00FF) or (v shl 8)
            0xFF52 -> hdmaSrc = (hdmaSrc and 0xFF00) or (v and 0xF0)
            0xFF53 -> hdmaDst = (hdmaDst and 0x00FF) or ((v and 0x1F) shl 8)
            0xFF54 -> hdmaDst = (hdmaDst and 0xFF00) or (v and 0xF0)
            0xFF55 -> if (cgb) {
                if (hdmaActive && v and 0x80 == 0) { hdmaActive = false; hdmaDone = false }   // stops H-blank DMA
                else if (v and 0x80 != 0) { hdmaActive = true; hdmaDone = false; hdmaLen = v and 0x7F; if (!ppu.lcdOn || ppu.mode == 0) hblankCopy() }
                else { repeat(((v and 0x7F) + 1)) { copy16() }; hdmaLen = 0x7F; hdmaDone = true }
            }
            0xFF68 -> if (cgb) ppu.bcps = v and 0xBF
            0xFF69 -> if (cgb) ppu.writePal(false, v)
            0xFF6A -> if (cgb) ppu.ocps = v and 0xBF
            0xFF6B -> if (cgb) ppu.writePal(true, v)
            0xFF70 -> if (cgb) svbk = v and 7
        }
    }

    private fun copy16() {
        for (i in 0 until 16) {
            val b = read((hdmaSrc + i) and 0xFFFF)
            ppu.vram[ppu.vbk * 0x2000 + ((hdmaDst + i) and 0x1FFF)] = b.toByte()
        }
        hdmaSrc = (hdmaSrc + 16) and 0xFFFF; hdmaDst = (hdmaDst + 16) and 0x1FFF
    }
    private fun hblankCopy() {
        copy16()
        if (hdmaLen == 0) { hdmaActive = false; hdmaDone = true; hdmaLen = 0x7F } else hdmaLen--
    }
    /** Called by the picture as each line's H-blank starts. */
    fun hblank() { if (hdmaActive) hblankCopy() }

    /** STOP: switches speed on the Color if a switch was asked for; true if it did. */
    fun stopSwitch(): Boolean {
        if (cgb && key1Prep) { doubleSpeed = !doubleSpeed; key1Prep = false; div = 0; return true }
        return false
    }

    private fun timaInc() { tima++; if (tima > 0xFF) { tima = tma; irq(2) } }
    private fun timerTick(c: Int) {
        var n = c
        while (n > 0) {
            n -= 4
            val old = div; div = (div + 4) and 0xFFFF
            if (tac and 4 != 0) { val bit = TIMER_BIT[tac and 3]; if (old and bit != 0 && div and bit == 0) timaInc() }
        }
    }

    fun step(): Int {
        val c = cpu.step()
        timerTick(c)
        val p = if (doubleSpeed) c shr 1 else c
        ppu.tick(p); apu.tick(p)
        return c
    }

    // ---- Console ----
    override val width = 160
    override val height = 144
    override val screen: IntArray get() = ppu.screen
    override var buttons = 0
        set(v) {
            val pressed = v and field.inv()
            field = v
            if (pressed != 0) { irq(4); cpu.stopped = false }
        }
    override var sink: ((Float) -> Unit)? get() = apu.sink; set(v) { apu.sink = v }
    override var rumble: me.khanamir.lifeos.retro.Rumble? get() = apu.rumble; set(v) { apu.rumble = v }
    override fun runFrame() {
        val f = ppu.frame
        val budget = 70224 * (if (doubleSpeed) 2 else 1)
        var cyc = 0
        while (ppu.frame == f && cyc < budget + 1000) cyc += step()
    }
    override fun reset() { powerOn(); val k = shadeSet; shadeSet = k }
    override val hasBattery get() = cart.battery
    override fun batteryData() = cart.batteryData()
    override fun loadBattery(b: ByteArray) = cart.loadBattery(b)
    override val hasShades get() = !cgb
    override var shadeSet = 0
        set(v) { field = v.mod(SHADES.size); ppu.shades = SHADES[field].second }

    override fun saveState(): ByteArray {
        val bo = ByteArrayOutputStream(); val o = DataOutputStream(bo)
        o.writeInt(MAGIC); o.writeInt(STATE_VERSION)
        cpu.save(o); ppu.save(o); apu.save(o); cart.save(o)
        o.write(wram); o.write(hram)
        for (v in intArrayOf(ie, iflag, svbk, div, tima, tma, tac, p1, sb, sc, dmaReg, hdmaSrc, hdmaDst, hdmaLen)) o.writeInt(v)
        o.writeBoolean(doubleSpeed); o.writeBoolean(key1Prep); o.writeBoolean(hdmaActive); o.writeBoolean(hdmaDone)
        o.flush(); return bo.toByteArray()
    }
    override fun loadState(b: ByteArray) {
        val i = DataInputStream(ByteArrayInputStream(b))
        if (i.readInt() != MAGIC || i.readInt() != STATE_VERSION) throw GbRomError("Save is from another version")
        cpu.load(i); ppu.load(i); apu.load(i); cart.load(i)
        i.readFully(wram); i.readFully(hram)
        ie = i.readInt(); iflag = i.readInt(); svbk = i.readInt(); div = i.readInt(); tima = i.readInt(); tma = i.readInt(); tac = i.readInt()
        p1 = i.readInt(); sb = i.readInt(); sc = i.readInt(); dmaReg = i.readInt(); hdmaSrc = i.readInt(); hdmaDst = i.readInt(); hdmaLen = i.readInt()
        doubleSpeed = i.readBoolean(); key1Prep = i.readBoolean(); hdmaActive = i.readBoolean(); hdmaDone = i.readBoolean()
    }

    companion object {
        private val TIMER_BIT = intArrayOf(0x200, 0x8, 0x20, 0x80)
        private const val MAGIC = 0x47424C53   // "GBLS"
        const val STATE_VERSION = 1
        /** Shades for original Game Boy games, lightest first. */
        val SHADES = listOf(
            "Classic green" to intArrayOf(0xFFE0F8D0.toInt(), 0xFF88C070.toInt(), 0xFF346856.toInt(), 0xFF081820.toInt()),
            "Pocket grey" to intArrayOf(0xFFF4F4F0.toInt(), 0xFFADADA6.toInt(), 0xFF5E5E5A.toInt(), 0xFF1C1C1A.toInt()),
            "Warm" to intArrayOf(0xFFFFF6D3.toInt(), 0xFFF9A875.toInt(), 0xFFEB6B6F.toInt(), 0xFF7C3F58.toInt()),
            "Ice" to intArrayOf(0xFFE8F4FF.toInt(), 0xFF8FB8DE.toInt(), 0xFF3E6A9A.toInt(), 0xFF101C34.toInt()),
        )
    }
}
