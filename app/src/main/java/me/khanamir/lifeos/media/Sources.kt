package me.khanamir.lifeos.media

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.Net
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

/** Hosts the Media screen talks to. Audio streams and thumbnails come from wherever the station or video lives. */
object MediaNet {
    val HOSTS = setOf("de1.api.radio-browser.info", "nl1.api.radio-browser.info", "at1.api.radio-browser.info", "api.jamendo.com", "lrclib.net")
    fun get(url: String): String { require(java.net.URL(url).host in HOSTS) { "host not allowed" }; return String(Net.get(url, maxBytes = 3_000_000)) }
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}

/** Live internet radio from the community Radio Browser directory. Free, no key. HTTPS streams only. */
object Radio {
    private val servers = listOf("de1", "nl1", "at1")
    private fun query(path: String): List<Track> {
        var last: Exception? = null
        for (s in servers) {
            try {
                val a = JSONArray(MediaNet.get("https://$s.api.radio-browser.info/json/$path"))
                return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("url_resolved").startsWith("https://") && it.optInt("lastcheckok", 1) == 1 }
                    .distinctBy { it.optString("name").lowercase().trim() }
                    .map { o -> Track(o.optString("stationuuid"), o.optString("name").trim(), listOfNotNull(o.optString("country").takeIf { it.isNotBlank() }, o.optString("tags").split(",").take(2).joinToString(", ").takeIf { it.isNotBlank() }).joinToString(" · "),
                        o.optString("favicon").takeIf { it.startsWith("https://") }, o.optString("url_resolved"), "radio") }
            } catch (e: Exception) { last = e }
        }
        throw last ?: IllegalStateException("radio")
    }
    fun hindi() = (query("stations/search?tag=bollywood&order=votes&reverse=true&limit=40&hidebroken=true") + query("stations/search?language=hindi&order=votes&reverse=true&limit=40&hidebroken=true")).distinctBy { it.title.lowercase() }.take(40)
    fun english() = query("stations/search?tagList=pop,hits&order=votes&reverse=true&limit=40&hidebroken=true")
    fun search(q: String) = query("stations/search?name=${MediaNet.enc(q)}&order=votes&reverse=true&limit=30&hidebroken=true")
    /** Stations in one country whose name contains [name], most voted first. */
    fun named(name: String, country: String) = query("stations/search?name=${MediaNet.enc(name)}&countrycode=$country&order=votes&reverse=true&limit=20&hidebroken=true")
}

/**
 * India's big FM brands, found in the Radio Browser directory. Listings are added by listeners, not by the
 * stations, so for each brand LIFE.OS keeps the streams that are online now, puts your city's first, and
 * when none works offers the brand's official app instead. Cached for 12 hours.
 */
object IndiaFM {
    class Brand(val id: String, val name: String, val terms: List<String>, val tagline: String)
    val brands = listOf(
        Brand("mirchi", "Radio Mirchi", listOf("mirchi"), "98.3 FM"),
        Brand("red", "Red FM", listOf("red fm", "redfm"), "93.5 FM"),
        Brand("big", "Big FM", listOf("big fm", "big 92.7", "big92.7"), "92.7 FM"),
        Brand("city", "Radio City", listOf("radio city"), "91.1 FM"),
        Brand("fever", "Fever FM", listOf("fever"), "104 FM"),
        Brand("ishq", "Ishq FM", listOf("ishq"), "104.8 FM"),
        Brand("vividh", "AIR Vividh Bharati", listOf("vividh bharati"), "All India Radio"),
        Brand("gold", "AIR FM Gold", listOf("fm gold"), "All India Radio"),
    )
    class Result(val brand: Brand, val streams: List<Track>)
    @Volatile private var cache: Pair<Long, List<Result>>? = null

    private fun file(ctx: Context) = File(ctx.filesDir, "india_fm.json")

    /** Blocking: every brand with its working streams (empty if none listed right now). */
    fun all(ctx: Context, force: Boolean = false): List<Result> {
        val now = System.currentTimeMillis()
        if (!force) {
            cache?.takeIf { now - it.first < 12 * 3_600_000L }?.let { return it.second }
            readFile(ctx)?.takeIf { now - it.first < 12 * 3_600_000L }?.let { cache = it; return it.second }
        }
        val city = try { me.khanamir.lifeos.widgets.Utility.city(ctx)?.name?.lowercase() } catch (e: Exception) { null }
        val out = brands.map { b ->
            val found = b.terms.flatMap { t -> try { Radio.named(t, "IN") } catch (e: Exception) { emptyList() } }
                .filter { s -> b.terms.any { s.title.lowercase().contains(it) } }
                .distinctBy { it.uri }
                .sortedByDescending { if (city != null && it.title.lowercase().contains(city)) 1 else 0 }
                .map { Track(it.id, it.title, "${b.name} · ${it.artist}".trimEnd(' ', '·'), it.art, it.uri, "radio") }
            Result(b, found.take(8))
        }
        if (out.any { it.streams.isNotEmpty() }) { cache = now to out; writeFile(ctx, now, out) }
        return out
    }
    fun cached(ctx: Context): List<Result>? = cache?.second ?: readFile(ctx)?.also { cache = it }?.second

    private fun writeFile(ctx: Context, at: Long, l: List<Result>) = try {
        file(ctx).writeText(org.json.JSONObject().put("at", at).put("r", JSONArray(l.map { r -> org.json.JSONObject().put("id", r.brand.id).put("s", JSONArray(r.streams.map { it.json() })) })).toString())
    } catch (_: Exception) {}
    private fun readFile(ctx: Context): Pair<Long, List<Result>>? = try {
        val o = org.json.JSONObject(file(ctx).readText()); val a = o.getJSONArray("r")
        o.getLong("at") to (0 until a.length()).mapNotNull { i -> val r = a.getJSONObject(i); brands.firstOrNull { it.id == r.getString("id") }?.let { b -> val s = r.getJSONArray("s"); Result(b, List(s.length()) { Track.from(s.getJSONObject(it)) }) } }
    } catch (e: Exception) { null }

    /** The best stream of each brand that has one, in brand order: what "next" steps through. */
    fun playlist(l: List<Result>) = l.mapNotNull { it.streams.firstOrNull() }
    fun findBrand(q: String) = brands.firstOrNull { b -> b.name.contains(q.trim(), true) || b.terms.any { it.contains(q.trim().lowercase()) || q.trim().lowercase().contains(it) } || b.id == q.trim().lowercase() }
    /** No working stream: send people to the brand's official app in the Play Store. */
    fun officialApp(ctx: Context, b: Brand) {
        val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=${MediaNet.enc(b.name + " official")}&c=apps")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(i) } catch (e: Exception) { try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/search?q=${MediaNet.enc(b.name)}&c=apps")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
    }
}

/** Free, full-length Creative Commons songs from Jamendo. Needs your free client ID (developer.jamendo.com). */
object Jamendo {
    fun available(ctx: Context) = Prefs.get(ctx).jamendoKey.isNotBlank()
    fun tracks(ctx: Context, q: String? = null): List<Track> {
        val k = Prefs.get(ctx).jamendoKey
        val qs = if (q.isNullOrBlank()) "order=popularity_week" else "search=${MediaNet.enc(q)}&order=relevance"
        val a = JSONObject(MediaNet.get("https://api.jamendo.com/v3.0/tracks/?client_id=${MediaNet.enc(k)}&format=json&limit=40&audioformat=mp32&$qs")).getJSONArray("results")
        return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("audio").startsWith("https://") }.map { o ->
            Track("j" + o.optString("id"), o.optString("name"), o.optString("artist_name"), o.optString("image").takeIf { it.startsWith("https://") }, o.optString("audio"), "jamendo", o.optLong("duration") * 1000)
        }
    }
}

/** Songs saved on this phone, through Android's media library. Needs "Music and audio" permission. */
object LocalMusic {
    fun permission() = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO else android.Manifest.permission.READ_EXTERNAL_STORAGE
    fun granted(ctx: Context) = ctx.checkSelfPermission(permission()) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun all(ctx: Context): List<Track> {
        if (!granted(ctx)) return emptyList()
        val out = ArrayList<Track>()
        val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION)
        ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 30000", null, "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(0)).toString()
                val artist = c.getString(2)?.takeIf { it != "<unknown>" } ?: ""
                out.add(Track("l" + c.getLong(0), c.getString(1) ?: "Unknown", artist, uri, uri, "local", c.getLong(3)))
            }
        }
        return out
    }
}

/** Time-synced lyrics from LRCLIB (free, no key) for whatever is playing, in any app. */
object Lyrics {
    class Line(val ms: Long, val text: String)
    private val cache = HashMap<String, List<Line>?>()
    fun clear() = synchronized(cache) { cache.clear() }
    /** Which script a text is mostly written in. */
    enum class Script { LATIN, DEVANAGARI, ARABIC, OTHER }
    fun scriptOf(text: String): Script {
        var lat = 0; var dev = 0; var ara = 0; var oth = 0
        for (ch in text) {
            if (!Character.isLetter(ch)) continue
            val c = ch.code
            when {
                c < 0x250 -> lat++
                c in 0x900..0x97F || c in 0xA8E0..0xA8FF -> dev++
                c in 0x600..0x6FF || c in 0x750..0x77F || c in 0x8A0..0x8FF || c in 0xFB50..0xFDFF || c in 0xFE70..0xFEFF -> ara++
                else -> oth++
            }
        }
        val m = maxOf(lat, dev, ara, oth)
        return when { m == 0 -> Script.OTHER; m == lat -> Script.LATIN; m == dev -> Script.DEVANAGARI; m == ara -> Script.ARABIC; else -> Script.OTHER }
    }

    /**
     * Lyrics for a song. Several people may have uploaded the same song in different scripts, so this keeps the
     * versions written in a script you read (Hindi in Devanagari, or English and romanised Hindi in Latin letters,
     * unless Settings allows any language), prefers time-synced ones, then the closest length. If no such version
     * exists it returns no lyrics rather than show a script you didn't ask for.
     */
    fun find(title: String, artist: String, durationMs: Long, anyScript: Boolean = false): List<Line>? {
        val clean = title.replace(Regex("(?i)\\(official.*?\\)|\\[official.*?\\]|\\(lyric.*?\\)|\\(full video.*?\\)|official (music )?video|lyrical|full song|\\| .*$"), "").replace(Regex("\\s+"), " ").trim()
        val key = "$clean|$artist|$anyScript"
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        val res = try {
            fun fetch(url: String) = JSONArray(MediaNet.get(url)).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            val byArtist = if (artist.isNotBlank() && !artist.contains("Topic") && !artist.contains("VEVO"))
                fetch("https://lrclib.net/api/search?track_name=${MediaNet.enc(clean)}&artist_name=${MediaNet.enc(artist.removeSuffix(" - Topic"))}") else emptyList()
            fun ok(o: org.json.JSONObject): Boolean {
                val txt = o.optString("syncedLyrics").ifBlank { o.optString("plainLyrics") }
                if (txt.isBlank()) return false
                if (durationMs > 0 && o.has("duration") && kotlin.math.abs(o.optDouble("duration", 0.0) * 1000 - durationMs) > 20_000) return false   // a different song or edit
                return anyScript || scriptOf(txt).let { it == Script.LATIN || it == Script.DEVANAGARI }
            }
            var cands = byArtist.filter { ok(it) }
            if (cands.isEmpty()) cands = fetch("https://lrclib.net/api/search?q=${MediaNet.enc(clean)}").filter { ok(it) }   // other uploads of the same song
            val best = cands.sortedWith(compareBy<org.json.JSONObject>({ if (it.optString("syncedLyrics").isNotBlank()) 0 else 1 },
                { if (durationMs > 0) kotlin.math.abs(it.optDouble("duration", 0.0) * 1000 - durationMs) else 0.0 })).firstOrNull()
            best?.let { parse(it.optString("syncedLyrics").ifBlank { null }, it.optString("plainLyrics")) } ?: emptyList()
        } catch (e: Exception) { null }
        if (res != null) synchronized(cache) { cache[key] = res }
        return res
    }
    private fun parse(synced: String?, plain: String): List<Line> {
        if (synced != null) return synced.lines().mapNotNull { l ->
            val m = Regex("^\\[(\\d+):(\\d+(?:\\.\\d+)?)\\](.*)").find(l) ?: return@mapNotNull null
            Line((m.groupValues[1].toLong() * 60_000 + (m.groupValues[2].toDouble() * 1000).toLong()), m.groupValues[3].trim())
        }
        return plain.lines().map { Line(-1, it) }
    }
}

/** What you've played and favourited in the LIFE.OS player. On the phone only. */
object History {
    private fun f(ctx: Context, n: String) = File(ctx.filesDir, n)
    private fun read(ctx: Context, n: String): List<Track> = try { val a = JSONArray(f(ctx, n).readText()); List(a.length()) { Track.from(a.getJSONObject(it)) } } catch (e: Exception) { emptyList() }
    private fun write(ctx: Context, n: String, l: List<Track>) = try { f(ctx, n).writeText(JSONArray(l.map { it.json() }).toString()) } catch (_: Exception) {}
    fun recent(ctx: Context) = read(ctx, "player_history.json")
    fun add(ctx: Context, t: Track) = write(ctx, "player_history.json", (listOf(t) + recent(ctx).filter { it.id != t.id }).take(60))
    fun favourites(ctx: Context) = read(ctx, "player_favs.json")
    fun isFav(ctx: Context, t: Track) = favourites(ctx).any { it.id == t.id }
    fun toggleFav(ctx: Context, t: Track): Boolean { val l = favourites(ctx); val on = l.none { it.id == t.id }; write(ctx, "player_favs.json", if (on) listOf(t) + l else l.filter { it.id != t.id }); return on }
}
