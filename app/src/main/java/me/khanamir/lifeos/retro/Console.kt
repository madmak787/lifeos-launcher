package me.khanamir.lifeos.retro

import me.khanamir.lifeos.gb.Gb
import me.khanamir.lifeos.nes.Nes

/**
 * What the player needs from a console core, so one screen and one controller drive NES and Game Boy alike.
 * Buttons: A=1, B=2, SELECT=4, START=8, UP=16, DOWN=32, LEFT=64, RIGHT=128.
 */
interface Console {
    val width: Int
    val height: Int
    val screen: IntArray
    var buttons: Int
    var sink: ((Float) -> Unit)?
    /** Game rumble worked out from sound effects ([Rumble]); null for none. */
    var rumble: Rumble?
    fun runFrame()
    fun reset()
    val hasBattery: Boolean
    fun batteryData(): ByteArray
    fun loadBattery(b: ByteArray)
    fun saveState(): ByteArray
    fun loadState(b: ByteArray)
    /** Multi-game carts: Reset takes you back to their game list. */
    val multiCart: Boolean get() = false
    /** Original Game Boy games: which shades to draw with (see [Gb.SHADES]). */
    var shadeSet: Int get() = 0; set(_) {}
    val hasShades: Boolean get() = false

    companion object {
        /** Opens a game by its file type: .gb and .gbc are Game Boy, everything else NES. */
        fun open(fileName: String, rom: ByteArray): Console {
            val n = fileName.lowercase()
            return if (n.endsWith(".gb") || n.endsWith(".gbc")) Gb(rom) else NesConsole(Nes(rom))
        }
        /** The system a file is for, by its name ("NES", "Game Boy", "Game Boy Color"); null if neither. */
        fun system(fileName: String): String? = fileName.lowercase().let { when {
            it.endsWith(".nes") -> "NES"; it.endsWith(".gbc") -> "Game Boy Color"; it.endsWith(".gb") -> "Game Boy"; else -> null } }
        val EXTENSIONS = listOf(".nes", ".gb", ".gbc")
    }
}

class NesConsole(val nes: Nes) : Console {
    override val width = 256
    override val height = 240
    override val screen: IntArray get() = nes.ppu.screen
    override var buttons: Int get() = nes.pad1.buttons; set(v) { nes.pad1.buttons = v }
    override var sink: ((Float) -> Unit)? get() = nes.apu.sink; set(v) { nes.apu.sink = v }
    override var rumble: Rumble? get() = nes.apu.rumble; set(v) { nes.apu.rumble = v }
    override fun runFrame() = nes.runFrame()
    override fun reset() = nes.reset()
    override val hasBattery get() = nes.hasBattery
    override fun batteryData(): ByteArray = nes.sram().copyOf()
    override fun loadBattery(b: ByteArray) { val s = nes.sram(); System.arraycopy(b, 0, s, 0, minOf(b.size, s.size)) }
    override fun saveState() = nes.saveState()
    override fun loadState(b: ByteArray) = nes.loadState(b)
    override val multiCart get() = nes.multiCart
}
