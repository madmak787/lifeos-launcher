package me.khanamir.lifeos.data

import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.Canvas
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.drawer.Library
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import me.khanamir.lifeos.widgets.Focus
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.sin

/** The app context, for places that only get Prefs (set once at start). */
object AppCtx { @Volatile var ctx: Context? = null }

/**
 * Mindful use: daily limits with a gentle pause before opening, and Focus mode that rests distracting apps.
 * Works for apps opened from LIFE.OS (home, drawer, search, library); Android doesn't let a launcher step in
 * when an app opens from a notification or recents. All on the phone.
 */
object Mindful {
    /** Minutes per day; 0 means "pause before opening" with no limit. */
    fun limits(p: Prefs): JSONObject = p.json("limits")
    fun limit(p: Prefs, pkg: String): Int? = limits(p).let { if (it.has(pkg)) it.optInt(pkg) else null }
    fun setLimit(p: Prefs, pkg: String, min: Int?) { val o = limits(p); if (min == null) o.remove(pkg) else o.put(pkg, min); p.setJson("limits", o); stamp = 0 }

    // Which apps rest during focus: your limited apps plus the folders you choose (Social, Entertainment, Games by default).
    @Volatile private var restingKeys: Set<String> = emptySet()
    @Volatile private var stamp = 0L
    private fun refresh(ctx: Context) {
        if (System.currentTimeMillis() - stamp < 30_000) return
        stamp = System.currentTimeMillis()
        val p = Prefs.get(ctx); val lim = limits(p); val folders = p.focusRestFolders
        restingKeys = AppRepository.get(ctx).visible().filter { lim.has(it.pkg) || Library.folderOf(ctx, it) in folders }.map { it.key }.toSet()
    }
    fun distracting(ctx: Context, e: AppEntry): Boolean { refresh(ctx); return e.key in restingKeys }
    fun distractingPkg(ctx: Context, pkg: String): Boolean { refresh(ctx); val repo = AppRepository.get(ctx); return restingKeys.any { repo.find(it)?.pkg == pkg } }
    /** True while focus is on and this app is one that rests. */
    fun resting(ctx: Context, e: AppEntry) = Focus.active(Prefs.get(ctx)) && distracting(ctx, e)
    fun invalidate() { stamp = 0 }

    /** Today's foreground time for one app, from Android's usage events. */
    fun usedToday(ctx: Context, pkg: String): Long {
        if (!AppRepository.get(ctx).hasUsageAccess()) return -1
        val start = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(); val now = System.currentTimeMillis()
        return try {
            val ev = ctx.getSystemService(UsageStatsManager::class.java)!!.queryEvents(start, now); val e = UsageEvents.Event()
            var total = 0L; var since = -1L
            while (ev.hasNextEvent()) { ev.getNextEvent(e); if (e.packageName != pkg) continue
                when (e.eventType) { UsageEvents.Event.ACTIVITY_RESUMED -> since = e.timeStamp
                    UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> if (since > 0) { total += e.timeStamp - since; since = -1 } } }
            if (since > 0) total += now - since
            total
        } catch (e: Exception) { -1 }
    }

    /** Called when focus starts or ends: optional Do not disturb, and rebuild what rests. */
    fun onFocusChange(on: Boolean) {
        val ctx = AppCtx.ctx ?: return; val p = Prefs.get(ctx); stamp = 0
        if (p.focusDnd) try {
            val nm = ctx.getSystemService(NotificationManager::class.java)!!
            if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
        } catch (_: Exception) {}
        listeners.toList().forEach { it() }
    }
    val listeners = mutableSetOf<() -> Unit>()
}

/**
 * The gentle pause: a breathing circle for a few seconds, how long you've used the app today, then a choice.
 * "Not now" is the bigger button.
 */
class PauseWall(ctx: Context, private val e: AppEntry, private val focusLeft: String?, private val limitMin: Int?, private val onOpen: () -> Unit, private val onClose: () -> Unit) : FrameLayout(ctx) {
    private val p = Theme.p
    private val start = System.currentTimeMillis()
    private val wait = if (focusLeft != null) 5000L else 3000L
    private val line = TextView(ctx)
    private val open = TextView(ctx)
    private val breath = object : View(ctx) {
        override fun onDraw(c: Canvas) {
            val k = ((System.currentTimeMillis() - start) / 1000.0); val s = (0.75 + 0.25 * sin(k * PI / 2)).toFloat()
            val r = width / 2f * s
            c.drawCircle(width / 2f, height / 2f, r, Theme.fill(Theme.withAlpha(p.accent, 0.18f)))
            c.drawCircle(width / 2f, height / 2f, r * 0.72f, Theme.fill(Theme.withAlpha(p.accent, 0.3f)))
            val prog = ((System.currentTimeMillis() - start).toFloat() / wait).coerceIn(0f, 1f)
            c.drawArc(width / 2f - r, height / 2f - r, width / 2f + r, height / 2f + r, -90f, 360f * prog, false, Theme.stroke(p.accent, 3f))
            if (prog < 1f) postInvalidateOnAnimation() else { open.isEnabled = true; open.alpha = 1f }
        }
    }

    init {
        setBackgroundColor(Theme.withAlpha(p.bg, 0.97f)); isClickable = true
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(Theme.dpi(32), 0, Theme.dpi(32), 0) }
        val stack = FrameLayout(ctx)
        stack.addView(breath, LayoutParams(Theme.dpi(180), Theme.dpi(180)))
        stack.addView(ImageView(ctx).apply { setImageBitmap(AppRepository.get(ctx).icon(e, Theme.dpi(64))) }, LayoutParams(Theme.dpi(64), Theme.dpi(64), Gravity.CENTER))
        col.addView(stack, LinearLayout.LayoutParams(Theme.dpi(180), Theme.dpi(180)))
        col.addView(TextView(ctx).apply { Theme.style(this, p.text1, 24f, Type.semibold); gravity = Gravity.CENTER; setPadding(0, Theme.dpi(24), 0, Theme.dpi(8))
            text = if (focusLeft != null) "You're in focus" else "Take a breath" })
        Theme.style(line, p.text2, 16f); line.gravity = Gravity.CENTER; line.setLineSpacing(Theme.dp(3), 1f)
        line.text = if (focusLeft != null) "$focusLeft left. ${e.label} can wait." else "Checking today's use of ${e.label}…"
        col.addView(line)
        val btns = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, Theme.dpi(36), 0, 0) }
        btns.addView(TextView(ctx).apply { Theme.style(this, p.onAccent, 16f, Type.semibold); text = "Not now"; gravity = Gravity.CENTER; background = roundBg(p.accent, 26f); setOnClickListener { onClose() } },
            LinearLayout.LayoutParams(Theme.dpi(240), Theme.dpi(52)))
        Theme.style(open, p.text1, 15f, Type.medium); open.text = "Open ${e.label} anyway"; open.gravity = Gravity.CENTER; open.background = roundBg(p.surface, 24f)
        open.isEnabled = false; open.alpha = 0.35f; open.setOnClickListener { onOpen() }
        btns.addView(open, LinearLayout.LayoutParams(Theme.dpi(240), Theme.dpi(48)).apply { topMargin = Theme.dpi(10) })
        col.addView(btns)
        addView(col, LayoutParams(-1, -2, Gravity.CENTER))
        if (focusLeft == null) me.khanamir.lifeos.feed.Net.async({ Mindful.usedToday(ctx, e.pkg) }) { ms ->
            val m = ((ms ?: -1) / 60000).toInt()
            line.text = when {
                ms == null || ms < 0 -> "Is this what you want to do right now?"
                limitMin != null && limitMin > 0 && m >= limitMin -> "You've used ${e.label} for ${m} min today. Your limit is $limitMin min."
                limitMin != null && limitMin > 0 -> "${m} of $limitMin min used today."
                else -> "${m} min on ${e.label} today."
            }
        }
    }
}
