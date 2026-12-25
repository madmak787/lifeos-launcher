package me.khanamir.lifeos.planner

import me.khanamir.lifeos.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Everything the Planner keeps, in one JSON pref ("planner"), on the phone only:
 *   habits [{n, d:[iso dates done]}], water {iso: glasses}, waterGoal, mood {iso: 0..4},
 *   money {label, goal, saved}, book {title, page, total}, shelf [titles finished], lines {iso: text},
 *   goals [{n, now, target}]
 * "Top 3 today" is the Today widget's list (pref "directives"), so the two always agree.
 */
class PlannerStore(private val load: (String) -> JSONObject, private val store: (String, JSONObject) -> Unit, private val today: LocalDate = LocalDate.now()) {
    constructor(p: Prefs, today: LocalDate = LocalDate.now()) : this({ p.json(it) }, { k, v -> p.setJson(k, v) }, today)
    private val o: JSONObject = load("planner")
    val iso: String = today.toString()
    fun save() = store("planner", o)

    // ---- Habits ----
    class Habit(val name: String, val done: MutableSet<String>)
    fun habits(): List<Habit> {
        val a = o.optJSONArray("habits") ?: return defaultHabits()
        return (0 until a.length()).map { i -> val h = a.getJSONObject(i); val d = h.optJSONArray("d") ?: JSONArray(); Habit(h.optString("n"), (0 until d.length()).map { d.getString(it) }.toMutableSet()) }
    }
    private fun defaultHabits() = listOf("Move 30 minutes", "Read 20 pages", "Phone down by 10", "Drink water").map { Habit(it, mutableSetOf()) }
    fun setHabits(l: List<Habit>) {
        // Keep only the last 400 days of ticks so the pref stays small.
        val cut = today.minusDays(400).toString()
        o.put("habits", JSONArray(l.map { h -> JSONObject().put("n", h.name).put("d", JSONArray(h.done.filter { it >= cut }.sorted())) })); save()
    }
    fun toggleHabit(i: Int, day: String = iso) { val l = habits(); val h = l.getOrNull(i) ?: return; if (!h.done.add(day)) h.done.remove(day); setHabits(l) }
    fun addHabit(name: String) { if (name.isBlank()) return; setHabits(habits() + Habit(name.trim(), mutableSetOf())) }
    fun renameHabit(i: Int, name: String) { val l = habits().toMutableList(); if (i !in l.indices) return; if (name.isBlank()) l.removeAt(i) else l[i] = Habit(name.trim(), l[i].done); setHabits(l) }
    /** Days in a row up to today (or up to yesterday when today isn't ticked yet). */
    fun streak(h: Habit): Int {
        var d = if (iso in h.done) today else today.minusDays(1); var n = 0
        while (d.toString() in h.done) { n++; d = d.minusDays(1) }
        return n
    }
    /** Share of habit ticks over the last [days] days, 0..1: how the tree grows. */
    fun consistency(days: Int = 30): Float {
        val l = habits(); if (l.isEmpty()) return 0f
        var hit = 0
        for (k in 0 until days) { val d = today.minusDays(k.toLong()).toString(); hit += l.count { d in it.done } }
        return hit.toFloat() / (days * l.size)
    }

    // ---- Water ----
    var waterGoal: Int get() = o.optInt("waterGoal", 8); set(v) { o.put("waterGoal", v.coerceIn(1, 20)); save() }
    var water: Int
        get() = o.optJSONObject("water")?.optInt(iso, 0) ?: 0
        set(v) { o.put("water", JSONObject().put(iso, v.coerceIn(0, 30))); save() }

    // ---- Mood ----
    var mood: Int
        get() = o.optJSONObject("mood")?.optInt(iso, -1) ?: -1
        set(v) { val m = o.optJSONObject("mood") ?: JSONObject(); m.put(iso, v); trim(m, 60); o.put("mood", m); save() }
    fun moods(days: Int): List<Int> { val m = o.optJSONObject("mood") ?: JSONObject(); return (days - 1 downTo 0).map { m.optInt(today.minusDays(it.toLong()).toString(), -1) } }

    // ---- Money goal ----
    var moneyLabel: String get() = o.optJSONObject("money")?.optString("label")?.ifBlank { null } ?: "Savings goal"; set(v) { money().put("label", v); save() }
    var moneyGoal: Double get() = o.optJSONObject("money")?.optDouble("goal", 100000.0) ?: 100000.0; set(v) { money().put("goal", v.coerceAtLeast(1.0)); save() }
    var moneySaved: Double get() = o.optJSONObject("money")?.optDouble("saved", 0.0) ?: 0.0; set(v) { money().put("saved", v.coerceAtLeast(0.0)); save() }
    private fun money(): JSONObject = o.optJSONObject("money") ?: JSONObject().also { o.put("money", it) }

    // ---- Reading ----
    var bookTitle: String get() = o.optJSONObject("book")?.optString("title") ?: ""; set(v) { book().put("title", v); save() }
    var bookPage: Int get() = o.optJSONObject("book")?.optInt("page", 0) ?: 0; set(v) { book().put("page", v.coerceIn(0, bookTotal)); save() }
    var bookTotal: Int get() = o.optJSONObject("book")?.optInt("total", 300) ?: 300; set(v) { book().put("total", v.coerceIn(1, 5000)); save() }
    private fun book(): JSONObject = o.optJSONObject("book") ?: JSONObject().also { o.put("book", it) }
    fun shelf(): List<String> { val a = o.optJSONArray("shelf") ?: return emptyList(); return (0 until a.length()).map { a.getString(it) } }
    /** Puts the current book on the shelf and clears it for the next one. */
    fun finishBook() { val t = bookTitle.ifBlank { "A book" }; o.put("shelf", JSONArray((shelf() + t).takeLast(40))); o.put("book", JSONObject().put("title", "").put("page", 0).put("total", 300)); save() }

    // ---- One line a day ----
    var line: String
        get() = o.optJSONObject("lines")?.optString(iso) ?: ""
        set(v) { val m = o.optJSONObject("lines") ?: JSONObject(); if (v.isBlank()) m.remove(iso) else m.put(iso, v.trim()); o.put("lines", m); save() }
    /** Earlier lines, newest first: (date, text). */
    fun lines(n: Int): List<Pair<String, String>> {
        val m = o.optJSONObject("lines") ?: return emptyList()
        return m.keys().asSequence().filter { it != iso }.sortedDescending().take(n).map { it to m.optString(it) }.toList()
    }

    // ---- Goals ----
    class Goal(val name: String, val now: Int, val target: Int)
    fun goals(): List<Goal> {
        val a = o.optJSONArray("goals") ?: return listOf(Goal("Run a half marathon", 0, 21), Goal("Read 20 books", shelf().size, 20))
        return (0 until a.length()).map { val g = a.getJSONObject(it); Goal(g.optString("n"), g.optInt("now"), g.optInt("target", 1).coerceAtLeast(1)) }
    }
    fun setGoals(l: List<Goal>) { o.put("goals", JSONArray(l.map { JSONObject().put("n", it.name).put("now", it.now).put("target", it.target) })); save() }

    // ---- Life balance wheel: how each area of life feels, 1..10 ----
    val areas = listOf("Health", "Career", "Money", "Family", "Friends", "Growth", "Fun", "Mind")
    fun balance(): IntArray { val b = o.optJSONObject("balance") ?: JSONObject(); return IntArray(areas.size) { b.optInt(areas[it], 5).coerceIn(1, 10) } }
    fun setBalance(i: Int, v: Int) { val b = o.optJSONObject("balance") ?: JSONObject(); b.put(areas[i], v.coerceIn(1, 10)); o.put("balance", b); save() }

    // ---- Vision board: short words or phrases for the year ----
    fun vision(): List<String> { val a = o.optJSONArray("vision") ?: return listOf("Fit and strong", "Dubai role", "Read 20 books", "Calm mornings", "Family trip"); return (0 until a.length()).map { a.getString(it) } }
    fun setVision(l: List<String>) { o.put("vision", JSONArray(l.filter { it.isNotBlank() }.take(12))); save() }

    /** Share of habits ticked on [day], 0..1 (for the month calendar). */
    fun dayShare(day: LocalDate): Float { val l = habits(); if (l.isEmpty()) return 0f; val d = day.toString(); return l.count { d in it.done }.toFloat() / l.size }

    // ---- Living view: the scene at the top of the Planner ----
    /** 0 Meadow, 1 Koi pond, 2 Night sky, 3 Coral reef, 4 Winter village. */
    var view: Int get() = o.optInt("view", 0); set(v) { o.put("view", v.coerceIn(0, 4)); save() }

    // ---- Sleep: hours per night (the night before each date) ----
    var sleep: Float
        get() = (o.optJSONObject("sleep")?.optDouble(iso, -1.0) ?: -1.0).toFloat()
        set(v) { val m = o.optJSONObject("sleep") ?: JSONObject(); m.put(iso, Math.round(v.coerceIn(0f, 14f) * 4) / 4.0); trim(m, 60); o.put("sleep", m); save() }
    var sleepGoal: Float get() = o.optDouble("sleepGoal", 8.0).toFloat(); set(v) { o.put("sleepGoal", v.coerceIn(4f, 12f).toDouble()); save() }
    fun sleeps(days: Int): List<Float> { val m = o.optJSONObject("sleep") ?: JSONObject(); return (days - 1 downTo 0).map { m.optDouble(today.minusDays(it.toLong()).toString(), -1.0).toFloat() } }

    // ---- Energy (0..100) and three good things, per day ----
    var energy: Int
        get() = o.optJSONObject("energy")?.optInt(iso, -1) ?: -1
        set(v) { val m = o.optJSONObject("energy") ?: JSONObject(); m.put(iso, v.coerceIn(0, 100)); trim(m, 60); o.put("energy", m); save() }
    fun goods(): List<String> { val a = o.optJSONObject("goods")?.optJSONArray(iso) ?: return emptyList(); return (0 until a.length()).map { a.getString(it) } }
    fun setGoods(l: List<String>) { val m = o.optJSONObject("goods") ?: JSONObject(); m.put(iso, JSONArray(l.filter { it.isNotBlank() }.take(3))); trim(m, 120); o.put("goods", m); save() }

    // ---- Level: grows with everything you keep up (worked out from your history, so it never double-counts) ----
    fun xp(): Int {
        var x = 0
        habits().forEach { x += it.done.size * 10 }
        x += shelf().size * 60
        goals().forEach { x += it.now * 6 }
        x += (o.optJSONObject("lines")?.length() ?: 0) * 5
        x += (o.optJSONObject("goods")?.length() ?: 0) * 4
        x += (o.optJSONObject("sleep")?.length() ?: 0) * 3
        x += (o.optJSONObject("mood")?.length() ?: 0) * 3
        return x
    }
    /** Level for [xp]: each level needs a little more than the last (level 2 at 60, 5 at 600, 10 at 2,700…). */
    fun level(x: Int = xp()): Int { var l = 1; while (need(l + 1) <= x) l++; return l }
    fun need(l: Int) = 30 * (l - 1) * l
    val LEVEL_NAMES = listOf("Seedling", "Sprout", "Bud", "Bloom", "Meadow", "Thicket", "Grove", "Orchard", "Glade", "Woodland", "Wildwood", "Old forest", "Evergreen")
    fun levelName(l: Int) = LEVEL_NAMES[((l - 1) / 1).coerceAtMost(LEVEL_NAMES.size - 1)]
    /** The last level you were shown, so a new one can be celebrated once. */
    var seenLevel: Int get() = o.optInt("seenLevel", 0); set(v) { o.put("seenLevel", v); save() }

    // ---- Wallet: what you spend, against a monthly budget ----
    class Spend(val day: String, val amount: Double, val what: String)
    var budget: Double get() = o.optDouble("budget", 30000.0); set(v) { o.put("budget", v.coerceAtLeast(1.0)); save() }
    fun spends(): List<Spend> { val a = o.optJSONArray("spends") ?: return emptyList()
        return (0 until a.length()).map { val x = a.getJSONObject(it); Spend(x.optString("d"), x.optDouble("a"), x.optString("w")) } }
    fun addSpend(amount: Double, what: String) {
        if (amount <= 0) return
        // Keep about four months so the pref stays small.
        val cut = today.minusDays(120).toString()
        val l = spends().filter { it.day >= cut } + Spend(iso, amount, what.trim().ifBlank { "Other" })
        o.put("spends", JSONArray(l.map { JSONObject().put("d", it.day).put("a", it.amount).put("w", it.what) })); save()
    }
    fun undoSpend() { val l = spends().dropLast(1); o.put("spends", JSONArray(l.map { JSONObject().put("d", it.day).put("a", it.amount).put("w", it.what) })); save() }
    /** Spent so far this calendar month. */
    fun monthSpent(): Double { val m = iso.take(7); return spends().filter { it.day.startsWith(m) }.sumOf { it.amount } }
    /** Spending for each of the last [days] days, oldest first. */
    fun daily(days: Int): List<Double> { val by = spends().groupBy { it.day }; return (days - 1 downTo 0).map { k -> by[today.minusDays(k.toLong()).toString()]?.sumOf { it.amount } ?: 0.0 } }
    /** This month's biggest kinds of spending: (what, total), largest first. */
    fun topKinds(n: Int): List<Pair<String, Double>> { val m = iso.take(7); return spends().filter { it.day.startsWith(m) }.groupBy { it.what }.map { it.key to it.value.sumOf { s -> s.amount } }.sortedByDescending { it.second }.take(n) }

    // ---- Top 3 (the Today widget's list) ----
    class Task(val text: String, val done: Boolean)
    fun top3(): List<Task> {
        val d = load("directives"); if (d.optString("date") != iso) return emptyList()
        val a = d.optJSONArray("items") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("t").isNotBlank() }.map { Task(it.optString("t"), it.optBoolean("d")) }
    }
    fun setTop3(l: List<Task>) { store("directives", JSONObject().put("date", iso).put("items", JSONArray(l.map { JSONObject().put("t", it.text).put("d", it.done) }))) }

    /**
     * Today's score, 0..100: Top 3 done 40, habits ticked 30, water 20, a journal line 10. A part with nothing set
     * up yet (no tasks, no habits) doesn't count against you; its weight goes to the others.
     */
    fun score(): Int {
        val parts = ArrayList<Pair<Float, Float>>()   // weight, 0..1
        val t = top3(); if (t.isNotEmpty()) parts += 40f to t.count { it.done }.toFloat() / t.size
        val h = habits(); if (h.isNotEmpty()) parts += 30f to h.count { iso in it.done }.toFloat() / h.size
        parts += 20f to (water.toFloat() / waterGoal).coerceAtMost(1f)
        parts += 10f to (if (line.isNotBlank()) 1f else 0f)
        val w = parts.sumOf { it.first.toDouble() }
        return if (w == 0.0) 0 else Math.round(parts.sumOf { (it.first * it.second).toDouble() } / w * 100).toInt()
    }

    private fun trim(m: JSONObject, keep: Int) { val ks = m.keys().asSequence().toList().sorted(); ks.dropLast(keep).forEach { m.remove(it) } }
}
