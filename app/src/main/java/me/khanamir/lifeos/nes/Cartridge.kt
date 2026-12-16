package me.khanamir.lifeos.nes

import java.io.DataInputStream
import java.io.DataOutputStream

/** Nametable layouts. */
object Mirror { const val HORIZONTAL = 0; const val VERTICAL = 1; const val SINGLE0 = 2; const val SINGLE1 = 3; const val FOUR = 4 }

class RomError(msg: String) : Exception(msg)

/** An iNES / NES 2.0 file: PRG (program) and CHR (graphics) data, the board number and its options. */
class Cartridge(data: ByteArray) {
    val prg: ByteArray
    val chr: ByteArray
    val chrRam: Boolean
    val mapperId: Int
    var mirror: Int
    val battery: Boolean
    val sram = ByteArray(0x2000)

    init {
        if (data.size < 16 || data[0] != 'N'.code.toByte() || data[1] != 'E'.code.toByte() || data[2] != 'S'.code.toByte() || data[3] != 0x1A.toByte())
            throw RomError("This isn't an NES game file (.nes)")
        val prgN = data[4].toInt() and 0xFF; val chrN = data[5].toInt() and 0xFF
        val f6 = data[6].toInt() and 0xFF; val f7 = data[7].toInt() and 0xFF
        val nes2 = (f7 and 0x0C) == 0x08
        // Old dumps sometimes have junk in bytes 7–15; then only the low nibble of the mapper is trusted.
        val dirty = !nes2 && (8..15).any { data[it].toInt() != 0 }
        mapperId = (f6 shr 4) or (if (dirty) 0 else (f7 and 0xF0))
        mirror = if (f6 and 8 != 0) Mirror.FOUR else if (f6 and 1 != 0) Mirror.VERTICAL else Mirror.HORIZONTAL
        battery = f6 and 2 != 0
        var off = 16 + (if (f6 and 4 != 0) 512 else 0)
        val prgSize = prgN * 0x4000; val chrSize = chrN * 0x2000
        if (prgSize == 0 || data.size < off + prgSize) throw RomError("The game file is cut short")
        prg = data.copyOfRange(off, off + prgSize); off += prgSize
        if (chrSize == 0) { chr = ByteArray(0x2000); chrRam = true }
        else { if (data.size < off + chrSize) throw RomError("The game file is cut short"); chr = data.copyOfRange(off, off + chrSize); chrRam = false }
    }
}

/** A cartridge board: how CPU and PPU addresses map onto PRG, CHR and save RAM. */
abstract class Mapper(val cart: Cartridge) {
    lateinit var cpu: Cpu
    protected val prg = cart.prg; protected val chr = cart.chr; protected val sram = cart.sram
    abstract fun read(a: Int): Int
    abstract fun write(a: Int, v: Int)
    open fun chrRead(a: Int): Int = chr[a % chr.size].toInt() and 0xFF
    open fun chrWrite(a: Int, v: Int) { if (cart.chrRam) chr[a % chr.size] = v.toByte() }
    /** Every PPU pattern-table access, with the PPU's dot clock: MMC3 counts scanlines from rises of address line A12. */
    open fun a12(addr: Int, time: Long) {}
    open fun save(o: DataOutputStream) {}
    open fun load(i: DataInputStream) {}
    /** The console's Reset button. Most boards keep their registers; multi-game carts go back to their menu. */
    open fun reset() {}
    protected fun sramRead(a: Int) = sram[a - 0x6000].toInt() and 0xFF
    protected fun sramWrite(a: Int, v: Int) { sram[a - 0x6000] = v.toByte() }

    companion object {
        val SUPPORTED = setOf(0, 1, 2, 3, 4, 7, 66, 227)
        fun create(c: Cartridge): Mapper = when (c.mapperId) {
            0 -> NromUxrom(c, false); 2 -> NromUxrom(c, true); 1 -> Mmc1(c); 3 -> Cnrom(c); 4 -> Mmc3(c); 7 -> Axrom(c); 66 -> Gxrom(c); 227 -> Multi227(c)
            else -> throw RomError("This game uses board ${c.mapperId}, which LIFE.OS can't play yet (it plays boards 0, 1, 2, 3, 4, 7, 66 and 227)")
        }
    }
}

/** Board 0 (NROM, fixed) and 2 (UxROM: switchable 16 KB at $8000, last bank fixed at $C000). */
class NromUxrom(c: Cartridge, private val switchable: Boolean) : Mapper(c) {
    private val banks = prg.size / 0x4000
    private var bank = 0
    override fun read(a: Int): Int = when {
        a >= 0xC000 -> prg[(banks - 1) * 0x4000 + (a - 0xC000)].toInt() and 0xFF
        a >= 0x8000 -> prg[(if (switchable) bank else 0) * 0x4000 + (a - 0x8000)].toInt() and 0xFF
        a >= 0x6000 -> sramRead(a)
        else -> 0
    }
    override fun write(a: Int, v: Int) { if (a >= 0x8000) { if (switchable) bank = v % banks } else if (a >= 0x6000) sramWrite(a, v) }
    override fun save(o: DataOutputStream) { o.writeInt(bank) }
    override fun load(i: DataInputStream) { bank = i.readInt() }
}

/** Board 3 (CNROM): switchable 8 KB CHR. */
class Cnrom(c: Cartridge) : Mapper(c) {
    private var chrBank = 0
    override fun read(a: Int): Int = when { a >= 0x8000 -> prg[(a - 0x8000) % prg.size].toInt() and 0xFF; a >= 0x6000 -> sramRead(a); else -> 0 }
    override fun write(a: Int, v: Int) { if (a >= 0x8000) chrBank = v % (chr.size / 0x2000).coerceAtLeast(1) else if (a >= 0x6000) sramWrite(a, v) }
    override fun chrRead(a: Int) = chr[chrBank * 0x2000 + a].toInt() and 0xFF
    override fun save(o: DataOutputStream) { o.writeInt(chrBank) }
    override fun load(i: DataInputStream) { chrBank = i.readInt() }
}

/** Board 7 (AxROM): 32 KB PRG banks and one-screen mirroring. */
class Axrom(c: Cartridge) : Mapper(c) {
    private var bank = 0
    override fun read(a: Int): Int = when { a >= 0x8000 -> prg[(bank * 0x8000 + (a - 0x8000)) % prg.size].toInt() and 0xFF; a >= 0x6000 -> sramRead(a); else -> 0 }
    override fun write(a: Int, v: Int) { if (a >= 0x8000) { bank = v and 7; cart.mirror = if (v and 0x10 == 0) Mirror.SINGLE0 else Mirror.SINGLE1 } else if (a >= 0x6000) sramWrite(a, v) }
    override fun save(o: DataOutputStream) { o.writeInt(bank); o.writeInt(cart.mirror) }
    override fun load(i: DataInputStream) { bank = i.readInt(); cart.mirror = i.readInt() }
}

/** Board 66 (GxROM): 32 KB PRG and 8 KB CHR banks. */
class Gxrom(c: Cartridge) : Mapper(c) {
    private var p = 0; private var ch = 0
    override fun read(a: Int): Int = when { a >= 0x8000 -> prg[(p * 0x8000 + (a - 0x8000)) % prg.size].toInt() and 0xFF; a >= 0x6000 -> sramRead(a); else -> 0 }
    override fun write(a: Int, v: Int) { if (a >= 0x8000) { p = (v shr 4) and 3; ch = v and 3 } else if (a >= 0x6000) sramWrite(a, v) }
    override fun chrRead(a: Int) = chr[(ch * 0x2000 + a) % chr.size].toInt() and 0xFF
    override fun save(o: DataOutputStream) { o.writeInt(p); o.writeInt(ch) }
    override fun load(i: DataInputStream) { p = i.readInt(); ch = i.readInt() }
}

/** Board 1 (MMC1): serial-loaded registers, 16/32 KB PRG and 4/8 KB CHR banking, switchable mirroring. */
class Mmc1(c: Cartridge) : Mapper(c) {
    private var shift = 0x10; private var control = 0x0C; private var chr0 = 0; private var chr1 = 0; private var prgBank = 0
    private val prgOff = IntArray(2); private val chrOff = IntArray(2)
    init { prgOff[1] = prgOffset(-1) }
    private fun prgOffset(index: Int): Int { var i = if (index >= 0x80) index - 0x100 else index; i %= prg.size / 0x4000; var o = i * 0x4000; if (o < 0) o += prg.size; return o }
    private fun chrOffset(index: Int): Int { var i = if (index >= 0x80) index - 0x100 else index; i %= (chr.size / 0x1000).coerceAtLeast(1); var o = i * 0x1000; if (o < 0) o += chr.size; return o }
    private fun update() {
        when ((control shr 2) and 3) {
            0, 1 -> { prgOff[0] = prgOffset(prgBank and 0xFE); prgOff[1] = prgOffset(prgBank or 1) }
            2 -> { prgOff[0] = 0; prgOff[1] = prgOffset(prgBank) }
            3 -> { prgOff[0] = prgOffset(prgBank); prgOff[1] = prgOffset(-1) }
        }
        if ((control shr 4) and 1 == 0) { chrOff[0] = chrOffset(chr0 and 0xFE); chrOff[1] = chrOffset(chr0 or 1) }
        else { chrOff[0] = chrOffset(chr0); chrOff[1] = chrOffset(chr1) }
        cart.mirror = when (control and 3) { 0 -> Mirror.SINGLE0; 1 -> Mirror.SINGLE1; 2 -> Mirror.VERTICAL; else -> Mirror.HORIZONTAL }
    }
    override fun read(a: Int): Int = when {
        a >= 0x8000 -> { val b = a - 0x8000; prg[prgOff[b / 0x4000] + b % 0x4000].toInt() and 0xFF }
        a >= 0x6000 -> sramRead(a)
        else -> 0
    }
    override fun write(a: Int, v: Int) {
        if (a >= 0x8000) {
            if (v and 0x80 != 0) { shift = 0x10; control = control or 0x0C; update(); return }
            val done = shift and 1 == 1
            shift = (shift shr 1) or ((v and 1) shl 4)
            if (done) {
                when { a <= 0x9FFF -> control = shift; a <= 0xBFFF -> chr0 = shift; a <= 0xDFFF -> chr1 = shift; else -> prgBank = shift and 0x0F }
                update(); shift = 0x10
            }
        } else if (a >= 0x6000) sramWrite(a, v)
    }
    override fun chrRead(a: Int) = chr[(chrOff[a / 0x1000] + a % 0x1000) % chr.size].toInt() and 0xFF
    override fun chrWrite(a: Int, v: Int) { if (cart.chrRam) chr[(chrOff[a / 0x1000] + a % 0x1000) % chr.size] = v.toByte() }
    override fun save(o: DataOutputStream) { intArrayOf(shift, control, chr0, chr1, prgBank).forEach { o.writeInt(it) } }
    override fun load(i: DataInputStream) { shift = i.readInt(); control = i.readInt(); chr0 = i.readInt(); chr1 = i.readInt(); prgBank = i.readInt(); update() }
}

/** Board 4 (MMC3): 8 KB PRG / 1–2 KB CHR banks and a scanline counter that raises an IRQ. */
class Mmc3(c: Cartridge) : Mapper(c) {
    private var reg = 0; private val regs = IntArray(8); private var prgMode = 0; private var chrMode = 0
    private val prgOff = IntArray(4); private val chrOff = IntArray(8)
    private var reload = 0; private var counter = 0; private var irqOn = false; private var reloadFlag = false
    private var lastA12 = 0; private var lowSince = 0L
    init { prgOff[0] = prgOffset(0); prgOff[1] = prgOffset(1); prgOff[2] = prgOffset(-2); prgOff[3] = prgOffset(-1); update() }
    private fun prgOffset(index: Int): Int { var i = if (index >= 0x80) index - 0x100 else index; i %= prg.size / 0x2000; var o = i * 0x2000; if (o < 0) o += prg.size; return o }
    private fun chrOffset(index: Int): Int { var i = if (index >= 0x80) index - 0x100 else index; i %= (chr.size / 0x400).coerceAtLeast(1); var o = i * 0x400; if (o < 0) o += chr.size; return o }
    private fun update() {
        if (prgMode == 0) { prgOff[0] = prgOffset(regs[6]); prgOff[1] = prgOffset(regs[7]); prgOff[2] = prgOffset(-2); prgOff[3] = prgOffset(-1) }
        else { prgOff[0] = prgOffset(-2); prgOff[1] = prgOffset(regs[7]); prgOff[2] = prgOffset(regs[6]); prgOff[3] = prgOffset(-1) }
        if (chrMode == 0) {
            chrOff[0] = chrOffset(regs[0] and 0xFE); chrOff[1] = chrOffset(regs[0] or 1); chrOff[2] = chrOffset(regs[1] and 0xFE); chrOff[3] = chrOffset(regs[1] or 1)
            chrOff[4] = chrOffset(regs[2]); chrOff[5] = chrOffset(regs[3]); chrOff[6] = chrOffset(regs[4]); chrOff[7] = chrOffset(regs[5])
        } else {
            chrOff[0] = chrOffset(regs[2]); chrOff[1] = chrOffset(regs[3]); chrOff[2] = chrOffset(regs[4]); chrOff[3] = chrOffset(regs[5])
            chrOff[4] = chrOffset(regs[0] and 0xFE); chrOff[5] = chrOffset(regs[0] or 1); chrOff[6] = chrOffset(regs[1] and 0xFE); chrOff[7] = chrOffset(regs[1] or 1)
        }
    }
    override fun read(a: Int): Int = when {
        a >= 0x8000 -> { val b = a - 0x8000; prg[prgOff[b / 0x2000] + b % 0x2000].toInt() and 0xFF }
        a >= 0x6000 -> sramRead(a)
        else -> 0
    }
    override fun write(a: Int, v: Int) {
        if (a < 0x6000) return
        if (a < 0x8000) { sramWrite(a, v); return }
        val even = a and 1 == 0
        when {
            a <= 0x9FFF -> if (even) { prgMode = (v shr 6) and 1; chrMode = (v shr 7) and 1; reg = v and 7; update() } else { regs[reg] = v; update() }
            a <= 0xBFFF -> if (even && cart.mirror != Mirror.FOUR) cart.mirror = if (v and 1 == 0) Mirror.VERTICAL else Mirror.HORIZONTAL
            a <= 0xDFFF -> if (even) reload = v else { counter = 0; reloadFlag = true }
            else -> if (even) { irqOn = false; cpu.irqLines = cpu.irqLines and 4.inv() } else irqOn = true
        }
    }
    override fun chrRead(a: Int) = chr[(chrOff[a / 0x400] + a % 0x400) % chr.size].toInt() and 0xFF
    override fun chrWrite(a: Int, v: Int) { if (cart.chrRam) chr[(chrOff[a / 0x400] + a % 0x400) % chr.size] = v.toByte() }
    /** A rise of A12 after it was low for a little while (the board's filter) clocks the scanline counter. */
    override fun a12(addr: Int, time: Long) {
        val bit = (addr shr 12) and 1
        if (bit == 1 && lastA12 == 0 && time - lowSince >= 10) clock()
        if (bit == 0 && lastA12 == 1) lowSince = time
        lastA12 = bit
    }
    private fun clock() {
        if (counter == 0 || reloadFlag) { counter = reload; reloadFlag = false } else counter--
        if (counter == 0 && irqOn) cpu.irqLines = cpu.irqLines or 4
    }
    override fun save(o: DataOutputStream) { o.writeInt(reg); regs.forEach { o.writeInt(it) }; o.writeInt(prgMode); o.writeInt(chrMode); o.writeInt(reload); o.writeInt(counter); o.writeBoolean(irqOn); o.writeInt(cart.mirror); o.writeBoolean(reloadFlag); o.writeInt(lastA12) }
    override fun load(i: DataInputStream) { reg = i.readInt(); for (k in 0 until 8) regs[k] = i.readInt(); prgMode = i.readInt(); chrMode = i.readInt(); reload = i.readInt(); counter = i.readInt(); irqOn = i.readBoolean(); cart.mirror = i.readInt(); reloadFlag = i.readBoolean(); lastA12 = i.readInt(); update() }
}

/**
 * Board 227: multi-game cartridges with an address latch. The address written to $8000–$FFFF picks the PRG bank
 * (16 or 32 KB, with a mode that fixes the upper half to the last bank of a 128 KB block) and mirroring. CHR is RAM.
 */
class Multi227(c: Cartridge) : Mapper(c) {
    private var latch = 0
    private val banks = (prg.size / 0x4000).coerceAtLeast(1)
    private var lo = 0; private var hi = 0
    init { sync() }
    private fun sync() {
        val s = latch and 1
        val p = ((latch shr 2) and 0x1F) + ((latch and 0x100) shr 3)
        val l = (latch shr 9) and 1
        if ((latch shr 7) and 1 == 1) {
            if (s == 1) { lo = (p shr 1) * 2; hi = lo + 1 } else { lo = p; hi = p }
        } else {
            lo = if (s == 1) p and 0x3E else p
            hi = if (l == 1) p or 7 else p and 0x38
        }
        cart.mirror = if ((latch shr 1) and 1 == 0) Mirror.VERTICAL else Mirror.HORIZONTAL
    }
    override fun read(a: Int): Int = when {
        a >= 0xC000 -> prg[(hi % banks) * 0x4000 + (a - 0xC000)].toInt() and 0xFF
        a >= 0x8000 -> prg[(lo % banks) * 0x4000 + (a - 0x8000)].toInt() and 0xFF
        a >= 0x6000 -> sramRead(a)
        else -> 0
    }
    override fun write(a: Int, v: Int) { if (a >= 0x8000) { latch = a and 0xFFFF; sync() } else if (a >= 0x6000) sramWrite(a, v) }
    override fun chrWrite(a: Int, v: Int) { chr[a % chr.size] = v.toByte() }
    override fun save(o: java.io.DataOutputStream) { o.writeInt(latch) }
    override fun load(i: java.io.DataInputStream) { latch = i.readInt(); sync() }
    /** Reset clears the latch, which brings the cart back to its game list. */
    override fun reset() { latch = 0; sync() }
}
