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

    @Test(expected = RomError::class) fun refusesNonGames() { Nes(ByteArray(64)) }
    @Test(expected = RomError::class) fun refusesUnknownBoards() { Nes(rom(prog, mapper = 5)) }
}
