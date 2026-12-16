package me.khanamir.lifeos.phone

import android.Manifest
import android.content.Context
import android.provider.CallLog
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.view.ViewGroup
import me.khanamir.lifeos.call.CallLooks
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import org.json.JSONArray
import org.json.JSONObject

/**
 * Spam and telemarketer protection, by category. Each category gets its own action: allow, show a warning on the
 * call screen, ring silently (it still appears, without sound), or block (straight to recents as blocked).
 * Everything is decided on the phone from the number alone; nothing is looked up online.
 * India's 1600 / 1601 numbers (banks, government, service calls) are never warned about, silenced or blocked:
 * TRAI doesn't allow apps to tag or filter them.
 */
object Spam {
    const val ALLOW = 0; const val WARN = 1; const val SILENCE = 2; const val BLOCK = 3
    val ACTIONS = listOf("Allow", "Show a warning", "Ring silently", "Block")
    val ACTION_DETAIL = listOf("Rings as usual", "Rings, with a \"likely spam\" note on the call screen", "Shows on the call screen without sound or vibration", "Never rings; listed in recents as blocked")

    class Cat(val key: String, val name: String, val detail: String)
    val HIDDEN = Cat("hidden", "Private numbers", "Callers who hide their number")
    val PROMO = Cat("promo", "Promotional calls (140…)", "India's 140 series, used by registered telemarketers")
    val REPORTED = Cat("reported", "Your spam list", "Numbers you marked as spam")
    val PATTERN = Cat("pattern", "Number patterns", "Numbers starting with prefixes you choose")
    val INTL = Cat("intl", "International numbers", "Calls from other countries, a common trick for scam and missed-call fraud")
    val UNKNOWN = Cat("unknown", "Not in your contacts", "Anyone you haven't saved")
    /** Checked in this order; the strongest action among the categories a number falls in wins. */
    val CATS = listOf(HIDDEN, PROMO, REPORTED, PATTERN, INTL, UNKNOWN)

    class Verdict(val cat: Cat, val action: Int)

    // Settings ------------------------------------------------------------------------------------------
    fun action(ctx: Context, c: Cat): Int {
        val p = Prefs.get(ctx); val o = p.json("spamRules")
        if (o.has(c.key)) return o.optInt(c.key, ALLOW).coerceIn(0, 3)
        // From v2.30's on/off switches, and sensible defaults for the rest.
        return when (c) {
            HIDDEN -> if (p.phoneBlockHidden) BLOCK else ALLOW
            UNKNOWN -> if (p.phoneBlockUnknown) BLOCK else ALLOW
            PROMO -> if (p.phoneBlockPromo) BLOCK else WARN
            REPORTED -> WARN
            PATTERN -> BLOCK
            else -> ALLOW
        }
    }
    fun setAction(ctx: Context, c: Cat, a: Int) { val p = Prefs.get(ctx); val o = p.json("spamRules"); o.put(c.key, a); p.setJson("spamRules", o) }
    /** One tap: block telemarketers and your spam list, warn about international calls, silence private numbers. */
    fun recommended(ctx: Context) {
        setAction(ctx, HIDDEN, SILENCE); setAction(ctx, PROMO, BLOCK); setAction(ctx, REPORTED, BLOCK)
        setAction(ctx, PATTERN, BLOCK); setAction(ctx, INTL, WARN); setAction(ctx, UNKNOWN, ALLOW)
    }
    fun summary(ctx: Context) = CATS.count { action(ctx, it) != ALLOW }.let { if (it == 0) "Off" else "$it on" }
    /** Unknown callers you've called yourself in the last 90 days are treated as known. */
    fun exemptCalled(ctx: Context) = Prefs.get(ctx).sp.getBoolean("spamExemptCalled", true)
    fun setExemptCalled(ctx: Context, v: Boolean) = Prefs.get(ctx).sp.edit().putBoolean("spamExemptCalled", v).apply()

    // Your spam list ------------------------------------------------------------------------------------
    fun reported(ctx: Context): List<Pair<String, String>> = Prefs.get(ctx).json("spamList").let { o -> o.keys().asSequence().map { k -> k to o.optJSONObject(k)?.optString("n").orEmpty().ifEmpty { k } }.toList() }
    fun isReported(ctx: Context, n: String?) = CallLooks.key(n).let { it.isNotEmpty() && Prefs.get(ctx).json("spamList").has(it) }
    fun report(ctx: Context, n: String, on: Boolean) {
        val k = CallLooks.key(n); if (k.isEmpty()) return
        val p = Prefs.get(ctx); val o = p.json("spamList"); if (on) o.put(k, JSONObject().put("n", n).put("t", System.currentTimeMillis())) else o.remove(k); p.setJson("spamList", o)
    }

    // Number patterns -----------------------------------------------------------------------------------
    fun patterns(ctx: Context): List<String> = Prefs.get(ctx).sp.getString("spamPatterns", "").orEmpty().split("\n", ",").map { it.trim() }.filter { it.isNotEmpty() }
    fun setPatterns(ctx: Context, t: String) { Prefs.get(ctx).sp.edit().putString("spamPatterns", t.split("\n", ",").map { it.trim() }.filter { it.any { c -> c.isDigit() } }.joinToString("\n")).apply() }
    /** Pure: does the number start with one of the prefixes? "+92" matches +92…/0092…; "1409" matches 1409… with or without +91 / 0. */
    fun matchesPattern(number: String?, prefixes: List<String>): Boolean {
        val n = number.orEmpty().trim(); if (n.isEmpty()) return false
        val written = n.startsWith("+") || n.startsWith("00")
        val intl = normIntl(n); val local = localDigits(n)
        return prefixes.any { raw ->
            val pfx = raw.trim(); val d = pfx.filter { it.isDigit() }
            when {
                d.isEmpty() -> false
                // A country prefix only matches numbers written with a country code, so +92 never catches a local 92… number.
                pfx.startsWith("+") || pfx.startsWith("00") -> written && intl.startsWith(if (pfx.startsWith("00")) d.drop(2) else d)
                else -> local.startsWith(d)
            }
        }
    }

    // International -------------------------------------------------------------------------------------
    private val CODES = mapOf("in" to "91", "us" to "1", "ca" to "1", "gb" to "44", "ae" to "971", "sa" to "966", "qa" to "974", "kw" to "965", "om" to "968", "bh" to "973",
        "pk" to "92", "bd" to "880", "np" to "977", "lk" to "94", "au" to "61", "nz" to "64", "sg" to "65", "my" to "60", "de" to "49", "fr" to "33", "it" to "39", "es" to "34", "nl" to "31", "ie" to "353", "za" to "27")
    fun homeCode(ctx: Context): String? = try {
        val t = ctx.getSystemService(TelephonyManager::class.java)
        CODES[(t?.simCountryIso?.takeIf { it.isNotBlank() } ?: t?.networkCountryIso).orEmpty().lowercase()]
    } catch (e: Exception) { null }
    /** Pure: written with a country code (+ or 00) that isn't [home]. Numbers without one are local. */
    fun isIntl(number: String?, home: String?): Boolean {
        val n = number.orEmpty().trim(); if (home == null || !(n.startsWith("+") || n.startsWith("00"))) return false
        return !normIntl(n).startsWith(home)
    }
    private fun normIntl(n: String): String { val d = n.filter { it.isDigit() }; return if (n.startsWith("00")) d.drop(2) else d }
    /** Digits as dialled at home: +91 / 91 / 0 removed from a 10-digit Indian number. */
    private fun localDigits(n: String): String {
        val d = n.filter { it.isDigit() }
        return when { n.startsWith("+91") || (d.length == 12 && d.startsWith("91")) -> d.drop(2); d.length == 11 && d.startsWith("0") -> d.drop(1); else -> d }
    }

    // The decision --------------------------------------------------------------------------------------
    fun check(ctx: Context, number: String?, presentation: Int): Verdict? {
        if (Rules.isService(number)) return null
        val hidden = number.isNullOrBlank() || presentation != TelecomManager.PRESENTATION_ALLOWED
        if (hidden) return action(ctx, HIDDEN).takeIf { it != ALLOW }?.let { Verdict(HIDDEN, it) }
        // Your own contacts and people you gave a caller clip are never filtered, whatever the number looks like.
        val known = PhoneBook.lookup(ctx, number) != null || CallLooks.forNumber(ctx, number) != null
        if (known) return null
        var best: Verdict? = null
        fun consider(c: Cat, matches: () -> Boolean) {
            val a = action(ctx, c); if (a == ALLOW || (best?.action ?: -1) >= a) return
            if (matches()) best = Verdict(c, a)
        }
        consider(PROMO) { Rules.isPromo(number) }
        consider(REPORTED) { isReported(ctx, number) }
        consider(PATTERN) { matchesPattern(number, patterns(ctx)) }
        consider(INTL) { isIntl(number, homeCode(ctx)) }
        // Without contacts access everyone would look unknown, so that category needs names to be readable.
        consider(UNKNOWN) { PhoneRole.has(ctx, Manifest.permission.READ_CONTACTS) && !(exemptCalled(ctx) && calledRecently(ctx, number)) }
        return best
    }

    private fun calledRecently(ctx: Context, number: String?): Boolean {
        if (!PhoneRole.has(ctx, Manifest.permission.READ_CALL_LOG)) return false
        val k = CallLooks.key(number); if (k.isEmpty()) return false
        val since = System.currentTimeMillis() - 90L * 86_400_000
        return try {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER), CallLog.Calls.TYPE + "=" + CallLog.Calls.OUTGOING_TYPE + " AND " + CallLog.Calls.DATE + ">?", arrayOf("$since"), CallLog.Calls.DATE + " DESC")?.use { c ->
                var hit = false; while (!hit && c.moveToNext()) hit = CallLooks.key(c.getString(0)) == k; hit
            } ?: false
        } catch (e: Exception) { false }
    }

    // What was filtered ---------------------------------------------------------------------------------
    fun log(ctx: Context, number: String?, v: Verdict) {
        if (v.action == WARN) return
        val p = Prefs.get(ctx)
        val a = try { JSONArray(p.sp.getString("spamLog", "[]")) } catch (e: Exception) { JSONArray() }
        val out = JSONArray().put(JSONObject().put("n", number ?: "").put("c", v.cat.key).put("a", v.action).put("t", System.currentTimeMillis()))
        for (i in 0 until minOf(a.length(), 59)) out.put(a.get(i))
        p.sp.edit().putString("spamLog", out.toString()).apply()
        p.phoneBlockedCount = p.phoneBlockedCount + 1
    }
    fun logSheet(host: ViewGroup) {
        val ctx = host.context
        val a = try { JSONArray(Prefs.get(ctx).sp.getString("spamLog", "[]")) } catch (e: Exception) { JSONArray() }
        val s = Sheet(host).title("Filtered calls", if (a.length() == 0) "Nothing filtered yet." else "The last ${a.length()} calls these settings blocked or silenced. Tap one to always allow it.")
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val n = o.optString("n"); val cat = CATS.firstOrNull { it.key == o.optString("c") }?.name ?: ""
            s.item(n.ifBlank { "Private number" }, listOf(if (o.optInt("a") == BLOCK) "Blocked" else "Silenced", cat, When.short(o.optLong("t"))).joinToString(" · ")) {
                if (n.isBlank()) return@item
                // "Allow" = take it off your spam list; other categories match by number shape, so offer saving it.
                report(ctx, n, false); Blocks.unblock(ctx, n)
                Sheet(host).title("Always allow $n?", "Saved contacts are never filtered.").item("Save as a contact") { Dial.addContact(ctx, n) }.item("Not now") {}.show()
            }
        }
        if (a.length() > 0) s.button("Clear") { Prefs.get(ctx).sp.edit().putString("spamLog", "[]").apply(); Sheet.back(host) }
        s.show()
    }

    fun listSheet(host: ViewGroup, after: () -> Unit) {
        val ctx = host.context
        val l = reported(ctx)
        val s = Sheet(host).title("Your spam list", if (l.isEmpty()) "Empty. Mark a number as spam from its details in Phone → Recents, or add one here." else "What happens to these is set under \"Your spam list\". Tap one to remove it.")
        l.forEach { (_, n) -> s.item(n, null, glyph = Glyphs.CLOSE) { report(ctx, n, false); Snack.show(host, "Removed"); after() } }
        s.item("Add a number", glyph = Glyphs.PLUS) { Sheet(host).title("Mark as spam").input("Phone number", numeric = true) { n -> if (n.isNotBlank()) { report(ctx, n.trim(), true); after() } }.show() }
        s.show()
    }
}
