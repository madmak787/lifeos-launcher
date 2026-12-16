package me.khanamir.lifeos.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg

/**
 * Pages overview: every home page as a small picture. Drag a page to move it, tap the star to make it the page
 * Home opens, tap the bin to remove it, tap a page to go there. Nothing changes until you press Done.
 *
 * [thumbs] are pictures of the pages in their current order; [onDone] gets the new order as old indexes
 * (removed pages left out) and the new home page's position in that order.
 */
class PagesOverview(ctx: Context, private val thumbs: List<Bitmap?>, home: Int, private val counts: List<Int>,
                    private val onDone: (order: List<Int>, home: Int) -> Unit, private val onOpen: (Int) -> Unit,
                    private val onAdd: () -> Unit, private val onCancel: () -> Unit) : FrameLayout(ctx) {
    private val p = Theme.p
    private val order = thumbs.indices.toMutableList()
    private var homeOld = home.coerceIn(0, (thumbs.size - 1).coerceAtLeast(0))
    private val grid = Grid(ctx)
    private val sub: TextView

    init {
        isClickable = true
        setBackgroundColor(Theme.withAlpha(p.bg, 0.97f))
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(20), Theme.dpi(56), Theme.dpi(20), Theme.dpi(24)) }
        col.addView(TextView(ctx).apply { Theme.style(this, p.text1, 28f, Type.semibold); text = "Pages" })
        sub = TextView(ctx).apply { Theme.style(this, p.text2, 14f); setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(6), 0, Theme.dpi(16)) }
        col.addView(sub)
        col.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        bar.addView(button("Add page", false) { apply(); onAdd() })
        bar.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(button("Cancel", false) { onCancel() })
        bar.addView(button("Done", true) { apply() }, LinearLayout.LayoutParams(-2, Theme.dpi(44)).apply { leftMargin = Theme.dpi(8) })
        col.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(12) })
        addView(col, LayoutParams(-1, -1))
        updateSub()
    }

    private fun button(t: String, primary: Boolean, go: () -> Unit) = TextView(context).apply {
        Theme.style(this, if (primary) p.onAccent else p.text1, 15f, Type.medium); text = t; gravity = Gravity.CENTER
        setPadding(Theme.dpi(20), 0, Theme.dpi(20), 0); background = roundBg(if (primary) p.accent else p.surface2, 22f)
        isClickable = true; setOnClickListener { go() }
        layoutParams = LinearLayout.LayoutParams(-2, Theme.dpi(44))
    }

    private fun updateSub() {
        sub.text = "Drag a page to move it. ★ is the page Home opens (now page ${order.indexOf(homeOld) + 1}). Tap a page to go to it."
    }
    private fun apply() = onDone(order.toList(), order.indexOf(homeOld).coerceAtLeast(0))

    /** Two columns of page cards; the dragged card follows your finger and the others make room. */
    private inner class Grid(ctx: Context) : View(ctx) {
        private val cols = 2
        private val pad = Theme.dp(12)
        private var dragging = -1                // position in [order] being dragged
        private var dragX = 0f; private var dragY = 0f; private var grabX = 0f; private var grabY = 0f
        private var downX = 0f; private var downY = 0f; private var downAt = 0L; private var moved = false
        private var scrollY0 = 0f; private var maxScroll = 0f
        private val img = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val label = Theme.text(p.text1, 14f, Type.medium)
        private val small = Theme.text(p.text3, 12f)
        private val longPress = Runnable { if (!moved && pressed >= 0) { dragging = pressed; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); invalidate() } }
        private var pressed = -1

        private fun cardW() = (width - pad * (cols - 1)) / cols
        private fun cardH(): Float { val w = cardW(); val ratio = thumbs.firstOrNull { it != null }?.let { it.height.toFloat() / it.width } ?: 1.6f; return w * ratio + Theme.dp(36) }
        private fun rect(pos: Int): RectF {
            val w = cardW(); val h = cardH()
            val x = (pos % cols) * (w + pad); val y = (pos / cols) * (h + pad) - scrollY0
            return RectF(x, y, x + w, y + h)
        }
        private fun posAt(x: Float, y: Float): Int {
            val w = cardW(); val h = cardH()
            val c = (x / (w + pad)).toInt().coerceIn(0, cols - 1); val r = ((y + scrollY0) / (h + pad)).toInt().coerceAtLeast(0)
            return (r * cols + c).coerceIn(0, order.size - 1)
        }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { maxScroll = (((order.size + 1) / cols) * (cardH() + pad) - h).coerceAtLeast(0f) }

        override fun onDraw(c: Canvas) {
            order.forEachIndexed { pos, old -> if (pos != dragging) card(c, rect(pos), old, pos, false) }
            if (dragging >= 0) {
                val r = rect(dragging); r.offsetTo(dragX - grabX, dragY - grabY)
                c.save(); c.scale(1.05f, 1.05f, r.centerX(), r.centerY()); card(c, r, order[dragging], dragging, true); c.restore()
            }
        }

        private fun card(c: Canvas, r: RectF, old: Int, pos: Int, lifted: Boolean) {
            val th = r.height() - Theme.dp(36)
            val box = RectF(r.left, r.top, r.right, r.top + th)
            val rad = Theme.r(18f)
            c.drawRoundRect(box, rad, rad, Theme.fill(if (lifted) p.surface3 else p.surface2))
            thumbs.getOrNull(old)?.let { b ->
                c.save(); val clip = android.graphics.Path().apply { addRoundRect(box, rad, rad, android.graphics.Path.Direction.CW) }; c.clipPath(clip)
                c.drawBitmap(b, null, box, img); c.restore()
            }
            c.drawRoundRect(box, rad, rad, Theme.stroke(if (lifted) p.accent else p.outline, if (lifted) 2f else 1f))
            // Star (home page) and bin, top corners.
            val s = Theme.dp(34)
            val star = RectF(box.left + Theme.dp(6), box.top + Theme.dp(6), box.left + Theme.dp(6) + s, box.top + Theme.dp(6) + s)
            c.drawOval(star, Theme.fill(Theme.withAlpha(0xFF000000.toInt(), 0.45f)))
            Glyphs.draw(c, Glyphs.STAR, star.centerX(), star.centerY(), Theme.dp(18), if (old == homeOld) p.accent else 0xCCFFFFFF.toInt())
            if (order.size > 1) {
                val bin = RectF(box.right - Theme.dp(6) - s, box.top + Theme.dp(6), box.right - Theme.dp(6), box.top + Theme.dp(6) + s)
                c.drawOval(bin, Theme.fill(Theme.withAlpha(0xFF000000.toInt(), 0.45f)))
                Glyphs.draw(c, Glyphs.TRASH, bin.centerX(), bin.centerY(), Theme.dp(18), 0xCCFFFFFF.toInt())
            }
            c.drawText("Page ${pos + 1}" + if (old == homeOld) " · Home" else "", r.left + Theme.dp(4), box.bottom + Theme.dp(22), label)
            val n = counts.getOrElse(old) { 0 }
            val t = if (n == 0) "Empty" else "$n item" + if (n > 1) "s" else ""
            c.drawText(t, r.right - small.measureText(t) - Theme.dp(4), box.bottom + Theme.dp(22), small)
        }

        private fun hit(pos: Int, x: Float, y: Float): String {
            val r = rect(pos); val s = Theme.dp(40)
            if (x < r.left + s + Theme.dp(6) && y < r.top + s + Theme.dp(6)) return "star"
            if (order.size > 1 && x > r.right - s - Theme.dp(6) && y < r.top + s + Theme.dp(6)) return "bin"
            return "card"
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; downAt = System.currentTimeMillis(); moved = false
                    pressed = order.indices.firstOrNull { rect(it).contains(e.x, e.y) } ?: -1
                    if (pressed >= 0) { val r = rect(pressed); grabX = e.x - r.left; grabY = e.y - r.top; dragX = e.x; dragY = e.y; postDelayed(longPress, 260) }
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) > Theme.dp(8)) {
                        if (!moved && dragging < 0 && pressed >= 0 && System.currentTimeMillis() - downAt > 120) { dragging = pressed; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS) }
                        moved = true; removeCallbacks(longPress)
                    }
                    if (dragging >= 0) {
                        dragX = e.x; dragY = e.y
                        // Edge scroll while dragging.
                        if (e.y > height - Theme.dp(48)) scrollY0 = (scrollY0 + Theme.dp(12)).coerceAtMost(maxScroll)
                        if (e.y < Theme.dp(48)) scrollY0 = (scrollY0 - Theme.dp(12)).coerceAtLeast(0f)
                        val to = posAt(e.x, e.y)
                        if (to != dragging) { order.add(to, order.removeAt(dragging)); dragging = to; performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK); updateSub() }
                        invalidate()
                    } else if (moved) { scrollY0 = (scrollY0 - (e.y - dragY)).coerceIn(0f, maxScroll); dragY = e.y; invalidate() }
                }
                MotionEvent.ACTION_UP -> {
                    removeCallbacks(longPress)
                    if (dragging >= 0) { dragging = -1; invalidate() }
                    else if (!moved && pressed >= 0) when (hit(pressed, e.x, e.y)) {
                        "star" -> { homeOld = order[pressed]; performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); updateSub(); invalidate() }
                        "bin" -> {
                            val old = order[pressed]
                            me.khanamir.lifeos.ui.Sheet(this@PagesOverview).title("Remove page ${pressed + 1}?", counts.getOrElse(old) { 0 }.let { if (it == 0) "It's empty." else "Its $it item${if (it > 1) "s" else ""} are removed from home (apps stay installed)." })
                                .button("Keep") { me.khanamir.lifeos.ui.Sheet.back(this@PagesOverview) }
                                .button("Remove", primary = true) {
                                    me.khanamir.lifeos.ui.Sheet.back(this@PagesOverview)
                                    order.remove(old); if (homeOld == old) homeOld = order.first(); updateSub(); onSizeChanged(width, height, width, height); invalidate()
                                }.show()
                        }
                        else -> { apply(); onOpen(order.indexOf(order[pressed])) }
                    }
                    pressed = -1
                }
                MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); dragging = -1; pressed = -1; invalidate() }
            }
            return true
        }
    }
}
