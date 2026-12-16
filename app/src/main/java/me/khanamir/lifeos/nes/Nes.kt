package me.khanamir.lifeos.nes

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** What the CPU reads and writes through. */
interface Bus { fun read(a: Int): Int; fun write(a: Int, v: Int) }

/** The standard controller: A, B, Select, Start, Up, Down, Left, Right, read one bit at a time. */
class Pad {
    @Volatile var buttons = 0
    private var index = 0; private var strobe = 0
    fun read(): Int { val v = if (index < 8 && (buttons shr index) and 1 == 1) 1 else 0; index++; if (strobe and 1 == 1) index = 0; return v }
    fun write(v: Int) { strobe = v; if (strobe and 1 == 1) index = 0 }
    companion object { const val A = 1; const val B = 2; const val SELECT = 4; const val START = 8; const val UP = 16; const val DOWN = 32; const val LEFT = 64; const val RIGHT = 128 }
}

/**
 * A whole console: CPU, picture and sound chips, 2 KB RAM, two controllers and the cartridge.
 * Pure Kotlin (no Android), so it runs and is tested on any JVM.
 */
class Nes(rom: ByteArray, sampleRate: Int = 44100) : Bus {
    val cart = Cartridge(rom)
    val mapper = Mapper.create(cart)
    val cpu = Cpu(this)
    val ppu = Ppu(this)
    val apu = Apu(this, sampleRate)
    val pad1 = Pad(); val pad2 = Pad()
    private val ram = IntArray(2048)
    private var openBus = 0

    init { mapper.cpu = cpu; reset() }

    fun reset() { mapper.reset(); write(0x4015, 0); cpu.reset(); ppu.reset() }
    /** Multi-game carts: Reset takes you back to their game list. */
    val multiCart get() = mapper is Multi227

    override fun read(a: Int): Int {
        val v = when {
            a < 0x2000 -> ram[a and 0x07FF]
            a < 0x4000 -> ppu.readRegister(0x2000 + (a and 7))
            a == 0x4016 -> pad1.read() or (openBus and 0xE0)
            a == 0x4017 -> pad2.read() or (openBus and 0xE0)
            a == 0x4015 -> apu.read(a)
            a < 0x4020 -> openBus
            else -> mapper.read(a)
        }
        openBus = v; return v
    }

    override fun write(a: Int, v: Int) {
        when {
            a < 0x2000 -> ram[a and 0x07FF] = v
            a < 0x4000 -> ppu.writeRegister(0x2000 + (a and 7), v)
            a == 0x4014 -> {
                val page = IntArray(256) { read((v shl 8) or it) }
                ppu.dma(page)
                cpu.stall += 513 + (if (cpu.cycles % 2 == 1L) 1 else 0)
            }
            a == 0x4016 -> { pad1.write(v); pad2.write(v) }
            a < 0x4018 -> apu.write(a, v)
            a < 0x4020 -> {}
            else -> mapper.write(a, v)
        }
    }

    /** One CPU instruction with the matching PPU dots (3 per CPU cycle) and APU cycles. */
    fun step(): Int {
        val c = cpu.step()
        for (k in 0 until c * 3) ppu.step()
        for (k in 0 until c) apu.step()
        return c
    }

    /** Runs until the next frame is finished (about 29,780 CPU cycles). */
    fun runFrame() { val f = ppu.frame; var guard = 0; while (ppu.frame == f && guard++ < 200_000) step() }

    /** Battery save RAM, for games that save (written to a file next to the game). */
    val hasBattery get() = cart.battery
    fun sram(): ByteArray = cart.sram

    fun saveState(): ByteArray {
        val bo = ByteArrayOutputStream(); val o = DataOutputStream(bo)
        o.writeInt(STATE_VERSION); o.writeInt(openBus)
        ram.forEach { o.writeByte(it) }
        cpu.save(o); ppu.save(o); apu.save(o); mapper.save(o)
        o.writeInt(cart.mirror)
        o.write(cart.sram)
        if (cart.chrRam) o.write(cart.chr)
        o.flush(); return bo.toByteArray()
    }

    fun loadState(data: ByteArray) {
        val i = DataInputStream(ByteArrayInputStream(data))
        if (i.readInt() != STATE_VERSION) throw IllegalStateException("Saved with a different version")
        openBus = i.readInt()
        for (k in ram.indices) ram[k] = i.readUnsignedByte()
        cpu.load(i); ppu.load(i); apu.load(i); mapper.load(i)
        cart.mirror = i.readInt()
        i.readFully(cart.sram)
        if (cart.chrRam) i.readFully(cart.chr)
    }

    companion object { const val STATE_VERSION = 1 }
}
