package me.khanamir.lifeos.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A shortcut another app pinned: its package, the profile's serial number and the app's own id for it. */
data class ShortcutKey(val pkg: String, val serial: Long, val id: String) {
    override fun toString() = "$pkg|$serial|$id"
    companion object {
        /** The id comes last and may itself contain "|". */
        fun parse(s: String?): ShortcutKey? {
            val p = s?.split("|", limit = 3) ?: return null
            if (p.size != 3 || p[0].isBlank() || p[2].isEmpty()) return null
            return ShortcutKey(p[0], p[1].toLongOrNull() ?: return null, p[2])
        }
    }
}

/** One thing on the home screen or in the dock: an app, a folder, a pinned shortcut, a built-in widget or an Android widget. */
class Item(
    val id: Long,
    var type: String,
    var x: Int, var y: Int, var w: Int, var h: Int,
    var app: String? = null,              // app key
    var kind: String? = null,             // built-in widget kind, or a pinned shortcut's ShortcutKey
    var widgetId: Int = -1,               // Android AppWidget id
    var title: String = "",               // folder or shortcut name
    val children: MutableList<String> = mutableListOf(), // folder contents (app keys)
    var cover: Boolean = false            // folder shown as its first app: tap opens it, swipe up opens the folder
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("type", type); put("x", x); put("y", y); put("w", w); put("h", h)
        app?.let { put("app", it) }; kind?.let { put("kind", it) }; put("wid", widgetId)
        if (type == TYPE_FOLDER) { put("title", title); put("children", JSONArray(children)); put("cover", cover) }
        if (type == TYPE_SHORTCUT) put("title", title)
    }
    fun overlaps(ox: Int, oy: Int, ow: Int, oh: Int) = ox < x + w && ox + ow > x && oy < y + h && oy + oh > y

    companion object {
        const val TYPE_APP = "app"; const val TYPE_WIDGET = "widget"; const val TYPE_HOSTED = "hosted"; const val TYPE_FOLDER = "folder"; const val TYPE_SHORTCUT = "shortcut"
        fun fromJson(o: JSONObject): Item {
            val ch = o.optJSONArray("children")
            return Item(
                o.getLong("id"), o.getString("type"), o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h"),
                if (o.has("app")) o.getString("app") else null, if (o.has("kind")) o.getString("kind") else null,
                o.optInt("wid", -1), o.optString("title", ""),
                if (ch == null) mutableListOf() else MutableList(ch.length()) { ch.getString(it) },
                o.optBoolean("cover", false)
            )
        }
        fun app(key: String, x: Int = 0, y: Int = 0) = Item(LayoutStore.newId(), TYPE_APP, x, y, 1, 1, app = key)
        fun widget(kind: String, x: Int, y: Int, w: Int, h: Int) = Item(LayoutStore.newId(), TYPE_WIDGET, x, y, w, h, kind = kind)
    }
}

class Layout(val pages: MutableList<MutableList<Item>>, val dock: MutableList<Item>) {
    fun toJson(): String = JSONObject().apply {
        put("v", 2)
        put("pages", JSONArray().apply { pages.forEach { p -> put(JSONArray().apply { p.forEach { put(it.toJson()) } }) } })
        put("dock", JSONArray().apply { dock.forEach { put(it.toJson()) } })
    }.toString()

    fun all(): List<Item> = pages.flatten() + dock

    fun findSpace(page: Int, w: Int, h: Int, cols: Int, rows: Int, ignore: Item? = null): Pair<Int, Int>? {
        val items = pages.getOrNull(page) ?: return null
        for (y in 0..rows - h) for (x in 0..cols - w) if (items.none { it !== ignore && it.overlaps(x, y, w, h) }) return x to y
        return null
    }

    fun fits(page: Int, x: Int, y: Int, w: Int, h: Int, cols: Int, rows: Int, ignore: Item? = null): Boolean {
        if (page !in pages.indices || x < 0 || y < 0 || x + w > cols || y + h > rows) return false
        return pages[page].none { it !== ignore && it.overlaps(x, y, w, h) }
    }

    fun itemAt(page: Int, x: Int, y: Int, ignore: Item? = null) = pages.getOrNull(page)?.firstOrNull { it !== ignore && it.overlaps(x, y, 1, 1) }

    /** Pinned shortcuts on any page or in the dock. */
    fun shortcuts(): Set<ShortcutKey> = all().filter { it.type == Item.TYPE_SHORTCUT }.mapNotNull { ShortcutKey.parse(it.kind) }.toSet()

    /** Removes pinned shortcuts that no longer exist. */
    fun pruneShortcuts(gone: (ShortcutKey) -> Boolean) {
        (pages + listOf(dock)).forEach { l -> l.removeAll { i -> i.type == Item.TYPE_SHORTCUT && (ShortcutKey.parse(i.kind)?.let(gone) ?: true) } }
        dock.forEachIndexed { idx, i -> i.x = idx }
    }

    /** Puts [item] in the first free cell from page [start] on, then earlier pages, or on a new page. Returns the page. */
    fun place(item: Item, start: Int, cols: Int, rows: Int): Int {
        for (p in (start.coerceAtLeast(0) until pages.size) + (0 until start.coerceIn(0, pages.size))) {
            val sp = findSpace(p, item.w, item.h, cols, rows) ?: continue
            item.x = sp.first; item.y = sp.second; pages[p].add(item); return p
        }
        item.x = 0; item.y = 0; pages.add(mutableListOf(item)); return pages.size - 1
    }

    fun remove(item: Item) { pages.forEach { it.remove(item) }; dock.remove(item) }

    fun pageOf(item: Item) = pages.indexOfFirst { p -> p.any { it === item } }

    /** Removes apps that are no longer installed; folders shrink, a one-app folder becomes that app. */
    fun prune(exists: (String) -> Boolean) {
        fun fix(list: MutableList<Item>) {
            val it = list.listIterator()
            while (it.hasNext()) {
                val i = it.next()
                when (i.type) {
                    Item.TYPE_APP -> if (i.app == null || !exists(i.app!!)) it.remove()
                    Item.TYPE_FOLDER -> {
                        i.children.removeAll { !exists(it) }
                        when (i.children.size) {
                            0 -> it.remove()
                            1 -> it.set(Item(i.id, Item.TYPE_APP, i.x, i.y, 1, 1, app = i.children[0]))
                        }
                    }
                }
            }
        }
        pages.forEach { fix(it) }; fix(dock)
        dock.forEachIndexed { idx, i -> i.x = idx }
    }

    companion object {
        fun fromJson(s: String): Layout {
            val o = JSONObject(s)
            val pa = o.getJSONArray("pages")
            val pages = MutableList(pa.length()) { i -> val arr = pa.getJSONArray(i); MutableList(arr.length()) { j -> Item.fromJson(arr.getJSONObject(j)) } }
            val dock = mutableListOf<Item>()
            val da = o.optJSONArray("dock") ?: JSONArray()
            for (i in 0 until da.length()) {
                val v = da.get(i)
                // v1 stored the dock as plain app keys
                if (v is String) dock.add(Item.app(v, i, 0)) else dock.add(Item.fromJson(v as JSONObject))
            }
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
    fun save(ctx: Context, layout: Layout) { Prefs.get(ctx).sp.edit().putString(KEY, layout.toJson()).apply() }
    fun clear(ctx: Context) { Prefs.get(ctx).sp.edit().remove(KEY).apply() }
    private var last = 0L
    @Synchronized fun newId(): Long { val n = maxOf(System.nanoTime(), last + 1); last = n; return n }
}
