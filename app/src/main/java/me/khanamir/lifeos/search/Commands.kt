package me.khanamir.lifeos.search

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import me.khanamir.lifeos.data.Actions
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Mindful
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.widgets.Focus
import me.khanamir.lifeos.widgets.Notebook
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale

/**
 * Command bar: type a verb and what you want, press Enter. Everything runs on the phone; actions that belong to
 * another app (alarms, timers, messages, maps, music) are handed to that app the standard Android way.
 *   note buy milk · todo ship login · timer 25 · timer 1h30 · alarm 6:30 · remind call mom at 6pm
 *   focus 50 · limit instagram 30 · call 98xxxxxxx · sms 98xx hello · wa 98xx hi · mail a@b.com subject
 *   yt arijit · play kesariya · job react dubai · map connaught place · g kotlin flows · define serendipity
 */
object Commands {
    class Hint(val verb: String, val example: String, val what: String)
    val HINTS = listOf(
        Hint("note", "note buy milk", "Save to Notes"), Hint("todo", "todo ship the login screen", "Add to Today"),
        Hint("timer", "timer 25", "Start a timer"), Hint("alarm", "alarm 6:30", "Set an alarm"), Hint("remind", "remind call mom at 6pm", "Alarm with a label"),
        Hint("focus", "focus 50", "Start a focus session"), Hint("limit", "limit instagram 30", "Daily limit for an app"),
        Hint("call", "call 9876543210", "Dial a number"), Hint("sms", "sms 9876543210 on my way", "Text message"), Hint("wa", "wa 9876543210 hi", "WhatsApp message"),
        Hint("mail", "mail me@x.com Hello", "New email"), Hint("yt", "yt arijit singh", "Search YouTube"), Hint("play", "play kesariya", "Play in your music app"), Hint("fm", "fm red", "Live Indian FM radio"),
        Hint("job", "job react dubai", "Search jobs on LinkedIn"), Hint("map", "map connaught place", "Open in maps"), Hint("g", "g kotlin flows", "Web search"), Hint("define", "define serendipity", "Meaning of a word"),
    )

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    /** A web search that opens in your default browser. (Android's "web search" action needs the Google app, which not every phone has.) */
    fun webSearch(q: String) = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${enc(q)}"))
    private fun cmd(title: String, detail: String, intent: Intent? = null, run: (() -> Unit)? = null) = Search.Result.Command(title, detail, intent, -1, run, closeAfter = true)

    /** Commands for this text, best first. say() shows a short confirmation. */
    fun parse(ctx: Context, q0: String, say: (String) -> Unit, action: (Int) -> Unit): List<Search.Result.Command> {
        val q = q0.trim(); val sp = q.indexOf(' ')
        val verb = (if (sp < 0) q else q.substring(0, sp)).lowercase(Locale.ROOT)
        val rest = if (sp < 0) "" else q.substring(sp + 1).trim()
        val p = Prefs.get(ctx)
        // While only a verb is typed, show what it does.
        // Money needs today's rates, so it goes to a web search: "100 usd to inr", "50 aed in inr".
        Regex("(?i)^([\\d.,]+)\\s*(usd|inr|eur|gbp|aed|sar|qar|kwd|omr|bhd|jpy|cny|aud|cad|sgd|chf|rs|dollars?|rupees?|euros?|dirhams?|riyals?)\\s+(?:to|in|into)\\s+([a-z]+)$").find(q)?.let { m ->
            return listOf(cmd("Convert ${m.groupValues[1]} ${m.groupValues[2].uppercase(Locale.ROOT)} to ${m.groupValues[3].uppercase(Locale.ROOT)}", "Today's rate, web search",
                webSearch(q)))
        }
        if (rest.isEmpty()) return HINTS.filter { it.verb.startsWith(verb) && verb.length >= 2 }.take(3).map { h -> cmd(h.what, "Try: ${h.example}") { say("Type: ${h.example}") } }
        return when (verb) {
            "note", "n" -> listOf(cmd("Save note: $rest", "Notes") { Notebook.add(ctx, rest); say("Saved to Notes") })
            "todo", "task" -> listOf(cmd("Add to Today: $rest", "Today widget") { addTodo(p, rest); say("Added to Today") })
            "timer", "t" -> duration(rest)?.let { s -> listOf(cmd("Timer ${human(s)}", "Your clock app",
                Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, s).putExtra(AlarmClock.EXTRA_SKIP_UI, true).putExtra(AlarmClock.EXTRA_MESSAGE, "LIFE.OS"))) } ?: emptyList()
            "alarm", "wake" -> clock(rest)?.let { (h, m) -> listOf(cmd("Alarm at ${fmt(h, m)}", "Your clock app",
                Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m).putExtra(AlarmClock.EXTRA_SKIP_UI, true))) } ?: emptyList()
            "remind", "reminder" -> {
                val m = Regex("(?i)^(.*?)\\s+(?:at|@)\\s+(.+)$").find(rest)
                val (h, mi) = m?.let { clock(it.groupValues[2]) } ?: return emptyList()
                val label = m.groupValues[1]
                listOf(cmd("Remind \"$label\" at ${fmt(h, mi)}", "Alarm with a label",
                    Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, mi).putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true)))
            }
            "focus" -> (rest.filter { it.isDigit() }.toIntOrNull() ?: 50).coerceIn(5, 180).let { m -> listOf(cmd("Focus for $m min", "Distracting apps rest") { Focus.start(p, m); say("Focus on for $m minutes") }) }
            "limit" -> {
                val m = Regex("^(.+?)\\s+(\\d+)\\s*(?:m|min|mins|minutes)?$").find(rest) ?: return emptyList()
                val app = AppRepository.get(ctx).visible().mapNotNull { e -> Search.score(e.label, m.groupValues[1])?.let { e to it } }.minByOrNull { it.second }?.first ?: return emptyList()
                val min = m.groupValues[2].toInt()
                listOf(cmd("Limit ${app.label} to $min min a day", "Pause before opening") { Mindful.setLimit(p, app.pkg, min); say("${app.label}: $min min a day") })
            }
            "call", "dial" -> phone(rest)?.let { listOf(cmd("Call $it", "Phone", Intent(Intent.ACTION_DIAL, Uri.parse("tel:$it")))) } ?: emptyList()
            "sms", "text" -> split(rest)?.let { (n, body) -> listOf(cmd("Text $n", body.ifBlank { "Messages" }, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$n")).putExtra("sms_body", body))) } ?: emptyList()
            "wa", "whatsapp" -> split(rest)?.let { (n, body) -> val num = n.filter { it.isDigit() }.let { if (it.length == 10) "91$it" else it }
                listOf(cmd("WhatsApp $n", body.ifBlank { "Open chat" }, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$num" + if (body.isNotBlank()) "?text=${enc(body)}" else "")))) } ?: emptyList()
            "mail", "email" -> { val parts = rest.split(" ", limit = 2); val to = parts[0]; if (!to.contains("@")) return emptyList()
                listOf(cmd("Email $to", parts.getOrNull(1) ?: "New email", Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$to")).putExtra(Intent.EXTRA_SUBJECT, parts.getOrNull(1) ?: ""))) }
            "yt", "youtube" -> listOf(cmd("YouTube: $rest", "Search", Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${enc(rest)}"))))
            "play", "song" -> listOf(cmd("Play \"$rest\"", "Your music app", Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(android.app.SearchManager.QUERY, rest).putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")))
            "job", "jobs" -> {
                val place = Regex("(?i)\\b(dubai|uae|abu dhabi|qatar|doha|saudi|riyadh|remote|india|bangalore|bengaluru|mumbai|pune|delhi|lucknow|london|berlin)\\b").find(rest)?.value
                val kw = rest.replace(Regex("(?i)\\b(in|at)\\b"), "").let { if (place != null) it.replace(place, "", ignoreCase = true) else it }.trim().ifBlank { p.jobRole }
                val url = "https://www.linkedin.com/jobs/search/?keywords=${enc(kw)}" + when { place == null -> ""; place.equals("remote", true) -> "&f_WT=2"; else -> "&location=${enc(place)}" } + "&f_TPR=r604800"
                listOf(cmd("Jobs: $kw" + (place?.let { " · $it" } ?: ""), "LinkedIn, last 7 days", Intent(Intent.ACTION_VIEW, Uri.parse(url))))
            }
            "map", "maps", "go", "nav" -> listOf(cmd("Map: $rest", "Your maps app", Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${enc(rest.removePrefix("to ").trim())}"))))
            "g", "google", "web", "search" -> listOf(cmd("Search the web: $rest", "Browser", webSearch(rest)))
            "define", "meaning" -> listOf(cmd("Define \"$rest\"", "Web", webSearch("define $rest")))
            "snake", "groove" -> listOf(cmd("Music visualizer", "Lock and show") { action(Actions.SNAKE) })
            "fm", "radio" -> {
                val b = if (rest.isBlank()) null else me.khanamir.lifeos.media.IndiaFM.findBrand(rest)
                val label = b?.name ?: if (rest.isBlank()) "your radio" else "\"$rest\""
                listOf(cmd("Play $label", if (b != null) "Live, ${b.tagline}" else "Live radio") {
                    say("Tuning in…")
                    me.khanamir.lifeos.feed.Net.async({
                        val all = me.khanamir.lifeos.media.IndiaFM.all(ctx); val list = me.khanamir.lifeos.media.IndiaFM.playlist(all)
                        when {
                            b != null -> all.firstOrNull { it.brand.id == b.id }?.streams?.firstOrNull()?.let { s -> list.ifEmpty { listOf(s) } to s }
                            rest.isNotBlank() -> me.khanamir.lifeos.media.Radio.search(rest).firstOrNull()?.let { listOf(it) to it }
                            else -> list.firstOrNull()?.let { list to it }
                        }
                    }) { r ->
                        if (r == null) { if (b != null) me.khanamir.lifeos.media.IndiaFM.officialApp(ctx, b) else say("No station found") }
                        else { val (q, s) = r; me.khanamir.lifeos.media.Player.play(ctx, q, q.indexOfFirst { it.id == s.id }.coerceAtLeast(0)) }
                    }
                })
            }
            "look", "theme" -> {
                val l = me.khanamir.lifeos.data.Looks.find(rest)
                if (l != null) listOf(cmd("Look: ${l.name}", l.blurb) { me.khanamir.lifeos.data.Looks.apply(ctx, l); say("${l.name} look on. Say \"look undo\" to go back"); (ctx as? android.app.Activity)?.recreate() })
                else if (rest.trim().equals("undo", true)) listOf(cmd("Undo last look", "Puts your previous look back") { if (me.khanamir.lifeos.data.Looks.undo(ctx)) { say("Previous look back"); (ctx as? android.app.Activity)?.recreate() } else say("Nothing to undo") })
                else me.khanamir.lifeos.data.Looks.all.map { lk -> cmd("Look: ${lk.name}", lk.blurb) { me.khanamir.lifeos.data.Looks.apply(ctx, lk); say("${lk.name} look on"); (ctx as? android.app.Activity)?.recreate() } }
            }
            "journal" -> listOf(cmd("Journal: $rest", "Saved to Notes") { Notebook.add(ctx, "Journal\n$rest"); say("Saved to your journal") })
            else -> emptyList()
        }
    }

    private fun addTodo(p: Prefs, t: String) {
        val o = p.json("directives"); val today = LocalDate.now().toString()
        val arr = if (o.optString("date") == today) (o.optJSONArray("items") ?: JSONArray()) else JSONArray()
        val l = (0 until arr.length()).map { arr.getJSONObject(it) }.toMutableList()
        val slot = l.indexOfFirst { it.optString("t").isBlank() }
        if (slot >= 0) l[slot].put("t", t).put("d", false) else l.add(JSONObject().put("t", t).put("d", false))
        o.put("date", today); o.put("items", JSONArray(l)); p.setJson("directives", o)
    }

    /** "25", "25m", "90s", "1h", "1h30", "1:30" (h:m) → seconds. */
    fun duration(s0: String): Int? {
        var s = s0.lowercase(Locale.ROOT)
            .replace(Regex("\\b(hours|hour|hrs|hr)\\b"), "h").replace(Regex("\\b(minutes|minute|mins)\\b"), "m").replace(Regex("\\b(seconds|second)\\b"), "s")
            .replace(" ", "")
        // "1.5h" / "2.5m"
        Regex("^(\\d+\\.\\d+)(h|m)$").find(s)?.let { val v = it.groupValues[1].toDouble() * (if (it.groupValues[2] == "h") 3600 else 60); return v.toInt().takeIf { t -> t in 1..86_400 } }
        s = s.replace("hand", "h")
        Regex("^(\\d+):(\\d{1,2})$").find(s)?.let { return it.groupValues[1].toInt() * 3600 + it.groupValues[2].toInt() * 60 }
        Regex("^(\\d+)(?:s|sec|secs)$").find(s)?.let { val v = it.groupValues[1].toInt(); return if (v in 1..86_400) v else null }
        val m = Regex("^(?:(\\d+)h)?(?:(\\d+)(?:m|min|mins)?)?(?:(\\d+)s)?$").find(s) ?: return null
        val h = m.groupValues[1].toIntOrNull() ?: 0; val mi = m.groupValues[2].toIntOrNull() ?: 0; val sec = m.groupValues[3].toIntOrNull() ?: 0
        val total = h * 3600 + mi * 60 + sec
        return if (total in 1..86_400) total else null
    }
    /** "6", "6:30", "630", "6pm", "6:30 pm", "18:45" → hour, minute. */
    fun clock(s0: String): Pair<Int, Int>? {
        val s = s0.lowercase(Locale.ROOT).replace(" ", "").replace(".", ":")
        if (s == "noon") return 12 to 0
        if (s == "midnight") return 0 to 0
        val m = Regex("^(\\d{1,2})(?::?(\\d{2}))?(am|pm)?$").find(s) ?: return null
        var h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toIntOrNull() ?: 0; val ap = m.groupValues[3]
        if (ap == "pm" && h < 12) h += 12; if (ap == "am" && h == 12) h = 0
        return if (h in 0..23 && mi in 0..59) h to mi else null
    }
    private fun fmt(h: Int, m: Int) = String.format(Locale.US, "%d:%02d %s", if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "AM" else "PM")
    private fun human(s: Int) = listOfNotNull((s / 3600).takeIf { it > 0 }?.let { "${it}h" }, ((s % 3600) / 60).takeIf { it > 0 }?.let { "${it}m" }, (s % 60).takeIf { it > 0 }?.let { "${it}s" }).joinToString(" ")
    private fun phone(s: String) = s.filter { it.isDigit() || it == '+' }.takeIf { it.count(Char::isDigit) >= 5 }
    private fun split(s: String): Pair<String, String>? { val p = s.split(" ", limit = 2); val n = phone(p[0]) ?: return null; return n to (p.getOrNull(1) ?: "") }
}
