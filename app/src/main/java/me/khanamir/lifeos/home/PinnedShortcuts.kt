package me.khanamir.lifeos.home

import android.app.Activity
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.os.UserManager
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Diag
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.LayoutStore
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.data.ShortcutKey
import me.khanamir.lifeos.icons.IconEngine
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import org.json.JSONArray
import org.json.JSONObject

/**
 * Icons that other apps ask to put on the home screen: websites from Chrome, chats, contacts, files.
 * Android tells apps a home screen accepts these only if it has a CONFIRM_PIN_SHORTCUT screen ([PinActivity]);
 * without one, Chrome leaves "Install app" and "Add to Home screen" out of its menu. No permission is involved.
 */
object Pins {
    private const val WAITING = "pins"

    private fun la(ctx: Context) = ctx.getSystemService(LauncherApps::class.java)!!
    private fun user(ctx: Context, k: ShortcutKey) = ctx.getSystemService(UserManager::class.java)?.getUserForSerialNumber(k.serial)

    /** What Android says about a pinned shortcut. [gone] only when it is certain, never while the profile is locked. */
    class Found(val info: ShortcutInfo?, val gone: Boolean)

    fun find(ctx: Context, key: ShortcutKey): Found = try {
        val u = user(ctx, key)
        if (u == null) Found(null, true)
        else if (!la(ctx).hasShortcutHostPermission()) Found(null, false)   // LIFE.OS isn't the home app right now
        else {
            val q = LauncherApps.ShortcutQuery().setPackage(key.pkg).setShortcutIds(listOf(key.id)).setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            val l = la(ctx).getShortcuts(q, u)
            Found(l?.firstOrNull(), l != null && l.isEmpty())
        }
    } catch (e: Exception) { Found(null, false) }

    fun icon(ctx: Context, info: ShortcutInfo?, key: ShortcutKey, size: Int): Bitmap? {
        val repo = AppRepository.get(ctx)
        try {
            val d = info?.let { la(ctx).getShortcutIconDrawable(it, ctx.resources.displayMetrics.densityDpi) }
            if (d != null) return IconEngine.render(ctx, d, size)
        } catch (e: Exception) { Diag.caught("shortcut icon", e) }
        return repo.findByPackage(key.pkg)?.let { repo.icon(it, size) }
    }

    /** Null when it opened, otherwise what to tell the user. */
    fun start(ctx: Context, key: ShortcutKey, bounds: Rect?): String? = try {
        val info = find(ctx, key).info
        if (info != null && !info.isEnabled) info.disabledMessage?.toString()?.takeIf { it.isNotBlank() } ?: "The app turned this shortcut off"
        else { la(ctx).startShortcut(key.pkg, key.id, bounds, null, user(ctx, key) ?: throw IllegalStateException("no user")); null }
    } catch (e: Exception) { "This shortcut can't be opened right now" }

    /** Tells Android which of an app's shortcuts are still on the home screen. */
    fun release(ctx: Context, removed: Collection<ShortcutKey>, kept: Collection<ShortcutKey>) {
        removed.distinctBy { it.pkg to it.serial }.forEach { r ->
            try { la(ctx).pinShortcuts(r.pkg, kept.filter { it.pkg == r.pkg && it.serial == r.serial }.map { it.id }, user(ctx, r) ?: return@forEach) }
            catch (e: Exception) { Diag.caught("unpin shortcut", e) }
        }
    }

    /** Accepted while another app was in front; the home screen places them when it next shows. */
    fun queue(ctx: Context, key: ShortcutKey, title: String) {
        val p = Prefs.get(ctx); val o = p.json(WAITING)
        val a = o.optJSONArray("list") ?: JSONArray()
        a.put(JSONObject().put("key", key.toString()).put("title", title))
        p.setJson(WAITING, o.put("list", a))
    }
    fun take(ctx: Context): List<Item> {
        val p = Prefs.get(ctx); val a = p.json(WAITING).optJSONArray("list") ?: return emptyList()
        p.setJson(WAITING, JSONObject())
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { ShortcutKey.parse(it.optString("key")) != null }
            .map { Item(LayoutStore.newId(), Item.TYPE_SHORTCUT, 0, 0, 1, 1, kind = it.optString("key"), title = it.optString("title")) }
    }
}

/** A pinned shortcut on the home grid or dock: its own icon and name, drawn like an app. */
class ShortcutIconView(ctx: Context, private val item: Item, private val info: ShortcutInfo?, private val key: ShortcutKey,
                       private val showLabel: Boolean, onOpen: (View) -> Unit, onHold: (View) -> Unit) : View(ctx) {
    private val labelP = HomeStyle.legible(Theme.text(HomeStyle.fg, 12f, Type.medium).apply { textAlign = Paint.Align.CENTER })
    private var bmp: Bitmap? = null; private var bmpSize = 0
    private val label get() = info?.shortLabel?.toString()?.takeIf { it.isNotBlank() } ?: item.title.ifBlank { "Shortcut" }

    init {
        isClickable = true; isLongClickable = true; isFocusable = true
        contentDescription = label
        setOnClickListener { onOpen(this) }
        setOnLongClickListener { onHold(this); true }
    }

    override fun onDraw(c: Canvas) {
        val named = showLabel && Metrics.labelFits(height)
        val labelH = if (named) Theme.dp(20) else 0f
        val s = Metrics.icon(context).coerceAtMost(width - Theme.dpi(4)).coerceAtMost((height - labelH - Theme.dp(4)).toInt()).coerceAtLeast(Theme.dpi(24))
        val top = ((height - s - labelH) / 2f).coerceAtLeast(0f)
        if (bmpSize != s) { bmpSize = s; bmp = Pins.icon(context, info, key, s) }
        bmp?.let { c.drawBitmap(it, (width - s) / 2f, top, null) }
        if (named) {
            var t = label
            val max = width - Theme.dp(6)
            if (labelP.measureText(t) > max) { val n = labelP.breakText(t, true, max - labelP.measureText("…"), null); t = t.take(n.coerceAtLeast(1)) + "…" }
            c.drawText(t, width / 2f, top + s + Theme.dp(16), labelP)
        }
    }

    override fun performClick(): Boolean { performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); return super.performClick() }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        if (pressed) animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).setInterpolator(Theme.EASE).start()
        else animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(android.view.animation.OvershootInterpolator(3f)).start()
    }
}

/** "Add to home screen?" over the app that asked. Nothing is added until you tap Add. */
class PinActivity : Activity() {
    private var root: FrameLayout? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val req = try { getSystemService(LauncherApps::class.java)?.getPinItemRequest(intent) } catch (e: Exception) { null }
        val info = try { req?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT }?.shortcutInfo } catch (e: Exception) { null }
        if (req == null || info == null) { finish(); return }
        Theme.init(this)
        val root = FrameLayout(this); this.root = root
        setContentView(root, FrameLayout.LayoutParams(-1, -1))
        val serial = getSystemService(UserManager::class.java)?.getSerialNumberForUser(info.userHandle) ?: 0L
        val key = ShortcutKey(info.`package`, serial, info.id)
        val name = (info.shortLabel ?: info.longLabel)?.toString()?.takeIf { it.isNotBlank() } ?: "Shortcut"
        val from = AppRepository.get(this).findByPackage(key.pkg)?.label
        val list = Prefs.get(this).homeMode != 0
        root.post {
            if (isFinishing) return@post
            val sheet = Sheet(root)
            sheet.title("Add to home screen?", (if (from != null) "$from wants to add this icon." else "An app wants to add this icon.") +
                if (list) " Your home is a list, so it shows once you switch to the grid." else "")
            sheet.item(name, icon = Pins.icon(this, info, key, Theme.dpi(56)), keepOpen = true) {}
            sheet.button("Cancel") { sheet.dismiss() }
            sheet.button("Add", primary = true) {
                val ok = try { req.isValid && req.accept() } catch (e: Exception) { Diag.caught("pin shortcut", e); false }
                if (ok) Pins.queue(this, key, name)
                Toast.makeText(this, if (ok) "Added to home" else "Couldn't add it. Try again from the app", Toast.LENGTH_SHORT).show()
                sheet.dismiss()
            }
            sheet.onDismiss { root.postDelayed({ finish() }, Theme.FAST) }
            sheet.show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (root?.let { Sheet.back(it) } != true) finish() }
}
