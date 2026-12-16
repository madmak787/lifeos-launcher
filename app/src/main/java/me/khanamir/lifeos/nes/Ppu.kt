package me.khanamir.lifeos.nes

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * The picture chip (2C02), stepped one dot at a time: 341 dots × 262 scanlines per frame, with the real
 * background fetch pipeline, scroll registers (v, t, x, w), sprite evaluation, sprite 0 hit and the NMI at
 * vertical blank. Pixels go into a 256×240 ARGB buffer.
 */
class Ppu(private val nes: Nes) {
    var dot = 340; var scanline = 240; var frame = 0L
    private var clock = 0L
    private val pal = IntArray(32); private val nt = IntArray(4096); val oam = IntArray(256)
    private var front = IntArray(256 * 240)
    private var back = IntArray(256 * 240)
    /** The last finished frame. */
    val screen: IntArray get() = front

    private var v = 0; private var t = 0; private var fx = 0; private var w = 0; private var odd = false
    private var latch = 0
    private var nmiOccurred = false; private var nmiOutput = false; private var nmiPrevious = false; private var nmiDelay = 0
    private var ntByte = 0; private var atByte = 0; private var loByte = 0; private var hiByte = 0; private var tileData = 0L
    private var spriteCount = 0
    private val spPat = IntArray(8); private val spX = IntArray(8); private val spPri = IntArray(8); private val spIdx = IntArray(8)
    // $2000
    private var ntSel = 0; private var inc32 = false; private var spTable = 0; private var bgTable = 0; private var tall = false
    // $2001
    private var gray = false; private var leftBg = false; private var leftSp = false; private var showBg = false; private var showSp = false
    // $2002
    private var sp0 = false; private var overflow = false
    private var oamAddr = 0; private var buffered = 0

    fun reset() { dot = 340; scanline = 240; frame = 0; writeControl(0); writeMask(0); oamAddr = 0 }

    // ---- CPU side ----
    fun readRegister(a: Int): Int = when (a) {
        0x2002 -> { var r = latch and 0x1F; if (overflow) r = r or 0x20; if (sp0) r = r or 0x40; if (nmiOccurred) r = r or 0x80; nmiOccurred = false; nmiChange(); w = 0; r }
        0x2004 -> oam[oamAddr]
        0x2007 -> {
            var value = read(v)
            if ((v and 0x3FFF) < 0x3F00) { val b = buffered; buffered = value; value = b } else buffered = read(v - 0x1000)
            v = (v + if (inc32) 32 else 1) and 0x7FFF; nes.mapper.a12(v and 0x3FFF, clock); value
        }
        else -> latch
    }
    fun writeRegister(a: Int, value: Int) {
        latch = value
        when (a) {
            0x2000 -> writeControl(value)
            0x2001 -> writeMask(value)
            0x2003 -> oamAddr = value
            0x2004 -> { oam[oamAddr] = value; oamAddr = (oamAddr + 1) and 0xFF }
            0x2005 -> if (w == 0) { t = (t and 0xFFE0) or (value shr 3); fx = value and 7; w = 1 } else { t = (t and 0x8FFF) or ((value and 7) shl 12); t = (t and 0xFC1F) or ((value and 0xF8) shl 2); w = 0 }
            0x2006 -> if (w == 0) { t = (t and 0x80FF) or ((value and 0x3F) shl 8); w = 1 } else { t = (t and 0xFF00) or value; v = t; w = 0; nes.mapper.a12(v and 0x3FFF, clock) }
            0x2007 -> { write(v, value); v = (v + if (inc32) 32 else 1) and 0x7FFF; nes.mapper.a12(v and 0x3FFF, clock) }
        }
    }
    fun dma(page: IntArray) { for (k in 0 until 256) { oam[oamAddr] = page[k]; oamAddr = (oamAddr + 1) and 0xFF } }

    private fun writeControl(value: Int) {
        ntSel = value and 3; inc32 = value and 4 != 0; spTable = (value shr 3) and 1; bgTable = (value shr 4) and 1; tall = value and 0x20 != 0
        nmiOutput = value and 0x80 != 0; nmiChange()
        t = (t and 0xF3FF) or ((value and 3) shl 10)
    }
    private fun writeMask(value: Int) { gray = value and 1 != 0; leftBg = value and 2 != 0; leftSp = value and 4 != 0; showBg = value and 8 != 0; showSp = value and 16 != 0 }
    private fun nmiChange() { val nmi = nmiOutput && nmiOccurred; if (nmi && !nmiPrevious) nmiDelay = 15; nmiPrevious = nmi }

    // ---- PPU memory ----
    private fun ntIndex(a: Int): Int {
        val addr = (a - 0x2000) and 0x0FFF; val table = addr / 0x400; val off = addr and 0x3FF
        return MIRRORS[nes.cart.mirror][table] * 0x400 + off
    }
    private fun palIndex(a: Int): Int { var p = a and 0x1F; if (p >= 16 && p % 4 == 0) p -= 16; return p }
    fun read(addr: Int): Int { val a = addr and 0x3FFF; return when { a < 0x2000 -> { nes.mapper.a12(a, clock); nes.mapper.chrRead(a) }; a < 0x3F00 -> nt[ntIndex(a)]; else -> pal[palIndex(a)] } }
    private fun write(addr: Int, value: Int) { val a = addr and 0x3FFF; when { a < 0x2000 -> { nes.mapper.a12(a, clock); nes.mapper.chrWrite(a, value) }; a < 0x3F00 -> nt[ntIndex(a)] = value; else -> pal[palIndex(a)] = value } }

    // ---- Rendering ----
    private fun incX() { if (v and 0x001F == 31) { v = v and 0xFFE0; v = v xor 0x0400 } else v++ }
    private fun incY() {
        if (v and 0x7000 != 0x7000) v += 0x1000
        else { v = v and 0x8FFF; var y = (v and 0x03E0) shr 5; if (y == 29) { y = 0; v = v xor 0x0800 } else if (y == 31) y = 0 else y++; v = (v and 0xFC1F) or (y shl 5) }
    }
    private fun copyX() { v = (v and 0xFBE0) or (t and 0x041F) }
    private fun copyY() { v = (v and 0x841F) or (t and 0x7BE0) }

    private fun storeTile() {
        var data = 0L
        for (k in 0 until 8) {
            val p1 = (loByte and 0x80) shr 7; val p2 = (hiByte and 0x80) shr 6
            loByte = (loByte shl 1) and 0xFF; hiByte = (hiByte shl 1) and 0xFF
            data = (data shl 4) or (atByte or p1 or p2).toLong()
        }
        tileData = tileData or data
    }
    private fun bgPixel(): Int { if (!showBg) return 0; val data = ((tileData ushr 32).toInt()) ushr ((7 - fx) * 4); return data and 0x0F }
    private var spHitIndex = 0
    private fun spPixel(): Int {
        if (!showSp) return 0
        for (k in 0 until spriteCount) {
            var off = (dot - 1) - spX[k]; if (off < 0 || off > 7) continue
            off = 7 - off
            val color = (spPat[k] ushr (off * 4)) and 0x0F
            if (color % 4 == 0) continue
            spHitIndex = k; return color
        }
        return 0
    }
    private fun renderPixel() {
        val x = dot - 1; val y = scanline
        var bg = bgPixel(); var sp = spPixel(); val k = spHitIndex
        if (x < 8 && !leftBg) bg = 0
        if (x < 8 && !leftSp) sp = 0
        val b = bg % 4 != 0; val s = sp % 4 != 0
        val color = when {
            !b && !s -> 0
            !b && s -> sp or 0x10
            b && !s -> bg
            else -> { if (spIdx[k] == 0 && x < 255) sp0 = true; if (spPri[k] == 0) sp or 0x10 else bg }
        }
        var c = pal[palIndex(color)] and 0x3F
        if (gray) c = c and 0x30
        back[y * 256 + x] = PALETTE[c]
    }

    private fun spritePattern(i: Int, row0: Int): Int {
        var tile = oam[i * 4 + 1]; val attr = oam[i * 4 + 2]; var row = row0
        val address = if (!tall) { if (attr and 0x80 != 0) row = 7 - row; 0x1000 * spTable + tile * 16 + row }
        else { if (attr and 0x80 != 0) row = 15 - row; val table = tile and 1; tile = tile and 0xFE; if (row > 7) { tile++; row -= 8 }; 0x1000 * table + tile * 16 + row }
        val a = (attr and 3) shl 2
        var lo = read(address); var hi = read(address + 8); var data = 0
        for (k in 0 until 8) {
            val p1: Int; val p2: Int
            if (attr and 0x40 != 0) { p1 = lo and 1; p2 = (hi and 1) shl 1; lo = lo shr 1; hi = hi shr 1 }
            else { p1 = (lo and 0x80) shr 7; p2 = (hi and 0x80) shr 6; lo = (lo shl 1) and 0xFF; hi = (hi shl 1) and 0xFF }
            data = (data shl 4) or (a or p1 or p2)
        }
        return data
    }
    /** The real chip always fetches 8 sprites' patterns; empty slots fetch tile $FF. Boards that watch A12 rely on it. */
    private fun dummyFetch(from: Int) { for (k in from until 8) { val a = if (tall) 0x1000 + 0xFE * 16 else 0x1000 * spTable + 0xFF * 16; read(a); read(a + 8) } }
    private fun evaluateSprites() {
        val h = if (tall) 16 else 8; var count = 0
        for (i in 0 until 64) {
            val y = oam[i * 4]; val a = oam[i * 4 + 2]; val x = oam[i * 4 + 3]
            val row = scanline - y
            if (row < 0 || row >= h) continue
            if (count < 8) { spPat[count] = spritePattern(i, row); spX[count] = x; spPri[count] = (a shr 5) and 1; spIdx[count] = i }
            count++
        }
        if (count > 8) { count = 8; overflow = true }
        dummyFetch(count)
        spriteCount = count
    }

    /** One dot. */
    fun step() {
        clock++
        if (nmiDelay > 0) { nmiDelay--; if (nmiDelay == 0 && nmiOutput && nmiOccurred) nes.cpu.triggerNmi() }
        val rendering = showBg || showSp
        if (rendering && odd && scanline == 261 && dot == 339) { dot = 0; scanline = 0; frame++; odd = !odd }
        else {
            dot++
            if (dot > 340) { dot = 0; scanline++; if (scanline > 261) { scanline = 0; frame++; odd = !odd } }
        }
        val pre = scanline == 261; val visible = scanline < 240; val renderLine = pre || visible
        val preFetch = dot in 321..336; val visibleDot = dot in 1..256; val fetch = preFetch || visibleDot
        if (rendering) {
            if (visible && visibleDot) renderPixel()
            if (renderLine && fetch) {
                tileData = tileData shl 4
                when (dot % 8) {
                    1 -> ntByte = read(0x2000 or (v and 0x0FFF))
                    3 -> { val a = 0x23C0 or (v and 0x0C00) or ((v shr 4) and 0x38) or ((v shr 2) and 0x07); val sh = ((v shr 4) and 4) or (v and 2); atByte = ((read(a) shr sh) and 3) shl 2 }
                    5 -> loByte = read(0x1000 * bgTable + ntByte * 16 + ((v shr 12) and 7))
                    7 -> hiByte = read(0x1000 * bgTable + ntByte * 16 + ((v shr 12) and 7) + 8)
                    0 -> storeTile()
                }
            }
            if (pre && dot in 280..304) copyY()
            if (renderLine) {
                if (fetch && dot % 8 == 0) incX()
                if (dot == 256) incY()
                if (dot == 257) copyX()
            }
            if (dot == 257) { if (visible) evaluateSprites() else { spriteCount = 0; if (pre) dummyFetch(0) } }
        }
        if (scanline == 241 && dot == 1) { val tmp = front; front = back; back = tmp; nmiOccurred = true; nmiChange() }
        if (pre && dot == 1) { nmiOccurred = false; nmiChange(); sp0 = false; overflow = false }
    }

    fun save(o: DataOutputStream) {
        intArrayOf(dot, scanline, v, t, fx, w, latch, ntByte, atByte, loByte, hiByte, spriteCount, ntSel, oamAddr, buffered, nmiDelay).forEach { o.writeInt(it) }
        o.writeLong(frame); o.writeLong(tileData)
        booleanArrayOf(odd, nmiOccurred, nmiOutput, nmiPrevious, inc32, tall, gray, leftBg, leftSp, showBg, showSp, sp0, overflow).forEach { o.writeBoolean(it) }
        o.writeInt(spTable); o.writeInt(bgTable)
        pal.forEach { o.writeByte(it) }; nt.forEach { o.writeByte(it) }; oam.forEach { o.writeByte(it) }
    }
    fun load(i: DataInputStream) {
        dot = i.readInt(); scanline = i.readInt(); v = i.readInt(); t = i.readInt(); fx = i.readInt(); w = i.readInt(); latch = i.readInt()
        ntByte = i.readInt(); atByte = i.readInt(); loByte = i.readInt(); hiByte = i.readInt(); spriteCount = i.readInt(); ntSel = i.readInt(); oamAddr = i.readInt(); buffered = i.readInt(); nmiDelay = i.readInt()
        frame = i.readLong(); tileData = i.readLong()
        odd = i.readBoolean(); nmiOccurred = i.readBoolean(); nmiOutput = i.readBoolean(); nmiPrevious = i.readBoolean(); inc32 = i.readBoolean(); tall = i.readBoolean()
        gray = i.readBoolean(); leftBg = i.readBoolean(); leftSp = i.readBoolean(); showBg = i.readBoolean(); showSp = i.readBoolean(); sp0 = i.readBoolean(); overflow = i.readBoolean()
        spTable = i.readInt(); bgTable = i.readInt()
        for (k in pal.indices) pal[k] = i.readUnsignedByte(); for (k in nt.indices) nt[k] = i.readUnsignedByte(); for (k in oam.indices) oam[k] = i.readUnsignedByte()
        spriteCount = 0
    }

    companion object {
        private val MIRRORS = arrayOf(intArrayOf(0, 0, 1, 1), intArrayOf(0, 1, 0, 1), intArrayOf(0, 0, 0, 0), intArrayOf(1, 1, 1, 1), intArrayOf(0, 1, 2, 3))
        val PALETTE = intArrayOf(
            0x666666, 0x002A88, 0x1412A7, 0x3B00A4, 0x5C007E, 0x6E0040, 0x6C0600, 0x561D00, 0x333500, 0x0B4800, 0x005200, 0x004F08, 0x00404D, 0x000000, 0x000000, 0x000000,
            0xADADAD, 0x155FD9, 0x4240FF, 0x7527FE, 0xA01ACC, 0xB71E7B, 0xB53120, 0x994E00, 0x6B6D00, 0x388700, 0x0C9300, 0x008F32, 0x007C8D, 0x000000, 0x000000, 0x000000,
            0xFFFEFF, 0x64B0FF, 0x9290FF, 0xC676FF, 0xF36AFF, 0xFE6ECC, 0xFE8170, 0xEA9E22, 0xBCBE00, 0x88D800, 0x5CE430, 0x45E082, 0x48CDDE, 0x4F4F4F, 0x000000, 0x000000,
            0xFFFEFF, 0xC0DFFF, 0xD3D2FF, 0xE8C8FF, 0xFBC2FF, 0xFEC4EA, 0xFECCC5, 0xF7D8A5, 0xE4E594, 0xCFEF96, 0xBDF4AB, 0xB3F3CC, 0xB5EBF2, 0xB8B8B8, 0x000000, 0x000000
        ).map { it or 0xFF000000.toInt() }.toIntArray()
    }
}
