package me.khanamir.lifeos.gb

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * The Game Boy's Sharp LR35902 CPU: every official instruction with its cycle count, interrupts, HALT (and
 * the HALT bug), STOP (used for the Color's speed switch) and EI's one-instruction delay.
 * [step] runs one instruction (or one interrupt dispatch) and returns the T-cycles it took.
 */
class GbCpu(private val gb: Gb) {
    var a = 0; var f = 0; var b = 0; var c = 0; var d = 0; var e = 0; var h = 0; var l = 0
    var sp = 0xFFFE; var pc = 0x100
    var ime = false; private var eiDelay = 0
    var halted = false; private var haltBug = false
    var stopped = false

    private fun rd(addr: Int) = gb.read(addr and 0xFFFF)
    private fun wr(addr: Int, v: Int) = gb.write(addr and 0xFFFF, v and 0xFF)
    private fun fetch(): Int { val v = rd(pc); if (haltBug) haltBug = false else pc = (pc + 1) and 0xFFFF; return v }
    private fun fetch16(): Int { val lo = fetch(); return lo or (fetch() shl 8) }
    private fun push(v: Int) { sp = (sp - 1) and 0xFFFF; wr(sp, v shr 8); sp = (sp - 1) and 0xFFFF; wr(sp, v) }
    private fun pop(): Int { val lo = rd(sp); sp = (sp + 1) and 0xFFFF; val hi = rd(sp); sp = (sp + 1) and 0xFFFF; return lo or (hi shl 8) }

    private var bc get() = (b shl 8) or c; set(v) { b = (v shr 8) and 0xFF; c = v and 0xFF }
    private var de get() = (d shl 8) or e; set(v) { d = (v shr 8) and 0xFF; e = v and 0xFF }
    private var hl get() = (h shl 8) or l; set(v) { h = (v shr 8) and 0xFF; l = v and 0xFF }
    private var af get() = (a shl 8) or f; set(v) { a = (v shr 8) and 0xFF; f = v and 0xF0 }

    private val zf get() = f and 0x80 != 0
    private val cf get() = f and 0x10 != 0
    private fun flags(z: Boolean, n: Boolean, hh: Boolean, cc: Boolean) {
        f = (if (z) 0x80 else 0) or (if (n) 0x40 else 0) or (if (hh) 0x20 else 0) or (if (cc) 0x10 else 0)
    }

    private fun r8(i: Int): Int = when (i) { 0 -> b; 1 -> c; 2 -> d; 3 -> e; 4 -> h; 5 -> l; 6 -> rd(hl); else -> a }
    private fun w8(i: Int, v: Int) { val x = v and 0xFF; when (i) { 0 -> b = x; 1 -> c = x; 2 -> d = x; 3 -> e = x; 4 -> h = x; 5 -> l = x; 6 -> wr(hl, x); else -> a = x } }
    private fun rr(i: Int): Int = when (i) { 0 -> bc; 1 -> de; 2 -> hl; else -> sp }
    private fun wrr(i: Int, v: Int) { val x = v and 0xFFFF; when (i) { 0 -> bc = x; 1 -> de = x; 2 -> hl = x; else -> sp = x } }
    private fun cond(i: Int) = when (i) { 0 -> !zf; 1 -> zf; 2 -> !cf; else -> cf }

    private fun alu(op: Int, v: Int) {
        when (op) {
            0 -> { val r = a + v; flags(r and 0xFF == 0, false, (a and 0xF) + (v and 0xF) > 0xF, r > 0xFF); a = r and 0xFF }
            1 -> { val cy = if (cf) 1 else 0; val r = a + v + cy; flags(r and 0xFF == 0, false, (a and 0xF) + (v and 0xF) + cy > 0xF, r > 0xFF); a = r and 0xFF }
            2 -> { val r = a - v; flags(r and 0xFF == 0, true, (a and 0xF) < (v and 0xF), r < 0); a = r and 0xFF }
            3 -> { val cy = if (cf) 1 else 0; val r = a - v - cy; flags(r and 0xFF == 0, true, (a and 0xF) - (v and 0xF) - cy < 0, r < 0); a = r and 0xFF }
            4 -> { a = a and v; flags(a == 0, false, true, false) }
            5 -> { a = (a xor v) and 0xFF; flags(a == 0, false, false, false) }
            6 -> { a = (a or v) and 0xFF; flags(a == 0, false, false, false) }
            else -> { val r = a - v; flags(r and 0xFF == 0, true, (a and 0xF) < (v and 0xF), r < 0) }
        }
    }

    /** Signed 8-bit offset added to SP (ADD SP,e and LD HL,SP+e): flags come from the low byte. */
    private fun spPlus(): Int {
        val o = fetch(); val s = o.toByte().toInt(); val r = (sp + s) and 0xFFFF
        flags(false, false, (sp and 0xF) + (o and 0xF) > 0xF, (sp and 0xFF) + o > 0xFF)
        return r
    }

    fun step(): Int {
        // Interrupts
        val pending = gb.ie and gb.iflag and 0x1F
        if (pending != 0) {
            if (halted) halted = false
            if (ime) {
                ime = false
                val bit = Integer.numberOfTrailingZeros(pending)
                gb.iflag = gb.iflag and (1 shl bit).inv()
                push(pc); pc = 0x40 + bit * 8
                return 20
            }
        }
        if (halted || stopped) return 4
        if (eiDelay > 0 && --eiDelay == 0) ime = true
        val op = fetch()
        return exec(op)
    }

    private fun exec(op: Int): Int {
        when (op) {
            0x00 -> return 4
            0x01, 0x11, 0x21, 0x31 -> { wrr(op shr 4, fetch16()); return 12 }
            0x02 -> { wr(bc, a); return 8 }
            0x12 -> { wr(de, a); return 8 }
            0x22 -> { wr(hl, a); hl = (hl + 1) and 0xFFFF; return 8 }
            0x32 -> { wr(hl, a); hl = (hl - 1) and 0xFFFF; return 8 }
            0x0A -> { a = rd(bc); return 8 }
            0x1A -> { a = rd(de); return 8 }
            0x2A -> { a = rd(hl); hl = (hl + 1) and 0xFFFF; return 8 }
            0x3A -> { a = rd(hl); hl = (hl - 1) and 0xFFFF; return 8 }
            0x03, 0x13, 0x23, 0x33 -> { val i = op shr 4; wrr(i, rr(i) + 1); return 8 }
            0x0B, 0x1B, 0x2B, 0x3B -> { val i = op shr 4; wrr(i, rr(i) - 1); return 8 }
            0x04, 0x0C, 0x14, 0x1C, 0x24, 0x2C, 0x34, 0x3C -> {
                val i = op shr 3; val v = r8(i); val r = (v + 1) and 0xFF; w8(i, r)
                f = (f and 0x10) or (if (r == 0) 0x80 else 0) or (if (v and 0xF == 0xF) 0x20 else 0)
                return if (i == 6) 12 else 4
            }
            0x05, 0x0D, 0x15, 0x1D, 0x25, 0x2D, 0x35, 0x3D -> {
                val i = op shr 3; val v = r8(i); val r = (v - 1) and 0xFF; w8(i, r)
                f = (f and 0x10) or 0x40 or (if (r == 0) 0x80 else 0) or (if (v and 0xF == 0) 0x20 else 0)
                return if (i == 6) 12 else 4
            }
            0x06, 0x0E, 0x16, 0x1E, 0x26, 0x2E, 0x36, 0x3E -> { val i = op shr 3; w8(i, fetch()); return if (i == 6) 12 else 8 }
            0x07 -> { val cy = a shr 7; a = ((a shl 1) or cy) and 0xFF; flags(false, false, false, cy == 1); return 4 }
            0x0F -> { val cy = a and 1; a = (a shr 1) or (cy shl 7); flags(false, false, false, cy == 1); return 4 }
            0x17 -> { val cy = a shr 7; a = ((a shl 1) or (if (cf) 1 else 0)) and 0xFF; flags(false, false, false, cy == 1); return 4 }
            0x1F -> { val cy = a and 1; a = (a shr 1) or (if (cf) 0x80 else 0); flags(false, false, false, cy == 1); return 4 }
            0x08 -> { val ad = fetch16(); wr(ad, sp); wr(ad + 1, sp shr 8); return 20 }
            0x09, 0x19, 0x29, 0x39 -> {
                val v = rr(op shr 4); val r = hl + v
                f = (f and 0x80) or (if ((hl and 0xFFF) + (v and 0xFFF) > 0xFFF) 0x20 else 0) or (if (r > 0xFFFF) 0x10 else 0)
                hl = r and 0xFFFF; return 8
            }
            0x10 -> { fetch(); if (gb.stopSwitch()) return 4; stopped = true; return 4 }
            0x18 -> { val o = fetch().toByte().toInt(); pc = (pc + o) and 0xFFFF; return 12 }
            0x20, 0x28, 0x30, 0x38 -> { val o = fetch().toByte().toInt(); if (cond((op shr 3) and 3)) { pc = (pc + o) and 0xFFFF; return 12 }; return 8 }
            0x27 -> {
                var v = a; var cy = cf
                if (f and 0x40 == 0) {
                    if (cy || v > 0x99) { v += 0x60; cy = true }
                    if (f and 0x20 != 0 || (v and 0xF) > 9) v += 0x06
                } else {
                    if (cy) v -= 0x60
                    if (f and 0x20 != 0) v -= 0x06
                }
                a = v and 0xFF
                f = (f and 0x40) or (if (a == 0) 0x80 else 0) or (if (cy) 0x10 else 0)
                return 4
            }
            0x2F -> { a = a.inv() and 0xFF; f = f or 0x60; return 4 }
            0x37 -> { f = (f and 0x80) or 0x10; return 4 }
            0x3F -> { f = (f and 0x80) or (if (cf) 0 else 0x10); return 4 }
            0x76 -> {
                // HALT with interrupts off and one already pending doesn't halt; the next byte is read twice.
                if (!ime && gb.ie and gb.iflag and 0x1F != 0) haltBug = true else halted = true
                return 4
            }
            in 0x40..0x7F -> { val dst = (op shr 3) and 7; val src = op and 7; w8(dst, r8(src)); return if (dst == 6 || src == 6) 8 else 4 }
            in 0x80..0xBF -> { val src = op and 7; alu((op shr 3) and 7, r8(src)); return if (src == 6) 8 else 4 }
            0xC0, 0xC8, 0xD0, 0xD8 -> { if (cond((op shr 3) and 3)) { pc = pop(); return 20 }; return 8 }
            0xC9 -> { pc = pop(); return 16 }
            0xD9 -> { pc = pop(); ime = true; return 16 }
            0xC1 -> { bc = pop(); return 12 }
            0xD1 -> { de = pop(); return 12 }
            0xE1 -> { hl = pop(); return 12 }
            0xF1 -> { af = pop(); return 12 }
            0xC5 -> { push(bc); return 16 }
            0xD5 -> { push(de); return 16 }
            0xE5 -> { push(hl); return 16 }
            0xF5 -> { push(af); return 16 }
            0xC2, 0xCA, 0xD2, 0xDA -> { val ad = fetch16(); if (cond((op shr 3) and 3)) { pc = ad; return 16 }; return 12 }
            0xC3 -> { pc = fetch16(); return 16 }
            0xE9 -> { pc = hl; return 4 }
            0xC4, 0xCC, 0xD4, 0xDC -> { val ad = fetch16(); if (cond((op shr 3) and 3)) { push(pc); pc = ad; return 24 }; return 12 }
            0xCD -> { val ad = fetch16(); push(pc); pc = ad; return 24 }
            0xC6, 0xCE, 0xD6, 0xDE, 0xE6, 0xEE, 0xF6, 0xFE -> { alu((op shr 3) and 7, fetch()); return 8 }
            0xC7, 0xCF, 0xD7, 0xDF, 0xE7, 0xEF, 0xF7, 0xFF -> { push(pc); pc = op and 0x38; return 16 }
            0xCB -> return cb(fetch())
            0xE0 -> { wr(0xFF00 + fetch(), a); return 12 }
            0xF0 -> { a = rd(0xFF00 + fetch()); return 12 }
            0xE2 -> { wr(0xFF00 + c, a); return 8 }
            0xF2 -> { a = rd(0xFF00 + c); return 8 }
            0xE8 -> { sp = spPlus(); return 16 }
            0xF8 -> { hl = spPlus(); return 12 }
            0xF9 -> { sp = hl; return 8 }
            0xEA -> { wr(fetch16(), a); return 16 }
            0xFA -> { a = rd(fetch16()); return 16 }
            0xF3 -> { ime = false; eiDelay = 0; return 4 }
            0xFB -> { if (!ime && eiDelay == 0) eiDelay = 2; return 4 }
            else -> return 4   // D3 DB DD E3 E4 EB EC ED F4 FC FD: no such instruction (a real console locks up)
        }
    }

    private fun cb(op: Int): Int {
        val z = op and 7; val y = (op shr 3) and 7
        val v = r8(z)
        val hlCost = z == 6
        when (op shr 6) {
            0 -> {
                val r: Int; val cy: Boolean
                when (y) {
                    0 -> { cy = v and 0x80 != 0; r = ((v shl 1) or (v shr 7)) and 0xFF }
                    1 -> { cy = v and 1 != 0; r = (v shr 1) or ((v and 1) shl 7) }
                    2 -> { cy = v and 0x80 != 0; r = ((v shl 1) or (if (cf) 1 else 0)) and 0xFF }
                    3 -> { cy = v and 1 != 0; r = (v shr 1) or (if (cf) 0x80 else 0) }
                    4 -> { cy = v and 0x80 != 0; r = (v shl 1) and 0xFF }
                    5 -> { cy = v and 1 != 0; r = (v shr 1) or (v and 0x80) }
                    6 -> { cy = false; r = ((v and 0xF) shl 4) or (v shr 4) }
                    else -> { cy = v and 1 != 0; r = v shr 1 }
                }
                w8(z, r); flags(r == 0, false, false, cy)
                return if (hlCost) 16 else 8
            }
            1 -> { f = (f and 0x10) or 0x20 or (if (v and (1 shl y) == 0) 0x80 else 0); return if (hlCost) 12 else 8 }
            2 -> { w8(z, v and (1 shl y).inv()); return if (hlCost) 16 else 8 }
            else -> { w8(z, v or (1 shl y)); return if (hlCost) 16 else 8 }
        }
    }

    fun save(o: DataOutputStream) {
        for (v in intArrayOf(a, f, b, c, d, e, h, l, sp, pc, eiDelay)) o.writeInt(v)
        o.writeBoolean(ime); o.writeBoolean(halted); o.writeBoolean(haltBug); o.writeBoolean(stopped)
    }
    fun load(i: DataInputStream) {
        a = i.readInt(); f = i.readInt(); b = i.readInt(); c = i.readInt(); d = i.readInt(); e = i.readInt(); h = i.readInt(); l = i.readInt()
        sp = i.readInt(); pc = i.readInt(); eiDelay = i.readInt()
        ime = i.readBoolean(); halted = i.readBoolean(); haltBug = i.readBoolean(); stopped = i.readBoolean()
    }
}
