package me.khanamir.lifeos.phone

import java.util.Calendar
import java.util.Locale

/**
 * Call-history maths with no Android in it (so it is unit-tested): reading a date typed in search, the time between
 * calls, a number's summary, and whether a missed call was returned.
 */
object CallHistory {
    /** Call types, as in CallLog.Calls. */
    const val INCOMING = 1; const val OUTGOING = 2; const val MISSED = 3; const val VOICEMAIL = 4; const val REJECTED = 5; const val BLOCKED = 6

    class Call(val type: Int, val date: Long, val duration: Long)

    /** A span of days: [from, to) in ms, with a label like "23 Dec" or "This week". */
    class Range(val from: Long, val to: Long, val label: String) {
        operator fun contains(t: Long) = t >= from && t < to
    }

    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val DAYS = listOf("sun", "mon", "tue", "wed", "thu", "fri", "sat")

    private fun startOfDay(t: Long): Calendar = Calendar.getInstance().apply {
        timeInMillis = t; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }

    fun day(t: Long): Range {
        val c = startOfDay(t); val from = c.timeInMillis; c.add(Calendar.DAY_OF_MONTH, 1)
        return Range(from, c.timeInMillis, dayLabel(from))
    }

    fun dayLabel(t: Long, now: Long = System.currentTimeMillis()): String {
        val a = startOfDay(t).timeInMillis; val today = startOfDay(now).timeInMillis
        val y = startOfDay(now).apply { add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis
        return when (a) {
            today -> "Today"; y -> "Yesterday"
            else -> java.text.SimpleDateFormat(if (Calendar.getInstance().apply { timeInMillis = a }.get(Calendar.YEAR) == Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)) "EEE, d MMM" else "d MMM yyyy", Locale.getDefault()).format(a)
        }
    }

    /** Days [from day, to day] inclusive. */
    fun span(fromDay: Long, toDay: Long, label: String? = null): Range {
        val a = startOfDay(minOf(fromDay, toDay)).timeInMillis
        val b = startOfDay(maxOf(fromDay, toDay)).apply { add(Calendar.DAY_OF_MONTH, 1) }.timeInMillis
        val f = java.text.SimpleDateFormat("d MMM", Locale.getDefault())
        return Range(a, b, label ?: if (b - a <= 86_400_000L + 3_600_000L) dayLabel(a) else f.format(a) + " – " + f.format(b - 1))
    }

    /**
     * A date typed in search: "today", "yesterday", "monday" (the latest one), "this week", "last week", "this month",
     * "december" / "dec" (the latest one), "23 dec", "dec 23", "23 december 2025", "23/12", "23-12-2025", "23.12.25".
     * Day first, as written in India. Anything that isn't clearly a date gives null, so names still search normally.
     */
    fun parseDate(text: String, now: Long = System.currentTimeMillis()): Range? {
        val t = text.trim().lowercase(Locale.ROOT).replace(",", " ").replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return null
        val today = startOfDay(now)
        when (t) {
            "today" -> return day(now).let { Range(it.from, it.to, "Today") }
            "yesterday" -> return day(today.timeInMillis - 1).let { Range(it.from, it.to, "Yesterday") }
            "this week" -> { val c = startOfDay(now); c.set(Calendar.DAY_OF_WEEK, c.firstDayOfWeek); if (c.timeInMillis > now) c.add(Calendar.DAY_OF_MONTH, -7); return Range(c.timeInMillis, today.timeInMillis + 86_400_000L, "This week") }
            "last week" -> { val c = startOfDay(now); c.set(Calendar.DAY_OF_WEEK, c.firstDayOfWeek); if (c.timeInMillis > now) c.add(Calendar.DAY_OF_MONTH, -7); val end = c.timeInMillis; c.add(Calendar.DAY_OF_MONTH, -7); return Range(c.timeInMillis, end, "Last week") }
            "this month" -> { val c = startOfDay(now); c.set(Calendar.DAY_OF_MONTH, 1); return Range(c.timeInMillis, today.timeInMillis + 86_400_000L, "This month") }
            "last month" -> { val c = startOfDay(now); c.set(Calendar.DAY_OF_MONTH, 1); val end = c.timeInMillis; c.add(Calendar.MONTH, -1); return Range(c.timeInMillis, end, "Last month") }
        }
        // Weekday name: the latest such day, today included.
        DAYS.indexOfFirst { t.length >= 3 && (t == it || (t.startsWith(it) && fullDay(t))) }.takeIf { it >= 0 }?.let { d ->
            val c = startOfDay(now); while (c.get(Calendar.DAY_OF_WEEK) - 1 != d) c.add(Calendar.DAY_OF_MONTH, -1)
            return day(c.timeInMillis)
        }
        // Numeric: 23/12, 23-12-2025, 23.12.25
        Regex("^(\\d{1,2})[/.-](\\d{1,2})(?:[/.-](\\d{2}|\\d{4}))?$").find(t)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt() - 1
            val y = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 100) 2000 + it else it }
            return dateOf(d, mo, y, now)
        }
        // Words: "23 dec", "dec 23", "23 december 2025", "december"
        val parts = t.split(" ")
        val mi = parts.indexOfFirst { monthOf(it) != null }
        if (mi < 0) return null
        val mo = monthOf(parts[mi])!!
        val nums = parts.filterIndexed { i, _ -> i != mi }
        if (nums.any { it.toIntOrNull() == null && it.trimEnd('s', 't', 'n', 'd', 'r', 'h').toIntOrNull() == null }) return null
        val ints = nums.map { (it.toIntOrNull() ?: it.trimEnd('s', 't', 'n', 'd', 'r', 'h').toInt()) }
        val dayN = ints.firstOrNull { it in 1..31 }
        val year = ints.firstOrNull { it >= 1990 }
        if (ints.size > 2 || (ints.isNotEmpty() && dayN == null && year == null)) return null
        if (dayN == null) {
            // A whole month: the latest one that has started.
            val c = startOfDay(now); c.set(Calendar.DAY_OF_MONTH, 1)
            if (year != null) c.set(Calendar.YEAR, year) else if (mo > c.get(Calendar.MONTH)) c.add(Calendar.YEAR, -1)
            c.set(Calendar.MONTH, mo); val from = c.timeInMillis; c.add(Calendar.MONTH, 1)
            return Range(from, c.timeInMillis, java.text.SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(from))
        }
        return dateOf(dayN, mo, year, now)
    }

    private fun fullDay(t: String) = listOf("sunday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday").any { it.startsWith(t) }
    private fun monthOf(w: String): Int? {
        if (w.length < 3) return null
        val full = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        return full.indexOfFirst { it.startsWith(w) }.takeIf { it >= 0 } ?: MONTHS.indexOf(w.take(3)).takeIf { it >= 0 && w == "sept" }
    }

    /** A calendar date; with no year, the latest one not in the future. */
    private fun dateOf(d: Int, mo: Int, y: Int?, now: Long): Range? {
        if (mo !in 0..11 || d !in 1..31) return null
        val c = startOfDay(now); c.isLenient = false
        try {
            c.set(Calendar.DAY_OF_MONTH, 1); c.set(Calendar.MONTH, mo)
            if (y != null) c.set(Calendar.YEAR, y)
            if (d > c.getActualMaximum(Calendar.DAY_OF_MONTH)) return null
            c.set(Calendar.DAY_OF_MONTH, d); c.timeInMillis
            if (y == null && c.timeInMillis > now) { c.add(Calendar.YEAR, -1); if (d > c.getActualMaximum(Calendar.DAY_OF_MONTH)) return null }
        } catch (_: Exception) { return null }
        return day(c.timeInMillis)
    }

    /** "45 sec", "12 min", "2 h 14 min", "3 days", "5 days 2 h". */
    fun gap(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return when {
            s < 60 -> "$s sec"
            s < 3600 -> "${s / 60} min"
            s < 86_400 -> "${s / 3600} h" + if ((s % 3600) / 60 > 0) " ${(s % 3600) / 60} min" else ""
            s < 7 * 86_400 -> "${s / 86_400} day" + (if (s / 86_400 > 1) "s" else "") + if ((s % 86_400) / 3600 > 0) " ${(s % 86_400) / 3600} h" else ""
            else -> "${s / 86_400} days"
        }
    }

    fun answered(c: Call) = c.type == INCOMING || c.type == OUTGOING && c.duration > 0
    fun isMissed(c: Call) = c.type == MISSED || c.type == REJECTED

    /**
     * For a missed call: how long until you called back or they reached you (an outgoing call, or an answered incoming
     * one). Null means not yet. [calls] newest first, as the call log returns them.
     */
    fun returnedAfter(calls: List<Call>, i: Int): Long? {
        val m = calls[i]; if (!isMissed(m)) return null
        for (k in i - 1 downTo 0) { val c = calls[k]; if (c.type == OUTGOING || (c.type == INCOMING && c.duration > 0)) return c.date - m.date }
        return null
    }

    class Summary(
        val total: Int, val incoming: Int, val outgoing: Int, val missed: Int,
        val talk: Long, val longest: Long, val average: Long,
        val first: Long, val last: Long, val usualGap: Long?, val usualTime: String?, val unreturned: Int
    )

    /** [calls] newest first. */
    fun summary(calls: List<Call>): Summary? {
        if (calls.isEmpty()) return null
        val talked = calls.filter { it.duration > 0 }
        val gaps = calls.zipWithNext { a, b -> a.date - b.date }.filter { it > 0 }.sorted()
        // Part of the day with the most calls, when there's enough to say.
        val parts = calls.groupingBy { part(it.date) }.eachCount()
        val top = parts.maxByOrNull { it.value }
        val usual = if (calls.size >= 4 && top != null && top.value * 2 > calls.size) top.key else null
        var unret = 0
        calls.indices.forEach { if (isMissed(calls[it]) && returnedAfter(calls, it) == null) unret++ }
        // Only the missed calls since your last answered or outgoing call are still waiting.
        val lastContact = calls.indexOfFirst { answered(it) }
        val waiting = if (lastContact < 0) unret else calls.take(lastContact).count { isMissed(it) }
        return Summary(
            calls.size, calls.count { it.type == INCOMING }, calls.count { it.type == OUTGOING }, calls.count { isMissed(it) },
            talked.sumOf { it.duration }, talked.maxOfOrNull { it.duration } ?: 0, if (talked.isEmpty()) 0 else talked.sumOf { it.duration } / talked.size,
            calls.last().date, calls.first().date, if (gaps.size >= 2) gaps[gaps.size / 2] else null, usual, waiting
        )
    }

    fun part(t: Long): String = when (Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "mornings"; in 12..16 -> "afternoons"; in 17..21 -> "evenings"; else -> "nights" }
}
