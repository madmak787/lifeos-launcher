package me.khanamir.lifeos

import me.khanamir.lifeos.nes.Nes
import me.khanamir.lifeos.nes.RomError
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NesTest {
    /** A 16 KB NROM image with [code] at $C000 and the reset vector pointing at it. */
    private fun rom(code: IntArray, mapper: Int = 0): ByteArray {
        val r = ByteArray(16 + 0x4000 + 0x2000)
        "NES".forEachIndexed { i, c -> r[i] = c.code.toByte() }; r[3] = 0x1A; r[4] = 1; r[5] = 1; r[6] = (mapper shl 4).toByte()
        code.forEachIndexed { i, b -> r[16 + i] = b.toByte() }
        r[16 + 0x3FFC] = 0x00; r[16 + 0x3FFD] = 0xC0.toByte()     // reset → $C000
        return r
    }

    // LDA #$42; STA $00; LDX #$05; loop: DEX; BNE loop; STX $01; LDA #$FF; ADC #$01; STA $02; PHP; PLA; STA $03; JMP *
    private val prog = intArrayOf(0xA9, 0x42, 0x85, 0x00, 0xA2, 0x05, 0xCA, 0xD0, 0xFD, 0x86, 0x01, 0xA9, 0xFF, 0x69, 0x01, 0x85, 0x02, 0x08, 0x68, 0x85, 0x03, 0x4C, 0x15, 0xC0)

    @Test fun runsAProgram() {
        val nes = Nes(rom(prog))
        repeat(40) { nes.step() }
        assertEquals(0x42, nes.read(0x00))
        assertEquals(0x00, nes.read(0x01))
        assertEquals(0x00, nes.read(0x02))                  // $FF + 1 wraps to 0
        assertEquals(0x03, nes.read(0x03) and 0x03)          // carry and zero set
    }

    @Test fun frameIsAboutThirtyThousandCycles() {
        val nes = Nes(rom(prog))
        nes.runFrame(); val c0 = nes.cpu.cycles; val f0 = nes.ppu.frame
        repeat(10) { nes.runFrame() }
        assertEquals(10L, nes.ppu.frame - f0)
        val per = (nes.cpu.cycles - c0) / 10.0
        assertTrue("cycles per frame $per", per in 29700.0..29860.0)
    }

    @Test fun saveStateRoundTrip() {
        val nes = Nes(rom(prog)); repeat(3) { nes.runFrame() }
        val s = nes.saveState(); repeat(5) { nes.runFrame() }; val a = nes.ppu.screen.copyOf(); val ca = nes.cpu.cycles
        nes.loadState(s); repeat(5) { nes.runFrame() }
        assertArrayEquals(a, nes.ppu.screen); assertEquals(ca, nes.cpu.cycles)
    }

    @Test fun audioAt44100() {
        val nes = Nes(rom(prog)); nes.runFrame(); var n = 0; nes.apu.sink = { n++ }
        repeat(60) { nes.runFrame() }
        assertTrue("samples in a second: $n", n in 43500..44700)
    }

    /** Board 227: a 128 KB image where each 16 KB bank starts with its own number. */
    @Test fun multiCartBanks() {
        val banks = 8; val r = ByteArray(16 + banks * 0x4000)
        "NES".forEachIndexed { i, c -> r[i] = c.code.toByte() }; r[3] = 0x1A; r[4] = banks.toByte(); r[5] = 0; r[6] = 0x30; r[7] = 0xE0.toByte()
        for (b in 0 until banks) r[16 + b * 0x4000] = b.toByte()
        val m = me.khanamir.lifeos.nes.Multi227(me.khanamir.lifeos.nes.Cartridge(r))
        assertEquals(0, m.read(0x8000)); assertEquals(0, m.read(0xC000))          // latch 0: bank 0, upper = p and $38 = 0
        m.write(0x8000 or (5 shl 2) or 0x200, 0)                                   // p = 5, L = 1: upper fixed to p or 7
        assertEquals(5, m.read(0x8000)); assertEquals(7, m.read(0xC000))
        m.write(0x8000 or (2 shl 2) or 0x80 or 1, 0)                               // 32 KB mode, p = 2 → banks 2 and 3
        assertEquals(2, m.read(0x8000)); assertEquals(3, m.read(0xC000))
        m.write(0x8000 or (6 shl 2) or 0x80, 0)                                    // 16 KB mirrored, p = 6
        assertEquals(6, m.read(0x8000)); assertEquals(6, m.read(0xC000))
        m.reset()                                                                  // Reset: back to the cart's menu
        assertEquals(0, m.read(0x8000)); assertEquals(0, m.read(0xC000))
    }

    @Test(expected = RomError::class) fun refusesNonGames() { Nes(ByteArray(64)) }
    @Test(expected = RomError::class) fun refusesUnknownBoards() { Nes(rom(prog, mapper = 5)) }
}
