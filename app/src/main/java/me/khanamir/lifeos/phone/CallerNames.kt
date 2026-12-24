package me.khanamir.lifeos.phone

import android.content.Context
import me.khanamir.lifeos.call.CallLooks
import me.khanamir.lifeos.data.Prefs
import org.json.JSONObject

/**
 * Names from your caller ID app. When Truecaller (or another caller ID app you installed) identifies a caller, it
 * posts a notification ("Missed call from Spam Stock Market", a call alert…). LIFE.OS reads that notification on
 * your phone, matches it to the number of the call that just happened (or a number in the text), and keeps the name
 * so the call screen and call history can show it too, with "via Truecaller" and a spam mark when it says spam.
 *
 * Nothing is looked up online by LIFE.OS: it only remembers what your caller ID app already showed you. Saved
 * contacts always win. Kept on the phone (pref "callerIds"), the newest 500.
 */
object CallerNames {
    /** Caller ID apps whose notifications are read, with their display names. */
    val APPS = mapOf("com.truecaller" to "Truecaller", "com.truecaller.lite" to "Truecaller", "gogolook.callgogolook2" to "Whoscall",
        "com.webascender.callerid" to "Hiya", "com.callapp.contacts" to "CallApp", "com.hiya.star" to "Hiya")

    class Id(val name: String, val spam: Boolean, val app: String)

    @Volatile private var lastNumber: String? = null
    @Volatile private var lastAt = 0L

    /** Called when a call starts or ends, so a caller ID notification that follows can be tied to its number. */
    fun noteCall(number: String?) { if (!number.isNullOrBlank()) { lastNumber = number; lastAt = System.currentTimeMillis() } }

    fun of(ctx: Context, number: String?): Id? {
        val k = CallLooks.key(number); if (k.length < 6) return null
        val o = Prefs.get(ctx).json("callerIds").optJSONObject(k) ?: return null
        return Id(o.optString("n"), o.optBoolean("s"), o.optString("a")).takeIf { it.name.isNotBlank() }
    }

    private val NUM = Regex("(\\+?\\d[\\d\\s-]{8,16}\\d)")
    private val PREFIX = Regex("(?i)^(missed call|incoming call|outgoing call|call ended|calling|ongoing call|unknown caller|likely spam|spam|business)\\s*(from|:|·|-|–)?\\s*")
    private val GENERIC = setOf("truecaller", "caller id", "identifying", "searching", "unknown", "private number", "missed call", "missed calls", "incoming call", "whoscall", "hiya", "callapp", "call", "calling")

    /** Pure parsing, for tests: (name, spam, number-in-text) or null when the notification names nobody. */
    fun parse(title: String?, text: String?): Triple<String, Boolean, String?>? {
        val t = title.orEmpty().trim(); val x = text.orEmpty().trim()
        val all = "$t $x"
        val spam = Regex("(?i)\\b(spam|scam|fraud|reported)\\b").containsMatchIn(all)
        val num = NUM.find(all)?.value?.filter { it.isDigit() || it == '+' }
        var name = t.replace(PREFIX, "").replace(NUM, "").trim().trim('·', '-', ':', '|', ' ')
        // "3 missed calls" style summaries and plain numbers aren't names.
        if (name.isEmpty() || name.lowercase() in GENERIC || name.none { it.isLetter() } || Regex("(?i)^\\d+ (missed )?calls?$").matches(name)) {
            name = x.replace(PREFIX, "").replace(NUM, "").trim().trim('·', '-', ':', '|', ' ')
            if (name.isEmpty() || name.lowercase() in GENERIC || name.none { it.isLetter() } || name.length > 48) return null
        }
        if (name.length > 48) name = name.take(48)
        return Triple(name, spam, num)
    }

    /** A notification from a caller ID app arrived. */
    fun learn(ctx: Context, pkg: String, title: String?, text: String?) {
        val app = APPS[pkg] ?: return
        val p = parse(title, text) ?: return
        val number = p.third ?: lastNumber?.takeIf { System.currentTimeMillis() - lastAt < 4 * 60_000 } ?: return
        val k = CallLooks.key(number); if (k.length < 6) return
        if (PhoneBook.lookup(ctx, number) != null) return      // your contacts always win
        val pr = Prefs.get(ctx); val o = pr.json("callerIds")
        o.put(k, JSONObject().put("n", p.first).put("s", p.second).put("a", app).put("t", System.currentTimeMillis()))
        if (o.length() > 500) {
            val keys = o.keys().asSequence().toList().sortedBy { o.optJSONObject(it)?.optLong("t") ?: 0L }
            keys.take(o.length() - 500).forEach { o.remove(it) }
        }
        pr.setJson("callerIds", o)
        PhoneBook.forget()
    }

    fun installed(ctx: Context) = APPS.keys.firstOrNull { try { ctx.packageManager.getPackageInfo(it, 0); true } catch (e: Exception) { false } }?.let { APPS[it] }
}
