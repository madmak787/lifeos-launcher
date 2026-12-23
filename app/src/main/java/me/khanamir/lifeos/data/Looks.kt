package me.khanamir.lifeos.data

import android.content.Context
import org.json.JSONObject

/**
 * One-tap looks: each sets theme, accent, font, corners, icons, labels, badges, wallpaper dimming and the
 * living background together. Your layout, apps and widgets are never touched. The previous look is kept
 * so "Undo look" puts everything back.
 */
object Looks {
    class Look(val id: String, val name: String, val blurb: String,
               val theme: Int, val accent: Int, val wpColors: Boolean, val font: Int, val corners: Int,
               val themedIcons: Boolean, val labels: Boolean, val badge: Int, val scrim: Int, val livingBg: Int)

    // theme: 1 Graphite, 2 Paper, 3 AMOLED, 4 Signal · accent: Theme.ACCENTS index · font: 0 Inter, 1 system, 2 mono · corners 0..4
    val all = listOf(
        Look("monk", "Monk", "Black, chalk accent, no labels or badges, heavy dim. Fewer things asking for attention",
            theme = 3, accent = 7, wpColors = false, font = 0, corners = 3, themedIcons = true, labels = false, badge = 0, scrim = 70, livingBg = 0),
        Look("hacker", "Hacker", "Black, lime accent, monospace type, square corners, count badges",
            theme = 3, accent = 6, wpColors = false, font = 2, corners = 0, themedIcons = true, labels = true, badge = 2, scrim = 75, livingBg = 0),
        Look("studio", "Studio", "Graphite, blue accent, very round corners, full-colour icons, soft living glow",
            theme = 1, accent = 2, wpColors = false, font = 0, corners = 4, themedIcons = false, labels = true, badge = 1, scrim = 20, livingBg = 1),
        Look("signal", "LIFE.OS", "The original: Signal teal-dark with mint, rounded corners, dots",
            theme = 4, accent = 1, wpColors = false, font = 0, corners = 2, themedIcons = false, labels = true, badge = 1, scrim = 30, livingBg = 0),
        Look("ember", "Ember", "Soft charcoal and orange, extra-round moulded shapes, like rubber controls",
            theme = 5, accent = 0, wpColors = false, font = 0, corners = 4, themedIcons = false, labels = true, badge = 1, scrim = 35, livingBg = 1),
        Look("cloud", "Cloud", "Pale blue-grey with coral, round and airy, light wallpaper dim",
            theme = 6, accent = 0, wpColors = false, font = 0, corners = 4, themedIcons = false, labels = true, badge = 1, scrim = 10, livingBg = 0),
        Look("aurora", "Aurora", "Night blue with amber, glassy panels and a soft living glow",
            theme = 7, accent = 0, wpColors = false, font = 0, corners = 3, themedIcons = false, labels = true, badge = 1, scrim = 25, livingBg = 1),
        Look("garden", "Garden", "Warm cream and leaf green, cosy rounded shapes, calm",
            theme = 8, accent = 0, wpColors = false, font = 0, corners = 3, themedIcons = false, labels = true, badge = 1, scrim = 10, livingBg = 0),
        Look("blush", "Blush", "Blush paper and rose, like a magazine planner",
            theme = 9, accent = 0, wpColors = false, font = 0, corners = 2, themedIcons = false, labels = true, badge = 1, scrim = 10, livingBg = 0),
        Look("sage", "Sage", "Grey-green with fresh sage, quiet and focused",
            theme = 10, accent = 0, wpColors = false, font = 0, corners = 3, themedIcons = true, labels = true, badge = 1, scrim = 40, livingBg = 0),
        Look("midnight", "Midnight", "Navy and periwinkle, a night-time dashboard",
            theme = 11, accent = 0, wpColors = false, font = 0, corners = 2, themedIcons = false, labels = true, badge = 2, scrim = 45, livingBg = 1),
    )
    fun find(q: String) = all.firstOrNull { it.id.equals(q.trim(), true) || it.name.equals(q.trim(), true) }

    private fun snapshot(p: Prefs) = JSONObject().put("theme", p.theme).put("accent", p.accent).put("wpColors", p.wallpaperColors).put("font", p.font)
        .put("corners", p.corners).put("themedIcons", p.themedIcons).put("labels", p.labels).put("badge", p.badge).put("scrim", p.scrim).put("livingBg", p.livingBg)

    private fun set(p: Prefs, o: JSONObject) {
        p.theme = o.optInt("theme", p.theme); p.accent = o.optInt("accent", p.accent); p.wallpaperColors = o.optBoolean("wpColors", p.wallpaperColors)
        p.font = o.optInt("font", p.font); p.corners = o.optInt("corners", p.corners); p.cornersFine = -1; p.themedIcons = o.optBoolean("themedIcons", p.themedIcons)
        p.labels = o.optBoolean("labels", p.labels); p.badge = o.optInt("badge", p.badge); p.scrim = o.optInt("scrim", p.scrim); p.livingBg = o.optInt("livingBg", p.livingBg)
    }

    /** Applies a look and remembers the previous one. The caller rebuilds the UI (prefs.bump makes the launcher recreate). */
    fun apply(ctx: Context, l: Look) {
        val p = Prefs.get(ctx)
        p.setJson("lookUndo", snapshot(p))
        set(p, JSONObject().put("theme", l.theme).put("accent", l.accent).put("wpColors", l.wpColors).put("font", l.font).put("corners", l.corners)
            .put("themedIcons", l.themedIcons).put("labels", l.labels).put("badge", l.badge).put("scrim", l.scrim).put("livingBg", l.livingBg))
        p.setJson("look", JSONObject().put("id", l.id))
        p.bump()
    }
    fun canUndo(ctx: Context) = Prefs.get(ctx).json("lookUndo").has("theme")
    fun undo(ctx: Context): Boolean {
        val p = Prefs.get(ctx); val o = p.json("lookUndo"); if (!o.has("theme")) return false
        set(p, o); p.setJson("lookUndo", JSONObject()); p.setJson("look", JSONObject()); p.bump(); return true
    }
    fun current(ctx: Context): String? = Prefs.get(ctx).json("look").optString("id").ifBlank { null }?.let { id -> all.firstOrNull { it.id == id }?.name }
}
