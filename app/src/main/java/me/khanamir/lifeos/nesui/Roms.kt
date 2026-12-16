package me.khanamir.lifeos.nesui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import me.khanamir.lifeos.nes.Cartridge
import me.khanamir.lifeos.nes.Mapper
import java.io.File
import java.util.zip.ZipInputStream

/** A game the NES player can open: one shipped with LIFE.OS (asset) or a file you added. */
class Rom(val key: String, val title: String, val asset: String?, val file: File?, val by: String? = null, val license: String? = null,
          val source: String? = null, val blurb: String? = null, val licenseAsset: String? = null) {
    val bundled get() = asset != null
    /** The game's file name, which says which console it's for. */
    val fileName: String get() = asset?.substringAfterLast('/') ?: file!!.name
    /** "NES", "Game Boy" or "Game Boy Color". */
    val system: String get() = me.khanamir.lifeos.retro.Console.system(fileName) ?: "NES"
    val isGb get() = system != "NES"
}

/**
 * Where games and their saves live: added games in files/nes/roms, battery saves, save states and
 * "where you left off" in files/nes/saves. Nothing leaves the phone.
 */
object Roms {
    /** Free games whose makers allow sharing them, with their credits and licences. */
    val BUNDLED = listOf(
        Rom("dushlan", "Dushlan", "nes/dushlan.nes", null, by = "Peter McQuillan (2016), music by Teuthida",
            license = "BSD licence (game) · Unlicense (GGSound engine)", source = "https://github.com/soiaf/Dushlan",
            blurb = "Falling-block puzzle with saved pieces, ghost piece and ten-line goals per level", licenseAsset = "nes/LICENSE-dushlan.txt"),
        Rom("libbet", "Libbet and the Magic Floor", "nes/libbet.gb", null, by = "Damian Yerrick (2018), from Martin Korth's Magic Floor",
            license = "zlib licence", source = "https://github.com/pinobatch/libbet",
            blurb = "Game Boy Color puzzle: roll Libbet over the floor tiles to leave tracks, then reach the exit. Jump with A + direction", licenseAsset = "nes/LICENSE-libbet.txt"),
    )

    private fun root(ctx: Context) = File(ctx.filesDir, "nes").also { it.mkdirs() }
    fun romDir(ctx: Context) = File(root(ctx), "roms").also { it.mkdirs() }
    private fun saveDir(ctx: Context) = File(root(ctx), "saves").also { it.mkdirs() }
    fun sav(ctx: Context, r: Rom) = File(saveDir(ctx), r.key + ".sav")
    fun state(ctx: Context, r: Rom) = File(saveDir(ctx), r.key + ".state")
    fun resume(ctx: Context, r: Rom) = File(saveDir(ctx), r.key + ".resume")
    /** Screenshot of where you left off, shown on the games shelf. */
    fun thumb(ctx: Context, r: Rom) = File(saveDir(ctx), r.key + ".png")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("nes", Context.MODE_PRIVATE)
    fun played(ctx: Context, r: Rom) = prefs(ctx).getLong("played_" + r.key, 0L)
    fun markPlayed(ctx: Context, r: Rom) = prefs(ctx).edit().putLong("played_" + r.key, System.currentTimeMillis()).apply()
    fun last(ctx: Context): Rom? = all(ctx).filter { played(ctx, it) > 0 }.maxByOrNull { played(ctx, it) }

    /** Renames an added game; its saves, screenshot and play time move with it. */
    fun rename(ctx: Context, r: Rom, name: String): Boolean {
        val f = r.file ?: return false
        val clean = name.replace(Regex("[\\/:*?\"<>|]"), " ").trim().take(60).ifBlank { return false }
        val to = File(romDir(ctx), "$clean." + f.extension.lowercase()); if (to.exists()) return false
        if (!f.renameTo(to)) return false
        val nr = user(ctx).firstOrNull { it.file == to } ?: return true
        listOf(sav(ctx, r) to sav(ctx, nr), state(ctx, r) to state(ctx, nr), resume(ctx, r) to resume(ctx, nr), thumb(ctx, r) to thumb(ctx, nr)).forEach { (a, b) -> if (a.exists()) a.renameTo(b) }
        val t = played(ctx, r); if (t > 0) prefs(ctx).edit().putLong("played_" + nr.key, t).remove("played_" + r.key).apply()
        return true
    }

    /** Added games: .nes keep their old keys (so saves carry over); Game Boy games get the type in theirs. */
    fun user(ctx: Context): List<Rom> = (romDir(ctx).listFiles() ?: emptyArray())
        .filter { f -> EXT.any { f.name.endsWith(it, true) } }.sortedBy { it.name.lowercase() }
        .map { val ext = it.extension.lowercase(); Rom("u_" + it.nameWithoutExtension.replace(Regex("[^A-Za-z0-9_-]"), "_") + (if (ext == "nes") "" else "_$ext"), it.nameWithoutExtension, null, it) }
    private val EXT = me.khanamir.lifeos.retro.Console.EXTENSIONS

    fun all(ctx: Context) = BUNDLED + user(ctx)
    fun find(ctx: Context, key: String) = all(ctx).firstOrNull { it.key == key }

    fun bytes(ctx: Context, r: Rom): ByteArray = r.asset?.let { ctx.assets.open(it).use { s -> s.readBytes() } } ?: r.file!!.readBytes()

    /** Board number and whether LIFE.OS can play it, read from the file's header. */
    fun info(ctx: Context, r: Rom): Pair<Int, Boolean>? = if (r.isGb) gbInfo(ctx, r) else try {
        val head = ByteArray(16)
        (if (r.asset != null) ctx.assets.open(r.asset) else r.file!!.inputStream()).use { s -> var n = 0; while (n < 16) { val k = s.read(head, n, 16 - n); if (k < 0) break; n += k } }
        val f6 = head[6].toInt() and 0xFF; val f7 = head[7].toInt() and 0xFF
        val nes2 = (f7 and 0x0C) == 0x08; val dirty = !nes2 && (8..15).any { head[it].toInt() != 0 }
        val m = (f6 shr 4) or (if (dirty) 0 else (f7 and 0xF0))
        m to (m in Mapper.SUPPORTED)
    } catch (e: Exception) { null }

    private fun gbInfo(ctx: Context, r: Rom): Pair<Int, Boolean>? = try {
        val head = ByteArray(0x150)
        (if (r.asset != null) ctx.assets.open(r.asset) else r.file!!.inputStream()).use { s -> var n = 0; while (n < head.size) { val k = s.read(head, n, head.size - n); if (k < 0) break; n += k } }
        val t = head[0x147].toInt() and 0xFF
        t to (t in GB_TYPES)
    } catch (e: Exception) { null }
    private val GB_TYPES = setOf(0x00, 0x01, 0x02, 0x03, 0x05, 0x06, 0x08, 0x09, 0x0F, 0x10, 0x11, 0x12, 0x13, 0x19, 0x1A, 0x1B, 0x1C, 0x1D, 0x1E)

    fun delete(ctx: Context, r: Rom) { r.file?.delete(); sav(ctx, r).delete(); state(ctx, r).delete(); resume(ctx, r).delete(); thumb(ctx, r).delete(); prefs(ctx).edit().remove("played_" + r.key).apply() }

    class Imported(val added: List<String>, val failed: List<String>)

    /** Copies picked files in. A .zip is opened and every game inside it is added. Files that aren't NES or Game Boy games are refused. */
    fun import(ctx: Context, uris: List<Uri>): Imported {
        val added = ArrayList<String>(); val failed = ArrayList<String>()
        for (u in uris) {
            val name = displayName(ctx, u) ?: "game"
            try {
                val data = ctx.contentResolver.openInputStream(u)!!.use { s -> readCapped(s, 8 * 1024 * 1024) }
                if (data.size > 4 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()) {
                    var any = false
                    ZipInputStream(data.inputStream()).use { z ->
                        var e = z.nextEntry
                        while (e != null) {
                            if (!e.isDirectory && EXT.any { e.name.endsWith(it, true) }) {
                                val b = readCapped(z, 8 * 1024 * 1024)
                                if (save(ctx, e.name.substringAfterLast('/'), b)) { added.add(e.name.substringAfterLast('/').substringBeforeLast('.')); any = true } else failed.add(e.name)
                            }
                            e = z.nextEntry
                        }
                    }
                    if (!any) failed.add("$name (no game inside)")
                } else if (save(ctx, name, data)) added.add(name.substringBeforeLast('.')) else failed.add(name)
            } catch (e: Exception) { failed.add(name) }
        }
        return Imported(added, failed)
    }

    /** Which console a file is for, from its contents (names can be wrong): "nes", "gb" or "gbc"; null if neither. */
    fun sniff(data: ByteArray): String? {
        if (data.size > 16 && data[0] == 'N'.code.toByte() && data[1] == 'E'.code.toByte() && data[2] == 'S'.code.toByte() && data[3] == 0x1A.toByte())
            return try { Cartridge(data); "nes" } catch (e: Exception) { null }
        return if (me.khanamir.lifeos.gb.GbCart.isGame(data)) (if (me.khanamir.lifeos.gb.GbCart.isColor(data)) "gbc" else "gb") else null
    }

    private fun save(ctx: Context, name: String, data: ByteArray): Boolean {
        val ext = sniff(data) ?: return false
        var base = name.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifBlank { "game" }.take(60)
        var f = File(romDir(ctx), "$base.$ext"); var n = 2
        while (f.exists() && !f.readBytes().contentEquals(data)) { f = File(romDir(ctx), "$base ($n).$ext"); n++ }
        f.writeBytes(data); return true
    }

    private fun readCapped(s: java.io.InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384); var total = 0
        while (true) { val r = s.read(buf); if (r < 0) break; total += r; if (total > max) throw IllegalStateException("too big"); out.write(buf, 0, r) }
        return out.toByteArray()
    }

    private fun displayName(ctx: Context, u: Uri): String? = try {
        ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) { u.lastPathSegment }
}
