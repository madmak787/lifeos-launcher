package me.khanamir.lifeos.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** One battery reading: when, the level (0..100) and whether it was plugged in. */
data class BatterySample(val t: Long, val level: Int, val plugged: Boolean)

/**
 * Works out when the battery will run out (or be full) from how this phone has actually been used. Plain Kotlin,
 * unit tested.
 *
 * On battery it blends two rates of drain: the last few hours of the current stretch off the charger (what you're
 * doing now: 60%) and the average over every stretch off the charger in the last two days (your usual day: 40%).
 * Either one alone is used when the other doesn't have enough to go on yet.
 */
object BatteryMath {
    private const val H = 3_600_000L
    const val KEEP = 48 * H

    /** Milliseconds until empty, or null if there isn't enough history yet. */
    fun untilEmpty(samples: List<BatterySample>, now: Long, level: Int): Long? {
        if (level <= 0) return 0L
        val s = samples.filter { now - it.t in 0..KEEP }.sortedBy { it.t }
        // The current stretch off the charger: samples since the last plugged one.
        val lastPlug = s.indexOfLast { it.plugged }
        val run = s.drop(lastPlug + 1)
        var recent: Double? = null
        if (run.isNotEmpty()) {
            val start = run.firstOrNull { now - it.t <= 3 * H } ?: run.last()
            val drop = start.level - level; val dur = now - start.t
            if (drop >= 3 && dur >= 15 * 60_000L) recent = drop.toDouble() / dur
            else if (dur >= 90 * 60_000L) recent = drop.coerceAtLeast(1).toDouble() / dur   // a quiet stretch: slow drain
        }
        // Every stretch off the charger in the last two days (the current one up to now).
        var sumDrop = 0.0; var sumDur = 0.0
        var i = 0
        while (i < s.size) {
            if (s[i].plugged) { i++; continue }
            var j = i; while (j + 1 < s.size && !s[j + 1].plugged) j++
            val current = j == s.size - 1 && lastPlug < i
            val endLevel = if (current) level else s[j].level
            val endT = if (current) now else s[j].t
            val d = s[i].level - endLevel; val dur = endT - s[i].t
            if (d > 0 && dur > 0) { sumDrop += d; sumDur += dur }
            i = j + 1
        }
        val long = if (sumDrop >= 5 && sumDur >= H) sumDrop / sumDur else null
        val rate = when {
            recent != null && long != null -> recent * 0.6 + long * 0.4
            recent != null -> recent
            long != null -> long
            else -> return null
        }
        if (rate <= 0) return null
        return (level / rate).toLong().coerceAtMost(7 * 24 * H)
    }

    /** Milliseconds until full from the current stretch on the charger, or null if it's too early to tell. */
    fun untilFull(samples: List<BatterySample>, now: Long, level: Int): Long? {
        if (level >= 100) return 0L
        val s = samples.filter { now - it.t in 0..KEEP }.sortedBy { it.t }
        val lastOff = s.indexOfLast { !it.plugged }
        val run = s.drop(lastOff + 1)
        val start = run.firstOrNull() ?: return null
        val rise = level - start.level; val dur = now - start.t
        if (rise < 2 || dur < 5 * 60_000L) return null
        return ((100 - level) * dur.toDouble() / rise).toLong().coerceAtMost(24 * H)
    }

    /** At the power the phone is drawing right now (its charge counter over its current), if it reports them. */
    fun atCurrentDraw(chargeMicroAh: Int, currentMicroA: Int): Long? {
        val cur = kotlin.math.abs(currentMicroA.toLong())
        if (chargeMicroAh <= 0 || cur !in 50_000L..5_000_000L) return null
        return (chargeMicroAh.toDouble() / cur * H).toLong().coerceAtMost(7 * 24 * H)
    }

    fun encode(s: List<BatterySample>) = s.joinToString(";") { "${it.t},${it.level},${if (it.plugged) 1 else 0}" }
    fun decode(str: String): List<BatterySample> = str.split(';').mapNotNull { p ->
        val f = p.split(','); if (f.size != 3) null else try { BatterySample(f[0].toLong(), f[1].toInt(), f[2] == "1") } catch (e: Exception) { null }
    }
}

/** Keeps the battery history (on this phone only, a few KB) and answers "until when?". */
object BatteryLog {
    private const val KEY = "batLog"
    private var cache: MutableList<BatterySample>? = null

    private fun load(ctx: Context): MutableList<BatterySample> =
        cache ?: BatteryMath.decode(Prefs.get(ctx).sp.getString(KEY, "") ?: "").toMutableList().also { cache = it }

    /** Notes a battery broadcast when the level or the charger changes. */
    @Synchronized fun record(ctx: Context, i: Intent?) {
        i ?: return
        val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (l < 0) return
        val level = l * 100 / sc.coerceAtLeast(1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val s = load(ctx); val now = System.currentTimeMillis()
        val last = s.lastOrNull()
        if (last != null && last.level == level && last.plugged == plugged) return
        s.add(BatterySample(now, level, plugged))
        s.removeAll { now - it.t > BatteryMath.KEEP }
        while (s.size > 400) s.removeAt(0)
        Prefs.get(ctx).sp.edit().putString(KEY, BatteryMath.encode(s)).apply()
    }

    /** Reads the current battery state (sticky broadcast) and notes it. */
    fun now(ctx: Context): Intent? = try { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (e: Exception) { null }?.also { record(ctx, it) }

    class Estimate(val millis: Long, val full: Boolean)

    /** Until empty on battery, until full on the charger; null when there's nothing reliable yet. */
    @Synchronized fun estimate(ctx: Context): Estimate? {
        val i = now(ctx) ?: return null
        val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (l < 0) return null
        val level = l * 100 / sc.coerceAtLeast(1)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val now = System.currentTimeMillis()
        if (plugged) {
            if (st == BatteryManager.BATTERY_STATUS_FULL || level >= 100) return null
            // Android's own prediction first (it knows the charger), then what this charge has done so far.
            val sys = try { bm?.computeChargeTimeRemaining() ?: -1L } catch (e: Exception) { -1L }
            val ms = if (sys > 0) sys else BatteryMath.untilFull(load(ctx), now, level)
            return ms?.let { Estimate(it, true) }
        }
        val ms = BatteryMath.untilEmpty(load(ctx), now, level)
            ?: BatteryMath.atCurrentDraw(bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0, bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0)
        return ms?.let { Estimate(it, false) }
    }

    /** Short, for the panel header: "Till ~11:40 PM", "Till ~9:30 AM Fri", "Full ~1:05 AM", "Lasts 6+ days". */
    fun text(ctx: Context, e: Estimate): String {
        if (!e.full && e.millis > 6 * 24 * 3_600_000L) return "Lasts 6+ days"
        val at = java.time.LocalDateTime.now().plusSeconds(e.millis / 1000)
        val t = at.format(java.time.format.DateTimeFormatter.ofPattern(if (android.text.format.DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a"))
        val day = if (at.toLocalDate() == java.time.LocalDate.now()) "" else " " + at.format(java.time.format.DateTimeFormatter.ofPattern("EEE"))
        return (if (e.full) "Full ~" else "Till ~") + t + day
    }
    /** The same, spelled out for screen readers. */
    fun spoken(ctx: Context, e: Estimate) = text(ctx, e).replace("Till ~", "lasts until about ").replace("Full ~", "full by about ")
}
