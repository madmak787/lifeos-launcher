package me.khanamir.lifeos.planner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import me.khanamir.lifeos.data.Prefs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.Sheet
import me.khanamir.lifeos.ui.Snack
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Planner: your day and year on one scrolling page, in the colours of your theme.
 * Today's score ring, Top 3 (the same list as the Today widget), habits with a week of ticks and streaks, a glass
 * that fills as you drink, how you feel, a tree that grows with your consistency, a savings goal, the book you're
 * reading and your shelf, one line a day, your goals, and the year in dots. Everything stays on the phone.
 * Tap to tick or add; long-press a row to rename or remove it.
 */
class PlannerPage(ctx: Context) : FrameLayout(ctx) {
    private val prefs = Prefs.get(ctx)
    private fun st() = PlannerStore(prefs)
    private val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(16), Theme.dpi(92), Theme.dpi(16), Theme.dpi(40)) }
    private val cards = ArrayList<Card>()
    /** True while the page is on screen: the glass and the tree only move then. */
    var shown = false
        set(v) { field = v; if (v) refresh() }

    init {
        // Velocity tilt: while you fling the page, the cards lean back a little with the speed, then settle.
        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(col) }
        var lastY = 0; var lastT = 0L
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            val now = android.os.SystemClock.uptimeMillis(); val dt = (now - lastT).coerceAtLeast(1)
            val v = (y - lastY).toFloat() / dt; lastY = y; lastT = now
            val tilt = (v * 2.2f).coerceIn(-7f, 7f)
            cards.forEach { c -> c.rotationX = tilt; c.animate().rotationX(0f).setDuration(320).setInterpolator(Theme.EASE).start() }
        }
        addView(scroll, LayoutParams(-1, -1))
        listOf(SceneCard(), TilesCard(), LevelCard(), TodayCard(), TopCard(), HabitsCard(), MonthCard(), WaterMoodCard(), MindCard(), SleepCard(), ReelsCard(), TreeCard(), BalanceCard(), VisionCard(), WalletCard(), MoneyCard(), ReadingCard(), LineCard(), GoalsCard(), YearCard()).forEach { c ->
            c.cameraDistance = Theme.dp(1200) * 8
            cards += c
            col.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(12) })
        }
    }

    fun refresh() { cards.forEach { it.reload(); it.requestLayout(); it.invalidate() }; checkLevel() }

    /** Celebrate a new level once (the first time the Planner opens it just remembers where you are). */
    private fun checkLevel() {
        val s = st(); val l = s.level()
        if (s.seenLevel == 0) { s.seenLevel = l; return }
        if (l > s.seenLevel) { s.seenLevel = l; post { celebrate(l, s.levelName(l)) } }
    }
    private fun celebrate(level: Int, name: String) {
        val ov = Celebration(context, level, name) { v -> removeView(v) }
        addView(ov, LayoutParams(-1, -1))
        performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    /** Full-page "level up": confetti falls, a badge pops in, tap Lovely (or anywhere) to close. */
    private class Celebration(ctx: Context, val level: Int, val name: String, val close: (View) -> Unit) : View(ctx) {
        private val start = System.nanoTime(); private val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        private val btn = RectF()
        init { isClickable = true; setOnClickListener { animate().alpha(0f).setDuration(220).withEndAction { close(this) }.start() } }
        override fun onDraw(c: Canvas) {
            val t = (System.nanoTime() - start) / 1e9f; val P = Theme.p
            pt.color = Theme.withAlpha(P.bg, 0.86f * (t / 0.3f).coerceAtMost(1f)); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), pt)
            val cols = intArrayOf(P.accent, 0xFFFFC94D.toInt(), 0xFFF06A8B.toInt(), 0xFF6FC3F2.toInt(), 0xFF7CC96B.toInt())
            for (k in 0 until 90) {
                val r1 = ((k * 7919) % 1000) / 1000f; val r2 = ((k * 104729) % 1000) / 1000f
                val y = (t * (180 + r2 * 220) + r1 * -height) ; if (y < -20 || y > height) continue
                val x = r1 * width + sin(t * 3 + k) * 18
                c.save(); c.translate(x, y); c.rotate(t * 200 * (if (k % 2 == 0) 1 else -1) + k * 30)
                pt.color = cols[k % cols.size]; c.drawRect(-Theme.dp(3), -Theme.dp(5), Theme.dp(3), Theme.dp(5), pt); c.restore()
            }
            val pop = (t / 0.45f).coerceAtMost(1f); val sc = if (pop < 1f) 0.6f + 0.5f * pop - 0.1f * pop * pop else 1f
            val cx = width / 2f; val cy = height * 0.42f
            c.save(); c.scale(sc, sc, cx, cy)
            pt.color = P.accent; c.drawRoundRect(cx - Theme.dp(44), cy - Theme.dp(44), cx + Theme.dp(44), cy + Theme.dp(44), Theme.r(26f), Theme.r(26f), pt)
            c.drawText("$level", cx, cy + Theme.dp(14), Theme.text(P.onAccent, 40f, Type.semibold).apply { textAlign = Paint.Align.CENTER })
            c.restore()
            c.drawText("Level up", cx, cy + Theme.dp(80), Theme.text(P.text2, 14f).apply { textAlign = Paint.Align.CENTER })
            c.drawText(name, cx, cy + Theme.dp(116), Theme.text(P.text1, 32f, Type.display).apply { textAlign = Paint.Align.CENTER })
            c.drawText("You reached level $level", cx, cy + Theme.dp(142), Theme.text(P.text3, 13f).apply { textAlign = Paint.Align.CENTER })
            btn.set(cx - Theme.dp(64), cy + Theme.dp(168), cx + Theme.dp(64), cy + Theme.dp(212))
            pt.color = P.accent; c.drawRoundRect(btn, btn.height() / 2, btn.height() / 2, pt)
            c.drawText("Lovely", cx, btn.centerY() + Theme.dp(5), Theme.text(P.onAccent, 15f, Type.medium).apply { textAlign = Paint.Align.CENTER })
            if (t < 6f) postInvalidateOnAnimation()
        }
    }

    // ---- Shared drawing ----
    private fun cut(s: String, pt: Paint, w: Float): String { if (pt.measureText(s) <= w) return s; val n = pt.breakText(s, true, (w - pt.measureText("…")).coerceAtLeast(0f), null); return s.take(n.coerceAtLeast(1)) + "…" }
    private val P get() = Theme.p
    private fun txt(c: Int, sp: Float, face: android.graphics.Typeface = Type.regular) = Theme.text(c, sp, face)

    /** One card: a rounded panel in the theme's surface colour, drawn by hand so it can animate cheaply. */
    abstract inner class Card : View(context) {
        open val hDp = 120f
        protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        protected val rect = RectF()
        protected var downX = 0f; protected var downY = 0f
        private var longFired = false
        private val longPress = Runnable { longFired = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); long(downX, downY) }
        open fun reload() {}
        abstract fun body(c: Canvas)
        open fun tap(x: Float, y: Float) {}
        open fun long(x: Float, y: Float) {}
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), Theme.dpi(hDp))
        override fun onDraw(c: Canvas) {
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            // The theme's panel style (soft, glass, paper or flat), same as every other card.
            me.khanamir.lifeos.theme.Skin.drawPanel(c, rect, 20f)
            body(c)
        }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; longFired = false; postDelayed(longPress, 520); animate().scaleX(0.985f).scaleY(0.985f).setDuration(90).start() }
                MotionEvent.ACTION_MOVE -> if (Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) > Theme.dp(10)) { removeCallbacks(longPress); release() }
                MotionEvent.ACTION_UP -> { removeCallbacks(longPress); release(); if (!longFired && Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) <= Theme.dp(10)) { tap(e.x, e.y); performClick() } }
                MotionEvent.ACTION_CANCEL -> { removeCallbacks(longPress); release() }
            }
            return true
        }
        override fun performClick(): Boolean { super.performClick(); return true }
        private fun release() = animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(Theme.EASE).start()
        protected fun title(c: Canvas, t: String, sub: String? = null) {
            c.drawText(t, Theme.dp(18), Theme.dp(30), txt(P.text1, 15f, Type.semibold))
            if (sub != null) { val tp = txt(P.text3, 12f); c.drawText(sub, width - Theme.dp(18) - tp.measureText(sub), Theme.dp(30), tp) }
        }
        protected fun bar(c: Canvas, l: Float, t: Float, r: Float, frac: Float, h: Float = Theme.dp(6)) {
            fill.color = P.surface3; c.drawRoundRect(l, t, r, t + h, h / 2, h / 2, fill)
            fill.color = P.accent; c.drawRoundRect(l, t, l + (r - l) * frac.coerceIn(0f, 1f), t + h, h / 2, h / 2, fill)
        }
        protected fun sheet() = Sheet(this@PlannerPage)
        protected fun changed() { refresh() }
    }

    // ---- The living view: a scene that fills up as you finish things today ----
    inner class SceneCard : Card() {
        override val hDp = 300f
        private var view = 0; private var done = 0; private var total = 0
        private val clip = Path(); private val start = System.nanoTime()
        override fun body(c: Canvas) {}
        override fun reload() {
            val s = st(); view = s.view
            val hb = s.habits(); val t3 = s.top3()
            done = hb.count { s.iso in it.done } + t3.count { it.done } + (if (s.water >= s.waterGoal) 1 else 0) + (if (s.line.isNotBlank()) 1 else 0)
            total = hb.size + t3.size + 2
        }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val r = Theme.r(24f)
            clip.reset(); clip.addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW)
            c.save(); c.clipPath(clip)
            val t = (System.nanoTime() - start) / 1e9f
            val now = LocalTime.now(); val hour = now.hour + now.minute / 60f
            SceneArt.draw(c, w, h - Theme.dp(58), view, t, done, hour)
            // Greeting over the sky
            val hi = when { now.hour < 5 -> "Good night"; now.hour < 12 -> "Good morning"; now.hour < 17 -> "Good afternoon"; else -> "Good evening" }
            val name = prefs.userName.trim().split(" ").firstOrNull().orEmpty()
            val dark = view in 1..4 || now.hour < 6 || now.hour >= 20
            val ink = if (dark) 0xFFFFFFFF.toInt() else 0xFF1E2A33.toInt()
            c.drawText(if (name.isNotBlank()) "$hi," else hi, Theme.dp(18), Theme.dp(40), txt(ink, 22f, Type.display))
            if (name.isNotBlank()) c.drawText(name, Theme.dp(18), Theme.dp(68), txt(ink, 22f, Type.display))
            // "N of M done" pill with a little ring
            val pillT = "$done of $total done"; val tp = txt(ink, 12f, Type.medium); val pw = tp.measureText(pillT) + Theme.dp(40)
            fill.color = if (dark) 0x33FFFFFF else 0x66FFFFFF; c.drawRoundRect(w - pw - Theme.dp(14), Theme.dp(18), w - Theme.dp(14), Theme.dp(46), Theme.dp(14), Theme.dp(14), fill)
            val rc = w - pw - Theme.dp(14) + Theme.dp(16); val ring = Theme.stroke(Theme.withAlpha(ink, 0.3f), 2.2f)
            c.drawCircle(rc, Theme.dp(32), Theme.dp(6), ring); ring.color = ink
            c.drawArc(rc - Theme.dp(6), Theme.dp(26), rc + Theme.dp(6), Theme.dp(38), -90f, 360f * done / total.coerceAtLeast(1), false, ring)
            c.drawText(pillT, rc + Theme.dp(12), Theme.dp(36), tp)
            // Bottom bar: what's growing, and the five views to pick from
            val by = h - Theme.dp(58)
            fill.color = Theme.withAlpha(P.surface, 0.96f); c.drawRect(0f, by, w, h, fill)
            val grow = when (view) { 1 -> "lilies"; 2 -> "stars"; 3 -> "corals"; 4 -> "lights on"; else -> "in bloom" }
            c.drawText("$done $grow", Theme.dp(18), by + Theme.dp(26), txt(P.text1, 14f, Type.semibold))
            c.drawText(SceneArt.NAMES[view], Theme.dp(18), by + Theme.dp(44), txt(P.text3, 11f))
            for (i in 0..4) { val cx = viewX(i); val cy = by + Theme.dp(29)
                fill.color = if (i == view) P.accent else P.surface3; c.drawCircle(cx, cy, Theme.dp(15), fill)
                drawViewIcon(c, i, cx, cy, if (i == view) P.onAccent else P.text2) }
            c.restore()
            if (shown) postInvalidateDelayed(33)
        }
        private fun viewX(i: Int) = width - Theme.dp(18) - Theme.dp(15) - (4 - i) * Theme.dp(38)
        private fun drawViewIcon(c: Canvas, i: Int, x: Float, y: Float, col: Int) {
            val pp = Theme.stroke(col, 1.6f); val f = Theme.fill(col); val u = Theme.dp(1)
            when (i) {
                0 -> { c.drawLine(x, y + 6 * u, x, y - 1 * u, pp); for (q in 0 until 5) { val a = q * 2 * PI / 5; c.drawCircle(x + (cos(a) * 3.5 * u).toFloat(), y - 4 * u + (sin(a) * 3.5 * u).toFloat(), 1.8f * u, f) } }
                1 -> { c.drawOval(x - 7 * u, y - 3 * u, x + 5 * u, y + 3 * u, f); val pth = Path().apply { moveTo(x + 4 * u, y); lineTo(x + 8 * u, y - 4 * u); lineTo(x + 8 * u, y + 4 * u); close() }; c.drawPath(pth, f) }
                2 -> { c.drawCircle(x - 3 * u, y - 2 * u, 1.6f * u, f); c.drawCircle(x + 4 * u, y - 4 * u, 1.6f * u, f); c.drawCircle(x + 2 * u, y + 4 * u, 1.6f * u, f); c.drawLine(x - 3 * u, y - 2 * u, x + 4 * u, y - 4 * u, pp); c.drawLine(x + 4 * u, y - 4 * u, x + 2 * u, y + 4 * u, pp) }
                3 -> { c.drawLine(x, y + 6 * u, x, y - 5 * u, pp); c.drawLine(x, y, x - 4 * u, y - 4 * u, pp); c.drawLine(x, y + 2 * u, x + 4 * u, y - 3 * u, pp) }
                else -> { val pth = Path().apply { moveTo(x - 6 * u, y + 5 * u); lineTo(x - 6 * u, y - 1 * u); lineTo(x, y - 6 * u); lineTo(x + 6 * u, y - 1 * u); lineTo(x + 6 * u, y + 5 * u); close() }; c.drawPath(pth, pp); c.drawRect(x - 1.5f * u, y + 1 * u, x + 1.5f * u, y + 5 * u, f) }
            }
        }
        override fun tap(x: Float, y: Float) {
            if (y > height - Theme.dp(58)) { val i = (0..4).minByOrNull { Math.abs(viewX(it) - x) } ?: return
                if (Math.abs(viewX(i) - x) < Theme.dp(20)) { st().view = i; view = i; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); invalidate() }; return }
            Snack.show(this@PlannerPage, "Each thing you finish today adds to your ${SceneArt.NAMES[view].lowercase()}")
        }
        override fun long(x: Float, y: Float) {
            val sh = sheet().title("Your view", "Pick the scene at the top of your Planner")
            SceneArt.NAMES.forEachIndexed { i, n -> sh.item(n, checked = i == view) { st().view = i; changed() } }
            sh.show()
        }
    }

    // ---- Today's list as tiles: All / To do / Done, tap a tile to finish it ----
    inner class TilesCard : Card() {
        private var tab = 0
        private var items = listOf<Triple<String, Boolean, Int>>()   // name, done, streak
        private val tiles = ArrayList<RectF>(); private var pop = -1; private var popAt = 0L
        override val hDp get() = 70f + 92f * ((shownItems().size + 1 + 1) / 2) + 6f
        override fun reload() { val s = st(); items = s.habits().map { Triple(it.name, s.iso in it.done, s.streak(it)) } }
        private fun shownItems() = items.withIndex().filter { when (tab) { 1 -> !it.value.second; 2 -> it.value.second; else -> true } }
        override fun body(c: Canvas) {
            val tabs = listOf("All ${items.size}", "To do ${items.count { !it.second }}", "Done ${items.count { it.second }}")
            var x = Theme.dp(18)
            tabs.forEachIndexed { i, l -> val tp = txt(if (i == tab) P.onAccent else P.text1, 13f, Type.medium); val w = tp.measureText(l) + Theme.dp(28)
                fill.color = if (i == tab) P.accent else P.surface2; c.drawRoundRect(x, Theme.dp(18), x + w, Theme.dp(50), Theme.dp(16), Theme.dp(16), fill)
                c.drawText(l, x + Theme.dp(14), Theme.dp(39), tp); x += w + Theme.dp(8) }
            tiles.clear()
            val gap = Theme.dp(10); val tw = (width - Theme.dp(36) - gap) / 2f; val th = Theme.dp(82)
            val tint = intArrayOf(0xFFF6D7C3.toInt(), 0xFFD8E8C8.toInt(), 0xFFE3D6F2.toInt(), 0xFFF7E3B5.toInt(), 0xFFCFE4F2.toInt(), 0xFFF5D0D8.toInt())
            val list = shownItems()
            for ((k, iv) in list.withIndex()) {
                val (name, done, streak) = iv.value
                val l = Theme.dp(18) + (k % 2) * (tw + gap); val t = Theme.dp(64) + (k / 2) * (th + gap)
                val r = RectF(l, t, l + tw, t + th); tiles += r
                val base = tint[iv.index % tint.size]; fill.color = if (P.dark) Theme.withAlpha(base, 0.22f) else base
                val sc = if (pop == iv.index) { val e = ((System.nanoTime() - popAt) / 1e9f / 0.35f).coerceIn(0f, 1f); if (e < 1f) postInvalidateOnAnimation(); 1f + 0.06f * sin(e * PI.toFloat()) } else 1f
                c.save(); c.scale(sc, sc, r.centerX(), r.centerY())
                c.drawRoundRect(r, Theme.r(18f), Theme.r(18f), fill)
                val ink = if (P.dark) P.text1 else 0xFF2A2A2A.toInt()
                val cx = l + Theme.dp(22); val cy = t + Theme.dp(22)
                if (done) { fill.color = P.accent; c.drawCircle(cx, cy, Theme.dp(11), fill)
                    val ck = Theme.stroke(P.onAccent, 2f); c.drawLine(cx - Theme.dp(5), cy, cx - Theme.dp(1.5f), cy + Theme.dp(4), ck); c.drawLine(cx - Theme.dp(1.5f), cy + Theme.dp(4), cx + Theme.dp(5.5f), cy - Theme.dp(4.5f), ck) }
                else c.drawCircle(cx, cy, Theme.dp(11), Theme.stroke(Theme.withAlpha(ink, 0.5f), 1.6f))
                if (streak > 0) { val st = "$streak d"; val sp = txt(Theme.withAlpha(ink, 0.7f), 11f, Type.medium); c.drawText(st, r.right - Theme.dp(12) - sp.measureText(st), cy + Theme.dp(4), sp) }
                val np = txt(ink, 14f, Type.medium); c.drawText(cut(name, np, tw - Theme.dp(24)), l + Theme.dp(12), r.bottom - Theme.dp(26), np)
                c.drawText(if (done) "Done" else "Not yet", l + Theme.dp(12), r.bottom - Theme.dp(10), txt(Theme.withAlpha(ink, 0.6f), 11f))
                // A small flower opens on finished tiles
                if (done) { val fx = r.right - Theme.dp(18); val fy = r.bottom - Theme.dp(20)
                    for (q in 0 until 5) { val a = q * 2 * PI / 5; fill.color = P.accent; c.drawCircle(fx + (cos(a) * Theme.dp(5)).toFloat(), fy + (sin(a) * Theme.dp(5)).toFloat(), Theme.dp(3.5f), fill) }
                    fill.color = 0xFFFFE9A8.toInt(); c.drawCircle(fx, fy, Theme.dp(2.6f), fill) }
                c.restore()
            }
            // Add tile
            val k = list.size; val l = Theme.dp(18) + (k % 2) * (tw + gap); val t = Theme.dp(64) + (k / 2) * (th + gap)
            val r = RectF(l, t, l + tw, t + th); tiles += r
            c.drawRoundRect(r, Theme.r(18f), Theme.r(18f), Theme.stroke(P.outlineStrong, 1.2f))
            c.drawText("+  New habit", r.centerX(), r.centerY() + Theme.dp(5), txt(P.text2, 14f, Type.medium).apply { textAlign = Paint.Align.CENTER })
        }
        override fun tap(x: Float, y: Float) {
            if (y < Theme.dp(56)) { val tp = txt(P.text1, 13f, Type.medium); var xx = Theme.dp(18)
                val tabs = listOf("All ${items.size}", "To do ${items.count { !it.second }}", "Done ${items.count { it.second }}")
                tabs.forEachIndexed { i, l -> val w = tp.measureText(l) + Theme.dp(28); if (x in xx..xx + w) { tab = i; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); requestLayout(); invalidate() }; xx += w + Theme.dp(8) }; return }
            val i = tiles.indexOfFirst { it.contains(x, y) }; if (i < 0) return
            val list = shownItems()
            if (i == list.size) { sheet().title("New habit", "Something small you want to do most days").input("Habit") { st().addHabit(it); changed() }.show(); return }
            val idx = list[i].index; st().toggleHabit(idx); pop = idx; popAt = System.nanoTime()
            performHapticFeedback(if (!list[i].value.second) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK); changed()
        }
        override fun long(x: Float, y: Float) {
            val i = tiles.indexOfFirst { it.contains(x, y) }; val list = shownItems(); if (i !in list.indices) return
            val idx = list[i].index
            sheet().title("Edit habit", "Clear the name to remove it").input("Habit", list[i].value.first) { st().renameHabit(idx, it); changed() }.show()
        }
    }

    // ---- Level: grows with everything you keep up ----
    inner class LevelCard : Card() {
        override val hDp = 96f
        private var xp = 0; private var lv = 1
        override fun reload() { val s = st(); xp = s.xp(); lv = s.level(xp) }
        override fun body(c: Canvas) {
            val s = st(); val a = s.need(lv); val b = s.need(lv + 1)
            fill.color = P.accent; c.drawRoundRect(Theme.dp(18), Theme.dp(18), Theme.dp(78), Theme.dp(78), Theme.r(16f), Theme.r(16f), fill)
            c.drawText("$lv", Theme.dp(48), Theme.dp(58), txt(P.onAccent, 24f, Type.semibold).apply { textAlign = Paint.Align.CENTER })
            c.drawText(s.levelName(lv), Theme.dp(92), Theme.dp(40), txt(P.text1, 17f, Type.display))
            c.drawText("${xp - a} / ${b - a} to level ${lv + 1}", Theme.dp(92), Theme.dp(60), txt(P.text3, 12f))
            bar(c, Theme.dp(92), Theme.dp(68), width - Theme.dp(18), (xp - a).toFloat() / (b - a))
        }
        override fun tap(x: Float, y: Float) = Snack.show(this@PlannerPage, "Habits 10 each, finished books 60, goal steps 6, journal lines 5, good things 4, sleep and mood 3")
    }

    // ---- How are you, really: energy and three good things ----
    inner class MindCard : Card() {
        override val hDp = 220f
        private var energy = -1; private var goods = listOf<String>(); private var dragging = false
        override fun reload() { val s = st(); energy = s.energy; goods = s.goods() }
        private val sl get() = Theme.dp(18); private val sr get() = width - Theme.dp(18); private val sy get() = Theme.dp(72)
        override fun body(c: Canvas) {
            title(c, "Energy", when { energy < 0 -> "Slide to set"; energy < 25 -> "Drained"; energy < 50 -> "Low"; energy < 75 -> "Steady"; else -> "Charged" })
            val v = (if (energy < 0) 50 else energy) / 100f
            fill.color = P.surface3; c.drawRoundRect(sl, sy - Theme.dp(4), sr, sy + Theme.dp(4), Theme.dp(4), Theme.dp(4), fill)
            fill.color = P.accent; c.drawRoundRect(sl, sy - Theme.dp(4), sl + (sr - sl) * v, sy + Theme.dp(4), Theme.dp(4), Theme.dp(4), fill)
            fill.color = 0xFFFFFFFF.toInt(); c.drawCircle(sl + (sr - sl) * v, sy, Theme.dp(if (dragging) 13f else 11f), fill)
            c.drawCircle(sl + (sr - sl) * v, sy, Theme.dp(if (dragging) 13f else 11f), Theme.stroke(P.accent, 2f))
            c.drawText("Three good things", Theme.dp(18), Theme.dp(112), txt(P.text1, 15f, Type.semibold))
            for (i in 0..2) { val y = Theme.dp(140f + 26f * i); val g = goods.getOrNull(i)
                c.drawText("${i + 1}", Theme.dp(22), y, txt(P.accent, 13f, Type.semibold))
                c.drawText(cut(g ?: "Tap to add", txt(P.text1, 14f), width - Theme.dp(60)), Theme.dp(42), y, txt(if (g == null) P.text3 else P.text1, 14f)) }
        }
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            val near = Math.abs(e.y - sy) < Theme.dp(24)
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && near) { dragging = true; parent?.requestDisallowInterceptTouchEvent(true) }
            if (dragging) {
                energy = (((e.x - sl) / (sr - sl)).coerceIn(0f, 1f) * 100).toInt(); invalidate()
                if (e.actionMasked == android.view.MotionEvent.ACTION_UP || e.actionMasked == android.view.MotionEvent.ACTION_CANCEL) { dragging = false; st().energy = energy; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); changed() }
                return true
            }
            return super.onTouchEvent(e)
        }
        override fun tap(x: Float, y: Float) {
            if (y < Theme.dp(120)) return
            val i = ((y - Theme.dp(122)) / Theme.dp(26)).toInt().coerceIn(0, 2)
            sheet().title("A good thing today", "Small counts: a warm chai, a kind word").input("Good thing", goods.getOrNull(i) ?: "") { t ->
                val l = goods.toMutableList(); if (i < l.size) { if (t.isBlank()) l.removeAt(i) else l[i] = t.trim() } else if (t.isNotBlank()) l += t.trim(); st().setGoods(l); changed() }.show()
        }
    }

    // ---- Sleep: drag the moon along the arc to set last night's hours ----
    inner class SleepCard : Card() {
        override val hDp = 250f
        private var hours = -1f; private var goal = 8f; private var week = listOf<Float>(); private var dragging = false
        override fun reload() { val s = st(); hours = s.sleep; goal = s.sleepGoal; week = s.sleeps(7) }
        private val cx get() = width / 2f; private val cy get() = Theme.dp(150); private val rad get() = minOf(width / 2f - Theme.dp(50), Theme.dp(92))
        override fun body(c: Canvas) {
            val v = if (hours < 0) 7f else hours
            title(c, "Sleep", if (hours < 0) "Drag the moon" else if (hours >= goal) "Goal met" else "${fmtH(goal - hours)} short of ${fmtH(goal)}")
            val arc = Theme.stroke(P.surface3, 8f).apply { strokeCap = Paint.Cap.ROUND }
            c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 180f, 180f, false, arc)
            arc.color = P.accent; c.drawArc(cx - rad, cy - rad, cx + rad, cy + rad, 180f, 180f * (v / 12f), false, arc)
            // goal tick
            val ga = PI * (1 - goal / 12f); fill.color = P.text3; c.drawCircle(cx + (cos(ga) * rad).toFloat(), cy - (sin(ga) * rad).toFloat(), Theme.dp(3), fill)
            val a = PI * (1 - v / 12f); val mx = cx + (cos(a) * rad).toFloat(); val my = cy - (sin(a) * rad).toFloat()
            fill.color = 0x33FFFFFF; c.drawCircle(mx, my, Theme.dp(if (dragging) 22f else 18f), fill)
            fill.color = 0xFFF3F0E0.toInt(); c.drawCircle(mx, my, Theme.dp(13), fill)
            fill.color = Theme.withAlpha(P.surface, 1f); c.drawCircle(mx + Theme.dp(5), my - Theme.dp(4), Theme.dp(11), fill)
            c.drawText(fmtH(v), cx, cy - Theme.dp(10), txt(P.text1, 34f, Type.display).apply { textAlign = Paint.Align.CENTER })
            c.drawText(if (hours < 0) "last night" else "drag the moon", cx, cy + Theme.dp(10), txt(P.text3, 11f).apply { textAlign = Paint.Align.CENTER })
            // The week as little capsules, filled by how close each night came to the goal
            val bw = (width - Theme.dp(36)) / 7f; val today = LocalDate.now()
            week.forEachIndexed { k, hv -> val x = Theme.dp(18) + bw * k + bw / 2; val top = height - Theme.dp(56); val bot = height - Theme.dp(26)
                fill.color = P.surface3; c.drawRoundRect(x - Theme.dp(8), top, x + Theme.dp(8), bot, Theme.dp(8), Theme.dp(8), fill)
                if (hv > 0) { val f = (hv / goal).coerceIn(0f, 1f); fill.color = if (k == 6) P.accent else Theme.withAlpha(P.accent, 0.55f); c.drawRoundRect(x - Theme.dp(8), bot - (bot - top) * f, x + Theme.dp(8), bot, Theme.dp(8), Theme.dp(8), fill) }
                c.drawText(today.minusDays((6 - k).toLong()).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), x, height - Theme.dp(10), txt(P.text3, 10f).apply { textAlign = Paint.Align.CENTER }) }
        }
        private fun fmtH(h: Float): String { val m = Math.round(h * 60); return if (m % 60 == 0) "${m / 60}h" else "${m / 60}h ${m % 60}m" }
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            val d = Math.hypot((e.x - cx).toDouble(), (e.y - cy).toDouble())
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && e.y < cy + Theme.dp(10) && Math.abs(d - rad) < Theme.dp(40)) { dragging = true; parent?.requestDisallowInterceptTouchEvent(true) }
            if (dragging) {
                var ang = Math.atan2((cy - e.y).toDouble(), (e.x - cx).toDouble()); if (ang < 0) ang = if (e.x < cx) PI else 0.0
                val nh = (Math.round((1 - ang / PI) * 12 * 4) / 4f).coerceIn(0f, 12f)
                if (nh != hours) { if (Math.round(nh * 4) % 4 == 0) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); hours = nh }
                invalidate()
                if (e.actionMasked == android.view.MotionEvent.ACTION_UP || e.actionMasked == android.view.MotionEvent.ACTION_CANCEL) { dragging = false; st().sleep = hours; changed() }
                return true
            }
            return super.onTouchEvent(e)
        }
        override fun long(x: Float, y: Float) { sheet().title("Sleep goal").input("Hours a night", fmtH(goal).replace("h", "").trim(), numeric = true) { it.toFloatOrNull()?.let { g -> st().sleepGoal = g; changed() } }.show() }
    }

    // ---- Reels: how many short videos you scrolled today, with the brain that tires ----
    inner class ReelsCard : Card() {
        override val hDp = 236f
        private var n = 0; private var week = listOf<Int>(); private var apps = listOf<Pair<String, Int>>(); private var on = false; private var has = true
        private val start = System.nanoTime()
        override fun reload() { n = me.khanamir.lifeos.reels.ReelStore.today(context); week = me.khanamir.lifeos.reels.ReelStore.days(context, 7); apps = me.khanamir.lifeos.reels.ReelStore.byApp(context); on = me.khanamir.lifeos.reels.ReelStore.enabled(context); has = me.khanamir.lifeos.reels.ReelStore.available(context) }
        override fun body(c: Canvas) {
            val lim = prefs.reelLimit; val t = (System.nanoTime() - start) / 1e9f
            title(c, "Reels today", if (on) me.khanamir.lifeos.reels.ReelStore.mood(n, lim) else if (has) "Tap to turn on" else "In the Messages build")
            me.khanamir.lifeos.reels.BrainArt.draw(c, Theme.dp(62), Theme.dp(100), Theme.dp(40), me.khanamir.lifeos.reels.ReelStore.tiredness(n, lim), t)
            c.drawText("$n", Theme.dp(122), Theme.dp(100), txt(if (n >= lim) P.danger else P.text1, 36f, Type.display).apply { fontFeatureSettings = "'tnum' 1" })
            c.drawText("of $lim a day", Theme.dp(124), Theme.dp(122), txt(P.text3, 12f))
            apps.take(3).forEachIndexed { i, (a, k) -> c.drawText("$a  $k", width - Theme.dp(18) - txt(P.text2, 12f).measureText("$a  $k"), Theme.dp(80f + 20f * i), txt(P.text2, 12f)) }
            val bw = (width - Theme.dp(36)) / 7f; val mx = (week.maxOrNull() ?: 0).coerceAtLeast(lim).toFloat(); val today = LocalDate.now()
            val top = Theme.dp(150); val bot = height - Theme.dp(26)
            val ly = bot - (bot - top) * (lim / mx); c.drawLine(Theme.dp(18), ly, width - Theme.dp(18), ly, Theme.stroke(Theme.withAlpha(P.danger, 0.5f), 1f))
            week.forEachIndexed { k, v -> val x = Theme.dp(18) + bw * k + bw * 0.25f; val hgt = ((bot - top) * (v / mx)).coerceAtLeast(Theme.dp(3))
                fill.color = if (v >= lim) P.danger else if (k == 6) P.accent else Theme.withAlpha(P.accent, 0.45f); c.drawRoundRect(x, bot - hgt, x + bw * 0.5f, bot, Theme.dp(3), Theme.dp(3), fill)
                c.drawText(today.minusDays((6 - k).toLong()).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), x + bw * 0.25f, height - Theme.dp(10), txt(P.text3, 10f).apply { textAlign = Paint.Align.CENTER }) }
            if (shown && n >= lim / 2) postInvalidateDelayed(120)
        }
        override fun tap(x: Float, y: Float) {
            val sh = sheet().title("Reel counter", "Counts the short videos you swipe in Instagram, YouTube Shorts, Facebook, Snapchat, Moj and Josh. It notices only scrolling, reads nothing on screen, and keeps the counts on this phone.")
            if (!has) sh.item("Not in this build", "Play Protect blocks browser installs of apps with an accessibility service, so the counter ships in LifeOS-Launcher-Messages.apk. Install that one with Play Protect scanning paused or over USB (adb install -r)") {}
            else if (!on) sh.button("Turn on in Accessibility", primary = true) {
                try { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                Snack.show(this@PlannerPage, "Open Installed apps → LIFE.OS Reel counter → On") }
            sh.item("Daily limit: ${prefs.reelLimit}", "The brain tires as you near it and the pill turns red past it") {
                val opts = listOf(30, 50, 75, 100, 150, 200, 300)
                val s2 = sheet().title("Daily limit"); opts.forEach { o -> s2.item("$o reels", checked = o == prefs.reelLimit) { prefs.reelLimit = o; changed() } }; s2.show() }
            sh.item("Floating counter: " + if (prefs.reelPill) "On" else "Off", "The small pill at the top while you scroll") { prefs.reelPill = !prefs.reelPill; changed() }
            sh.show()
        }
    }

    // ---- Today: greeting, date and the score ring ----
    inner class TodayCard : Card() {
        override val hDp = 150f
        private var score = 0; private var shownScore = 0f
        override fun reload() { score = st().score() }
        override fun body(c: Canvas) {
            val h = LocalTime.now().hour
            val hi = when { h < 5 -> "Good night"; h < 12 -> "Good morning"; h < 17 -> "Good afternoon"; else -> "Good evening" }
            val name = prefs.userName.trim().split(" ").firstOrNull().orEmpty()
            c.drawText(if (name.isNotBlank()) "$hi, $name" else hi, Theme.dp(18), Theme.dp(44), txt(P.text1, 22f, Type.semibold))
            val d = LocalDate.now()
            c.drawText(d.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())), Theme.dp(18), Theme.dp(68), txt(P.text2, 13f))
            val s = st(); val t = s.top3(); val hb = s.habits()
            c.drawText("Top 3: ${t.count { it.done }} of ${t.size}  ·  Habits: ${hb.count { s.iso in it.done }} of ${hb.size}", Theme.dp(18), Theme.dp(108), txt(P.text3, 12f))
            c.drawText("Water ${s.water}/${s.waterGoal}" + if (s.line.isNotBlank()) "  ·  Line written" else "", Theme.dp(18), Theme.dp(128), txt(P.text3, 12f))
            // Ring: counts up to today's score once, smoothly.
            if (shownScore < score) { shownScore = min(score.toFloat(), shownScore + 2.2f); postInvalidateOnAnimation() } else shownScore = score.toFloat()
            val r = Theme.dp(44); val cx = width - Theme.dp(18) - r; val cy = height / 2f
            val ring = Theme.stroke(P.surface3, 9f); c.drawCircle(cx, cy, r, ring)
            ring.color = P.accent; c.drawArc(cx - r, cy - r, cx + r, cy + r, -90f, 360f * shownScore / 100f, false, ring)
            val big = txt(P.text1, 26f, Type.semibold).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "'tnum' 1" }
            c.drawText("${shownScore.toInt()}", cx, cy + Theme.dp(9), big)
            c.drawText("today", cx, cy + Theme.dp(26), txt(P.text3, 10f).apply { textAlign = Paint.Align.CENTER })
        }
        override fun tap(x: Float, y: Float) {
            sheet().title("Today's score", "Top 3 done counts 40, habits 30, water 20 and a journal line 10. Parts you haven't set up don't count against you.")
                .input("Your first name (for the greeting)", prefs.userName) { prefs.userName = it.trim(); changed() }.show()
        }
    }

    // ---- Top 3 today ----
    inner class TopCard : Card() {
        private var items = listOf<PlannerStore.Task>()
        override val hDp get() = 52f + 44f * maxOf(1, items.size.coerceAtMost(5)) + 6f
        override fun reload() { items = st().top3() }
        private fun rowY(i: Int) = Theme.dp(52f + 44f * i)
        override fun body(c: Canvas) {
            title(c, "Top 3 today", if (items.isEmpty()) "Tap to add" else "${items.count { it.done }} of ${items.size}")
            if (items.isEmpty()) { c.drawText("What would make today a good day?", Theme.dp(18), rowY(0) + Theme.dp(26), txt(P.text3, 13f)); return }
            items.take(5).forEachIndexed { i, t ->
                val y = rowY(i) + Theme.dp(22); val cx = Theme.dp(30)
                if (t.done) { fill.color = P.accent; c.drawCircle(cx, y, Theme.dp(11), fill)
                    val ck = Theme.stroke(P.onAccent, 2.2f); val pth = Path().apply { moveTo(cx - Theme.dp(5), y); lineTo(cx - Theme.dp(1.5f), y + Theme.dp(4)); lineTo(cx + Theme.dp(5.5f), y - Theme.dp(4.5f)) }; c.drawPath(pth, ck)
                } else c.drawCircle(cx, y, Theme.dp(11), Theme.stroke(P.outlineStrong, 1.6f))
                val tp = txt(if (t.done) P.text3 else P.text1, 14f).apply { isStrikeThruText = t.done }
                c.drawText(cut(t.text, tp, width - Theme.dp(70)), Theme.dp(52), y + Theme.dp(5), tp)
            }
        }
        override fun tap(x: Float, y: Float) {
            val i = ((y - Theme.dp(52)) / Theme.dp(44)).toInt()
            if (items.isEmpty() || i !in items.indices || y < Theme.dp(52)) { add(); return }
            val l = items.toMutableList(); l[i] = PlannerStore.Task(l[i].text, !l[i].done); st().setTop3(l)
            performHapticFeedback(if (l[i].done) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK); changed()
        }
        override fun long(x: Float, y: Float) {
            val i = ((y - Theme.dp(52)) / Theme.dp(44)).toInt(); if (i !in items.indices) { add(); return }
            sheet().title("Edit task", "Clear the text to remove it").input("Task", items[i].text) { t ->
                val l = items.toMutableList(); if (t.isBlank()) l.removeAt(i) else l[i] = PlannerStore.Task(t.trim(), l[i].done); st().setTop3(l); changed() }.show()
        }
        private fun add() { sheet().title("Add to Top 3", "Also shows in the Today widget").input("Task") { t -> if (t.isNotBlank()) { st().setTop3(items + PlannerStore.Task(t.trim(), false)); changed() } }.show() }
    }

    // ---- Habits: a week of ticks and the streak ----
    inner class HabitsCard : Card() {
        private var hs = listOf<PlannerStore.Habit>(); private var streaks = listOf<Int>()
        override val hDp get() = 70f + 46f * hs.size + 44f
        override fun reload() { val s = st(); hs = s.habits(); streaks = hs.map { s.streak(it) } }
        private fun dayX(k: Int) = width - Theme.dp(18) - Theme.dp(15) - (6 - k) * Theme.dp(30)
        override fun body(c: Canvas) {
            title(c, "Habits")
            val today = LocalDate.now()
            val lab = txt(P.text3, 10f).apply { textAlign = Paint.Align.CENTER }
            for (k in 0..6) c.drawText(today.minusDays((6 - k).toLong()).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), dayX(k), Theme.dp(54), lab)
            hs.forEachIndexed { i, h ->
                val y = Theme.dp(70f + 46f * i) + Theme.dp(20)
                val tp = txt(P.text1, 14f)
                c.drawText(cut(h.name, tp, dayX(0) - Theme.dp(52)), Theme.dp(18), y + Theme.dp(1), tp)
                if (streaks[i] > 0) c.drawText("${streaks[i]} day" + (if (streaks[i] == 1) "" else "s") + " in a row", Theme.dp(18), y + Theme.dp(17), txt(P.accent, 11f))
                for (k in 0..6) {
                    val d = today.minusDays((6 - k).toLong()).toString(); val on = d in h.done; val x = dayX(k)
                    if (on) { fill.color = P.accent; c.drawCircle(x, y, Theme.dp(10), fill) }
                    else { fill.color = P.surface3; c.drawCircle(x, y, Theme.dp(10), fill) }
                    if (k == 6) c.drawCircle(x, y, Theme.dp(12.5f), Theme.stroke(Theme.withAlpha(P.accent, 0.5f), 1.2f))
                }
            }
            c.drawText("+ Add a habit", Theme.dp(18), height - Theme.dp(18), txt(P.accent, 13f, Type.medium))
        }
        private fun rowAt(y: Float) = ((y - Theme.dp(70)) / Theme.dp(46)).toInt().takeIf { y >= Theme.dp(70) && it in hs.indices }
        override fun tap(x: Float, y: Float) {
            if (y > height - Theme.dp(44)) { addHabit(); return }
            val i = rowAt(y) ?: return
            // Tap a day to tick it (or untick); tapping the name ticks today.
            val k = (0..6).minByOrNull { Math.abs(dayX(it) - x) } ?: 6
            val day = if (x > dayX(0) - Theme.dp(16)) LocalDate.now().minusDays((6 - k).toLong()).toString() else st().iso
            st().toggleHabit(i, day); performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); changed()
        }
        override fun long(x: Float, y: Float) {
            val i = rowAt(y) ?: run { addHabit(); return }
            sheet().title("Edit habit", "Clear the name to remove it (its ticks go too)").input("Habit", hs[i].name) { st().renameHabit(i, it); changed() }.show()
        }
        private fun addHabit() = sheet().title("New habit", "Something small you want to do most days").input("Habit") { st().addHabit(it); changed() }.show()
    }

    // ---- Water glass (fills with a gentle wave) and mood ----
    inner class WaterMoodCard : Card() {
        override val hDp = 196f
        private var cups = 0; private var goal = 8; private var mood = -1
        private var level = 0f; private var phase = 0f; private var lastT = 0L
        private val moods = arrayOf("Low", "Meh", "Okay", "Good", "Great")
        override fun reload() { val s = st(); cups = s.water; goal = s.waterGoal; mood = s.mood }
        private val split get() = width * 0.42f
        override fun body(c: Canvas) {
            c.drawText("Water", Theme.dp(18), Theme.dp(30), txt(P.text1, 15f, Type.semibold))
            c.drawText("$cups of $goal glasses · tap to pour", Theme.dp(18), Theme.dp(48), txt(P.text3, 12f))
            // Glass: a tapered cup; water eases to its level and its surface sways while the page is on screen.
            val now = System.nanoTime(); val dt = if (lastT == 0L) 0.016f else ((now - lastT) / 1e9f).coerceIn(0f, 0.05f); lastT = now
            val target = (cups.toFloat() / goal).coerceIn(0f, 1f)
            level += (target - level) * (1 - Math.exp(-dt * 6.0).toFloat()); phase += dt * 2.4f
            val gl = Theme.dp(34); val gr = split - Theme.dp(34); val gt = Theme.dp(62); val gb = height - Theme.dp(20); val taper = Theme.dp(10)
            val cup = Path().apply { moveTo(gl, gt); lineTo(gr, gt); lineTo(gr - taper, gb); lineTo(gl + taper, gb); close() }
            c.save(); c.clipPath(cup)
            fill.color = Theme.withAlpha(P.accent, 0.10f); c.drawRect(gl, gt, gr, gb, fill)
            val wy = gb - (gb - gt) * level
            if (level > 0.003f) {
                val w = Path(); w.moveTo(gl, gb); w.lineTo(gl, wy)
                var x = gl; while (x <= gr) { w.lineTo(x, wy + sin((x / Theme.dp(22)) + phase).toFloat() * Theme.dp(2.5f)); x += Theme.dp(4) }
                w.lineTo(gr, gb); w.close()
                fill.color = Theme.withAlpha(P.accent, 0.75f); c.drawPath(w, fill)
                // Ice cubes bobbing at the surface, bubbles rising
                for (q in 0..2) { val ix = gl + (gr - gl) * (0.25f + 0.25f * q); val iy = wy + Theme.dp(4) + sin(phase * 0.8f + q) * Theme.dp(2)
                    c.save(); c.rotate(12f * (q - 1) + sin(phase + q) * 4, ix, iy)
                    fill.color = 0xB3FFFFFF.toInt(); c.drawRoundRect(ix - Theme.dp(8), iy - Theme.dp(8), ix + Theme.dp(8), iy + Theme.dp(8), Theme.dp(3), Theme.dp(3), fill)
                    fill.color = 0x66FFFFFF; c.drawRoundRect(ix - Theme.dp(6), iy - Theme.dp(6), ix - Theme.dp(1), iy - Theme.dp(2), Theme.dp(1), Theme.dp(1), fill); c.restore() }
                for (q in 0 until 6) { val bxp = gl + taper + (gr - gl - 2 * taper) * ((q * 0.37f) % 1f); val span = gb - wy; if (span > Theme.dp(10)) {
                    val byp = gb - ((phase * Theme.dp(14) + q * Theme.dp(23)) % span); c.drawCircle(bxp, byp, Theme.dp(1.6f), Theme.stroke(0x88FFFFFF.toInt(), 1f)) } }
            }
            c.restore()
            c.drawPath(cup, Theme.stroke(P.outlineStrong, 1.6f))
            if (shown && (Math.abs(target - level) > 0.002f || level > 0.003f)) postInvalidateDelayed(33)
            // Mood: five faces, the chosen one in the accent colour
            val mx = split + Theme.dp(8)
            c.drawText("How do you feel?", mx, Theme.dp(30), txt(P.text1, 15f, Type.semibold))
            val fw = (width - mx - Theme.dp(18)) / 5f
            for (i in 0..4) {
                val cx = mx + fw * i + fw / 2; val cy = Theme.dp(92); val r = min(fw * 0.40f, Theme.dp(17))
                fill.color = if (i == mood) P.accent else P.surface3; c.drawCircle(cx, cy, r, fill)
                val ink = if (i == mood) P.onAccent else P.text2
                fill.color = ink; c.drawCircle(cx - r * 0.33f, cy - r * 0.18f, r * 0.10f, fill); c.drawCircle(cx + r * 0.33f, cy - r * 0.18f, r * 0.10f, fill)
                val curve = (i - 2) * 0.16f * r
                val m = Path().apply { moveTo(cx - r * 0.38f, cy + r * 0.30f); quadTo(cx, cy + r * 0.30f + curve, cx + r * 0.38f, cy + r * 0.30f) }
                c.drawPath(m, Theme.stroke(ink, 1.6f))
                c.drawText(moods[i], cx, cy + r + Theme.dp(16), txt(if (i == mood) P.text1 else P.text3, 10f).apply { textAlign = Paint.Align.CENTER })
            }
            // Last 7 days of mood as small bars
            val past = st().moods(7); val bw = (width - mx - Theme.dp(18)) / 7f
            past.forEachIndexed { k, v -> val bx = mx + bw * k + bw * 0.2f; val bh = if (v < 0) Theme.dp(3) else Theme.dp(6) + v * Theme.dp(6)
                fill.color = if (v < 0) P.surface3 else Theme.withAlpha(P.accent, 0.35f + v * 0.15f); c.drawRoundRect(bx, height - Theme.dp(18) - bh, bx + bw * 0.6f, height - Theme.dp(18), Theme.dp(2), Theme.dp(2), fill) }
        }
        override fun tap(x: Float, y: Float) {
            if (x < split) { st().water = cups + 1; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); if (cups + 1 == goal) Snack.show(this@PlannerPage, "Water goal reached"); changed(); return }
            val mx = split + Theme.dp(8); val fw = (width - mx - Theme.dp(18)) / 5f
            val i = ((x - mx) / fw).toInt().coerceIn(0, 4)
            if (y < Theme.dp(140)) { st().mood = i; performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); changed() }
        }
        override fun long(x: Float, y: Float) {
            if (x >= split) return
            sheet().title("Water").item("Remove a glass") { st().water = cups - 1; changed() }
                .input("Daily goal (glasses)", goal.toString(), numeric = true) { it.toIntOrNull()?.let { g -> st().waterGoal = g; changed() } }.show()
        }
    }

    // ---- A tree that grows with your consistency ----
    inner class TreeCard : Card() {
        override val hDp = 220f
        private var grow = 0f; private var shownGrow = 0f; private var days = 0
        override fun reload() { val s = st(); grow = s.consistency(30); days = s.habits().maxOfOrNull { s.streak(it) } ?: 0 }
        override fun body(c: Canvas) {
            title(c, "Your tree", "${Math.round(grow * 100)}% of habits, last 30 days")
            if (shownGrow < grow) { shownGrow = min(grow, shownGrow + 0.02f); postInvalidateOnAnimation() } else shownGrow = grow
            val g = 0.18f + 0.82f * shownGrow
            val base = height - Theme.dp(22f); val cx = width / 2f
            fill.color = Theme.withAlpha(P.accent, 0.12f); c.drawOval(cx - Theme.dp(80), base - Theme.dp(8), cx + Theme.dp(80), base + Theme.dp(8), fill)
            val trunk = Theme.stroke(Theme.withAlpha(P.text2, 0.9f), 3f)
            branch(c, cx, base, -90.0, Theme.dp(56) * g, 0, (3 + (g * 4).toInt()).coerceAtMost(6), trunk, g)
        }
        /** Recursive branches; leaves appear at the tips once the tree is past its sapling stage. */
        private fun branch(c: Canvas, x: Float, y: Float, ang: Double, len: Float, depth: Int, max: Int, paint: Paint, g: Float) {
            val rad = ang * PI / 180; val x2 = x + (cos(rad) * len).toFloat(); val y2 = y + (sin(rad) * len).toFloat()
            paint.strokeWidth = Theme.dp((max - depth + 1) * 1.1f); c.drawLine(x, y, x2, y2, paint)
            if (depth >= max) {
                fill.color = Theme.withAlpha(P.accent, 0.55f + 0.4f * ((depth + x2.toInt()) % 3) / 3f)
                c.drawCircle(x2, y2, Theme.dp(4f + 4f * g), fill)
                return
            }
            val spread = 24.0 + depth * 3
            branch(c, x2, y2, ang - spread, len * 0.74f, depth + 1, max, paint, g)
            branch(c, x2, y2, ang + spread * 0.9, len * 0.70f, depth + 1, max, paint, g)
        }
        override fun tap(x: Float, y: Float) { Snack.show(this@PlannerPage, "It grows as you tick habits. Longest streak now: $days day" + if (days == 1) "" else "s") }
    }

    // ---- Wallet: a card-shaped panel with this month's spending against your budget ----
    inner class WalletCard : Card() {
        override val hDp = 330f
        private var spent = 0.0; private var budget = 1.0; private var days = listOf<Double>(); private var kinds = listOf<Pair<String, Double>>()
        override fun reload() { val s = st(); spent = s.monthSpent(); budget = s.budget; days = s.daily(7); kinds = s.topKinds(3) }
        private fun fmt(v: Double) = java.text.NumberFormat.getNumberInstance(Locale("en", "IN")).format(Math.round(v))
        override fun body(c: Canvas) {
            // The card: accent body with a deeper band, soft raised shadow, chip and contactless marks; no real bank or brand.
            val l = Theme.dp(18); val t = Theme.dp(18); val r = width - Theme.dp(18); val b = t + Theme.dp(170)
            fill.color = Theme.withAlpha(0xFF000000.toInt(), 0.18f); c.drawRoundRect(l + Theme.dp(2), t + Theme.dp(6), r + Theme.dp(2), b + Theme.dp(6), Theme.dp(20), Theme.dp(20), fill)
            fill.color = P.accent; c.drawRoundRect(l, t, r, b, Theme.dp(20), Theme.dp(20), fill)
            c.save(); c.clipRect(l, t, r, b)
            fill.color = Theme.withAlpha(0xFF000000.toInt(), 0.14f); c.drawCircle(r - Theme.dp(10), t + Theme.dp(10), Theme.dp(120), fill)
            fill.color = Theme.withAlpha(0xFFFFFFFF.toInt(), 0.10f); c.drawCircle(l + Theme.dp(30), b + Theme.dp(40), Theme.dp(110), fill)
            c.restore()
            val on = P.onAccent
            c.drawText("LIFE.OS Wallet", l + Theme.dp(18), t + Theme.dp(30), txt(on, 13f, Type.semibold))
            fill.color = Theme.withAlpha(on, 0.30f); c.drawRoundRect(l + Theme.dp(18), t + Theme.dp(44), l + Theme.dp(54), t + Theme.dp(70), Theme.dp(5), Theme.dp(5), fill)
            val wv = Theme.stroke(Theme.withAlpha(on, 0.8f), 1.6f)
            for (k in 0..2) { val rr = Theme.dp(6f + k * 5f); c.drawArc(r - Theme.dp(30) - rr, t + Theme.dp(26) - rr, r - Theme.dp(30) + rr, t + Theme.dp(26) + rr, -50f, 100f, false, wv) }
            c.drawText("Spent this month", l + Theme.dp(18), t + Theme.dp(98), txt(Theme.withAlpha(on, 0.8f), 12f))
            c.drawText("₹${fmt(spent)}", l + Theme.dp(18), t + Theme.dp(128), txt(on, 26f, Type.semibold).apply { fontFeatureSettings = "'tnum' 1" })
            val left = budget - spent
            val ls = if (left >= 0) "₹${fmt(left)} left of ₹${fmt(budget)}" else "₹${fmt(-left)} over ₹${fmt(budget)}"
            c.drawText(ls, l + Theme.dp(18), t + Theme.dp(152), txt(Theme.withAlpha(on, 0.85f), 12f))
            // Below the card: the last 7 days as bars, and the top kinds of spending
            val bt = b + Theme.dp(26); val bb = bt + Theme.dp(70); val bw = (r - l) / 7f; val mx = (days.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
            val today = LocalDate.now()
            days.forEachIndexed { k, v ->
                val h = ((v / mx) * (bb - bt - Theme.dp(14))).toFloat().coerceAtLeast(Theme.dp(3)); val x = l + bw * k + bw * 0.25f
                fill.color = if (k == 6) P.accent else Theme.withAlpha(P.accent, 0.35f); c.drawRoundRect(x, bb - Theme.dp(14) - h, x + bw * 0.5f, bb - Theme.dp(14), Theme.dp(3), Theme.dp(3), fill)
                c.drawText(today.minusDays((6 - k).toLong()).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()), x + bw * 0.25f, bb, txt(P.text3, 10f).apply { textAlign = Paint.Align.CENTER })
            }
            val kt = kinds.joinToString("   ") { "${it.first} ₹${fmt(it.second)}" }.ifBlank { "Tap to add what you spend" }
            c.drawText(cut(kt, txt(P.text2, 12f), r - l), l, height - Theme.dp(16), txt(P.text2, 12f))
        }
        override fun tap(x: Float, y: Float) {
            var amount = 0.0
            sheet().title("Add spending", "Kept on this phone only")
                .input("Amount (₹)", numeric = true) { a -> amount = a.toDoubleOrNull() ?: 0.0
                    if (amount > 0) { val sh = sheet().title("What was it for?")
                        listOf("Food", "Travel", "Shopping", "Bills", "Health", "Fun", "Family", "Other").forEach { k -> sh.item(k) { st().addSpend(amount, k); changed(); Snack.show(this@PlannerPage, "Added ₹${fmt(amount)} · $k", "Undo") { st().undoSpend(); changed() } } }
                        sh.show() } }
                .item("Monthly budget: ₹${fmt(budget)}") { sheet().title("Monthly budget").input("Budget (₹)", Math.round(budget).toString(), numeric = true) { v -> v.toDoubleOrNull()?.let { st().budget = it; changed() } }.show() }
                .show()
        }
    }

    // ---- Savings goal ----
    inner class MoneyCard : Card() {
        override val hDp = 112f
        private var label = ""; private var goal = 1.0; private var saved = 0.0
        override fun reload() { val s = st(); label = s.moneyLabel; goal = s.moneyGoal; saved = s.moneySaved }
        private fun fmt(v: Double) = java.text.NumberFormat.getNumberInstance(Locale("en", "IN")).format(Math.round(v))
        override fun body(c: Canvas) {
            title(c, label, "${Math.round(saved / goal * 100)}%")
            c.drawText("₹${fmt(saved)}", Theme.dp(18), Theme.dp(64), txt(P.text1, 22f, Type.semibold).apply { fontFeatureSettings = "'tnum' 1" })
            val of = "of ₹${fmt(goal)}"; val tp = txt(P.text3, 12f); c.drawText(of, width - Theme.dp(18) - tp.measureText(of), Theme.dp(64), tp)
            bar(c, Theme.dp(18), Theme.dp(80), width - Theme.dp(18), (saved / goal).toFloat(), Theme.dp(10))
        }
        override fun tap(x: Float, y: Float) {
            sheet().title(label, "Add what you put aside").input("Amount added (₹)", numeric = true) { it.toDoubleOrNull()?.let { a -> st().moneySaved = saved + a; changed() } }
                .item("Change the goal") { sheet().title("Savings goal")
                    .input("Name", label) { n -> if (n.isNotBlank()) { st().moneyLabel = n.trim(); changed() } }
                    .input("Goal amount (₹)", Math.round(goal).toString(), numeric = true) { v -> v.toDoubleOrNull()?.let { st().moneyGoal = it; changed() } }
                    .input("Saved so far (₹)", Math.round(saved).toString(), numeric = true) { v -> v.toDoubleOrNull()?.let { st().moneySaved = it; changed() } }.show() }.show()
        }
    }

    // ---- Reading: the current book and a shelf of finished ones ----
    inner class ReadingCard : Card() {
        override val hDp = 176f
        private var title = ""; private var page = 0; private var total = 300; private var shelf = listOf<String>()
        override fun reload() { val s = st(); title = s.bookTitle; page = s.bookPage; total = s.bookTotal; shelf = s.shelf() }
        override fun body(c: Canvas) {
            title(c, "Reading", if (shelf.isEmpty()) null else "${shelf.size} finished")
            if (title.isBlank()) c.drawText("Tap to add the book you're reading", Theme.dp(18), Theme.dp(60), txt(P.text3, 13f))
            else {
                val tp = txt(P.text1, 14f, Type.medium); c.drawText(cut(title, tp, width - Theme.dp(120)), Theme.dp(18), Theme.dp(58), tp)
                val pg = "$page / $total"; val pp = txt(P.text2, 12f).apply { fontFeatureSettings = "'tnum' 1" }; c.drawText(pg, width - Theme.dp(18) - pp.measureText(pg), Theme.dp(58), pp)
                bar(c, Theme.dp(18), Theme.dp(68), width - Theme.dp(18), page.toFloat() / total)
            }
            // Shelf: one spine per finished book, colours cycling through shades of the accent
            val sy = height - Theme.dp(18); fill.color = P.surface3; c.drawRect(Theme.dp(18), sy, width - Theme.dp(18), sy + Theme.dp(4), fill)
            var x = Theme.dp(20)
            shelf.takeLast(24).forEachIndexed { i, b ->
                val h = Theme.dp(46f + (b.hashCode() and 15)); val w = Theme.dp(12f + (b.length % 3) * 2)
                if (x + w > width - Theme.dp(20)) return@forEachIndexed
                fill.color = Theme.withAlpha(P.accent, 0.45f + (i % 4) * 0.15f); c.drawRoundRect(x, sy - h, x + w, sy, Theme.dp(2), Theme.dp(2), fill)
                x += w + Theme.dp(3)
            }
            if (shelf.isEmpty()) c.drawText("Finished books line up here", Theme.dp(18), sy - Theme.dp(12), txt(P.text3, 11f))
        }
        override fun tap(x: Float, y: Float) {
            val sh = sheet().title(if (title.isBlank()) "Book you're reading" else title)
            if (title.isNotBlank()) sh.item("+10 pages") { st().bookPage = page + 10; changed() }.item("+1 page") { st().bookPage = page + 1; changed() }
                .input("I'm on page", page.toString(), numeric = true) { it.toIntOrNull()?.let { p -> st().bookPage = p; if (p >= total) Snack.show(this@PlannerPage, "Last page! Long-press to put it on the shelf"); changed() } }
            sh.input("Title", title) { t -> st().bookTitle = t.trim(); changed() }
              .input("Pages in the book", total.toString(), numeric = true) { it.toIntOrNull()?.let { n -> st().bookTotal = n; changed() } }.show()
        }
        override fun long(x: Float, y: Float) {
            if (title.isBlank()) return
            sheet().title("Finished \"$title\"?").button("Put it on the shelf", primary = true) { st().finishBook(); changed(); Snack.show(this@PlannerPage, "On the shelf") }.show()
        }
    }

    // ---- One line a day ----
    inner class LineCard : Card() {
        private var line = ""; private var past = listOf<Pair<String, String>>()
        override val hDp get() = 92f + 22f * past.size
        override fun reload() { val s = st(); line = s.line; past = s.lines(3) }
        override fun body(c: Canvas) {
            title(c, "One line a day")
            val tp = txt(if (line.isBlank()) P.text3 else P.text1, 14f)
            c.drawText(cut(line.ifBlank { "What's worth remembering about today?" }, tp, width - Theme.dp(36)), Theme.dp(18), Theme.dp(60), tp)
            past.forEachIndexed { i, (d, t) ->
                val dd = LocalDate.parse(d).format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
                val pp = txt(P.text3, 12f); c.drawText(cut("$dd  $t", pp, width - Theme.dp(36)), Theme.dp(18), Theme.dp(88f + 22f * i), pp)
            }
        }
        override fun tap(x: Float, y: Float) { sheet().title("Today in one line", "Kept on this phone").input("One line", line) { st().line = it; changed() }.show() }
    }

    // ---- Goals ----
    inner class GoalsCard : Card() {
        private var gs = listOf<PlannerStore.Goal>()
        override val hDp get() = 52f + 48f * gs.size + 40f
        override fun reload() { gs = st().goals() }
        override fun body(c: Canvas) {
            title(c, "${LocalDate.now().year} goals")
            gs.forEachIndexed { i, g ->
                val y = Theme.dp(52f + 48f * i)
                val tp = txt(P.text1, 14f); c.drawText(cut(g.name, tp, width - Theme.dp(110)), Theme.dp(18), y + Theme.dp(16), tp)
                val v = "${g.now} / ${g.target}"; val vp = txt(P.text2, 12f).apply { fontFeatureSettings = "'tnum' 1" }; c.drawText(v, width - Theme.dp(18) - vp.measureText(v), y + Theme.dp(16), vp)
                bar(c, Theme.dp(18), y + Theme.dp(26), width - Theme.dp(18), g.now.toFloat() / g.target)
            }
            c.drawText("+ Add a goal", Theme.dp(18), height - Theme.dp(16), txt(P.accent, 13f, Type.medium))
        }
        private fun at(y: Float) = ((y - Theme.dp(52)) / Theme.dp(48)).toInt().takeIf { y >= Theme.dp(52) && it in gs.indices }
        override fun tap(x: Float, y: Float) {
            if (y > height - Theme.dp(40)) { edit(-1); return }
            val i = at(y) ?: return
            val l = gs.toMutableList(); l[i] = PlannerStore.Goal(l[i].name, (l[i].now + 1).coerceAtMost(l[i].target), l[i].target); st().setGoals(l)
            performHapticFeedback(if (l[i].now == l[i].target) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
            if (l[i].now == l[i].target) Snack.show(this@PlannerPage, "Goal done: ${l[i].name}")
            changed()
        }
        override fun long(x: Float, y: Float) = edit(at(y) ?: -1)
        private fun edit(i: Int) {
            val g = gs.getOrNull(i)
            var name = g?.name ?: ""; var now = g?.now ?: 0; var target = g?.target ?: 10
            fun put() { val l = gs.toMutableList(); val ng = PlannerStore.Goal(name, now.coerceIn(0, target), target.coerceAtLeast(1))
                if (i in l.indices) { if (name.isBlank()) l.removeAt(i) else l[i] = ng } else if (name.isNotBlank()) l += ng
                st().setGoals(l); changed() }
            sheet().title(if (g == null) "New goal" else "Edit goal", "Tap a goal to add one step. Clear the name to remove it")
                .input("Goal", name) { name = it.trim(); put() }
                .input("Target (number)", target.toString(), numeric = true) { target = it.toIntOrNull() ?: target; put() }
                .input("Done so far", now.toString(), numeric = true) { now = it.toIntOrNull() ?: now; put() }.show()
        }
    }

    // ---- Month calendar: each day shaded by how many habits you ticked ----
    inner class MonthCard : Card() {
        override val hDp = 348f
        private var month = java.time.YearMonth.now()
        override fun body(c: Canvas) {
            val s = st()
            title(c, month.atDay(1).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())), "‹  ›")
            val gap = (width - Theme.dp(36)) / 7f
            val lab = txt(P.text3, 10f).apply { textAlign = Paint.Align.CENTER }
            val first = month.atDay(1); val lead = (first.dayOfWeek.value + 6) % 7   // Monday first
            for (k in 0..6) c.drawText(java.time.DayOfWeek.of(k + 1).getDisplayName(TextStyle.NARROW, Locale.getDefault()), Theme.dp(18) + gap * k + gap / 2, Theme.dp(54), lab)
            val today = LocalDate.now()
            val num = txt(P.text1, 12f).apply { textAlign = Paint.Align.CENTER; fontFeatureSettings = "'tnum' 1" }
            for (d in 1..month.lengthOfMonth()) {
                val i = lead + d - 1; val x = Theme.dp(18) + gap * (i % 7) + gap / 2; val y = Theme.dp(70) + gap * (i / 7) * 0.92f + gap * 0.4f
                val day = month.atDay(d); val share = if (day.isAfter(today)) 0f else s.dayShare(day)
                val r = gap * 0.40f
                fill.color = if (share > 0f) Theme.withAlpha(P.accent, 0.25f + 0.75f * share) else P.surface2; c.drawCircle(x, y, r, fill)
                if (day == today) c.drawCircle(x, y, r + Theme.dp(2), Theme.stroke(P.accent, 1.5f))
                num.color = if (share > 0.6f) P.onAccent else if (day.isAfter(today)) P.text3 else P.text1
                c.drawText("$d", x, y + Theme.dp(4), num)
            }
        }
        override fun tap(x: Float, y: Float) {
            if (y < Theme.dp(44)) { month = if (x > width - Theme.dp(40)) month.plusMonths(1) else if (x > width - Theme.dp(80)) month.minusMonths(1) else java.time.YearMonth.now(); performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); invalidate() }
        }
    }

    // ---- Life balance wheel ----
    inner class BalanceCard : Card() {
        override val hDp = 300f
        private var b = IntArray(8)
        override fun reload() { b = st().balance() }
        override fun body(c: Canvas) {
            title(c, "Life balance", "Tap an area to rate it")
            val names = st().areas; val n = names.size
            val cx = width / 2f; val cy = Theme.dp(170); val R = min(width / 2f - Theme.dp(70), Theme.dp(100))
            val ring = Theme.stroke(P.outline, 1f)
            for (k in 1..5) c.drawCircle(cx, cy, R * k / 5f, ring)
            val shape = Path()
            for (i in 0 until n) {
                val a = -PI / 2 + i * 2 * PI / n
                c.drawLine(cx, cy, cx + (cos(a) * R).toFloat(), cy + (sin(a) * R).toFloat(), ring)
                val rr = R * b[i] / 10f; val px = cx + (cos(a) * rr).toFloat(); val py = cy + (sin(a) * rr).toFloat()
                if (i == 0) shape.moveTo(px, py) else shape.lineTo(px, py)
                val lx = cx + (cos(a) * (R + Theme.dp(22))).toFloat(); val ly = cy + (sin(a) * (R + Theme.dp(22))).toFloat()
                c.drawText(names[i], lx, ly + Theme.dp(4), txt(P.text2, 11f).apply { textAlign = Paint.Align.CENTER })
                c.drawText("${b[i]}", lx, ly + Theme.dp(17), txt(P.accent, 10f, Type.semibold).apply { textAlign = Paint.Align.CENTER })
            }
            shape.close()
            fill.color = Theme.withAlpha(P.accent, 0.28f); c.drawPath(shape, fill)
            c.drawPath(shape, Theme.stroke(P.accent, 2f))
        }
        override fun tap(x: Float, y: Float) {
            val n = 8; val cx = width / 2f; val cy = Theme.dp(170)
            var a = Math.atan2((y - cy).toDouble(), (x - cx).toDouble()) + PI / 2; if (a < 0) a += 2 * PI
            val i = Math.round(a / (2 * PI / n)).toInt() % n
            val names = st().areas
            val sh = sheet().title(names[i], "How does it feel right now? 1 is poor, 10 is great")
            for (v in 10 downTo 1) sh.item("$v", checked = b[i] == v) { st().setBalance(i, v); changed() }
            sh.show()
        }
    }

    // ---- Vision board: words for the year, as tiles ----
    inner class VisionCard : Card() {
        private var words = listOf<String>()
        private val tiles = ArrayList<RectF>()
        override val hDp get() = 60f + 64f * ((words.size + 2) / 3) + 36f
        override fun reload() { words = st().vision() }
        override fun body(c: Canvas) {
            title(c, "Vision board")
            tiles.clear()
            val gap = Theme.dp(8); val tw = (width - Theme.dp(36) - gap * 2) / 3f; val th = Theme.dp(56)
            words.forEachIndexed { i, w ->
                val x = Theme.dp(18) + (i % 3) * (tw + gap); val y = Theme.dp(46) + (i / 3) * (th + gap)
                val r = RectF(x, y, x + tw, y + th); tiles += r
                fill.color = Theme.withAlpha(P.accent, 0.12f + 0.10f * (i % 3)); c.drawRoundRect(r, Theme.r(14f), Theme.r(14f), fill)
                val tp = txt(P.text1, 12.5f, Type.medium).apply { textAlign = Paint.Align.CENTER }
                val l = cut(w, tp, tw - Theme.dp(12)); c.drawText(l, r.centerX(), r.centerY() + Theme.dp(4), tp)
            }
            c.drawText("+ Add  ·  long-press a tile to change it", Theme.dp(18), height - Theme.dp(14), txt(P.accent, 12f, Type.medium))
        }
        override fun tap(x: Float, y: Float) { if (y > height - Theme.dp(36)) add() else tiles.indexOfFirst { it.contains(x, y) }.takeIf { it >= 0 }?.let { Snack.show(this@PlannerPage, words[it]) } }
        override fun long(x: Float, y: Float) {
            val i = tiles.indexOfFirst { it.contains(x, y) }; if (i < 0) { add(); return }
            sheet().title("Edit tile", "Clear it to remove").input("Words", words[i]) { t -> val l = words.toMutableList(); if (t.isBlank()) l.removeAt(i) else l[i] = t.trim(); st().setVision(l); changed() }.show()
        }
        private fun add() = sheet().title("Add to your vision board", "A few words: a place, a feeling, a goal").input("Words") { t -> if (t.isNotBlank()) { st().setVision(words + t.trim()); changed() } }.show()
    }

    // ---- The year in dots ----
    inner class YearCard : Card() {
        override val hDp = 200f
        override fun body(c: Canvas) {
            val d = LocalDate.now(); val n = d.lengthOfYear(); val day = d.dayOfYear
            title(c, "${d.year} in dots", "${n - day} days left")
            val cols = 30; val gap = (width - Theme.dp(36)) / cols; val r = gap * 0.28f
            for (i in 0 until n) {
                val x = Theme.dp(18) + gap * (i % cols) + gap / 2; val y = Theme.dp(52) + gap * (i / cols) + gap / 2
                fill.color = when { i + 1 < day -> Theme.withAlpha(P.text2, 0.75f); i + 1 == day -> P.accent; else -> P.surface3 }
                c.drawCircle(x, y, if (i + 1 == day) r * 1.5f else r, fill)
            }
        }
    }
}
