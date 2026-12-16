package me.khanamir.lifeos

import me.khanamir.lifeos.gb.Gb
import me.khanamir.lifeos.gb.GbCart
import me.khanamir.lifeos.gb.GbRomError
import me.khanamir.lifeos.nesui.Roms
import me.khanamir.lifeos.retro.Console
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GbTest {
    private val logo = intArrayOf(0xCE, 0xED, 0x66, 0x66, 0xCC, 0x0D, 0x00, 0x0B, 0x03, 0x73, 0x00, 0x83, 0x00, 0x0C, 0x00, 0x0D, 0x00, 0x08, 0x11, 0x1F, 0x88, 0x89, 0x00, 0x0E,
        0xDC, 0xCC, 0x6E, 0xE6, 0xDD, 0xDD, 0xD9, 0x99, 0xBB, 0xBB, 0x67, 0x63, 0x6E, 0x0E, 0xEC, 0xCC, 0xDD, 0xDC, 0x99, 0x9F, 0xBB, 0xB9, 0x33, 0x3E)

    /** A ROM with a valid header, [code] at 0x150 (entry jumps there), cartridge [type] and [banks] 16 KB banks. */
    private fun rom(code: IntArray, type: Int = 0, banks: Int = 2, ram: Int = 0): ByteArray {
        val r = ByteArray(banks * 0x4000)
        r[0x100] = 0x00; r[0x101] = 0xC3.toByte(); r[0x102] = 0x50; r[0x103] = 0x01
        logo.forEachIndexed { i, v -> r[0x104 + i] = v.toByte() }
        "TEST".forEachIndexed { i, c -> r[0x134 + i] = c.code.toByte() }
        r[0x147] = type.toByte(); r[0x149] = ram.toByte()
        code.forEachIndexed { i, v -> r[0x150 + i] = v.toByte() }
        for (b in 1 until banks) r[b * 0x4000] = b.toByte()   // first byte of each bank says which it is
        return r
    }

    @Test fun cpuRunsAProgram() {
        // LD A,5; LD B,7; ADD A,B; LD (C000),A; LD HL,C001; INC (HL); DAA-free loop: JR -2
        val g = Gb(rom(intArrayOf(0x3E, 5, 0x06, 7, 0x80, 0xEA, 0x00, 0xC0, 0x21, 0x01, 0xC0, 0x34, 0x18, 0xFE)))
        repeat(200) { g.step() }
        assertEquals(12, g.read(0xC000))
        assertEquals(1, g.read(0xC001))
        assertEquals(0xFFFE, g.cpu.sp)
    }

    @Test fun callsPushAndInterrupts() {
        // EI; LD A,1; LDH (FF),A (IE = V-blank); LCD stays on; HALT loop. V-blank handler at 0x40 counts in C010.
        val code = intArrayOf(0xFB, 0x3E, 1, 0xE0, 0xFF, 0x76, 0x00, 0x18, 0xFC)
        val r = rom(code)
        intArrayOf(0x21, 0x10, 0xC0, 0x34, 0xD9).forEachIndexed { i, v -> r[0x40 + i] = v.toByte() }   // LD HL,C010; INC (HL); RETI
        val g = Gb(r)
        repeat(10) { g.runFrame() }
        assertTrue("V-blanks counted: ${g.read(0xC010)}", g.read(0xC010) in 9..11)
    }

    @Test fun mbc1Banks() {
        // LD A,3; LD (2000),A; LD A,(4000); LD (C000),A; JR -2
        val g = Gb(rom(intArrayOf(0x3E, 3, 0xEA, 0x00, 0x20, 0xFA, 0x00, 0x40, 0xEA, 0x00, 0xC0, 0x18, 0xFE), type = 1, banks = 8))
        repeat(50) { g.step() }
        assertEquals(3, g.read(0xC000))
        val c = GbCart(rom(IntArray(0), type = 0x1B, banks = 4, ram = 3))
        c.write(0x0000, 0x0A); c.write(0x4000, 2); c.write(0xA123, 0x5A)
        c.write(0x4000, 0); assertNotEquals(0x5A, c.read(0xA123))
        c.write(0x4000, 2); assertEquals(0x5A, c.read(0xA123))      // MBC5 RAM bank 2 kept its byte
        assertTrue(c.battery)
    }

    @Test fun bundledGameRunsSavesAndMakesSound() {
        val f = File("src/main/assets/nes/libbet.gb").takeIf { it.exists() } ?: File("app/src/main/assets/nes/libbet.gb")
        val g = Console.open("libbet.gb", f.readBytes())
        var samples = 0; g.sink = { samples++ }
        repeat(180) { g.runFrame() }
        assertTrue("picture has detail", g.screen.toSet().size > 1)
        assertTrue("audio about 735 samples a frame, got ${samples / 180}", samples / 180 in 700..770)
        val st = g.saveState()
        repeat(30) { g.runFrame() }
        val after = g.screen.copyOf()
        g.loadState(st); repeat(30) { g.runFrame() }
        assertArrayEquals(after, g.screen)
        assertEquals(160, g.width); assertEquals(144, g.height)
    }

    @Test fun tellsGamesApart() {
        assertEquals("gb", Roms.sniff(rom(IntArray(0))))
        val c = rom(IntArray(0)); c[0x143] = 0x80.toByte(); assertEquals("gbc", Roms.sniff(c))
        assertEquals(null, Roms.sniff(ByteArray(0x8000)))
        assertEquals("Game Boy Color", Console.system("x.GBC")); assertEquals("NES", Console.system("x.nes"))
    }

    @Test(expected = GbRomError::class) fun refusesUnknownBoards() { GbCart(rom(IntArray(0), type = 0x22)) }
}
