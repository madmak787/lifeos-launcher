package me.khanamir.lifeos.gb

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * The picture: a line at a time, drawn when the line's pixel transfer starts. Background, window and up to
 * ten sprites a line, with the original's shades or the Color's palettes, attribute maps and VRAM banks.
 * LCD timing (modes 2, 3, 0 and V-blank) drives the V-blank and STAT interrupts and H-blank DMA.
 */
class GbPpu(private val gb: Gb) {
    val screen = IntArray(160 * 144)
    val vram = ByteArray(0x4000)
    val oam = ByteArray(160)
    var lcdc = 0x91; var stat = 0; var scy = 0; var scx = 0; var ly = 0; var lyc = 0
    var bgp = 0xFC; var obp0 = 0xFF; var obp1 = 0xFF; var wy = 0; var wx = 0
    var vbk = 0
    val bgPal = ByteArray(64); val objPal = ByteArray(64)
    var bcps = 0; var ocps = 0
    var mode = 2; private var dot = 0
    /** Counts finished frames; the console runs until it changes. */
    var frame = 0L
    private var winLine = 0
    private var statLine = false
    /** Shades for original Game Boy games, lightest first. */
    var shades = intArrayOf(0xFFE0F8D0.toInt(), 0xFF88C070.toInt(), 0xFF346856.toInt(), 0xFF081820.toInt())

    private val bgCi = IntArray(160)
    private val bgPri = BooleanArray(160)

    init { for (i in 0 until 64) { bgPal[i] = 0xFF.toByte(); objPal[i] = 0xFF.toByte() } }

    val lcdOn get() = lcdc and 0x80 != 0

    fun tick(cycles: Int) {
        if (!lcdOn) return
        dot += cycles
        while (true) {
            when (mode) {
                2 -> if (dot >= 80) { mode = 3; renderLine(); updateStat() } else return
                3 -> if (dot >= 252) { mode = 0; updateStat(); gb.hblank() } else return
                0 -> if (dot >= 456) {
                    dot -= 456; ly++
                    if (ly == 144) { mode = 1; gb.irq(0); frame++ } else mode = 2
                    updateStat()
                } else return
                else -> if (dot >= 456) {
                    dot -= 456; ly++
                    if (ly > 153) { ly = 0; winLine = 0; mode = 2 }
                    updateStat()
                } else return
            }
        }
    }

    private fun updateStat() {
        val coinc = ly == lyc
        val line = (stat and 0x40 != 0 && coinc) || (stat and 0x08 != 0 && mode == 0) ||
            (stat and 0x10 != 0 && mode == 1) || (stat and 0x20 != 0 && mode == 2)
        if (line && !statLine) gb.irq(1)
        statLine = line
    }

    fun readStat(): Int = 0x80 or (stat and 0x78) or (if (ly == lyc) 4 else 0) or (if (lcdOn) mode else 0)
    fun writeStat(v: Int) { stat = v and 0x78; if (lcdOn) updateStat() }
    fun writeLyc(v: Int) { lyc = v; if (lcdOn) updateStat() }
    fun writeLcdc(v: Int) {
        val was = lcdOn; lcdc = v
        if (was && !lcdOn) { ly = 0; dot = 0; mode = 0; statLine = false; java.util.Arrays.fill(screen, if (gb.cgb) -1 else shades[0]); frame++ }
        else if (!was && lcdOn) { ly = 0; dot = 0; mode = 2; winLine = 0; updateStat() }
    }

    // Real hardware locks VRAM and OAM while it draws; mode lengths here are fixed rather than exact, so
    // locking would drop writes games time to land just after. Access is always allowed instead.
    fun readVram(a: Int): Int = vram[vbk * 0x2000 + (a - 0x8000)].toInt() and 0xFF
    fun writeVram(a: Int, v: Int) { vram[vbk * 0x2000 + (a - 0x8000)] = v.toByte() }
    fun readOam(a: Int): Int = oam[a - 0xFE00].toInt() and 0xFF
    fun writeOam(a: Int, v: Int) { oam[a - 0xFE00] = v.toByte() }

    fun readPal(obj: Boolean): Int = if (obj) objPal[ocps and 0x3F].toInt() and 0xFF else bgPal[bcps and 0x3F].toInt() and 0xFF
    fun writePal(obj: Boolean, v: Int) {
        if (obj) { objPal[ocps and 0x3F] = v.toByte(); if (ocps and 0x80 != 0) ocps = 0x80 or ((ocps + 1) and 0x3F) }
        else { bgPal[bcps and 0x3F] = v.toByte(); if (bcps and 0x80 != 0) bcps = 0x80 or ((bcps + 1) and 0x3F) }
    }

    private fun cgbColor(pal: ByteArray, p: Int, ci: Int): Int {
        val i = p * 8 + ci * 2
        return RGB555[(pal[i].toInt() and 0xFF) or ((pal[i + 1].toInt() and 0x7F) shl 8)]
    }

    private fun vb(a: Int) = vram[a].toInt() and 0xFF

    private fun renderLine() {
        val y = ly; val row = y * 160
        val cgb = gb.cgb
        val bgOn = cgb || lcdc and 0x01 != 0
        if (bgOn) {
            val winOn = lcdc and 0x20 != 0 && wy <= y && wx <= 166
            val wxs = wx - 7
            var usedWin = false
            for (x in 0 until 160) {
                val inWin = winOn && x >= wxs
                val map: Int; val tx: Int; val ty: Int
                if (inWin) { usedWin = true; map = if (lcdc and 0x40 != 0) 0x1C00 else 0x1800; tx = x - wxs; ty = winLine }
                else { map = if (lcdc and 0x08 != 0) 0x1C00 else 0x1800; tx = (x + scx) and 0xFF; ty = (y + scy) and 0xFF }
                val mi = map + (ty shr 3) * 32 + (tx shr 3)
                val idx = vb(mi)
                val attr = if (cgb) vb(0x2000 + mi) else 0
                val base = if (lcdc and 0x10 != 0) idx * 16 else 0x1000 + idx.toByte() * 16
                val bank = if (attr and 0x08 != 0) 0x2000 else 0
                var line = ty and 7; if (attr and 0x40 != 0) line = 7 - line
                val lo = vb(bank + base + line * 2); val hi = vb(bank + base + line * 2 + 1)
                var bit = tx and 7; if (attr and 0x20 != 0) bit = 7 - bit
                val sh = 7 - bit
                val ci = (((hi shr sh) and 1) shl 1) or ((lo shr sh) and 1)
                bgCi[x] = ci; bgPri[x] = attr and 0x80 != 0
                screen[row + x] = if (cgb) cgbColor(bgPal, attr and 7, ci) else shades[(bgp shr (ci * 2)) and 3]
            }
            if (usedWin) winLine++
        } else {
            for (x in 0 until 160) { bgCi[x] = 0; bgPri[x] = false; screen[row + x] = shades[0] }
        }
        if (lcdc and 0x02 == 0) return
        // Sprites on this line: the first ten in OAM order.
        val h = if (lcdc and 0x04 != 0) 16 else 8
        val found = IntArray(10); var n = 0
        var i = 0
        while (i < 40 && n < 10) { val sy = (oam[i * 4].toInt() and 0xFF) - 16; if (y >= sy && y < sy + h) found[n++] = i; i++ }
        // Who wins where they overlap: the Color goes by OAM order, the original by X, then OAM order.
        // Drawn lowest priority first, so the winner is drawn last.
        val order = found.copyOf(n).toTypedArray()
        if (!cgb) order.sortWith(compareBy<Int> { oam[it * 4 + 1].toInt() and 0xFF }.thenBy { it })
        val master = !cgb || lcdc and 0x01 != 0
        for (k in n - 1 downTo 0) {
            val s = order[k]
            val sy = (oam[s * 4].toInt() and 0xFF) - 16; val sx = (oam[s * 4 + 1].toInt() and 0xFF) - 8
            var tile = oam[s * 4 + 2].toInt() and 0xFF; val attr = oam[s * 4 + 3].toInt() and 0xFF
            if (h == 16) tile = tile and 0xFE
            var line = y - sy; if (attr and 0x40 != 0) line = h - 1 - line
            val bank = if (cgb && attr and 0x08 != 0) 0x2000 else 0
            val a = bank + tile * 16 + line * 2
            val lo = vb(a); val hi = vb(a + 1)
            for (px in 0 until 8) {
                val x = sx + px; if (x < 0 || x >= 160) continue
                val sh = if (attr and 0x20 != 0) px else 7 - px
                val ci = (((hi shr sh) and 1) shl 1) or ((lo shr sh) and 1)
                if (ci == 0) continue
                if (master && bgCi[x] != 0 && (attr and 0x80 != 0 || (cgb && bgPri[x]))) continue
                screen[row + x] = if (cgb) cgbColor(objPal, attr and 7, ci) else shades[((if (attr and 0x10 != 0) obp1 else obp0) shr (ci * 2)) and 3]
            }
        }
    }

    fun save(o: DataOutputStream) {
        o.write(vram); o.write(oam); o.write(bgPal); o.write(objPal)
        for (v in intArrayOf(lcdc, stat, scy, scx, ly, lyc, bgp, obp0, obp1, wy, wx, vbk, bcps, ocps, mode, dot, winLine)) o.writeInt(v)
        o.writeBoolean(statLine)
    }
    fun load(i: DataInputStream) {
        i.readFully(vram); i.readFully(oam); i.readFully(bgPal); i.readFully(objPal)
        lcdc = i.readInt(); stat = i.readInt(); scy = i.readInt(); scx = i.readInt(); ly = i.readInt(); lyc = i.readInt()
        bgp = i.readInt(); obp0 = i.readInt(); obp1 = i.readInt(); wy = i.readInt(); wx = i.readInt(); vbk = i.readInt()
        bcps = i.readInt(); ocps = i.readInt(); mode = i.readInt(); dot = i.readInt(); winLine = i.readInt(); statLine = i.readBoolean()
    }

    companion object {
        /** Color palette entries to screen colours, softened the way the Color's screen shows them. */
        val RGB555 = IntArray(32768) { c ->
            val r = c and 31; val g = (c shr 5) and 31; val b = (c shr 10) and 31
            val rr = (r * 26 + g * 4 + b * 2).coerceAtMost(960); val gg = (g * 24 + b * 8).coerceAtMost(960); val bb = (r * 6 + g * 4 + b * 22).coerceAtMost(960)
            (0xFF shl 24) or ((rr * 255 / 960) shl 16) or ((gg * 255 / 960) shl 8) or (bb * 255 / 960)
        }
    }
}
