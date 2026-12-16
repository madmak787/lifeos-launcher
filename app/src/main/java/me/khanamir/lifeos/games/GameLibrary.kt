package me.khanamir.lifeos.games

import android.content.Context
import android.graphics.Canvas
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type
import me.khanamir.lifeos.ui.roundBg

/**
 * The full game list: pick a kind (Puzzle, Arcade, 8-bit…), then a game. Each card shows the game's picture,
 * name, your level and what to do.
 */
class GameLibrary(ctx: Context, startCat: String, private val current: String, private val pick: (GameDef) -> Unit, private val close: () -> Unit) : FrameLayout(ctx) {
    private val p = Theme.p
    private var cat = startCat
    private val tabs = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
    private val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    /** Extra tabs added by other parts (the NES player adds its own). */
    companion object { val extraTabs = LinkedHashMap<String, (Context, () -> Unit) -> View>() }

    init {
        setBackgroundColor(p.bg); isClickable = true
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Theme.dpi(16), Theme.dpi(40), Theme.dpi(16), 0) }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(ctx).apply { Theme.style(this, p.text1, 26f, Type.semibold); text = "Games" }, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(object : View(ctx) {
            init { isClickable = true; contentDescription = "Close"; setOnClickListener { close() } }
            override fun onDraw(c: Canvas) { c.drawCircle(width / 2f, height / 2f, Theme.dp(20), Theme.fill(p.surface)); Glyphs.draw(c, Glyphs.CLOSE, width / 2f, height / 2f, Theme.dp(18), p.text1) }
        }, LinearLayout.LayoutParams(Theme.dpi(44), Theme.dpi(44)))
        col.addView(head)
        col.addView(TextView(ctx).apply { Theme.style(this, p.text2, 14f); text = "Pick a kind of game, then a game. Each keeps its own level."; setPadding(0, Theme.dpi(4), 0, Theme.dpi(10)) })
        col.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(tabs) }, LinearLayout.LayoutParams(-1, Theme.dpi(46)))
        col.addView(ScrollView(ctx).apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(grid); setPadding(0, Theme.dpi(8), 0, Theme.dpi(24)); clipToPadding = false }, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(col, LayoutParams(-1, -1))
        render()
    }

    /** The list scrolls; sideways swipes that start inside it don't turn the home page. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { val edge = Theme.dp(28); val sw = resources.displayMetrics.widthPixels; if (e.rawX > edge && e.rawX < sw - edge) parent?.requestDisallowInterceptTouchEvent(true) }
        return super.dispatchTouchEvent(e)
    }

    private fun render() {
        tabs.removeAllViews()
        (listOf("All") + Games.CATS + extraTabs.keys).forEach { t ->
            val on = t == cat
            val n = when (t) { "All" -> Games.all.size; in Games.CATS -> Games.all.count { it.cat == t }; else -> -1 }
            tabs.addView(TextView(context).apply {
                Theme.style(this, if (on) p.onAccent else p.text1, 14f, Type.medium); text = if (n >= 0) "$t · $n" else t; gravity = Gravity.CENTER
                setPadding(Theme.dpi(16), 0, Theme.dpi(16), 0); background = roundBg(if (on) p.accent else p.surface, 18f)
                setOnClickListener { cat = t; render() }
            }, LinearLayout.LayoutParams(-2, Theme.dpi(38)).apply { rightMargin = Theme.dpi(8) })
        }
        grid.removeAllViews()
        extraTabs[cat]?.let { make -> grid.addView(make(context) { render() }, LinearLayout.LayoutParams(-1, -2)); return }
        val list = if (cat == "All") Games.all else Games.all.filter { it.cat == cat }
        list.chunked(2).forEach { pair ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, g -> row.addView(card(g), LinearLayout.LayoutParams(0, Theme.dpi(178), 1f).apply { if (i == 0) rightMargin = Theme.dpi(10) }) }
            if (pair.size == 1) row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            grid.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Theme.dpi(10) })
        }
    }

    private fun card(g: GameDef): View {
        val lvl = Games.level(context, g.id)
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; background = roundBg(if (g.id == current) p.surface2 else p.surface, 22f)
            setPadding(Theme.dpi(14), Theme.dpi(14), Theme.dpi(14), Theme.dpi(12)); isClickable = true; setOnClickListener { pick(g) }
        }
        box.addView(GameIcon(context, g), LinearLayout.LayoutParams(Theme.dpi(52), Theme.dpi(52)))
        box.addView(TextView(context).apply { Theme.style(this, p.text1, 16f, Type.semibold); text = g.name; maxLines = 1; setPadding(0, Theme.dpi(10), 0, 0) })
        box.addView(TextView(context).apply { Theme.style(this, p.text3, 12f, Type.medium); text = (if (g.id == current) "Playing · " else "") + "Level $lvl · ${g.cat}" })
        box.addView(TextView(context).apply { Theme.style(this, p.text2, 13f); text = g.blurb; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, Theme.dpi(4), 0, 0); setLineSpacing(Theme.dp(1), 1f) })
        return box
    }
}

/** A game's picture: its hero sprite for the 8-bit games, otherwise its initial on a coloured tile. */
class GameIcon(ctx: Context, private val g: GameDef) : View(ctx) {
    private val p = Theme.p
    override fun onDraw(c: Canvas) {
        val sp = when (g.id) { "pixelrun" -> Px.pipIdle; "rungun" -> Px.rookRun1; "blaster" -> Px.ship; "climb" -> Px.gem; else -> null }
        val col = GameColors.of(Math.abs(g.id.hashCode()) % 6)
        c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), Theme.dp(14), Theme.dp(14), Theme.fill(if (sp != null) 0xFF17183B.toInt() else Theme.withAlpha(col, 0.22f)))
        if (sp != null) { val k = (minOf(width, height) * 0.72f) / maxOf(sp.w, sp.h); Sprite.draw(c, sp, (width / k - sp.w) / 2, (height / k - sp.h) / 2, k) }
        else {
            val t = Theme.text(col, 24f, Type.semibold).apply { textAlign = android.graphics.Paint.Align.CENTER }
            val f = t.fontMetrics; c.drawText(g.name.take(1), width / 2f, height / 2f - (f.ascent + f.descent) / 2, t)
        }
    }
}
