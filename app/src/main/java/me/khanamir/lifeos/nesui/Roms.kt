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
        val to = File(romDir(ctx), "$clean.nes"); if (to.exists()) return false
        if (!f.renameTo(to)) return false
        val nr = user(ctx).firstOrNull { it.file == to } ?: return true
        listOf(sav(ctx, r) to sav(ctx, nr), state(ctx, r) to state(ctx, nr), resume(ctx, r) to resume(ctx, nr), thumb(ctx, r) to thumb(ctx, nr)).forEach { (a, b) -> if (a.exists()) a.renameTo(b) }
        val t = played(ctx, r); if (t > 0) prefs(ctx).edit().putLong("played_" + nr.key, t).remove("played_" + r.key).apply()
        return true
    }

    fun user(ctx: Context): List<Rom> = (romDir(ctx).listFiles() ?: emptyArray()).filter { it.name.endsWith(".nes", true) }.sortedBy { it.name.lowercase() }
        .map { Rom("u_" + it.nameWithoutExtension.replace(Regex("[^A-Za-z0-9_-]"), "_"), it.nameWithoutExtension, null, it) }

    fun all(ctx: Context) = BUNDLED + user(ctx)
    fun find(ctx: Context, key: String) = all(ctx).firstOrNull { it.key == key }

    fun bytes(ctx: Context, r: Rom): ByteArray = r.asset?.let { ctx.assets.open(it).use { s -> s.readBytes() } } ?: r.file!!.readBytes()

    /** Board number and whether LIFE.OS can play it, read from the file's header. */
    fun info(ctx: Context, r: Rom): Pair<Int, Boolean>? = try {
        val head = ByteArray(16)
        (if (r.asset != null) ctx.assets.open(r.asset) else r.file!!.inputStream()).use { s -> var n = 0; while (n < 16) { val k = s.read(head, n, 16 - n); if (k < 0) break; n += k } }
        val f6 = head[6].toInt() and 0xFF; val f7 = head[7].toInt() and 0xFF
        val nes2 = (f7 and 0x0C) == 0x08; val dirty = !nes2 && (8..15).any { head[it].toInt() != 0 }
        val m = (f6 shr 4) or (if (dirty) 0 else (f7 and 0xF0))
        m to (m in Mapper.SUPPORTED)
    } catch (e: Exception) { null }

    fun delete(ctx: Context, r: Rom) { r.file?.delete(); sav(ctx, r).delete(); state(ctx, r).delete(); resume(ctx, r).delete(); thumb(ctx, r).delete(); prefs(ctx).edit().remove("played_" + r.key).apply() }

    class Imported(val added: List<String>, val failed: List<String>)

    /** Copies picked files in. A .zip is opened and every .nes inside it is added. Files that aren't NES games are refused. */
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
                            if (!e.isDirectory && e.name.endsWith(".nes", true)) {
                                val b = readCapped(z, 8 * 1024 * 1024)
                                if (save(ctx, e.name.substringAfterLast('/'), b)) { added.add(e.name.substringAfterLast('/').removeSuffix(".nes")); any = true } else failed.add(e.name)
                            }
                            e = z.nextEntry
                        }
                    }
                    if (!any) failed.add("$name (no .nes game inside)")
                } else if (save(ctx, name, data)) added.add(name.removeSuffix(".nes").removeSuffix(".NES")) else failed.add(name)
            } catch (e: Exception) { failed.add(name) }
        }
        return Imported(added, failed)
    }

    private fun save(ctx: Context, name: String, data: ByteArray): Boolean {
        try { Cartridge(data) } catch (e: Exception) { return false }
        var base = name.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifBlank { "game" }.take(60)
        var f = File(romDir(ctx), "$base.nes"); var n = 2
        while (f.exists() && !f.readBytes().contentEquals(data)) { f = File(romDir(ctx), "$base ($n).nes"); n++ }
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
