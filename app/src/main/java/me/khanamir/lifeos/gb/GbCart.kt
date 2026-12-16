package me.khanamir.lifeos.gb

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

class GbRomError(msg: String) : Exception(msg)

/**
 * A Game Boy cartridge: the header, ROM and RAM banking for the boards nearly every game uses (none, MBC1,
 * MBC2, MBC3 with its real-time clock, MBC5), and battery saves.
 */
class GbCart(private val rom: ByteArray) {
    val title: String
    /** 0x80: works on both, 0xC0: Color only, else original Game Boy. */
    val cgbFlag: Int
    val type: Int
    val battery: Boolean
    val hasRtc: Boolean
    private val mbc: Int          // 0 none, 1, 2, 3, 5
    private val ram: ByteArray
    private val romBanks: Int

    init {
        if (rom.size < 0x8000) throw GbRomError("This isn't a Game Boy game (too small)")
        if (!isGame(rom)) throw GbRomError("This isn't a Game Boy game")
        cgbFlag = rom[0x143].toInt() and 0xFF
        val tEnd = if (cgbFlag and 0x80 != 0) 0x143 else 0x144
        title = String(rom, 0x134, tEnd - 0x134, Charsets.ISO_8859_1).trimEnd('\u0000', ' ').filter { it in ' '..'~' }
        type = rom[0x147].toInt() and 0xFF
        mbc = when (type) {
            0x00, 0x08, 0x09 -> 0
            0x01, 0x02, 0x03 -> 1
            0x05, 0x06 -> 2
            0x0F, 0x10, 0x11, 0x12, 0x13 -> 3
            0x19, 0x1A, 0x1B, 0x1C, 0x1D, 0x1E -> 5
            else -> throw GbRomError("This game uses a cartridge board LIFE.OS doesn't support yet (type ${"%02X".format(type)})")
        }
        battery = type in setOf(0x03, 0x06, 0x09, 0x0F, 0x10, 0x13, 0x1B, 0x1E)
        hasRtc = type == 0x0F || type == 0x10
        val ramSize = when {
            mbc == 2 -> 512
            else -> when (rom[0x149].toInt() and 0xFF) { 1 -> 0x800; 2 -> 0x2000; 3 -> 0x8000; 4 -> 0x20000; 5 -> 0x10000; else -> 0 }
        }
        ram = ByteArray(ramSize)
        romBanks = Integer.highestOneBit(maxOf(2, rom.size / 0x4000)).let { if (it * 0x4000 < rom.size) it * 2 else it }
    }

    // Banking registers
    private var ramOn = false
    private var romBank = 1
    private var ramBank = 0
    private var mode = 0            // MBC1 banking mode
    private var bankHi = 0          // MBC1 upper 2 bits

    // MBC3 real-time clock: registers as seconds since a base time, plus latch
    private var rtcBase = System.currentTimeMillis() / 1000   // when the clock read 0
    private var rtcHalt = false; private var rtcHaltAt = 0L
    private var rtcCarry = false
    private val latched = IntArray(5); private var latchPrev = 0xFF
    private fun rtcNow(): Long = (if (rtcHalt) rtcHaltAt else System.currentTimeMillis() / 1000) - rtcBase
    private fun latchClock() {
        var t = rtcNow(); if (t < 0) t = 0
        val days = t / 86400
        if (days > 511) rtcCarry = true
        latched[0] = (t % 60).toInt(); latched[1] = ((t / 60) % 60).toInt(); latched[2] = ((t / 3600) % 24).toInt()
        latched[3] = (days and 0xFF).toInt()
        latched[4] = ((days shr 8) and 1).toInt() or (if (rtcHalt) 0x40 else 0) or (if (rtcCarry) 0x80 else 0)
    }
    private fun writeClock(reg: Int, v: Int) {
        latchClock()
        val s = if (reg == 0) v else latched[0]; val m = if (reg == 1) v else latched[1]; val h = if (reg == 2) v else latched[2]
        val dl = if (reg == 3) v else latched[3]; val dh = if (reg == 4) v else latched[4]
        val days = dl + ((dh and 1) shl 8)
        val total = s.toLong() + m * 60L + h * 3600L + days * 86400L
        val now = System.currentTimeMillis() / 1000
        if (reg == 4) {
            val halt = dh and 0x40 != 0; rtcCarry = dh and 0x80 != 0
            if (halt && !rtcHalt) { rtcHalt = true; rtcHaltAt = now }
            else if (!halt && rtcHalt) rtcHalt = false
        }
        rtcBase = (if (rtcHalt) rtcHaltAt else now) - total
        latchClock()
    }

    private fun romAt(bank: Int, off: Int): Int = rom[((bank % romBanks) * 0x4000 + off) % rom.size].toInt() and 0xFF

    fun read(a: Int): Int = when {
        a < 0x4000 -> if (mbc == 1 && mode == 1) romAt(bankHi shl 5, a) else rom[a].toInt() and 0xFF
        a < 0x8000 -> romAt(romBank, a - 0x4000)
        else -> readRam(a)   // 0xA000..0xBFFF
    }

    private fun readRam(a: Int): Int {
        if (!ramOn) return 0xFF
        return when (mbc) {
            2 -> (ram[(a - 0xA000) and 0x1FF].toInt() and 0x0F) or 0xF0
            3 -> if (ramBank in 8..12) latched[ramBank - 8] else ramByte(ramBank and 3, a)
            1 -> ramByte(if (mode == 1) bankHi else 0, a)
            else -> ramByte(ramBank, a)
        }
    }
    private fun ramByte(bank: Int, a: Int): Int {
        if (ram.isEmpty()) return 0xFF
        return ram[(bank * 0x2000 + (a - 0xA000)) % ram.size].toInt() and 0xFF
    }

    fun write(a: Int, v: Int) {
        if (a >= 0xA000) { writeRam(a, v); return }
        when (mbc) {
            1 -> when {
                a < 0x2000 -> ramOn = v and 0x0F == 0x0A
                a < 0x4000 -> { val lo = (v and 0x1F).let { if (it == 0) 1 else it }; romBank = (bankHi shl 5) or lo }
                a < 0x6000 -> { bankHi = v and 3; romBank = (bankHi shl 5) or (romBank and 0x1F) }
                else -> mode = v and 1
            }
            2 -> if (a < 0x4000) { if (a and 0x100 == 0) ramOn = v and 0x0F == 0x0A else romBank = (v and 0x0F).let { if (it == 0) 1 else it } }
            3 -> when {
                a < 0x2000 -> ramOn = v and 0x0F == 0x0A
                a < 0x4000 -> romBank = (v and 0x7F).let { if (it == 0) 1 else it }
                a < 0x6000 -> ramBank = v and 0x0F
                else -> { if (latchPrev == 0 && v == 1 && hasRtc) latchClock(); latchPrev = v }
            }
            5 -> when {
                a < 0x2000 -> ramOn = v and 0x0F == 0x0A
                a < 0x3000 -> romBank = (romBank and 0x100) or v
                a < 0x4000 -> romBank = (romBank and 0xFF) or ((v and 1) shl 8)
                a < 0x6000 -> ramBank = v and 0x0F
            }
        }
    }

    private fun writeRam(a: Int, v: Int) {
        if (!ramOn) return
        when (mbc) {
            2 -> ram[(a - 0xA000) and 0x1FF] = (v and 0x0F).toByte()
            3 -> if (ramBank in 8..12) { if (hasRtc) writeClock(ramBank - 8, v) } else putRam(ramBank and 3, a, v)
            1 -> putRam(if (mode == 1) bankHi else 0, a, v)
            else -> putRam(ramBank, a, v)
        }
    }
    private fun putRam(bank: Int, a: Int, v: Int) { if (ram.isNotEmpty()) ram[(bank * 0x2000 + (a - 0xA000)) % ram.size] = v.toByte() }

    /** Battery save: the RAM, then (clock carts) the clock's base time. */
    fun batteryData(): ByteArray {
        val bo = ByteArrayOutputStream(); bo.write(ram)
        if (hasRtc) DataOutputStream(bo).apply { writeLong(rtcBase); writeBoolean(rtcHalt); writeLong(rtcHaltAt); writeBoolean(rtcCarry) }
        return bo.toByteArray()
    }
    fun loadBattery(b: ByteArray) {
        System.arraycopy(b, 0, ram, 0, minOf(b.size, ram.size))
        if (hasRtc && b.size >= ram.size + 18) DataInputStream(ByteArrayInputStream(b, ram.size, b.size - ram.size)).apply {
            rtcBase = readLong(); rtcHalt = readBoolean(); rtcHaltAt = readLong(); rtcCarry = readBoolean()
        }
    }

    companion object {
        private val LOGO = intArrayOf(0xCE, 0xED, 0x66, 0x66, 0xCC, 0x0D, 0x00, 0x0B, 0x03, 0x73, 0x00, 0x83, 0x00, 0x0C, 0x00, 0x0D, 0x00, 0x08, 0x11, 0x1F, 0x88, 0x89, 0x00, 0x0E)
        /** True if the file has a Game Boy header (the start of the logo every game carries). */
        fun isGame(rom: ByteArray) = rom.size >= 0x8000 && LOGO.indices.all { rom[0x104 + it].toInt() and 0xFF == LOGO[it] }
        fun isColor(rom: ByteArray) = rom.size > 0x143 && rom[0x143].toInt() and 0x80 != 0
    }

    fun save(o: DataOutputStream) {
        o.writeBoolean(ramOn); o.writeInt(romBank); o.writeInt(ramBank); o.writeInt(mode); o.writeInt(bankHi)
        o.writeInt(ram.size); o.write(ram)
        o.writeLong(rtcBase); o.writeBoolean(rtcHalt); o.writeLong(rtcHaltAt); o.writeBoolean(rtcCarry); for (v in latched) o.writeInt(v); o.writeInt(latchPrev)
    }
    fun load(i: DataInputStream) {
        ramOn = i.readBoolean(); romBank = i.readInt(); ramBank = i.readInt(); mode = i.readInt(); bankHi = i.readInt()
        val n = i.readInt(); if (n != ram.size) throw GbRomError("Save is for another game"); i.readFully(ram)
        rtcBase = i.readLong(); rtcHalt = i.readBoolean(); rtcHaltAt = i.readLong(); rtcCarry = i.readBoolean(); for (k in latched.indices) latched[k] = i.readInt(); latchPrev = i.readInt()
    }
}
