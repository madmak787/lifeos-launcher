package me.khanamir.lifeos.search

import android.content.Intent
import android.provider.Settings
import me.khanamir.lifeos.data.AppEntry
import java.math.BigDecimal
import java.math.MathContext
import java.util.Locale
import kotlin.math.abs

/** Offline search: apps, calculator, unit converter, settings commands. */
object Search {
    sealed class Result {
        class App(val e: AppEntry, val score: Int) : Result()
        class Calc(val expr: String, val value: String) : Result()
        class Convert(val text: String, val value: String) : Result()
        class Command(val title: String, val detail: String, val intent: Intent?, val action: Int = -1, val run: (() -> Unit)? = null, val closeAfter: Boolean = false) : Result()
        class Web(val q: String) : Result()
    }

    fun run(q0: String, apps: List<AppEntry>): List<Result> {
        val q = q0.trim()
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<Result>()
        Calc.eval(q)?.let { out.add(Result.Calc(q, it)) }
        Units.convert(q)?.let { out.add(Result.Convert(it.first, it.second)) }
        apps.mapNotNull { e -> score(e.label, q)?.let { Result.App(e, it) } }.sortedBy { it.score }.take(24).forEach { out.add(it) }
        commands.filter { c -> c.keys.any { it.startsWith(q.lowercase(Locale.ROOT)) } || score(c.title, q) != null }
            .take(4).forEach { out.add(Result.Command(it.title, it.detail, it.intent, it.action)) }
        out.add(Result.Web(q))
        return out
    }

    /** Lower is better. Prefix, word initials, word prefix, substring, then loose subsequence. */
    fun score(label: String, q: String): Int? {
        val l = label.lowercase(Locale.ROOT); val s = q.lowercase(Locale.ROOT)
        if (l == s) return 0
        if (l.startsWith(s)) return 1
        val words = l.split(Regex("[\\s\\-_.:&]+")).filter { it.isNotEmpty() }
        if (words.joinToString("") { it.take(1) }.startsWith(s)) return 2
        if (words.any { it.startsWith(s) }) return 3
        if (l.contains(s)) return 4
        if (s.length < 2) return null
        var i = 0; for (ch in l) if (i < s.length && ch == s[i]) i++
        return if (i == s.length) 6 else null
    }

    class Cmd(val title: String, val detail: String, val keys: List<String>, val intent: Intent?, val action: Int = -1)
    val commands = listOf(
        Cmd("Wi-Fi", "Android settings", listOf("wifi", "wi-fi", "internet"), Intent(Settings.ACTION_WIFI_SETTINGS)),
        Cmd("Bluetooth", "Android settings", listOf("bluetooth", "bt"), Intent(Settings.ACTION_BLUETOOTH_SETTINGS)),
        Cmd("Display", "Android settings", listOf("display", "brightness", "screen"), Intent(Settings.ACTION_DISPLAY_SETTINGS)),
        Cmd("Sound", "Android settings", listOf("sound", "volume", "ringtone"), Intent(Settings.ACTION_SOUND_SETTINGS)),
        Cmd("Battery", "Android settings", listOf("battery", "power"), Intent(Intent.ACTION_POWER_USAGE_SUMMARY)),
        Cmd("Apps", "Android settings", listOf("apps", "applications"), Intent(Settings.ACTION_APPLICATION_SETTINGS)),
        Cmd("Do not disturb", "Android settings", listOf("dnd", "do not disturb", "silent"), Intent("android.settings.ZEN_MODE_SETTINGS")),
        Cmd("Location", "Android settings", listOf("location", "gps"), Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)),
        Cmd("Storage", "Android settings", listOf("storage"), Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)),
        Cmd("Date and time", "Android settings", listOf("date", "time"), Intent(Settings.ACTION_DATE_SETTINGS)),
        Cmd("Screen saver", "Pick LIFE.OS standby", listOf("screen saver", "daydream", "standby"), Intent(Settings.ACTION_DREAM_SETTINGS)),
        Cmd("Android settings", "All settings", listOf("settings"), Intent(Settings.ACTION_SETTINGS)),
        Cmd("LIFE.OS config", "Launcher settings", listOf("config", "launcher", "lifeos"), null, 10),
        Cmd("Vault", "Hidden apps after unlock", listOf("vault", "hidden"), null, 11),
        Cmd("Standby", "Always-on style clock", listOf("standby", "aod", "always on"), null, 6),
        Cmd("Torch", "Toggle the flashlight", listOf("torch", "flashlight", "light"), null, 9)
    )
}

/** Recursive-descent calculator: + − × ÷ ^ %, brackets, sqrt sin cos tan log ln abs, pi, e. */
object Calc {
    fun eval(input: String): String? {
        val s = input.replace('×', '*').replace('÷', '/').replace('−', '-').replace(",", "").lowercase(Locale.ROOT).trim().removeSuffix("=")
        if (s.none { it.isDigit() } || s.none { it in "+-*/^%(" || s.startsWith("sqrt") }) return null
        if (s.matches(Regex("^-?\\d+(\\.\\d+)?$"))) return null
        return try {
            val p = P(s); val v = p.expr(); if (p.i != s.length) return null
            if (v.isNaN() || v.isInfinite()) return null
            format(v)
        } catch (e: Exception) { null }
    }

    fun format(v: Double): String {
        if (abs(v) >= 1e15 || (abs(v) < 1e-6 && v != 0.0)) return String.format(Locale.US, "%.6e", v)
        val bd = BigDecimal(v).round(MathContext(12)).stripTrailingZeros()
        val plain = bd.toPlainString()
        return if (plain.contains('.')) plain else String.format(Locale.US, "%,d", bd.toLong())
    }

    private class P(val s: String) {
        var i = 0
        fun peek() = if (i < s.length) s[i] else '\u0000'
        fun ws() { while (i < s.length && s[i] == ' ') i++ }
        fun expr(): Double { var v = term(); while (true) { ws(); when (peek()) { '+' -> { i++; v += term() }; '-' -> { i++; v -= term() }; else -> return v } } }
        fun term(): Double { var v = power(); while (true) { ws(); when (peek()) { '*' -> { i++; v *= power() }; '/' -> { i++; v /= power() }; '%' -> { i++; v = if (start()) v % power() else v / 100 }; else -> return v } } }
        fun start(): Boolean { ws(); val c = peek(); return c.isDigit() || c == '(' || c == '.' || c.isLetter() }
        fun power(): Double { val b = unary(); ws(); return if (peek() == '^') { i++; Math.pow(b, power()) } else b }
        fun unary(): Double { ws(); return when (peek()) { '-' -> { i++; -unary() }; '+' -> { i++; unary() }; else -> atom() } }
        fun atom(): Double {
            ws()
            if (peek() == '(') { i++; val v = expr(); ws(); if (peek() == ')') i++; return v }
            if (peek().isLetter()) {
                val st = i; while (i < s.length && s[i].isLetter()) i++
                return when (val name = s.substring(st, i)) {
                    "pi" -> Math.PI; "e" -> Math.E
                    else -> { val a = atom(); when (name) {
                        "sqrt" -> Math.sqrt(a); "sin" -> Math.sin(Math.toRadians(a)); "cos" -> Math.cos(Math.toRadians(a))
                        "tan" -> Math.tan(Math.toRadians(a)); "log" -> Math.log10(a); "ln" -> Math.log(a); "abs" -> abs(a)
                        else -> throw IllegalArgumentException(name) } }
                }
            }
            val st = i; while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (st == i) throw IllegalArgumentException("number")
            return s.substring(st, i).toDouble()
        }
    }
}

/** "5 km to mi", "72f in c", "2.5 gb to mb", "90 min to h". */
object Units {
    private class U(val cat: String, val f: Double)
    private val u = mapOf(
        "mm" to U("len", 0.001), "cm" to U("len", 0.01), "m" to U("len", 1.0), "km" to U("len", 1000.0),
        "in" to U("len", 0.0254), "inch" to U("len", 0.0254), "ft" to U("len", 0.3048), "feet" to U("len", 0.3048),
        "yd" to U("len", 0.9144), "mi" to U("len", 1609.344), "mile" to U("len", 1609.344), "miles" to U("len", 1609.344),
        "mg" to U("mass", 1e-6), "g" to U("mass", 0.001), "kg" to U("mass", 1.0), "t" to U("mass", 1000.0),
        "oz" to U("mass", 0.028349523), "lb" to U("mass", 0.45359237), "lbs" to U("mass", 0.45359237),
        "ml" to U("vol", 0.001), "l" to U("vol", 1.0), "gal" to U("vol", 3.785411784), "cup" to U("vol", 0.2365882365),
        "b" to U("data", 1.0), "kb" to U("data", 1e3), "mb" to U("data", 1e6), "gb" to U("data", 1e9), "tb" to U("data", 1e12),
        "kib" to U("data", 1024.0), "mib" to U("data", 1048576.0), "gib" to U("data", 1073741824.0),
        "s" to U("time", 1.0), "sec" to U("time", 1.0), "min" to U("time", 60.0), "h" to U("time", 3600.0), "hr" to U("time", 3600.0),
        "day" to U("time", 86400.0), "days" to U("time", 86400.0), "week" to U("time", 604800.0), "weeks" to U("time", 604800.0),
        "kmh" to U("speed", 1 / 3.6), "km/h" to U("speed", 1 / 3.6), "mph" to U("speed", 0.44704), "m/s" to U("speed", 1.0), "knots" to U("speed", 0.514444),
        "c" to U("temp", 0.0), "f" to U("temp", 0.0), "k" to U("temp", 0.0)
    )
    private val rx = Regex("^(-?[\\d.,]+)\\s*([a-z/°]+)\\s+(?:to|in|=|->)\\s+([a-z/°]+)$")

    fun convert(q: String): Pair<String, String>? {
        val m = rx.find(q.lowercase(Locale.ROOT).replace("°", "").trim()) ?: return null
        val v = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
        val a = m.groupValues[2]; val b = m.groupValues[3]
        val ua = u[a] ?: return null; val ub = u[b] ?: return null
        if (ua.cat != ub.cat) return null
        val r = if (ua.cat == "temp") {
            val c = when (a) { "f" -> (v - 32) * 5 / 9; "k" -> v - 273.15; else -> v }
            when (b) { "f" -> c * 9 / 5 + 32; "k" -> c + 273.15; else -> c }
        } else v * ua.f / ub.f
        return "${Calc.format(v)} $a in $b" to "${Calc.format(r)} $b"
    }
}
