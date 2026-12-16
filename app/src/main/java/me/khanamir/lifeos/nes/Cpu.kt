package me.khanamir.lifeos.nes

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * The NES's 6502 (Ricoh 2A03, no decimal mode). Instruction-stepped with exact cycle counts, page-cross and
 * branch penalties, and the unofficial opcodes real games and test ROMs use. Checked against nestest's log.
 */
class Cpu(private val bus: Bus) {
    var a = 0; var x = 0; var y = 0; var sp = 0xFD; var pc = 0
    var c = 0; var z = 0; var i = 1; var d = 0; var v = 0; var n = 0
    var cycles = 0L
    var stall = 0
    private var nmiPending = false
    /** IRQ is a level: any source holding it (APU frame counter, DMC, mapper) keeps it asserted. */
    var irqLines = 0

    fun reset() { pc = read16(0xFFFC); sp = 0xFD; setFlags(0x24); cycles = 7 }
    fun triggerNmi() { nmiPending = true }

    fun flags() = c or (z shl 1) or (i shl 2) or (d shl 3) or (1 shl 5) or (v shl 6) or (n shl 7)
    fun setFlags(f: Int) { c = f and 1; z = (f shr 1) and 1; i = (f shr 2) and 1; d = (f shr 3) and 1; v = (f shr 6) and 1; n = (f shr 7) and 1 }

    private fun read(a: Int) = bus.read(a and 0xFFFF)
    private fun write(a: Int, value: Int) = bus.write(a and 0xFFFF, value and 0xFF)
    fun read16(a: Int) = read(a) or (read(a + 1) shl 8)
    /** The 6502 bug: a 16-bit read never carries into the high byte of the address. */
    private fun read16bug(a: Int): Int { val b = (a and 0xFF00) or ((a + 1) and 0xFF); return read(a) or (read(b) shl 8) }
    private fun push(value: Int) { write(0x100 or sp, value); sp = (sp - 1) and 0xFF }
    private fun pull(): Int { sp = (sp + 1) and 0xFF; return read(0x100 or sp) }
    private fun push16(value: Int) { push(value shr 8); push(value and 0xFF) }
    private fun pull16(): Int { val lo = pull(); return lo or (pull() shl 8) }
    private fun zn(value: Int) { z = if (value and 0xFF == 0) 1 else 0; n = (value shr 7) and 1 }
    private fun pagesDiffer(a: Int, b: Int) = (a and 0xFF00) != (b and 0xFF00)

    private fun interrupt(vector: Int, brk: Boolean) {
        push16(pc); push(flags() or (if (brk) 0x10 else 0)); i = 1; pc = read16(vector); cycles += 7
    }

    /** Runs one instruction (or interrupt, or DMA stall cycle). Returns CPU cycles spent. */
    fun step(): Int {
        if (stall > 0) { stall--; return 1 }
        val start = cycles
        if (nmiPending) { nmiPending = false; interrupt(0xFFFA, false) }
        else if (irqLines != 0 && i == 0) interrupt(0xFFFE, false)
        val op = read(pc)
        val mode = MODES[op]
        var addr = 0; var crossed = false
        when (mode) {
            ABS -> addr = read16(pc + 1)
            ABX -> { val b = read16(pc + 1); addr = (b + x) and 0xFFFF; crossed = pagesDiffer(b, addr) }
            ABY -> { val b = read16(pc + 1); addr = (b + y) and 0xFFFF; crossed = pagesDiffer(b, addr) }
            IMM -> addr = (pc + 1) and 0xFFFF
            IZX -> addr = read16bug((read(pc + 1) + x) and 0xFF)
            IND -> addr = read16bug(read16(pc + 1))
            IZY -> { val b = read16bug(read(pc + 1)); addr = (b + y) and 0xFFFF; crossed = pagesDiffer(b, addr) }
            REL -> { val o = read(pc + 1); addr = (pc + 2 + (if (o < 0x80) o else o - 0x100)) and 0xFFFF }
            ZP -> addr = read(pc + 1)
            ZPX -> addr = (read(pc + 1) + x) and 0xFF
            ZPY -> addr = (read(pc + 1) + y) and 0xFF
        }
        pc = (pc + (if (op == 0x00) 2 else SIZE_OF[mode])) and 0xFFFF
        cycles += CYCLES[op]
        if (crossed) cycles += PAGE[op]
        exec(op, addr, mode)
        return (cycles - start).toInt()
    }

    private fun branch(cond: Boolean, addr: Int) { if (cond) { cycles++; if (pagesDiffer(pc, addr)) cycles++; pc = addr } }
    private fun adc(b: Int) { val s = a + b + c; val r = s and 0xFF; v = if (((a xor b) and 0x80) == 0 && ((a xor r) and 0x80) != 0) 1 else 0; c = if (s > 0xFF) 1 else 0; a = r; zn(a) }
    private fun sbc(b: Int) { val s = a - b - (1 - c); val r = s and 0xFF; v = if (((a xor b) and 0x80) != 0 && ((a xor r) and 0x80) != 0) 1 else 0; c = if (s >= 0) 1 else 0; a = r; zn(a) }
    private fun cmp(r: Int, b: Int) { zn(r - b); c = if (r >= b) 1 else 0 }
    private fun asl(vv: Int): Int { c = (vv shr 7) and 1; val r = (vv shl 1) and 0xFF; zn(r); return r }
    private fun lsr(vv: Int): Int { c = vv and 1; val r = vv shr 1; zn(r); return r }
    private fun rol(vv: Int): Int { val r = ((vv shl 1) or c) and 0xFF; c = (vv shr 7) and 1; zn(r); return r }
    private fun ror(vv: Int): Int { val r = (vv shr 1) or (c shl 7); c = vv and 1; zn(r); return r }

    /** SHY/SHX/AHX/TAS: store value AND (high byte of the base address + 1); on a page cross that value becomes the high byte. */
    private fun unstableStore(ad: Int, index: Int, value: Int) {
        val base = (ad - index) and 0xFFFF
        val r = value and (((base shr 8) + 1) and 0xFF)
        val addr = if (pagesDiffer(base, ad)) (r shl 8) or (ad and 0xFF) else ad
        write(addr, r)
    }

    private fun exec(op: Int, ad: Int, mode: Int) {
        when (op) {
            // Loads, stores, transfers
            0xA9, 0xA5, 0xB5, 0xAD, 0xBD, 0xB9, 0xA1, 0xB1 -> { a = read(ad); zn(a) }
            0xA2, 0xA6, 0xB6, 0xAE, 0xBE -> { x = read(ad); zn(x) }
            0xA0, 0xA4, 0xB4, 0xAC, 0xBC -> { y = read(ad); zn(y) }
            0x85, 0x95, 0x8D, 0x9D, 0x99, 0x81, 0x91 -> write(ad, a)
            0x86, 0x96, 0x8E -> write(ad, x)
            0x84, 0x94, 0x8C -> write(ad, y)
            0xAA -> { x = a; zn(x) }; 0xA8 -> { y = a; zn(y) }; 0x8A -> { a = x; zn(a) }; 0x98 -> { a = y; zn(a) }
            0xBA -> { x = sp; zn(x) }; 0x9A -> sp = x
            // Stack
            0x48 -> push(a); 0x68 -> { a = pull(); zn(a) }
            0x08 -> push(flags() or 0x10); 0x28 -> setFlags((pull() and 0xEF) or 0x20)
            // Logic and arithmetic
            0x29, 0x25, 0x35, 0x2D, 0x3D, 0x39, 0x21, 0x31 -> { a = a and read(ad); zn(a) }
            0x09, 0x05, 0x15, 0x0D, 0x1D, 0x19, 0x01, 0x11 -> { a = a or read(ad); zn(a) }
            0x49, 0x45, 0x55, 0x4D, 0x5D, 0x59, 0x41, 0x51 -> { a = a xor read(ad); zn(a) }
            0x69, 0x65, 0x75, 0x6D, 0x7D, 0x79, 0x61, 0x71 -> adc(read(ad))
            0xE9, 0xEB, 0xE5, 0xF5, 0xED, 0xFD, 0xF9, 0xE1, 0xF1 -> sbc(read(ad))
            0xC9, 0xC5, 0xD5, 0xCD, 0xDD, 0xD9, 0xC1, 0xD1 -> cmp(a, read(ad))
            0xE0, 0xE4, 0xEC -> cmp(x, read(ad))
            0xC0, 0xC4, 0xCC -> cmp(y, read(ad))
            0x24, 0x2C -> { val m = read(ad); v = (m shr 6) and 1; z = if (m and a == 0) 1 else 0; n = (m shr 7) and 1 }
            // Increments
            0xE6, 0xF6, 0xEE, 0xFE -> { val r = (read(ad) + 1) and 0xFF; write(ad, r); zn(r) }
            0xC6, 0xD6, 0xCE, 0xDE -> { val r = (read(ad) - 1) and 0xFF; write(ad, r); zn(r) }
            0xE8 -> { x = (x + 1) and 0xFF; zn(x) }; 0xC8 -> { y = (y + 1) and 0xFF; zn(y) }
            0xCA -> { x = (x - 1) and 0xFF; zn(x) }; 0x88 -> { y = (y - 1) and 0xFF; zn(y) }
            // Shifts
            0x0A -> a = asl(a); 0x06, 0x16, 0x0E, 0x1E -> write(ad, asl(read(ad)))
            0x4A -> a = lsr(a); 0x46, 0x56, 0x4E, 0x5E -> write(ad, lsr(read(ad)))
            0x2A -> a = rol(a); 0x26, 0x36, 0x2E, 0x3E -> write(ad, rol(read(ad)))
            0x6A -> a = ror(a); 0x66, 0x76, 0x6E, 0x7E -> write(ad, ror(read(ad)))
            // Jumps
            0x4C, 0x6C -> pc = ad
            0x20 -> { push16(pc - 1); pc = ad }
            0x60 -> pc = (pull16() + 1) and 0xFFFF
            0x40 -> { setFlags((pull() and 0xEF) or 0x20); pc = pull16() }
            0x00 -> { push16(pc); push(flags() or 0x10); i = 1; pc = read16(0xFFFE) }
            // Branches
            0x10 -> branch(n == 0, ad); 0x30 -> branch(n == 1, ad); 0x50 -> branch(v == 0, ad); 0x70 -> branch(v == 1, ad)
            0x90 -> branch(c == 0, ad); 0xB0 -> branch(c == 1, ad); 0xD0 -> branch(z == 0, ad); 0xF0 -> branch(z == 1, ad)
            // Flags
            0x18 -> c = 0; 0x38 -> c = 1; 0x58 -> i = 0; 0x78 -> i = 1; 0xB8 -> v = 0; 0xD8 -> d = 0; 0xF8 -> d = 1
            0xEA -> {}
            // ---- Unofficial ----
            0xA7, 0xB7, 0xAF, 0xBF, 0xA3, 0xB3 -> { a = read(ad); x = a; zn(a) }                       // LAX
            0x87, 0x97, 0x8F, 0x83 -> write(ad, a and x)                                                  // SAX
            0xC7, 0xD7, 0xCF, 0xDF, 0xDB, 0xC3, 0xD3 -> { val r = (read(ad) - 1) and 0xFF; write(ad, r); cmp(a, r) }   // DCP
            0xE7, 0xF7, 0xEF, 0xFF, 0xFB, 0xE3, 0xF3 -> { val r = (read(ad) + 1) and 0xFF; write(ad, r); sbc(r) }      // ISB
            0x07, 0x17, 0x0F, 0x1F, 0x1B, 0x03, 0x13 -> { val r = asl(read(ad)); write(ad, r); a = a or r; zn(a) }     // SLO
            0x27, 0x37, 0x2F, 0x3F, 0x3B, 0x23, 0x33 -> { val r = rol(read(ad)); write(ad, r); a = a and r; zn(a) }    // RLA
            0x47, 0x57, 0x4F, 0x5F, 0x5B, 0x43, 0x53 -> { val r = lsr(read(ad)); write(ad, r); a = a xor r; zn(a) }    // SRE
            0x67, 0x77, 0x6F, 0x7F, 0x7B, 0x63, 0x73 -> { val r = ror(read(ad)); write(ad, r); adc(r) }                // RRA
            0x0B, 0x2B -> { a = a and read(ad); zn(a); c = n }                                            // ANC
            0x4B -> { a = lsr(a and read(ad)) }                                                           // ALR
            0x6B -> { a = a and read(ad); a = (a shr 1) or (c shl 7); zn(a); c = (a shr 6) and 1; v = ((a shr 6) xor (a shr 5)) and 1 }   // ARR
            0xCB -> { val t = a and x; val m = read(ad); c = if (t >= m) 1 else 0; x = (t - m) and 0xFF; zn(x) }                     // AXS
            0xBB -> { val r = read(ad) and sp; a = r; x = r; sp = r; zn(r) }                              // LAS
            0x8B -> { a = x and read(ad); zn(a) }                                                         // XAA (unstable; common value)
            0xAB -> { a = read(ad); x = a; zn(a) }                                                        // LXA / ATX #imm
            0x9C -> unstableStore(ad, x, y)                                                              // SHY abs,X
            0x9E -> unstableStore(ad, y, x)                                                              // SHX abs,Y
            0x9F, 0x93 -> unstableStore(ad, y, a and x)                                                  // AHX
            0x9B -> { sp = a and x; unstableStore(ad, y, sp) }                                           // TAS
            // NOPs that read (some cross pages) and KIL: nothing happens
            else -> if (mode != IMP && mode != ACC && mode != REL) read(ad)
        }
    }

    fun save(o: DataOutputStream) { o.writeInt(a); o.writeInt(x); o.writeInt(y); o.writeInt(sp); o.writeInt(pc); o.writeInt(flags()); o.writeLong(cycles); o.writeInt(stall); o.writeBoolean(nmiPending) }
    fun load(inp: DataInputStream) { a = inp.readInt(); x = inp.readInt(); y = inp.readInt(); sp = inp.readInt(); pc = inp.readInt(); setFlags(inp.readInt()); cycles = inp.readLong(); stall = inp.readInt(); nmiPending = inp.readBoolean() }

    companion object {
        const val ABS = 1; const val ABX = 2; const val ABY = 3; const val ACC = 4; const val IMM = 5; const val IMP = 6
        const val IZX = 7; const val IND = 8; const val IZY = 9; const val REL = 10; const val ZP = 11; const val ZPX = 12; const val ZPY = 13
        val SIZE_OF = intArrayOf(0, 3, 3, 3, 1, 2, 1, 2, 3, 2, 2, 2, 2, 2)
        val MODES = intArrayOf(
            6, 7, 6, 7, 11, 11, 11, 11, 6, 5, 4, 5, 1, 1, 1, 1,
            10, 9, 6, 9, 12, 12, 12, 12, 6, 3, 6, 3, 2, 2, 2, 2,
            1, 7, 6, 7, 11, 11, 11, 11, 6, 5, 4, 5, 1, 1, 1, 1,
            10, 9, 6, 9, 12, 12, 12, 12, 6, 3, 6, 3, 2, 2, 2, 2,
            6, 7, 6, 7, 11, 11, 11, 11, 6, 5, 4, 5, 1, 1, 1, 1,
            10, 9, 6, 9, 12, 12, 12, 12, 6, 3, 6, 3, 2, 2, 2, 2,
            6, 7, 6, 7, 11, 11, 11, 11, 6, 5, 4, 5, 8, 1, 1, 1,
            10, 9, 6, 9, 12, 12, 12, 12, 6, 3, 6, 3, 2, 2, 2, 2,
            5, 7, 5, 7, 11, 11, 11, 11, 6, 5, 6, 5, 1, 1, 1, 1,
            10, 9, 6, 9, 12, 12, 13, 13, 6, 3, 6, 3, 2, 2, 3, 3,
            5, 7, 5, 7, 11, 11, 11, 11, 6, 5, 6, 5, 1, 1, 1, 1,
            10, 9, 6, 9, 12, 12, 13, 13, 6, 3, 6, 3, 2, 2, 3, 3,
            5, 7, 5, 7, 11, 11, 11, 11, 6, 5, 6, 5, 1, 1, 1, 1,
            10, 9, 6, 9, 12, 12, 12, 12, 6, 3, 6, 3, 2, 2, 2, 2,
            5, 7, 5, 7, 11, 11, 11, 11, 6, 5, 6, 5, 1, 1, 1, 1,
            10, 9, 6, 9, 12, 12, 12, 12, 6, 3, 6, 3, 2, 2, 2, 2)
        val CYCLES = intArrayOf(
            7, 6, 2, 8, 3, 3, 5, 5, 3, 2, 2, 2, 4, 4, 6, 6,
            2, 5, 2, 8, 4, 4, 6, 6, 2, 4, 2, 7, 4, 4, 7, 7,
            6, 6, 2, 8, 3, 3, 5, 5, 4, 2, 2, 2, 4, 4, 6, 6,
            2, 5, 2, 8, 4, 4, 6, 6, 2, 4, 2, 7, 4, 4, 7, 7,
            6, 6, 2, 8, 3, 3, 5, 5, 3, 2, 2, 2, 3, 4, 6, 6,
            2, 5, 2, 8, 4, 4, 6, 6, 2, 4, 2, 7, 4, 4, 7, 7,
            6, 6, 2, 8, 3, 3, 5, 5, 4, 2, 2, 2, 5, 4, 6, 6,
            2, 5, 2, 8, 4, 4, 6, 6, 2, 4, 2, 7, 4, 4, 7, 7,
            2, 6, 2, 6, 3, 3, 3, 3, 2, 2, 2, 2, 4, 4, 4, 4,
            2, 6, 2, 6, 4, 4, 4, 4, 2, 5, 2, 5, 5, 5, 5, 5,
            2, 6, 2, 6, 3, 3, 3, 3, 2, 2, 2, 2, 4, 4, 4, 4,
            2, 5, 2, 5, 4, 4, 4, 4, 2, 4, 2, 4, 4, 4, 4, 4,
            2, 6, 2, 8, 3, 3, 5, 5, 2, 2, 2, 2, 4, 4, 6, 6,
            2, 5, 2, 8, 4, 4, 6, 6, 2, 4, 2, 7, 4, 4, 7, 7,
            2, 6, 2, 8, 3, 3, 5, 5, 2, 2, 2, 2, 4, 4, 6, 6,
            2, 5, 2, 8, 4, 4, 6, 6, 2, 4, 2, 7, 4, 4, 7, 7)
        val PAGE = intArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 1, 1, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 1, 1, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 1, 1, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 1, 1, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 0, 1, 0, 0, 0, 0, 0, 1, 0, 1, 1, 1, 1, 1,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 1, 1, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            1, 1, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 1, 1, 0, 0)
    }
}
