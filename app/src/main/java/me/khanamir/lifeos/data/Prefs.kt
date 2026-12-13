package me.khanamir.lifeos.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * All settings live in one private SharedPreferences file on the device.
 * Nothing is synced or uploaded (the app has no INTERNET permission and allowBackup=false).
 */
class Prefs private constructor(ctx: Context) {
    val sp: SharedPreferences = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun int(k: String, d: Int) = sp.getInt(k, d)
    private fun bool(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun str(k: String, d: String) = sp.getString(k, d) ?: d
    private fun put(block: SharedPreferences.Editor.() -> Unit) { sp.edit().apply(block).apply() }

    // Appearance
    var accent: Int get() = int("accent", 0); set(v) = put { putInt("accent", v) }
    var bgMode: Int get() = int("bgMode", 0); set(v) = put { putInt("bgMode", v) }          // 0 graphite, 1 wallpaper
    var dim: Int get() = int("dim", 55); set(v) = put { putInt("dim", v) }                  // 0..90 %
    var fontChoice: Int get() = int("font", 0); set(v) = put { putInt("font", v) }
    var iconStyle: Int get() = int("iconStyle", 4); set(v) = put { putInt("iconStyle", v) } // 0 original 1 mono 2 framed 3 glyph 4 holo
    var iconPack: String get() = str("iconPack", ""); set(v) = put { putString("iconPack", v) }
    var iconSize: Int get() = int("iconSize", 48); set(v) = put { putInt("iconSize", v) }
    var showLabels: Boolean get() = bool("labels", true); set(v) = put { putBoolean("labels", v) }
    var showBadges: Boolean get() = bool("badges", true); set(v) = put { putBoolean("badges", v) }

    // Home
    var cols: Int get() = int("cols", 4); set(v) = put { putInt("cols", v) }
    var rows: Int get() = int("rows", 7); set(v) = put { putInt("rows", v) }
    var dockCount: Int get() = int("dockCount", 4); set(v) = put { putInt("dockCount", v) }
    var header: Boolean get() = bool("header", true); set(v) = put { putBoolean("header", v) }
    var statusBar: Int get() = int("statusBar", 0); set(v) = put { putInt("statusBar", v) }  // 0 show, 1 hide

    // Gestures (values are Actions.*)
    var gUp: Int get() = int("gUp", Actions.INDEX); set(v) = put { putInt("gUp", v) }
    var gDown: Int get() = int("gDown", Actions.FEED); set(v) = put { putInt("gDown", v) }
    var gDouble: Int get() = int("gDouble", Actions.SHADE); set(v) = put { putInt("gDouble", v) }
    var gTwoDown: Int get() = int("gTwoDown", Actions.SHADE); set(v) = put { putInt("gTwoDown", v) }

    // Index (drawer)
    var drawerGrid: Boolean get() = bool("drawerGrid", false); set(v) = put { putBoolean("drawerGrid", v) }
    var drawerSort: Int get() = int("drawerSort", 0); set(v) = put { putInt("drawerSort", v) }  // 0 A-Z, 1 most used
    var drawerKeyboard: Boolean get() = bool("drawerKb", false); set(v) = put { putBoolean("drawerKb", v) }

    var hidden: Set<String> get() = sp.getStringSet("hidden", emptySet())!!.toSet(); set(v) = put { putStringSet("hidden", v) }
    var scrollApps: Set<String> get() = sp.getStringSet("scrollApps", DEFAULT_SCROLL)!!.toSet(); set(v) = put { putStringSet("scrollApps", v) }
    var buildApps: Set<String> get() = sp.getStringSet("buildApps", DEFAULT_BUILD)!!.toSet(); set(v) = put { putStringSet("buildApps", v) }

    fun renames(): JSONObject = try { JSONObject(str("renames", "{}")) } catch (e: Exception) { JSONObject() }
    fun setRename(key: String, label: String?) {
        val o = renames(); if (label.isNullOrBlank()) o.remove(key) else o.put(key, label.trim())
        put { putString("renames", o.toString()) }
    }

    // Lifespan
    var birthEpochDay: Long get() = sp.getLong("birth", -1L); set(v) = put { putLong("birth", v) }
    var horizonYears: Int get() = int("horizon", 80); set(v) = put { putInt("horizon", v) }

    // Principles
    fun principles(): List<String> {
        val raw = sp.getString("principles", null) ?: return DEFAULT_PRINCIPLES
        return try { val a = JSONArray(raw); (0 until a.length()).map { a.getString(it) }.filter { it.isNotBlank() }.ifEmpty { DEFAULT_PRINCIPLES } }
        catch (e: Exception) { DEFAULT_PRINCIPLES }
    }
    fun setPrinciples(list: List<String>) = put { putString("principles", JSONArray(list).toString()) }

    var motion: Int get() = int("motion", 0); set(v) = put { putInt("motion", v) }        // 0 full, 1 reduced, 2 off
    var boot: Boolean get() = bool("boot", true); set(v) = put { putBoolean("boot", v) }
    var background: Int get() = int("holoBg", 0); set(v) = put { putInt("holoBg", v) }  // 0 holo grid, 1 starfield, 2 plain
    var layoutVersion: Int get() = int("layoutV", 1); set(v) = put { putInt("layoutV", v) }

    var onboarded: Boolean get() = bool("onboarded", false); set(v) = put { putBoolean("onboarded", v) }

    /** Generic JSON blob storage for widgets (directives, focus, streaks). */
    fun json(key: String): JSONObject = try { JSONObject(str("j_$key", "{}")) } catch (e: Exception) { JSONObject() }
    fun setJson(key: String, o: JSONObject) = put { putString("j_$key", o.toString()) }

    companion object {
        const val FILE = "lifeos"
        @Volatile private var inst: Prefs? = null
        fun get(ctx: Context): Prefs = inst ?: synchronized(this) { inst ?: Prefs(ctx.applicationContext).also { inst = it } }

        val DEFAULT_PRINCIPLES = listOf(
            "Execution > intention", "Discipline > motivation", "Progress > perfection",
            "Build > consume", "Commit to yourself", "Less scrolling, more building"
        )
        val DEFAULT_SCROLL = setOf(
            "com.instagram.android", "com.facebook.katana", "com.google.android.youtube", "com.snapchat.android",
            "com.twitter.android", "com.reddit.frontpage", "in.mohalla.video", "in.mohalla.sharechat",
            "com.zhiliaoapp.musically", "com.facebook.lite", "com.josh.app"
        )
        val DEFAULT_BUILD = setOf(
            "com.github.android", "com.termux", "notion.id", "com.microsoft.office.word",
            "com.google.android.apps.docs.editors.docs", "com.duolingo", "com.google.android.keep"
        )
    }
}

object Actions {
    const val NONE = 0; const val INDEX = 1; const val FEED = 2; const val SHADE = 3
    const val CONFIG = 4; const val VAULT = 5; const val FOCUS = 6; const val EDIT = 7
    val NAMES = arrayOf("Nothing", "Open index", "Open signal feed", "Expand system shade",
        "Open config", "Open vault", "Start 50 min focus", "Edit home")
}
