package me.khanamir.lifeos.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Settings export and import through the Storage Access Framework.
 * You pick the file; the app needs no storage permission and never sees other files.
 */
object Backup {
    private const val MARK = "lifeos-config"

    fun export(ctx: Context, uri: Uri): Boolean = try {
        val all = Prefs.get(ctx).sp.all
        val out = JSONObject()
        for ((k, v) in all) {
            val o = JSONObject()
            when (v) {
                is Int -> o.put("t", "i").put("v", v)
                is Long -> o.put("t", "l").put("v", v)
                is Boolean -> o.put("t", "b").put("v", v)
                is Float -> o.put("t", "f").put("v", v.toDouble())
                is String -> o.put("t", "s").put("v", v)
                is Set<*> -> o.put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                else -> continue
            }
            out.put(k, o)
        }
        val doc = JSONObject().put("format", MARK).put("version", 1).put("prefs", out)
        ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(doc.toString(2).toByteArray()) }
        true
    } catch (e: Exception) { false }

    fun import(ctx: Context, uri: Uri): Boolean = try {
        val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val doc = JSONObject(text)
        require(doc.optString("format") == MARK)
        val p = doc.getJSONObject("prefs")
        val ed = Prefs.get(ctx).sp.edit().clear()
        for (k in p.keys()) {
            val o = p.getJSONObject(k)
            when (o.getString("t")) {
                "i" -> ed.putInt(k, o.getInt("v"))
                "l" -> ed.putLong(k, o.getLong("v"))
                "b" -> ed.putBoolean(k, o.getBoolean("v"))
                "f" -> ed.putFloat(k, o.getDouble("v").toFloat())
                "s" -> ed.putString(k, if (k == "layout") stripHosted(o.getString("v")) else o.getString("v"))
                "set" -> { val a = o.getJSONArray("v"); ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet()) }
            }
        }
        ed.putInt("rev", Prefs.get(ctx).sp.getInt("rev", 0) + 1)
        ed.apply()
        true
    } catch (e: Exception) { false }

    /** Android widget ids only mean something on the phone that created them. */
    private fun stripHosted(layoutJson: String): String = try {
        val l = Layout.fromJson(layoutJson)
        l.pages.forEach { p -> p.removeAll { it.type == Item.TYPE_HOSTED } }
        l.toJson()
    } catch (e: Exception) { layoutJson }
}
