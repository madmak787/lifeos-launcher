package me.khanamir.lifeos.search

import android.content.Context
import android.content.Intent
import android.net.Uri
import me.khanamir.lifeos.theme.Glyphs
import java.net.URLEncoder

/**
 * "Search elsewhere" rows under every search: the web (Google, in your default browser) and the Play Store
 * always; YouTube, Maps, Spotify, Amazon, Flipkart and LinkedIn when those apps are installed; and Call when
 * the text is a phone number. Each opens the app's own search where it has one, otherwise the website.
 */
object Elsewhere {
    class Target(val id: String, val pkg: String?, val glyph: String, val detail: String?, private val title: (String) -> String, val intent: (String) -> List<Intent>) {
        fun label(q: String) = title(q)
    }
    private fun enc(q: String) = URLEncoder.encode(q, "UTF-8")
    private fun view(u: String, pkg: String? = null) = Intent(Intent.ACTION_VIEW, Uri.parse(u)).apply { if (pkg != null) setPackage(pkg) }

    val WEB = Target("web", null, Glyphs.GLOBE, "Google, in your browser", { "Search the web for “$it”" }, { q -> listOf(view("https://www.google.com/search?q=${enc(q)}")) })
    val PLAY = Target("play", "com.android.vending", Glyphs.HOME, null, { "Find “$it” on Play Store" }, { q -> listOf(view("market://search?q=${enc(q)}&c=apps"), view("https://play.google.com/store/search?q=${enc(q)}&c=apps")) })
    private val CALL = Target("call", null, Glyphs.CELL, null, { "Call $it" }, { q -> listOf(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${q.filter { c -> c.isDigit() || c == '+' }}"))) })
    private val others = listOf(
        Target("youtube", "com.google.android.youtube", Glyphs.PLAY, null, { "Search YouTube for “$it”" },
            { q -> listOf(Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", q), view("https://www.youtube.com/results?search_query=${enc(q)}")) }),
        Target("maps", "com.google.android.apps.maps", Glyphs.ARROW, null, { "Find “$it” on Maps" }, { q -> listOf(view("geo:0,0?q=${enc(q)}", "com.google.android.apps.maps"), view("https://www.google.com/maps/search/${enc(q)}")) }),
        Target("spotify", "com.spotify.music", Glyphs.PLAY, null, { "Search Spotify for “$it”" }, { q -> listOf(view("spotify:search:${enc(q)}", "com.spotify.music"), view("https://open.spotify.com/search/${enc(q)}")) }),
        Target("amazon", "in.amazon.mShop.android.shopping", Glyphs.BRIEFCASE, null, { "Search Amazon for “$it”" }, { q -> listOf(view("https://www.amazon.in/s?k=${enc(q)}", "in.amazon.mShop.android.shopping"), view("https://www.amazon.in/s?k=${enc(q)}")) }),
        Target("flipkart", "com.flipkart.android", Glyphs.BRIEFCASE, null, { "Search Flipkart for “$it”" }, { q -> listOf(view("https://www.flipkart.com/search?q=${enc(q)}", "com.flipkart.android"), view("https://www.flipkart.com/search?q=${enc(q)}")) }),
        Target("linkedin", "com.linkedin.android", Glyphs.BRIEFCASE, null, { "Search LinkedIn for “$it”" }, { q -> listOf(view("https://www.linkedin.com/search/results/all/?keywords=${enc(q)}", "com.linkedin.android"), view("https://www.linkedin.com/search/results/all/?keywords=${enc(q)}")) }),
    )

    private fun installed(ctx: Context, pkg: String) = try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (e: Exception) { false }

    /** Rows for this query. With no installed app matching, the Play Store comes first. */
    fun targets(ctx: Context, q: String, noAppMatch: Boolean): List<Target> {
        val out = ArrayList<Target>()
        if (q.count { it.isDigit() } >= 5 && q.all { it.isDigit() || it in "+ -()" }) out.add(CALL)
        if (noAppMatch) { out.add(PLAY); out.add(WEB) } else { out.add(WEB); out.add(PLAY) }
        others.filter { it.pkg != null && installed(ctx, it.pkg) }.forEach { out.add(it) }
        return out
    }

    /** Opens the first intent that something can handle. */
    fun open(ctx: Context, t: Target, q: String, start: (Intent) -> Unit) {
        val pm = ctx.packageManager
        val i = t.intent(q).firstOrNull { it.resolveActivity(pm) != null } ?: t.intent(q).last()
        start(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
