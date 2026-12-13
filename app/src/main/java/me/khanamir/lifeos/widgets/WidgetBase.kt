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
import me.khanamir.lifeos.ui.Fx
import me.khanamir.lifeos.ui.Ui

/** What widgets and home views may ask of the launcher. */
interface Host {
    val overlayRoot: ViewGroup
    fun startSafely(i: Intent)
    fun onItemLongPress(item: Item, view: View)
    fun refreshHome()
    fun vibrateTick()
}

/** Base for built-in widgets: a glass HUD panel with chamfered corners, glowing edge and a light sweep. */
abstract class WidgetView(ctx: Context, val host: Host, val item: Item) : View(ctx) {
    protected val prefs: Prefs = Prefs.get(ctx)
    protected val pad = Ui.dp(16)
    protected val content = RectF()
    private val frame = RectF()

    /** false: widget draws its own scene with no panel (e.g. the core). */
    open val framed = true
    /** true: redraw every animation frame. Others redraw on ticks and get only the panel sweep. */
    open val animated = false

    protected val titleP = Fx.label(Ui.T2, 11f)
    protected val metaP = Ui.text(Ui.T3, 12f, Fonts.mono, tabular = true)
    protected val metaRight = Ui.text(Ui.T3, 12f, Fonts.mono, tabular = true).apply { textAlign = Paint.Align.RIGHT }
    private val sweepOffset = ((item.id % 997) / 997f)
    private var lastSweepFrame = -1L

    private val gd = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean { flash = 1f; onTap(e.x, e.y); invalidate(); return true }
        override fun onLongPress(e: MotionEvent) { performHapticFeedback(HAPTIC_LONG); host.onItemLongPress(item, this@WidgetView) }
    })
    private var flash = 0f

    private val tick: (Long) -> Unit = {
        // Non-animated widgets only redraw while their sweep is passing or a tap flash fades.
        val ph = sweepPhase()
        if (animated || (ph in -0.05f..1.05f) || flash > 0f) invalidate()
    }

    init { isClickable = true }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); Fx.subscribe(tick)
        if (Fx.animate) {
            alpha = 0f; translationY = Ui.dp(18)
            animate().alpha(1f).translationY(0f).setStartDelay(Fx.entranceDelay + (item.y * 70L).coerceAtMost(420L))
                .setDuration(420).setInterpolator(Ui.EASE).start()
        }
    }
    override fun onDetachedFromWindow() { Fx.unsubscribe(tick); super.onDetachedFromWindow() }

    private fun sweepPhase(): Float {
        if (!Fx.animate) return -1f
        val cycle = 9f
        return Fx.fract(Fx.t / cycle + sweepOffset) * cycle / 1.6f - 0.1f   // passes in ~1.6 s, then rests
    }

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
        val m = Ui.dp(5)
        frame.set(m, m, width - m, height - m)
        if (framed) {
            Fx.hudPanel(c, frame, Ui.accent, 0.38f + flash * 0.5f)
            if (Fx.rich) Fx.sweep(c, frame, sweepPhase(), Ui.accent)
            if (flash > 0f) flash = (flash - 0.12f).coerceAtLeast(0f)
        }
        content.set(frame.left + pad, frame.top + pad - Ui.dp(2), frame.right - pad, frame.bottom - pad + Ui.dp(2))
        drawContent(c, content)
    }

    protected fun baseline(p: Paint, centerY: Float): Float { val f = p.fontMetrics; return centerY - (f.ascent + f.descent) / 2f }
    protected fun capTop(p: Paint, top: Float): Float = top - p.fontMetrics.ascent * 0.78f

    /** Poster-style header: small glowing marker, UPPERCASE tracked label, meta at right. */
    protected fun header(c: Canvas, r: RectF, label: String, meta: String?): Float {
        val y = capTop(titleP, r.top)
        val mk = Fx.glowFill(Ui.accent, 4f)
        c.drawRect(r.left, y - Ui.dp(8), r.left + Ui.dp(3), y + Ui.dp(1), mk)
        c.drawText(label.uppercase(), r.left + Ui.dp(10), y, titleP)
        if (meta != null) c.drawText(meta, r.right, y, metaRight)
        return y + Ui.dp(8)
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
        Kind("core", "LIFE.OS core", "Rotating 3D core with live readouts", listOf(4 to 3, 4 to 4, 3 to 3)) { c, h, i -> CoreWidget(c, h, i) },
        Kind("terminal", "Terminal", "while (alive) { learn(); build(); improve(); } with your real numbers", listOf(4 to 2, 4 to 3, 3 to 2)) { c, h, i -> TerminalWidget(c, h, i) },
        Kind("status", "Status", "Status, mission, mode and time, like the poster", listOf(4 to 2, 2 to 2, 3 to 2)) { c, h, i -> StatusWidget(c, h, i) },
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
