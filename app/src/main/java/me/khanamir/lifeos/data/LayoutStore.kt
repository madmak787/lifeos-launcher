package me.khanamir.lifeos.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One thing placed on a home page. */
data class Item(
    val id: Long,
    var type: String,           // TYPE_APP, TYPE_WIDGET (built-in), TYPE_HOSTED (Android AppWidget)
    var x: Int, var y: Int, var w: Int, var h: Int,
    var app: String? = null,    // app key (see AppRepository.keyOf)
    var kind: String? = null,   // built-in widget kind
    var widgetId: Int = -1      // AppWidget id for hosted widgets
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("type", type); put("x", x); put("y", y); put("w", w); put("h", h)
        app?.let { put("app", it) }; kind?.let { put("kind", it) }; put("wid", widgetId)
    }
    fun overlaps(ox: Int, oy: Int, ow: Int, oh: Int) = ox < x + w && ox + ow > x && oy < y + h && oy + oh > y

    companion object {
        const val TYPE_APP = "app"; const val TYPE_WIDGET = "widget"; const val TYPE_HOSTED = "hosted"
        fun fromJson(o: JSONObject) = Item(
            o.getLong("id"), o.getString("type"), o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h"),
            if (o.has("app")) o.getString("app") else null, if (o.has("kind")) o.getString("kind") else null,
            o.optInt("wid", -1)
        )
    }
}

class Layout(val pages: MutableList<MutableList<Item>>, val dock: MutableList<String>) {
    fun toJson(): String = JSONObject().apply {
        put("v", 1)
        put("pages", JSONArray().apply { pages.forEach { p -> put(JSONArray().apply { p.forEach { put(it.toJson()) } }) } })
        put("dock", JSONArray(dock))
    }.toString()

    fun allItems() = pages.flatten()

    /** First free cell block on a page, or null. */
    fun findSpace(page: Int, w: Int, h: Int, cols: Int, rows: Int, ignore: Item? = null): Pair<Int, Int>? {
        val items = pages.getOrNull(page) ?: return null
        for (y in 0..rows - h) for (x in 0..cols - w) {
            if (items.none { it !== ignore && it.overlaps(x, y, w, h) }) return x to y
        }
        return null
    }

    fun fits(page: Int, x: Int, y: Int, w: Int, h: Int, cols: Int, rows: Int, ignore: Item? = null): Boolean {
        if (x < 0 || y < 0 || x + w > cols || y + h > rows) return false
        return pages[page].none { it !== ignore && it.overlaps(x, y, w, h) }
    }

    companion object {
        fun fromJson(s: String): Layout {
            val o = JSONObject(s)
            val pa = o.getJSONArray("pages")
            val pages = MutableList(pa.length()) { i ->
                val arr = pa.getJSONArray(i)
                MutableList(arr.length()) { j -> Item.fromJson(arr.getJSONObject(j)) }
            }
            val da = o.optJSONArray("dock") ?: JSONArray()
            val dock = MutableList(da.length()) { da.getString(it) }
            if (pages.isEmpty()) pages.add(mutableListOf())
            return Layout(pages, dock)
        }
    }
}

object LayoutStore {
    private const val KEY = "layout"

    fun load(ctx: Context): Layout? {
        val s = Prefs.get(ctx).sp.getString(KEY, null) ?: return null
        return try { Layout.fromJson(s) } catch (e: Exception) { null }
    }

    fun save(ctx: Context, layout: Layout) {
        Prefs.get(ctx).sp.edit().putString(KEY, layout.toJson()).apply()
    }

    fun newId(): Long = System.nanoTime()
}
