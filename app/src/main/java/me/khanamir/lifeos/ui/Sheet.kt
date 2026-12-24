package me.khanamir.lifeos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.khanamir.lifeos.theme.Glyphs
import me.khanamir.lifeos.theme.Theme
import me.khanamir.lifeos.theme.Type

/** Every rounded background goes through the theme's interface style (flat, soft, glass or paper). */
fun roundBg(color: Int, radiusDp: Float, stroke: Int = 0): android.graphics.drawable.Drawable = me.khanamir.lifeos.theme.Skin.bg(color, radiusDp, stroke)

/** Bottom sheet used for every menu and dialog, so nothing falls back to stock Android dialogs. */
class Sheet(from: ViewGroup) {
    /**
     * Sheets always sit on the screen's top-level view, even when a page or panel opens them: inside a page
     * they were squeezed into it, the dimmed area was too small to tap and Back couldn't find them.
     */
    val host: ViewGroup = top(from)
    private val ctx: Context = host.context
    private val p = Theme.p
    private val scrim = FrameLayout(ctx)
    private val panel = LinearLayout(ctx)
    private val body = LinearLayout(ctx)
    private val scroll = ScrollView(ctx)
    private val buttons = LinearLayout(ctx)
    private var input: EditText? = null
    private var onDismiss: (() -> Unit)? = null

    init {
        scrim.setBackgroundColor(Theme.withAlpha(0xFF000000.toInt(), if (p.dark) 0.5f else 0.3f))
        scrim.isClickable = true
        scrim.setOnClickListener { dismiss() }
        panel.orientation = LinearLayout.VERTICAL
        panel.isClickable = true
        panel.background = GradientDrawable().apply {
            // Glass sheets are a little see-through; paper sheets get a hairline edge.
            val sk = Theme.skin
            setColor(if (sk == me.khanamir.lifeos.theme.Skin.GLASS) Theme.withAlpha(p.surface, 0.94f) else p.surface); val r = Theme.r(24f); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            if (sk == me.khanamir.lifeos.theme.Skin.PAPER || sk == me.khanamir.lifeos.theme.Skin.GLASS) setStroke(Theme.dpi(1).coerceAtLeast(1), if (p.dark) 0x26FFFFFF else p.outlineStrong)
        }
        panel.setPadding(Theme.dpi(24), Theme.dpi(12), Theme.dpi(24), Theme.dpi(24))
        // grab handle
        panel.addView(View(ctx).apply { background = roundBg(p.outlineStrong, 2f) }, LinearLayout.LayoutParams(Theme.dpi(32), Theme.dpi(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = Theme.dpi(16) })
        body.orientation = LinearLayout.VERTICAL
        scroll.addView(body); scroll.isVerticalScrollBarEnabled = false; scroll.overScrollMode = View.OVER_SCROLL_NEVER
        buttons.orientation = LinearLayout.HORIZONTAL; buttons.gravity = Gravity.END
    }

    fun title(t: String, sub: String? = null): Sheet {
        panel.addView(TextView(ctx).apply { Theme.style(this, p.text1, 20f, Type.semibold); text = t })
        if (sub != null) panel.addView(TextView(ctx).apply {
            Theme.style(this, p.text2, 14f); text = sub; setLineSpacing(Theme.dp(4), 1f); setPadding(0, Theme.dpi(8), 0, 0)
        })
        return this
    }

    fun note(t: String): Sheet {
        body.addView(TextView(ctx).apply { Theme.style(this, p.text3, 13f); text = t; setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(8), 0, Theme.dpi(8)) })
        return this
    }

    /** A note whose text can be changed later (and selected), e.g. filled in once something has been read. */
    fun noteView(t: String): TextView = TextView(ctx).apply {
        Theme.style(this, p.text3, 13f); text = t; setLineSpacing(Theme.dp(3), 1f); setPadding(0, Theme.dpi(8), 0, Theme.dpi(8)); setTextIsSelectable(true)
    }.also { body.addView(it) }

    fun section(t: String): Sheet {
        body.addView(TextView(ctx).apply { Theme.style(this, p.text3, 13f, Type.medium); text = t; setPadding(0, Theme.dpi(20), 0, Theme.dpi(4)) })
        return this
    }

    fun item(label: String, detail: String? = null, checked: Boolean = false, danger: Boolean = false,
             glyph: String? = null, keepOpen: Boolean = false, icon: android.graphics.Bitmap? = null, action: () -> Unit): Sheet {
        val row = ListRow(ctx, label, detail, glyph, danger, icon)
        row.checked = checked
        row.setOnClickListener { if (!keepOpen) dismiss(); action() }
        body.addView(row, LinearLayout.LayoutParams(-1, Theme.dpi(52)))
        return this
    }

    fun toggle(label: String, isOn: () -> Boolean, flip: () -> Unit, icon: android.graphics.Bitmap? = null): Sheet {
        val row = ListRow(ctx, label, null, null, false, icon)
        row.checked = isOn()
        row.setOnClickListener { flip(); row.checked = isOn(); row.invalidate(); row.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
        body.addView(row, LinearLayout.LayoutParams(-1, Theme.dpi(52)))
        return this
    }

    fun custom(v: View, h: Int = -2): Sheet { body.addView(v, LinearLayout.LayoutParams(-1, h)); return this }

    fun input(hint: String, initial: String = "", numeric: Boolean = false, multiline: Boolean = false, onSubmit: (String) -> Unit): Sheet {
        val et = EditText(ctx)
        Theme.style(et, p.text1, 16f)
        et.setHintTextColor(p.text3); et.hint = hint; et.setText(initial); et.setSelection(initial.length)
        et.isSingleLine = !multiline
        et.inputType = when { numeric -> InputType.TYPE_CLASS_NUMBER; multiline -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE; else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        if (multiline) { et.minLines = 4; et.maxLines = 10; et.gravity = Gravity.TOP }
        et.imeOptions = EditorInfo.IME_ACTION_DONE
        et.background = me.khanamir.lifeos.theme.Skin.field(14f)
        et.setPadding(Theme.dpi(16), Theme.dpi(14), Theme.dpi(16), Theme.dpi(14))
        et.setOnEditorActionListener { _, id, ev -> if (id == EditorInfo.IME_ACTION_DONE || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { submit(onSubmit); true } else false }
        // Mic: speak instead of typing (Android's speech recognizer; no permission needed by LIFE.OS).
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = if (multiline) Gravity.TOP else Gravity.CENTER_VERTICAL }
        row.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
        if (!numeric && me.khanamir.lifeos.widgets.Voice.available(ctx)) row.addView(me.khanamir.lifeos.theme.GlyphButton(ctx, me.khanamir.lifeos.theme.Glyphs.MIC).apply {
            contentDescription = "Speak"
            background = roundBg(p.surface2, 22f)
            setOnClickListener { me.khanamir.lifeos.widgets.Voice.listen(ctx, hint) { t -> val cur = et.text.toString(); et.setText(if (cur.isBlank()) t else "$cur $t"); et.setSelection(et.text.length) } }
        }, LinearLayout.LayoutParams(Theme.dpi(48), Theme.dpi(48)).apply { leftMargin = Theme.dpi(8) })
        body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(12) })
        input = et
        button("Save", primary = true) { submit(onSubmit) }
        return this
    }

    private fun submit(onSubmit: (String) -> Unit) { val v = input?.text?.toString() ?: ""; dismiss(); onSubmit(v) }

    fun button(label: String, primary: Boolean = false, action: () -> Unit): Sheet {
        val b = TextView(ctx).apply {
            Theme.style(this, if (primary) p.onAccent else p.text1, 15f, Type.medium)
            text = label; gravity = Gravity.CENTER; setPadding(Theme.dpi(20), 0, Theme.dpi(20), 0)
            background = if (primary) roundBg(p.accent, 24f) else roundBg(p.surface2, 24f)
            isClickable = true; setOnClickListener { action() }
        }
        Magnet.attach(b)
        buttons.addView(b, LinearLayout.LayoutParams(-2, Theme.dpi(44)).apply { leftMargin = Theme.dpi(8) })
        return this
    }

    /** Hold to confirm, for things that can't be undone: the sheet closes and [action] runs once the fill completes. */
    fun hold(label: String, action: () -> Unit): Sheet {
        val b = HoldButton(ctx, label, onHint = { android.widget.Toast.makeText(ctx, "Press and hold to confirm", android.widget.Toast.LENGTH_SHORT).show() }) { dismiss(); action() }
        body.addView(b, LinearLayout.LayoutParams(-1, Theme.dpi(48)).apply { topMargin = Theme.dpi(12); bottomMargin = Theme.dpi(4) })
        return this
    }

    fun onDismiss(l: () -> Unit): Sheet { onDismiss = l; return this }

    fun show(): Sheet {
        val maxH = (host.height * 0.75f).toInt().coerceAtLeast(Theme.dpi(240))
        panel.addView(Limited(ctx, maxH).apply { addView(scroll) }, LinearLayout.LayoutParams(-1, -2))
        if (buttons.childCount > 0) panel.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = Theme.dpi(16) })
        scrim.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        host.addView(scrim, ViewGroup.LayoutParams(-1, -1))
        scrim.setOnApplyWindowInsetsListener { v, ins ->
            val bottom = if (Build.VERSION.SDK_INT >= 30) maxOf(ins.getInsets(WindowInsets.Type.ime()).bottom, ins.getInsets(WindowInsets.Type.navigationBars()).bottom)
            else @Suppress("DEPRECATION") ins.systemWindowInsetBottom
            v.setPadding(0, 0, 0, bottom); ins
        }
        scrim.requestApplyInsets()
        open.add(this)
        scrim.alpha = 0f; scrim.animate().alpha(1f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start()
        panel.translationY = Theme.dp(48); panel.animate().translationY(0f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start()
        input?.let { et -> et.requestFocus(); et.postDelayed({ ctx.getSystemService(InputMethodManager::class.java)?.showSoftInput(et, 0) }, 150) }
        return this
    }

    fun dismiss() {
        if (!open.remove(this)) return
        input?.let { ctx.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0) }
        panel.animate().translationY(Theme.dp(32)).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start()
        scrim.animate().alpha(0f).setDuration(Theme.FAST).setInterpolator(Theme.EASE).withEndAction { host.removeView(scrim) }.start()
        onDismiss?.invoke()
    }

    private class Limited(ctx: Context, val maxH: Int) : FrameLayout(ctx) {
        override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
    }

    companion object {
        val open = mutableListOf<Sheet>()
        /** The view just under the window's content frame (the screen's root), or [v] if it isn't attached yet. */
        fun top(v: ViewGroup): ViewGroup {
            var cur = v
            while (true) { val p = cur.parent as? ViewGroup ?: return cur; if (p.id == android.R.id.content) return cur; cur = p }
        }
        fun back(host: ViewGroup? = null): Boolean {
            val h = host?.let { top(it) }
            val s = open.lastOrNull { h == null || it.host === h } ?: return false
            s.dismiss(); return true
        }
        fun closeAll() = open.toList().forEach { it.dismiss() }
    }
}

/** List row: optional glyph or bitmap, label, right detail, check mark. 52 dp. */
class ListRow(ctx: Context, var label: String, var detail: String?, val glyph: String?, val danger: Boolean,
              val icon: android.graphics.Bitmap? = null) : View(ctx) {
    var checked = false
    private val p = Theme.p
    private val lp = Theme.text(if (danger) p.danger else p.text1, 16f)
    private val dp = Theme.text(p.text2, 14f, tabular = true).apply { textAlign = Paint.Align.RIGHT }
    init { isClickable = true; isFocusable = true }
    override fun onDraw(c: Canvas) {
        if (isPressed) c.drawRoundRect(-Theme.dp(8), 0f, width + Theme.dp(8), height.toFloat(), Theme.r(12f), Theme.r(12f), Theme.fill(p.surface2))
        val cy = height / 2f
        var x = 0f
        if (icon != null) { c.drawBitmap(icon, null, RectF(0f, cy - Theme.dp(14), Theme.dp(28), cy + Theme.dp(14)), null); x = Theme.dp(44) }
        else if (glyph != null) { Glyphs.draw(c, glyph, Theme.dp(12), cy, Theme.dp(20), if (danger) p.danger else p.text2); x = Theme.dp(40) }
        val right = width - if (checked) Theme.dp(32) else 0f
        // Label and detail share the row: when both don't fit, the label keeps at least 45% and each is cut with "…".
        val avail = right - x; val gap = Theme.dp(12)
        val lw = lp.measureText(label); val dw = detail?.let { dp.measureText(it) } ?: 0f
        val labelMax = if (detail == null || lw + gap + dw <= avail) avail else maxOf(avail * 0.45f, avail - dw - gap).coerceAtMost(lw)
        fun cut(s: String, pt: Paint, w: Float): String { if (pt.measureText(s) <= w) return s; val n = pt.breakText(s, true, (w - pt.measureText("…")).coerceAtLeast(0f), null); return s.take(n.coerceAtLeast(1)) + "…" }
        val t = cut(label, lp, labelMax)
        val f = lp.fontMetrics
        c.drawText(t, x, cy - (f.ascent + f.descent) / 2f, lp)
        detail?.let { d -> val dMax = avail - lp.measureText(t) - gap; if (dMax > Theme.dp(24)) { val g = dp.fontMetrics; c.drawText(cut(d, dp, dMax), right, cy - (g.ascent + g.descent) / 2f, dp) } }
        if (checked) Glyphs.draw(c, Glyphs.CHECK, width - Theme.dp(12), cy, Theme.dp(20), p.accent, 2f)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean { val r = super.onTouchEvent(e); invalidate(); return r }
}

/** Popup next to a long-pressed item: app shortcuts on top, small actions below (Pixel-style). */
class Popup(private val host: ViewGroup) {
    private val ctx = host.context
    private val p = Theme.p
    private val scrim = FrameLayout(ctx)
    private val card = LinearLayout(ctx)
    private val actions = LinearLayout(ctx)
    var onDismiss: (() -> Unit)? = null
    val isShowing get() = scrim.parent != null

    init {
        scrim.isClickable = true
        scrim.setOnClickListener { dismiss() }
        card.orientation = LinearLayout.VERTICAL
        card.background = roundBg(p.surface, 20f)
        card.elevation = Theme.dp(8)
        card.setPadding(Theme.dpi(8), Theme.dpi(8), Theme.dpi(8), Theme.dpi(8))
        actions.orientation = LinearLayout.HORIZONTAL
    }

    fun row(label: String, glyph: String? = null, icon: android.graphics.Bitmap? = null, action: () -> Unit): Popup {
        val r = ListRow(ctx, label, null, glyph, false, icon).apply { setPadding(Theme.dpi(8), 0, Theme.dpi(8), 0) }
        r.setOnClickListener { dismiss(); action() }
        card.addView(r, LinearLayout.LayoutParams(-1, Theme.dpi(48)).apply { leftMargin = Theme.dpi(8); rightMargin = Theme.dpi(8) })
        return this
    }

    fun action(glyph: String, desc: String, danger: Boolean = false, action: () -> Unit): Popup {
        val b = me.khanamir.lifeos.theme.GlyphButton(ctx, glyph, if (danger) p.danger else p.text1).apply { contentDescription = desc }
        b.setOnClickListener { dismiss(); action() }
        actions.addView(b, LinearLayout.LayoutParams(0, Theme.dpi(44), 1f))
        return this
    }

    /** Shows above the anchor if there's room, else below. */
    fun show(anchor: Rect) {
        if (actions.childCount > 0) {
            if (card.childCount > 0) card.addView(View(ctx).apply { setBackgroundColor(p.outline) }, LinearLayout.LayoutParams(-1, Theme.dpi(1)).apply { topMargin = Theme.dpi(4); bottomMargin = Theme.dpi(4) })
            card.addView(actions, LinearLayout.LayoutParams(-1, -2))
        }
        val w = Theme.dpi(240)
        host.addView(scrim, ViewGroup.LayoutParams(-1, -1))
        scrim.addView(card, FrameLayout.LayoutParams(w, -2))
        card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = card.measuredHeight
        val loc = IntArray(2); host.getLocationOnScreen(loc)
        val ax = anchor.centerX() - loc[0]; val top = anchor.top - loc[1]; val bottom = anchor.bottom - loc[1]
        card.x = (ax - w / 2f).coerceIn(Theme.dp(12), host.width - w - Theme.dp(12))
        card.y = if (top - h - Theme.dp(8) > Theme.dp(40)) top - h - Theme.dp(8) else (bottom + Theme.dp(8)).toFloat().coerceAtMost(host.height - h - Theme.dp(12))
        // Grows out of the place you pressed, so it's clear where it came from; rows arrive one after another.
        card.pivotX = (ax - card.x).coerceIn(0f, w.toFloat()); card.pivotY = if (card.y < top) h.toFloat() else 0f
        card.alpha = 0f; card.scaleX = 0.6f; card.scaleY = 0.6f
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(Theme.FAST + 60).setInterpolator(android.view.animation.OvershootInterpolator(1.1f)).start()
        for (i in 0 until card.childCount) { val ch = card.getChildAt(i); ch.alpha = 0f; ch.translationY = if (card.y < top) Theme.dp(6) else -Theme.dp(6)
            ch.animate().alpha(1f).translationY(0f).setStartDelay(30L + i * 22L).setDuration(Theme.FAST).setInterpolator(Theme.EASE).start() }
        current = this
    }

    fun dismiss() {
        if (!isShowing) return
        host.removeView(scrim)
        if (current === this) current = null
        onDismiss?.invoke()
    }

    companion object { var current: Popup? = null }
}

/** Short message at the bottom of the screen, with an optional action. */
object Snack {
    fun show(host: ViewGroup, text: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        val p = Theme.p
        val bar = LinearLayout(host.context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = roundBg(if (p.dark) 0xFFECEDEF.toInt() else 0xFF1B1C1E.toInt(), 14f)
            setPadding(Theme.dpi(16), 0, Theme.dpi(8), 0); elevation = Theme.dp(6)
        }
        bar.addView(TextView(host.context).apply { Theme.style(this, if (p.dark) 0xFF111214.toInt() else 0xFFF2F2F2.toInt(), 14f); this.text = text }, LinearLayout.LayoutParams(0, -2, 1f))
        if (actionLabel != null) bar.addView(TextView(host.context).apply {
            Theme.style(this, if (p.dark) Theme.hslToColor(0f, 0f, 0.1f) else p.accent, 14f, Type.semibold); this.text = actionLabel
            setPadding(Theme.dpi(12), Theme.dpi(12), Theme.dpi(12), Theme.dpi(12)); setOnClickListener { action?.invoke(); host.removeView(bar) }
        })
        host.addView(bar, FrameLayout.LayoutParams(-1, Theme.dpi(52), Gravity.BOTTOM).apply { setMargins(Theme.dpi(16), 0, Theme.dpi(16), Theme.dpi(112)) })
        bar.alpha = 0f; bar.translationY = Theme.dp(16)
        bar.animate().alpha(1f).translationY(0f).setDuration(Theme.ENTER).setInterpolator(Theme.EASE).start()
        bar.postDelayed({ bar.animate().alpha(0f).setDuration(Theme.FAST).withEndAction { host.removeView(bar) }.start() }, 3500)
    }
}
