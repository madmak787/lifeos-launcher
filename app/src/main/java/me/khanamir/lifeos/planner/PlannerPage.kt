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
        listOf(TodayCard(), TopCard(), HabitsCard(), MonthCard(), WaterMoodCard(), TreeCard(), BalanceCard(), VisionCard(), WalletCard(), MoneyCard(), ReadingCard(), LineCard(), GoalsCard(), YearCard()).forEach { c ->
            c.cameraDistance = Theme.dp(1200) * 8
            cards += c
            col.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(12) })
        }
    }

    fun refresh() { cards.forEach { it.reload(); it.requestLayout(); it.invalidate() } }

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
            fill.color = Theme.withAlpha(P.surface, 0.94f); c.drawRoundRect(rect, Theme.r(20f), Theme.r(20f), fill)
            fill.color = P.outline; fill.style = Paint.Style.STROKE; fill.strokeWidth = Theme.dp(1); c.drawRoundRect(rect, Theme.r(20f), Theme.r(20f), fill); fill.style = Paint.Style.FILL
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
            c.drawText("$cups of $goal glasses", Theme.dp(18), Theme.dp(48), txt(P.text3, 12f))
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
