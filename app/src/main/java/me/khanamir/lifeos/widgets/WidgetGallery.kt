package me.khanamir.lifeos.widgets

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.data.Item
import me.khanamir.lifeos.home.HomeCallbacks
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The widget picker: a full-screen grid of cards. Each LIFE.OS card shows a live miniature of the real widget
 * at its real size, so what you see is what lands on the home screen; small chips pick the size. App widgets
 * from other apps show the preview image their app ships, or the app's icon when there is none.
 */
class WidgetGallery(
    ctx: Context,
    private val cb: HomeCallbacks,
    private val cols: Int, private val rows: Int,
    private val cellW: Float, private val cellH: Float,
    private val onPick: (kind: String, w: Int, h: Int) -> Unit,
    private val providers: List<Triple<AppWidgetProviderInfo, String, Drawable?>>,   // info, "App · Widget", app icon
    private val providerSpan: (AppWidgetProviderInfo) -> Pair<Int, Int>,
    private val onPickProvider: (AppWidgetProviderInfo) -> Unit,
    private val onClose: () -> Unit,
) : FrameLayout(ctx) {
    private val p = Theme.p
    private val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(16), 0, Theme.dpi(16), Theme.dpi(32)) }
    private var tab = 0   // 0 LIFE.OS, 1 from your apps
    private val tabs = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }

    /** Sections of the LIFE.OS catalog, in the order people look for them. */
    private val groups = listOf(
        "Time" to listOf("clock", "glance", "analog", "worldclock", "month", "countdown", "progress", "lifespan"),
        "Focus and habits" to listOf("focus", "directives", "habits", "notes", "motivation", "screentime"),
        "Weather and internet" to listOf("weather", "air", "sun", "speed", "netmeter"),
        "Phone" to listOf("phone", "battery", "ram", "temp", "storage"),
        "Music" to listOf("media", "radio"),
    )

    init {
        setBackgroundColor(p.bg); isClickable = true
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        // Header: title and close.
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(20), Theme.dpi(44), Theme.dpi(8), Theme.dpi(8)) }
        head.addView(TextView(ctx).apply { Theme.style(this, p.text1, 26f, Type.semibold); text = "Widgets" }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(me.khanamir.lifeos.theme.GlyphButton(ctx, Glyphs.CLOSE, p.text1).apply { contentDescription = "Close"; setOnClickListener { onClose() } }, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)))
        col.addView(head)
        tabs.setPadding(Theme.dpi(16), 0, Theme.dpi(16), Theme.dpi(8))
        col.addView(tabs)
        col.addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(col, LayoutParams(-1, -1))
        render()
        alpha = 0f; translationY = Theme.dp(24)
        animate().alpha(1f).translationY(0f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start()
    }

    private fun tabChip(t: String, i: Int) = TextView(context).apply {
        val on = tab == i
        Theme.style(this, if (on) p.onAccent else p.text1, 14f, Type.medium); text = t; gravity = Gravity.CENTER
        setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); background = roundBg(if (on) p.accent else p.surface, 18f)
        setOnClickListener { if (tab != i) { tab = i; render() } }
    }

    private fun render() {
        tabs.removeAllViews()
        tabs.addView(tabChip("LIFE.OS", 0), LinearLayout.LayoutParams(-2, Theme.dpi(36)).apply { rightMargin = Theme.dpi(8) })
        tabs.addView(tabChip("From your apps · ${providers.size}", 1), LinearLayout.LayoutParams(-2, Theme.dpi(36)))
        list.removeAllViews()
        if (tab == 0) {
            val known = groups.flatMap { it.second }.toSet()
            val all = groups + listOf("More" to WidgetCatalog.kinds.map { it.id }.filter { it !in known })
            all.forEach { (title, ids) ->
                val kinds = ids.mapNotNull { WidgetCatalog.find(it) }.filter { k -> k.sizes.any { it.first <= cols && it.second <= rows } }
                if (kinds.isEmpty()) return@forEach
                section(title)
                grid(kinds.map { k -> { kindCard(k) } })
            }
        } else {
            if (providers.isEmpty()) { list.addView(TextView(context).apply { Theme.style(this, p.text3, 14f); text = "No apps on this phone offer widgets." ; setPadding(Theme.dpi(4), Theme.dpi(16), 0, 0) }); return }
            providers.groupBy { it.second.substringBefore(" · ") }.forEach { (app, l) ->
                section(app)
                grid(l.map { t -> { providerCard(t.first, t.second.substringAfter(" · "), t.third) } })
            }
        }
    }

    private fun section(t: String) = list.addView(TextView(context).apply {
        Theme.style(this, p.text2, 14f, Type.medium); text = t; setPadding(Theme.dpi(4), Theme.dpi(20), 0, Theme.dpi(10))
    })

    /** Two cards per row. */
    private fun grid(cards: List<() -> View>) {
        cards.chunked(2).forEach { pair ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, make -> row.addView(make(), LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 0) rightMargin = Theme.dpi(6) else leftMargin = Theme.dpi(6) }) }
            if (pair.size == 1) row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = Theme.dpi(6) })
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(12) })
        }
    }

    private fun fits(k: WidgetCatalog.Kind) = k.sizes.filter { it.first <= cols && it.second <= rows }.map { (w0, h0) -> (if (w0 == 4 && cols == 5) 5 else w0) to h0 }.distinct()

    private fun kindCard(k: WidgetCatalog.Kind): View {
        val sizes = fits(k)
        var sel = 0
        val card = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 20f); setPadding(Theme.dpi(10), Theme.dpi(10), Theme.dpi(10), Theme.dpi(12)) }
        // Live preview on a wallpaper-dark stage, at the size picked below.
        val stage = FrameLayout(context).apply { background = roundBg(p.surface2, 14f) }
        fun showPreview() {
            stage.removeAllViews()
            val (w, h) = sizes[sel]
            val v = try { k.make(context, cb, Item(-1L - k.id.hashCode().toLong().coerceAtLeast(0), Item.TYPE_WIDGET, 0, 0, w, h, kind = k.id)) } catch (e: Throwable) { null }
            if (v != null) stage.addView(Miniature(context, v, cellW * w, cellH * h), LayoutParams(-1, -2, Gravity.CENTER))
            else stage.addView(KindIcon(context, k.id), LayoutParams(Theme.dpi(48), Theme.dpi(48), Gravity.CENTER))
        }
        card.addView(stage, LinearLayout.LayoutParams(-1, Theme.dpi(120)))
        // Icon and name.
        val nameRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(2), Theme.dpi(10), 0, Theme.dpi(2)) }
        nameRow.addView(KindIcon(context, k.id), LinearLayout.LayoutParams(Theme.dpi(20), Theme.dpi(20)).apply { rightMargin = Theme.dpi(8) })
        nameRow.addView(TextView(context).apply { Theme.style(this, p.text1, 15f, Type.medium); text = k.title; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(nameRow)
        card.addView(TextView(context).apply { Theme.style(this, p.text3, 12f); text = k.blurb; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(Theme.dpi(2), 0, 0, Theme.dpi(8)) })
        // Size chips, then Add.
        val chips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun drawChips() {
            chips.removeAllViews()
            sizes.forEachIndexed { i, (w, h) ->
                chips.addView(TextView(context).apply {
                    val on = i == sel
                    Theme.style(this, if (on) p.text1 else p.text2, 12f, if (on) Type.semibold else Type.regular, ); text = "$w×$h"; gravity = Gravity.CENTER
                    background = roundBg(if (on) p.surface3 else 0, 12f, if (on) 0 else Theme.withAlpha(p.text3, 0.5f))
                    setOnClickListener { if (sel != i) { sel = i; drawChips(); showPreview() } }
                }, LinearLayout.LayoutParams(Theme.dpi(40), Theme.dpi(26)).apply { rightMargin = Theme.dpi(4) })
            }
        }
        drawChips()
        card.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        card.addView(TextView(context).apply {
            Theme.style(this, p.onAccent, 14f, Type.medium); text = "Add"; gravity = Gravity.CENTER; background = roundBg(p.accent, 16f)
            setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM); val (w, h) = sizes[sel]; onPick(k.id, w, h) }
        }, LinearLayout.LayoutParams(-1, Theme.dpi(36)).apply { topMargin = Theme.dpi(10) })
        showPreview()
        return card
    }

    private fun providerCard(info: AppWidgetProviderInfo, name: String, appIcon: Drawable?): View {
        val (w, h) = providerSpan(info)
        val card = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; background = roundBg(p.surface, 20f); setPadding(Theme.dpi(10), Theme.dpi(10), Theme.dpi(10), Theme.dpi(12)) }
        val stage = FrameLayout(context).apply { background = roundBg(p.surface2, 14f) }
        val prev = try { info.loadPreviewImage(context, 0) } catch (e: Exception) { null }
        stage.addView(ImageView(context).apply {
            setImageDrawable(prev ?: appIcon); scaleType = ImageView.ScaleType.FIT_CENTER
            val pad = if (prev != null) Theme.dpi(8) else Theme.dpi(34); setPadding(pad, pad, pad, pad)
        }, LayoutParams(-1, -1))
        card.addView(stage, LinearLayout.LayoutParams(-1, Theme.dpi(120)))
        val nameRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(Theme.dpi(2), Theme.dpi(10), 0, Theme.dpi(8)) }
        nameRow.addView(ImageView(context).apply { setImageDrawable(appIcon) }, LinearLayout.LayoutParams(Theme.dpi(20), Theme.dpi(20)).apply { rightMargin = Theme.dpi(8) })
        nameRow.addView(TextView(context).apply { Theme.style(this, p.text1, 14f, Type.medium); text = name; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(nameRow)
        card.addView(TextView(context).apply { Theme.style(this, p.text3, 12f); text = "$w×$h" })
        card.addView(TextView(context).apply {
            Theme.style(this, p.onAccent, 14f, Type.medium); text = "Add"; gravity = Gravity.CENTER; background = roundBg(p.accent, 16f)
            setOnClickListener { onPickProvider(info) }
        }, LinearLayout.LayoutParams(-1, Theme.dpi(36)).apply { topMargin = Theme.dpi(10) })
        return card
    }
}

/**
 * Shows a real widget view drawn at its true home-screen size, scaled down to fit. Touches never reach it.
 */
class Miniature(ctx: Context, private val child: View, private val realW: Float, private val realH: Float) : ViewGroup(ctx) {
    init { addView(child); clipChildren = true }
    override fun onMeasure(ws: Int, hs: Int) {
        val maxW = MeasureSpec.getSize(ws).toFloat() - Theme.dp(16)
        val maxH = Theme.dp(120) - Theme.dp(16)
        val s = min(maxW / realW, maxH / realH).coerceAtMost(1f)
        child.measure(MeasureSpec.makeMeasureSpec(realW.toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(realH.toInt(), MeasureSpec.EXACTLY))
        child.pivotX = 0f; child.pivotY = 0f; child.scaleX = s; child.scaleY = s
        setMeasuredDimension(MeasureSpec.getSize(ws), (realH * s).toInt())
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val s = child.scaleX
        val x = ((r - l) - realW * s) / 2
        child.layout(x.toInt(), 0, (x + realW).toInt(), realH.toInt())
    }
    override fun onInterceptTouchEvent(e: MotionEvent) = true
    override fun onTouchEvent(e: MotionEvent) = false
}

/** A small line icon for each widget kind, drawn like the rest of the icon set (1.5 dp strokes). */
class KindIcon(ctx: Context, private val kind: String) : View(ctx) {
    private val st = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fl = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat(); val cx = width / 2f; val cy = height / 2f
        val ink = Theme.p.text2; val acc = Theme.p.accent
        st.color = ink; st.strokeWidth = s * 0.085f; fl.color = ink
        fun circle(r: Float) = c.drawCircle(cx, cy, s * r, st)
        fun rect(l: Float, t: Float, r: Float, b: Float, rad: Float = 0.12f) = c.drawRoundRect(RectF(cx + s * l, cy + s * t, cx + s * r, cy + s * b), s * rad, s * rad, st)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(cx + s * x1, cy + s * y1, cx + s * x2, cy + s * y2, st)
        when (kind) {
            "clock", "analog" -> { circle(0.42f); line(0f, 0f, 0f, -0.24f); line(0f, 0f, 0.17f, 0.1f) }
            "glance" -> { line(-0.42f, -0.15f, 0.2f, -0.15f); line(-0.42f, 0.15f, 0.42f, 0.15f); fl.color = acc; c.drawCircle(cx + s * 0.36f, cy - s * 0.15f, s * 0.07f, fl) }
            "worldclock" -> { circle(0.42f); c.drawOval(RectF(cx - s * 0.18f, cy - s * 0.42f, cx + s * 0.18f, cy + s * 0.42f), st); line(-0.42f, 0f, 0.42f, 0f) }
            "month" -> { rect(-0.4f, -0.34f, 0.4f, 0.4f); line(-0.4f, -0.14f, 0.4f, -0.14f); line(-0.2f, -0.46f, -0.2f, -0.28f); line(0.2f, -0.46f, 0.2f, -0.28f); fl.color = acc; c.drawCircle(cx + s * 0.14f, cy + s * 0.14f, s * 0.07f, fl) }
            "countdown" -> { line(-0.3f, -0.42f, 0.3f, -0.42f); line(-0.3f, 0.42f, 0.3f, 0.42f)
                path.reset(); path.moveTo(cx - s * 0.26f, cy - s * 0.42f); path.lineTo(cx + s * 0.26f, cy - s * 0.42f); path.lineTo(cx - s * 0.26f, cy + s * 0.42f); path.lineTo(cx + s * 0.26f, cy + s * 0.42f); path.close(); c.drawPath(path, st) }
            "progress" -> { for (i in 0 until 3) { val y = -0.26f + i * 0.26f; line(-0.4f, y, 0.4f, y); st.color = acc; line(-0.4f, y, -0.4f + 0.8f * (0.8f - i * 0.25f), y); st.color = ink } }
            "lifespan" -> { for (r in 0 until 3) for (q in 0 until 4) { fl.color = if (r * 4 + q < 6) acc else Theme.withAlpha(ink, 0.4f); c.drawCircle(cx + s * (-0.3f + q * 0.2f), cy + s * (-0.2f + r * 0.2f), s * 0.06f, fl) } }
            "focus" -> { circle(0.42f); circle(0.24f); fl.color = acc; c.drawCircle(cx, cy, s * 0.08f, fl) }
            "directives" -> { for (i in 0 until 3) { val y = -0.28f + i * 0.28f; c.drawCircle(cx - s * 0.3f, cy + s * y, s * 0.07f, st); line(-0.14f, y, 0.42f, y) } }
            "habits" -> { rect(-0.4f, -0.4f, 0.4f, 0.4f); st.color = acc; line(-0.2f, 0f, -0.04f, 0.16f); line(-0.04f, 0.16f, 0.22f, -0.14f) }
            "notes" -> { rect(-0.34f, -0.42f, 0.34f, 0.42f, 0.08f); line(-0.18f, -0.18f, 0.18f, -0.18f); line(-0.18f, 0.02f, 0.18f, 0.02f); line(-0.18f, 0.22f, 0.06f, 0.22f) }
            "motivation" -> Glyphs.draw(c, Glyphs.STAR, cx, cy, s, ink)
            "screentime" -> { rect(-0.24f, -0.44f, 0.24f, 0.44f, 0.1f); line(-0.08f, 0.32f, 0.08f, 0.32f) }
            "weather" -> WxIcon.draw(c, 2, true, cx, cy, s, ink, acc)
            "air" -> { path.reset(); path.moveTo(cx - s * 0.42f, cy - s * 0.14f); path.lineTo(cx + s * 0.16f, cy - s * 0.14f); path.quadTo(cx + s * 0.4f, cy - s * 0.14f, cx + s * 0.32f, cy - s * 0.34f); c.drawPath(path, st)
                path.reset(); path.moveTo(cx - s * 0.42f, cy + s * 0.1f); path.lineTo(cx + s * 0.26f, cy + s * 0.1f); path.quadTo(cx + s * 0.46f, cy + s * 0.12f, cx + s * 0.36f, cy + s * 0.32f); c.drawPath(path, st)
                line(-0.42f, 0.3f, 0.02f, 0.3f) }
            "sun" -> { line(-0.44f, 0.26f, 0.44f, 0.26f); c.drawArc(RectF(cx - s * 0.24f, cy - s * 0.12f, cx + s * 0.24f, cy + s * 0.36f), 180f, 180f, false, st)
                for (k in 0 until 5) { val a = PI.toFloat() + k * PI.toFloat() / 4; line(cos(a) * 0.32f, 0.12f + sin(a) * 0.32f, cos(a) * 0.42f, 0.12f + sin(a) * 0.42f) } }
            "speed" -> { c.drawArc(RectF(cx - s * 0.42f, cy - s * 0.34f, cx + s * 0.42f, cy + s * 0.5f), 200f, 140f, false, st); st.color = acc; line(0f, 0.08f, 0.22f, -0.2f) }
            "netmeter" -> { line(-0.18f, -0.4f, -0.18f, 0.4f); line(-0.32f, 0.24f, -0.18f, 0.4f); line(-0.04f, 0.24f, -0.18f, 0.4f)
                line(0.18f, 0.4f, 0.18f, -0.4f); line(0.04f, -0.24f, 0.18f, -0.4f); line(0.32f, -0.24f, 0.18f, -0.4f) }
            "phone" -> Glyphs.draw(c, Glyphs.CELL, cx, cy, s, ink)
            "battery" -> Glyphs.draw(c, Glyphs.BATTERY, cx, cy, s, ink)
            "ram" -> { rect(-0.3f, -0.3f, 0.3f, 0.3f, 0.06f); for (i in -1..1) { val o = i * 0.16f; line(o, -0.44f, o, -0.3f); line(o, 0.3f, o, 0.44f); line(-0.44f, o, -0.3f, o); line(0.3f, o, 0.44f, o) } }
            "temp" -> { c.drawRoundRect(RectF(cx - s * 0.1f, cy - s * 0.44f, cx + s * 0.1f, cy + s * 0.14f), s * 0.1f, s * 0.1f, st); c.drawCircle(cx, cy + s * 0.26f, s * 0.17f, st); fl.color = acc; c.drawCircle(cx, cy + s * 0.26f, s * 0.08f, fl) }
            "storage" -> { c.drawOval(RectF(cx - s * 0.36f, cy - s * 0.42f, cx + s * 0.36f, cy - s * 0.18f), st); line(-0.36f, -0.3f, -0.36f, 0.3f); line(0.36f, -0.3f, 0.36f, 0.3f)
                c.drawArc(RectF(cx - s * 0.36f, cy + s * 0.18f, cx + s * 0.36f, cy + s * 0.42f), 0f, 180f, false, st) }
            "media" -> Glyphs.draw(c, Glyphs.PLAY, cx, cy, s, ink)
            "radio" -> { rect(-0.42f, -0.12f, 0.42f, 0.4f, 0.1f); line(-0.3f, -0.12f, 0.24f, -0.44f); fl.color = acc; c.drawCircle(cx + s * 0.18f, cy + s * 0.14f, s * 0.13f, fl); line(-0.3f, 0.04f, -0.06f, 0.04f); line(-0.3f, 0.2f, -0.06f, 0.2f) }
            else -> Glyphs.draw(c, Glyphs.WIDGETS, cx, cy, s, ink)
        }
    }
}
