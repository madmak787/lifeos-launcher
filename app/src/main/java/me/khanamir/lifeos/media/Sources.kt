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
    fun find(title: String, artist: String, durationMs: Long): List<Line>? {
        val clean = title.replace(Regex("(?i)\\(official.*?\\)|\\[official.*?\\]|\\(lyric.*?\\)|\\(full video.*?\\)|official (music )?video|lyrical|full song|\\| .*$"), "").replace(Regex("\\s+"), " ").trim()
        val key = "$clean|$artist"
        if (cache.containsKey(key)) return cache[key]
        val res = try {
            val q = "https://lrclib.net/api/search?track_name=${MediaNet.enc(clean)}" + if (artist.isNotBlank() && !artist.contains("Topic") && !artist.contains("VEVO")) "&artist_name=${MediaNet.enc(artist.removeSuffix(" - Topic"))}" else ""
            var a = JSONArray(MediaNet.get(q))
            if (a.length() == 0) a = JSONArray(MediaNet.get("https://lrclib.net/api/search?q=${MediaNet.enc(clean)}"))
            val best = (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("syncedLyrics").isNotBlank() || it.optString("plainLyrics").isNotBlank() }
                .minByOrNull { o -> if (durationMs > 0) kotlin.math.abs(o.optDouble("duration", 0.0) * 1000 - durationMs) else 0.0 }
            best?.let { parse(it.optString("syncedLyrics").ifBlank { null }, it.optString("plainLyrics")) }
        } catch (e: Exception) { null }
        cache[key] = res; return res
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
