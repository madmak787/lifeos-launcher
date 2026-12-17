package me.khanamir.lifeos.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.AppEntry
import me.khanamir.lifeos.data.AppRepository
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.feed.SignalService
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import kotlin.math.abs
import kotlin.math.exp

/**
 * List home (Niagara-style) and minimal home (text-only):
 * favourites as large labels with the latest notification under each,
 * and a wave alphabet on the right edge that reaches every app with one thumb.
 */
class ListHome(ctx: Context, private val cb: HomeCallbacks, private val minimal: Boolean, private val header: View?) : FrameLayout(ctx) {
    private val repo = AppRepository.get(ctx)
    private val prefs = Prefs.get(ctx)
    private val column = LinearLayout(ctx)
    private val favs = LinearLayout(ctx)
    private val wave = WaveAlphabet(ctx) { letter -> showLetter(letter) }
    private val letterPanel = LinearLayout(ctx)
    private val rows = ArrayList<FavRow>()

    init {
        column.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; isFillViewport = true }
        val inner = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
        header?.let { inner.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        inner.addView(View(ctx), LinearLayout.LayoutParams(-1, 0, 1f))
        favs.orientation = LinearLayout.VERTICAL
        inner.addView(favs, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(24) })
        scroll.addView(inner, LayoutParams(-1, -1))
        addView(scroll, LayoutParams(-1, -1).apply { rightMargin = Theme.dpi(36) })
        addView(wave, LayoutParams(Theme.dpi(36), -1, Gravity.END))
        letterPanel.orientation = LinearLayout.VERTICAL
        letterPanel.visibility = GONE
        letterPanel.background = roundBg(Theme.withAlpha(Theme.p.surface, 0.97f), 24f)
        letterPanel.setPadding(Theme.dpi(8), Theme.dpi(8), Theme.dpi(8), Theme.dpi(8))
        addView(letterPanel, LayoutParams(Theme.dpi(240), -2, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = Theme.dpi(48) })
        rebuild()
    }

    fun rebuild() {
        favs.removeAllViews(); rows.clear()
        var keys = prefs.favorites().filter { repo.find(it) != null }
        if (keys.isEmpty()) keys = repo.visible().take(6).map { it.key }
        for (k in keys) {
            val e = repo.find(k) ?: continue
            val r = FavRow(context, e, !minimal)
            r.setOnClickListener { cb.launch(e, r) }
            r.setOnLongClickListener { cb.itemLongPress(r, null, e, DragSource.LIST); true }
            rows.add(r)
            favs.addView(r, LinearLayout.LayoutParams(-1, -2))
        }
        updateSignals()
    }

    fun updateSignals() {
        val latest = SignalService.signals.groupBy { it.pkg }
        rows.forEach { r -> val l = latest[r.entry.pkg]; r.preview = l?.firstOrNull()?.let { s -> listOf(s.title, s.text).filter { it.isNotBlank() }.joinToString(": ") }; r.count = l?.size ?: 0 }
    }

    fun closePanels(): Boolean { if (letterPanel.visibility == VISIBLE) { letterPanel.visibility = GONE; return true }; return false }

    private fun showLetter(letter: Char?) {
        if (letter == null) return
        val apps = repo.visible().filter { val c = it.label.firstOrNull()?.uppercaseChar() ?: '#'; if (letter == '#') !c.isLetter() else c == letter }
        letterPanel.removeAllViews()
        if (apps.isEmpty()) { letterPanel.visibility = GONE; return }
        letterPanel.addView(TextView(context).apply { Theme.style(this, Theme.p.accent, 14f, Type.semibold); text = letter.toString(); setPadding(Theme.dpi(12), Theme.dpi(4), 0, Theme.dpi(4)) })
        apps.take(9).forEach { e ->
            val row = me.khanamir.lifeos.ui.ListRow(context, e.label, null, null, false, repo.icon(e, Theme.dpi(28))).apply { setPadding(Theme.dpi(12), 0, Theme.dpi(12), 0) }
            row.setOnClickListener { letterPanel.visibility = GONE; cb.launch(e, row) }
            row.setOnLongClickListener { letterPanel.visibility = GONE; cb.itemLongPress(row, null, e, DragSource.DRAWER); true }
            letterPanel.addView(row, LinearLayout.LayoutParams(-1, Theme.dpi(48)).apply { leftMargin = Theme.dpi(8); rightMargin = Theme.dpi(8) })
        }
        if (letterPanel.visibility != VISIBLE) {
            letterPanel.visibility = VISIBLE; letterPanel.alpha = 0f; letterPanel.translationX = Theme.dp(16)
            letterPanel.animate().alpha(1f).translationX(0f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start()
        }
    }

    /** One favourite: label large, latest notification beneath. */
    class FavRow(ctx: Context, val entry: AppEntry, private val icons: Boolean) : View(ctx) {
        var preview: String? = null; set(v) { field = v; requestLayout(); invalidate() }
        var count = 0; set(v) { field = v; invalidate() }
        private val lp = HomeStyle.legible(Theme.text(HomeStyle.fg, 24f, Type.medium))
        private val pp = HomeStyle.legible(Theme.text(HomeStyle.fg2, 13f))
        private val dot = Theme.newFill(Theme.p.accent)
        init { isClickable = true; isLongClickable = true; contentDescription = entry.label; setPadding(Theme.dpi(24), 0, Theme.dpi(8), 0) }
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), Theme.dpi(if (preview != null) 72 else 56))
        override fun onDraw(c: Canvas) {
            if (isPressed) c.drawRoundRect(Theme.dp(8), 0f, width.toFloat(), height.toFloat(), Theme.r(16f), Theme.r(16f), Theme.fill(Theme.withAlpha(HomeStyle.fg, 0.12f)))
            var x = paddingLeft.toFloat()
            val top = if (preview != null) Theme.dp(10) else (height - Theme.dp(32)) / 2f
            if (icons) {
                val s = Theme.dpi(32)
                c.drawBitmap(AppRepository.get(context).icon(entry, s), x, top, null)
                x += s + Theme.dp(16)
            }
            val f = lp.fontMetrics
            c.drawText(entry.label, x, top + Theme.dp(16) - (f.ascent + f.descent) / 2, lp)
            if (count > 0) c.drawCircle(x + lp.measureText(entry.label) + Theme.dp(10), top + Theme.dp(8), Theme.dp(4), dot)
            preview?.let {
                var t = it.replace('\n', ' ')
                val max = width - x - paddingRight
                while (pp.measureText(t) > max && t.length > 3) t = t.dropLast(2) + "…"
                c.drawText(t, x, top + Theme.dp(50), pp)
            }
        }
        override fun setPressed(p: Boolean) { super.setPressed(p); invalidate() }
    }
}

/** Letters on the screen edge. Touching them bends the column into a wave toward your thumb. */
class WaveAlphabet(ctx: Context, private val onPick: (Char?) -> Unit) : View(ctx) {
    private val letters = ('A'..'Z').toList() + '#'
    private var touchY = -1f
    private var picked: Char? = null
    private val p = HomeStyle.legible(Theme.text(HomeStyle.fg2, 11f, Type.medium).apply { textAlign = Paint.Align.CENTER })
    private val hot = Theme.text(Theme.p.accent, 20f, Type.semibold).apply { textAlign = Paint.Align.CENTER }

    override fun onDraw(c: Canvas) {
        val top = height * 0.18f; val bottom = height * 0.88f
        val step = (bottom - top) / letters.size
        letters.forEachIndexed { i, ch ->
            val y = top + step * (i + 0.5f)
            val d = if (touchY < 0) 99f else abs(y - touchY) / Theme.dp(40)
            val bend = exp(-d * d)                   // gaussian wave
            val x = width - Theme.dp(14) - bend * Theme.dp(36)
            val paint = if (ch == picked) hot else p
            paint.textSize = Theme.sp(11f + bend * 9f)
            val f = paint.fontMetrics
            c.save(); c.translate(x, y - (f.ascent + f.descent) / 2)
            c.drawText(ch.toString(), 0f, 0f, paint)
            c.restore()
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent.requestDisallowInterceptTouchEvent(true)
                touchY = e.y
                val top = height * 0.18f; val bottom = height * 0.88f
                val i = ((e.y - top) / ((bottom - top) / letters.size)).toInt().coerceIn(0, letters.size - 1)
                val ch = letters[i]
                if (ch != picked) { picked = ch; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); onPick(ch) }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touchY = -1f; picked = null
                animate().setDuration(Theme.FAST).withEndAction { invalidate() }.start(); invalidate()
            }
        }
        return true
    }
}
