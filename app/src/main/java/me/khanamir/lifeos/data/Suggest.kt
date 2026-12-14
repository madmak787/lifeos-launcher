package me.khanamir.lifeos.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import me.khanamir.lifeos.feed.Net
import org.json.JSONArray
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/**
 * App suggestions worked out on the phone, from when you open apps:
 *  - time of day (an app you open around 9 every morning ranks high at 9),
 *  - weekday vs weekend,
 *  - what you opened just before (WhatsApp → Camera),
 *  - whether headphones are connected (music apps when they are).
 * Recent launches count more than old ones (half weight every 14 days). Data: LIFE.OS's own launch log
 * (kept in app storage, last 800 launches) plus Android's usage events when usage access is on.
 * Nothing is uploaded.
 */
object Suggest {

    private val main by lazy { Handler(Looper.getMainLooper()) }
    private fun file(ctx: Context) = File(ctx.filesDir, "launch_log.json")
    @Volatile private var lastKey: Pair<String, Long>? = null

    fun headphones(ctx: Context): Boolean = try {
        ctx.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any {
            it.type in setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_USB_HEADSET, 26 /* TYPE_BLE_HEADSET */)
        } ?: false
    } catch (e: Exception) { false }

    /** Called on every launch from LIFE.OS. */
    fun log(ctx: Context, pkg: String) {
        val now = System.currentTimeMillis()
        val prev = lastKey?.takeIf { now - it.second < 10 * 60_000L && it.first != pkg }?.first
        lastKey = pkg to now
        val hp = if (headphones(ctx)) 1 else 0
        val app = ctx.applicationContext
        Net.io.execute {
            synchronized(this) {
                try {
                    val f = file(app)
                    val a = try { JSONArray(f.readText()) } catch (e: Exception) { JSONArray() }
                    a.put(JSONArray().put(pkg).put(now).put(prev ?: "").put(hp))
                    val keep = JSONArray(); for (i in maxOf(0, a.length() - 800) until a.length()) keep.put(a.get(i))
                    f.writeText(keep.toString())
                } catch (e: Exception) { Diag.caught("suggest log", e) }
            }
            cacheAt = 0L
        }
    }

    fun clear(ctx: Context) { synchronized(this) { file(ctx).delete() }; cache = emptyList(); cacheAt = 0L; lastKey = null }

    private fun own(ctx: Context): List<SuggestEv> = try {
        val a = JSONArray(file(ctx).readText())
        (0 until a.length()).map { a.getJSONArray(it) }.map { SuggestEv(it.getString(0), it.getLong(1), it.optString(2).ifBlank { null }, it.optInt(3, -1)) }
    } catch (e: Exception) { emptyList() }

    /** Foreground events from Android's usage history (last 21 days), with "what came before" worked out. */
    private fun usage(ctx: Context): List<SuggestEv> {
        if (!AppRepository.get(ctx).hasUsageAccess()) return emptyList()
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return emptyList()
        val now = System.currentTimeMillis()
        val ev = usm.queryEvents(now - 21L * 86_400_000L, now)
        val e = UsageEvents.Event()
        val out = ArrayList<SuggestEv>()
        var lastPkg: String? = null; var lastT = 0L
        val skip = setOf(ctx.packageName, "com.android.systemui", "android")
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            val p = e.packageName ?: continue
            if (p in skip) continue
            if (p == lastPkg && e.timeStamp - lastT < 5 * 60_000L) { lastT = e.timeStamp; continue }   // same session
            out.add(SuggestEv(p, e.timeStamp, lastPkg?.takeIf { e.timeStamp - lastT < 10 * 60_000L }, -1))
            lastPkg = p; lastT = e.timeStamp
        }
        return out
    }

    // ---- Cached, computed in the background -----------------------------------------------------------
    @Volatile private var cache: List<SuggestPick> = emptyList()
    @Volatile private var cacheAt = 0L
    @Volatile private var busy = false
    @Volatile private var hpAt = false
    @Volatile private var usageCache: Pair<Long, List<SuggestEv>>? = null

    /** Why the first suggestion is there, for the row's caption. */
    @Volatile var reason: String = ""; private set

    /** Instant: last known suggestions as visible apps; recomputes off the main thread every 10 minutes or when context changes. */
    fun cached(ctx: Context, n: Int, onUpdate: () -> Unit): List<AppEntry> {
        val hpNow = headphones(ctx)
        if (!busy && (System.currentTimeMillis() - cacheAt > 10 * 60_000L || hpNow != hpAt)) {
            busy = true; hpAt = hpNow
            val app = ctx.applicationContext
            Net.io.execute {
                val r = try {
                    val now = System.currentTimeMillis()
                    val u = usageCache?.takeIf { now - it.first < 30 * 60_000L }?.second ?: usage(app).also { usageCache = now to it }
                    val evs = own(app) + u
                    if (evs.size < 20) emptyList() else {
                        val home = app.packageManager.resolveActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
                        val last = lastKey?.takeIf { now - it.second < 10 * 60_000L }?.first
                        SuggestRank.rank(evs, now, ZoneId.systemDefault(), last, hpNow, setOfNotNull(home, app.packageName))
                    }
                } catch (e: Exception) { Diag.caught("suggest", e); cache }
                main.post {
                    busy = false; cacheAt = System.currentTimeMillis()
                    val changed = r.map { it.pkg } != cache.map { it.pkg }
                    cache = r
                    if (changed) onUpdate()
                }
            }
        }
        val repo = AppRepository.get(ctx)
        val vis = repo.visible().filter { !it.isPrivate }.groupBy { it.pkg }
        val picks = cache.mapNotNull { p -> vis[p.pkg]?.let { l -> (l.firstOrNull { !it.isWork } ?: l.first()) to p } }.take(n)
        val lastLabel = lastKey?.first?.let { k -> vis[k]?.firstOrNull()?.label }
        reason = when (picks.firstOrNull()?.second?.why) {
            "after" -> if (lastLabel != null) "Often after $lastLabel" else "For right now"
            "headphones" -> "Headphones on"
            null -> ""
            else -> "For this time of day"
        }
        return picks.map { it.first }
    }
    fun invalidate() { cacheAt = 0L }
}

class SuggestEv(val pkg: String, val t: Long, val prev: String?, val hp: Int)   // hp: 1 headphones, 0 none, -1 unknown
class SuggestPick(val pkg: String, val score: Double, val why: String)

/** The scoring, free of Android classes so it runs in unit tests. */
object SuggestRank {
    /**
     * Pure ranking, kept separate so it can be unit-tested.
     * [last] is the app opened most recently (within 10 minutes), if any.
     */
    fun rank(events: List<SuggestEv>, now: Long, zone: ZoneId, last: String?, hpNow: Boolean, exclude: Set<String> = emptySet()): List<SuggestPick> {
        val nowZ = Instant.ofEpochMilli(now).atZone(zone)
        val nowMin = nowZ.hour * 60 + nowZ.minute
        val weekend = nowZ.dayOfWeek == DayOfWeek.SATURDAY || nowZ.dayOfWeek == DayOfWeek.SUNDAY
        val time = HashMap<String, Double>(); val after = HashMap<String, Double>(); val hp = HashMap<String, Double>()
        for (e in events) {
            if (e.pkg in exclude || e.t > now) continue
            val days = (now - e.t) / 86_400_000.0
            val w = 0.5.pow(days / 14.0)
            val z = Instant.ofEpochMilli(e.t).atZone(zone)
            var d = abs(z.hour * 60 + z.minute - nowMin); d = min(d, 1440 - d)
            val k = exp(-0.5 * (d / 75.0).pow(2))
            val sameDay = (z.dayOfWeek == DayOfWeek.SATURDAY || z.dayOfWeek == DayOfWeek.SUNDAY) == weekend
            time[e.pkg] = (time[e.pkg] ?: 0.0) + w * k * (if (sameDay) 1.0 else 0.35)
            if (last != null && e.prev == last) after[e.pkg] = (after[e.pkg] ?: 0.0) + w * 3.0
            if (hpNow && e.hp == 1) hp[e.pkg] = (hp[e.pkg] ?: 0.0) + w * 1.5
        }
        val keys = time.keys + after.keys + hp.keys
        return keys.filter { it != last }.map { k ->
            val t = time[k] ?: 0.0; val a = after[k] ?: 0.0; val h = hp[k] ?: 0.0
            val why = when { a >= t && a >= h && a > 0 -> "after"; h > t && h > 0 -> "headphones"; else -> "time" }
            SuggestPick(k, t + a + h, why)
        }.filter { it.score > 0.15 }.sortedByDescending { it.score }
    }

}
