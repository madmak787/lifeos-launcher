package me.khanamir.lifeos.widgets

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.ui.Fonts
import me.khanamir.lifeos.ui.Ui

/** What widgets and home views may ask of the launcher. */
interface Host {
    val overlayRoot: ViewGroup
    fun startSafely(i: Intent)
    fun onItemLongPress(item: Item, view: View)
    fun refreshHome()
    fun vibrateTick()
}

/** Base for built-in instrument widgets: one panel, hairline, quiet corner brackets. */
abstract class WidgetView(ctx: Context, val host: Host, val item: Item) : View(ctx) {
    protected val prefs: Prefs = Prefs.get(ctx)
    protected val pad = Ui.dp(16)
    protected val content = RectF()
    private val frame = RectF()

    protected val titleP = Ui.text(Ui.T2, 13f)
    protected val metaP = Ui.text(Ui.T3, 12f, Fonts.mono, tabular = true)
    protected val metaRight = Ui.text(Ui.T3, 12f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.RIGHT }

    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { onTap(e.x, e.y); return true }
        override fun onLongPress(e: MotionEvent) { performHapticFeedback(HAPTIC_LONG); host.onItemLongPress(item, this@WidgetView) }
    })

    init { isClickable = true }

    /** Extra rows shown in this widget's long-press sheet. */
    open fun configActions(): List<Pair<String, () -> Unit>> = emptyList()
    protected fun act(label: String, f: () -> Unit): Pair<String, () -> Unit> = label to f

    open fun onTap(x: Float, y: Float) {}
    abstract fun drawContent(c: Canvas, r: RectF)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        gd.onTouchEvent(e)
        return true
    }

    override fun onDraw(c: Canvas) {
        val m = Ui.dp(4)
        frame.set(m, m, width - m, height - m)
        Ui.panel(c, frame, Ui.dp(14), Ui.S1, Ui.HAIR)
        Ui.brackets(c, frame, Ui.withAlpha(Ui.T3, 0.6f), armDp = 6f, widthDp = 1f)
        content.set(frame.left + pad, frame.top + pad - Ui.dp(2), frame.right - pad, frame.bottom - pad + Ui.dp(2))
        drawContent(c, content)
    }

    protected fun baseline(p: Paint, centerY: Float): Float { val f = p.fontMetrics; return centerY - (f.ascent + f.descent) / 2f }
    protected fun capTop(p: Paint, top: Float): Float = top - p.fontMetrics.ascent * 0.78f

    /** Draws "label" at left and "meta" at right on one line; returns the line bottom. */
    protected fun header(c: Canvas, r: RectF, label: String, meta: String?): Float {
        val y = capTop(titleP, r.top)
        c.drawText(label, r.left, y, titleP)
        if (meta != null) c.drawText(meta, r.right, y, metaRight)
        return y + Ui.dp(6)
    }

    companion object {
        const val HAPTIC_LONG = android.view.HapticFeedbackConstants.LONG_PRESS
    }
}

/** Catalogue of built-in widgets. Sizes are in grid cells (w x h). */
object WidgetCatalog {
    class Kind(val id: String, val title: String, val blurb: String, val sizes: List<Pair<Int, Int>>,
               val make: (Context, Host, Item) -> WidgetView)

    val kinds = listOf(
        Kind("lifespan", "Lifespan", "Share of your life elapsed, weeks lived and left", listOf(4 to 2, 4 to 1, 3 to 2)) { c, h, i -> LifespanWidget(c, h, i) },
        Kind("clock", "Clock", "Time, date, week and day of year", listOf(4 to 2, 4 to 1, 3 to 2, 2 to 2)) { c, h, i -> ClockWidget(c, h, i) },
        Kind("cycles", "Cycles", "Day, week, month and year progress", listOf(4 to 2, 2 to 2, 3 to 2)) { c, h, i -> CyclesWidget(c, h, i) },
        Kind("focus", "Focus", "Deep-work timer with daily count and streak", listOf(4 to 2, 2 to 2, 3 to 2)) { c, h, i -> FocusWidget(c, h, i) },
        Kind("directives", "Directives", "Three things for today, unfinished ones carry over", listOf(4 to 2, 4 to 3, 3 to 2)) { c, h, i -> DirectivesWidget(c, h, i) },
        Kind("streak", "Streak grid", "18-week grid for one habit, tap to log today", listOf(4 to 2, 4 to 3, 3 to 2)) { c, h, i -> StreakGridWidget(c, h, i) },
        Kind("telemetry", "Telemetry", "Battery, temperature, memory, storage, uptime", listOf(4 to 2, 2 to 2, 4 to 3)) { c, h, i -> TelemetryWidget(c, h, i) },
        Kind("scroll", "Scroll meter", "Minutes in scroll apps against build apps today", listOf(4 to 2, 3 to 2, 4 to 1)) { c, h, i -> ScrollMeterWidget(c, h, i) },
        Kind("principles", "Principles", "One line a day from your own list", listOf(4 to 1, 4 to 2, 2 to 1)) { c, h, i -> PrinciplesWidget(c, h, i) },
        Kind("month", "Month", "This month with today marked", listOf(4 to 3, 3 to 3, 4 to 2)) { c, h, i -> MonthWidget(c, h, i) }
    )

    fun find(id: String?) = kinds.firstOrNull { it.id == id }
}
